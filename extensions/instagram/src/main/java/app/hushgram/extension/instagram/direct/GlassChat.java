/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.feed.GlassTopBar;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Glass in chats (#449): a chat's header gets the glass of the See-through top bar, and its buttons, back,
 * call, video and the rest, each sit on a round glass disc.
 *
 * <p>No part of Instagram's code changes. Once an activity is in front, this looks before each frame for
 * the chat's header by the ids Instagram's own header code looks its views up by, found by name so no
 * obfuscated name is written here: the header's back button, the row of buttons on its right and, to
 * be sure it's a chat, the chat's root. The buttons are looked for from that root outward, since Instagram puts
 * the header beside the root and not in it, and the header is the view that holds both. {@link GlassTopBar}
 * gives it the blurred, tinted background, recording the views its parent draws before it. A chat that
 * lists its messages beside the header and not under it has nothing under the header to blur, so the
 * header shows its tint over the chat's own colour. Each button gets a disc behind it, over whatever
 * background it had, which the disc keeps and gives back.
 *
 * <p>Some accounts get Instagram's floating header instead (#1249, #1205), drawn in Compose in a frame inside the
 * chat's header bar, with no back button or row of buttons to find it by, so the glass, the message bar's pill
 * and the rest never went on there. The bar holding that frame is taken for the header then ({@link ChatHeader}).
 * Its buttons are Instagram's own glass already and get no discs. Instagram runs the messages on up under that
 * header itself, and the glass leaves them where it put them.
 *
 * <p>The chat's message bar takes the glass too, as a pill over Instagram's own (#391), blurring the messages
 * that scroll under it. Some of Instagram's message bars hide that pill's picture and draw the pill on the row
 * after it, which then takes the glass in place of its fill (#759). With Glass reply box on stories, the Send message box on each story page the viewer
 * holds takes it as well, blurring the story behind it. Both are found by name the same way, and the boxes
 * are looked for again every {@link #SEARCH_EVERY_MS}, since the viewer adds a page for each person.
 *
 * <p>Off, paused or anything thrown: the glass comes off the header by its own check, the discs come
 * off here and Instagram's header is as it was.
 */
public final class GlassChat {
    static final String HOOK = "chat header glass";
    static final String STORY_HOOK = "story reply box glass";
    static final String COUNT_HEADERS = "chat headers found";
    /** Counted once Instagram's floating header is found, which some accounts get in place of the older one. */
    static final String COUNT_FLOATING = "floating chat headers found";
    static final String COUNT_DISCS = "chat buttons given a disc";
    static final String COUNT_NAMES = "chat names given a shadow";

    /** The names of the views Instagram's header looks up, as {@link ChatHeader} has them. */
    static final String BACK = ChatHeader.BACK;
    static final String BUTTONS = ChatHeader.BUTTON_ROW;
    static final String CHAT = ChatHeader.CHAT;
    /** The message bar's pill, and the view drawing the messages before the bar. */
    static final String MESSAGE_BOX = "blurred_text_area_background";
    static final String MESSAGES = "direct_thread_content_below_action_bar";
    /** The camera button at the bar's start, which the pill's ends round about when bigger text makes it taller (#729). */
    static final String MESSAGE_BOX_BUTTON = "row_thread_composer_shortcut_viewgroup";
    /** The list of messages in it, run on under the header's glass (#684). */
    static final String MESSAGE_LIST = "message_list";
    /**
     * The Compose list Instagram 460 draws some chats' messages in, beside the old list, which it hides then (#1210,
     * #1249). See {@link #shownList}.
     */
    static final String LAZY_LIST = "direct_thread_lazy_column_host";
    /** The bar for a pinned message, right below the header over the list (#900). */
    static final String PINNED = "pinned_message_container";
    /** The story viewer, one person's page in it, which draws the story first, and the page's reply box. */
    static final String STORY_VIEWER = "reel_viewer_root";
    static final String STORY_PAGE = "reel_view_group";
    static final String STORY_BOX = "message_composer_container";
    /** How deep into the story viewer its reply boxes are looked for. */
    static final int STORY_DEPTH = 24;
    /** How deep past a hidden pill picture the row drawing its pill is looked for (#759). */
    static final int ROW_DEPTH = 3;

    /**
     * How many parents up from the chat's root the header's buttons are looked for. Instagram puts the
     * header beside the root, three up, under the screen they share.
     */
    static final int REACH = 4;
    /** How long the search for the header waits between tries while there's none, so a feed isn't searched every frame. */
    static final long SEARCH_EVERY_MS = 400L;
    /** The disc's diameter, in dp, at most: a button's touch area can be larger than the circle drawn on it. */
    static final int DISC_DP = 44;
    /**
     * How far a disc stays in from each side of its button, in dp, so discs on buttons laid edge to edge, as a
     * story's like, comments and share are, keep a gap between them (#1083).
     */
    public static final int DISC_GAP_DP = 2;
    /**
     * The disc's glass on a dark screen and on a light one (#537, #542), the liquid tab bar's look: a light fill
     * over the header's blur, frosted white on a light screen, and a sheen down from its top.
     */
    static final int FILL_DARK = 0x1fffffff;
    static final int FILL_LIGHT = 0x8cffffff;
    static final int SHEEN_DARK = 0x2effffff;
    static final int SHEEN_LIGHT = 0x73ffffff;
    /**
     * The rim, lit where the light falls at the top left, faint across the sides and lit again, less, at the
     * bottom right, the way the light runs round the edge of a glass bead.
     */
    static final int RIM_LIT_DARK = 0xb3ffffff;
    static final int RIM_FAINT_DARK = 0x14ffffff;
    static final int RIM_BACK_DARK = 0x59ffffff;
    static final int RIM_LIT_LIGHT = 0xffffffff;
    static final int RIM_FAINT_LIGHT = 0x1a000000;
    static final int RIM_BACK_LIGHT = 0x29000000;
    /** The soft shadow under light glass, which has little to stand out against, as the tab bar's has. */
    static final int SHADE_LIGHT = 0x1f000000;
    /** The names of the chat's name and the line under it, which Shadow behind a chat's name lifts off the glass (#966). */
    static final String TITLE = ChatHeader.TITLES[0];
    static final String SUBTITLE = ChatHeader.SUBTITLE;
    /** How deep into a name's view its text is looked for, when the view holds the text rather than being it. */
    static final int NAME_DEPTH = 2;
    /** The name's shadow, in dp: soft and close, so it reads as a lift and not as a second, blurred name. */
    static final float NAME_SHADOW_DP = 3f;
    static final float NAME_SHADOW_DROP_DP = 0.5f;
    /** The shadow behind light text, and the glow behind dark text on a light screen. */
    static final int NAME_SHADOW_DARK = 0x99000000;
    static final int NAME_SHADOW_LIGHT = 0xccffffff;

    private static boolean registered;
    private static WeakReference<Activity> watched = new WeakReference<>(null);
    private static ViewTreeObserver.OnPreDrawListener drawListener;
    private static WeakReference<View> header = new WeakReference<>(null);
    private static WeakReference<View> messageBox = new WeakReference<>(null);
    /** The pill picture Instagram hid, while the message box is the row drawing the pill in its place (#759). */
    private static WeakReference<View> hiddenPill = new WeakReference<>(null);
    private static final List<WeakReference<View>> discs = new ArrayList<>();
    /** The texts given the name's shadow, each with the shadow it had, given back when it comes off. Main thread. */
    private static final Map<TextView, Shadow> shadowed = new WeakHashMap<>();
    private static long searchedAt = -SEARCH_EVERY_MS;
    private static long boxSearchedAt = -SEARCH_EVERY_MS;
    private static long storiesSearchedAt = -SEARCH_EVERY_MS;
    /** Whether a frame skipped a search that wasn't due yet. */
    private static boolean putOff;
    /** The look again a skipped search waits for, while it's waiting. */
    @Nullable private static Runnable lookAgain;
    private static boolean counted;
    private static boolean floatingCounted;

    /** Ids by name, misses included: they don't change while the process runs. */
    private static final Map<String, Integer> IDS = new ConcurrentHashMap<>();
    /** Ids a test hands in, in place of the resources it hasn't got. */
    static volatile Map<String, Integer> idsForTests;

    private GlassChat() {
    }

    /** Called as the application starts. Does nothing in a build without the patch. */
    public static void install(Context context) {
        try {
            if (registered || !(context instanceof Application) || !SettingsStatus.glassChat()) return;
            registered = true;
            ((Application) context).registerActivityLifecycleCallbacks(new Watcher());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_CHAT, "start", failure);
        }
    }

    /** Whether the glass is wanted now. */
    static boolean on() {
        return Utils.settingsReady() && Settings.GLASS_CHAT.get();
    }

    /**
     * Whether the top bar's glass is wanted now: the round buttons and the message bar keep theirs without it (#670).
     * Not over a locked chat, whose messages it would show through (discussion #900).
     */
    static boolean topBarOn() {
        return on() && Settings.GLASS_CHAT_TOP_BAR.get() && !MessagesLock.hidesChat();
    }

    /** Whether the shadow behind the chat's name is wanted now: only over the top bar's glass (#966). */
    static boolean nameShadowOn() {
        return topBarOn() && Settings.GLASS_CHAT_NAME_SHADOW.get();
    }

    /** Whether the glass on the stories' reply box is wanted now. */
    static boolean storiesOn() {
        return Utils.settingsReady() && Settings.GLASS_STORY_REPLY_BOX.get();
    }

    static int id(Context context, String name) {
        Map<String, Integer> forTests = idsForTests;
        if (forTests != null) {
            Integer id = forTests.get(name);
            return id == null ? 0 : id;
        }
        Integer known = IDS.get(name);
        if (known == null) {
            known = context.getResources().getIdentifier(name, "id", Utils.resourcePackage(context));
            IDS.put(name, known);
        }
        return known;
    }

    /**
     * Looks at the activity's chat header before a frame: gives it the glass, or takes it away. Then the reply
     * boxes on stories. Never throws.
     */
    static void check(Activity activity) {
        // Its own switch too, on with or without the glass, and first, so the glass blurs the picture (#949).
        ChatBackground.check(activity);
        checkChat(activity);
        // Its own switch, on with or without the glass (#684).
        HeldMessageBlur.check(activity);
        try {
            if (storiesOn()) glazeStories(activity);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_CHAT, STORY_HOOK, failure);
        }
    }

    private static void checkChat(Activity activity) {
        try {
            if (!on()) {
                restore();
                return;
            }
            View known = header.get();
            if (known != null && known.isAttachedToWindow()) {
                dress(known, activity);
                return;
            }
            long now = SystemClock.uptimeMillis();
            if (now - searchedAt < SEARCH_EVERY_MS) {
                putOff = true;
                return;
            }
            searchedAt = now;
            View found = find(activity);
            if (found == null) {
                restore();
                // Not again before the next search is due, so a screen with no chat isn't searched every frame.
                searchedAt = now;
                return;
            }
            header = new WeakReference<>(found);
            HookStatus.invoked(FamilyNames.GLASS_CHAT);
            if (!counted) {
                counted = true;
                HookStatus.counted(FamilyNames.GLASS_CHAT, COUNT_HEADERS);
            }
            dress(found, activity);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_CHAT, HOOK, failure);
            try {
                restore();
            } catch (Throwable ignored) {
                // Already reporting the first failure.
            }
        }
    }

    /** The header of the chat the activity shows, or null when it shows none. */
    @Nullable
    static View find(Activity activity) {
        int chat = id(activity, CHAT);
        if (chat == 0) return null;
        View root = activity.findViewById(chat);
        if (root == null || !root.isShown()) return null;
        ChatHeader found = ChatHeader.of(root, GlassChat::id, REACH);
        View holder = found == null ? null : found.holder;
        if (holder == null || !found.centered()) return holder;
        // The centered header's bar, which has no back button or row of buttons to find it by (#1249, #1205).
        if (!holder.isShown()) return null;
        if (!floatingCounted) {
            floatingCounted = true;
            HookStatus.counted(FamilyNames.GLASS_CHAT, COUNT_FLOATING);
        }
        return holder;
    }

    /**
     * The list a chat's messages show in, in [root] or the nearest of its parents: the old list while it shows, else
     * the Compose list Instagram 460 draws some chats' messages in (#1210, #1249). Null when neither shows.
     */
    @Nullable
    static View shownList(Context context, View root) {
        for (String name : new String[] {MESSAGE_LIST, LAZY_LIST}) {
            int id = id(context, name);
            View found = id == 0 ? null : nearest(root, id);
            if (found != null && found.isShown()) return found;
        }
        return null;
    }

    /** Whether [list] is the Compose list, whose messages are no views of their own. */
    static boolean lazy(Context context, View list) {
        int id = id(context, LAZY_LIST);
        return id != 0 && list.getId() == id;
    }

    /** The view with [id] in [root] or in the nearest of its parents, at most {@link #REACH} up. */
    @Nullable
    static View nearest(View root, int id) {
        View at = root;
        for (int up = 0; up <= REACH && at != null; up++) {
            View found = at.findViewById(id);
            if (found != null) return found;
            ViewParent parent = at.getParent();
            at = parent instanceof View ? (View) parent : null;
        }
        return null;
    }

    /**
     * Gives the reply box on each story page the viewer holds the glass (#391), looking again every
     * {@link #SEARCH_EVERY_MS} for the pages it adds.
     */
    static void glazeStories(Activity activity) {
        long now = SystemClock.uptimeMillis();
        if (now - storiesSearchedAt < SEARCH_EVERY_MS) {
            putOff = true;
            return;
        }
        storiesSearchedAt = now;
        int viewer = id(activity, STORY_VIEWER);
        int page = id(activity, STORY_PAGE);
        int box = id(activity, STORY_BOX);
        if (viewer == 0 || page == 0 || box == 0) return;
        View root = activity.findViewById(viewer);
        if (root == null || !root.isShown()) return;
        List<View> boxes = new ArrayList<>();
        collect(root, box, boxes, 0, STORY_DEPTH);
        if (boxes.isEmpty()) return;
        HookStatus.invoked(FamilyNames.GLASS_CHAT);
        for (View found : boxes) GlassTopBar.glazeBox(found, page, true, GlassChat::storiesOn, FamilyNames.GLASS_CHAT);
    }

    private static void collect(View at, int id, List<View> into, int depth, int deepest) {
        if (at.getId() == id) into.add(at);
        if (!(at instanceof ViewGroup) || depth >= deepest) return;
        ViewGroup group = (ViewGroup) at;
        for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), id, into, depth + 1, deepest);
    }

    /**
     * The chat's message bar pill showing now, or the row drawing the pill in its place when Instagram hides the
     * pill's picture (#759), looked for every {@link #SEARCH_EVERY_MS} while there's neither.
     */
    @Nullable
    private static View messageBox(Activity activity) {
        View known = messageBox.get();
        if (known != null && known.isShown() && !shown(hiddenPill)) return known;
        long now = SystemClock.uptimeMillis();
        if (now - boxSearchedAt < SEARCH_EVERY_MS) {
            putOff = true;
            return null;
        }
        boxSearchedAt = now;
        hiddenPill = new WeakReference<>(null);
        View found = findMessageBox(activity);
        messageBox = new WeakReference<>(found);
        return found;
    }

    /**
     * The first pill picture in the chat's messages that shows, or else the row after a hidden one that draws the
     * pill in its place: some of Instagram's message bars hide the picture and leave it there (#759).
     */
    @Nullable
    private static View findMessageBox(Activity activity) {
        int id = id(activity, MESSAGE_BOX);
        int source = id(activity, MESSAGES);
        View messages = id == 0 || source == 0 ? null : shownView(activity.getWindow().getDecorView(), source);
        if (messages == null) return null;
        List<View> pills = new ArrayList<>();
        collect(messages, id, pills, 0, GlassTopBar.BOX_DEPTH);
        for (View pill : pills) {
            if (pill.isShown()) return pill;
        }
        for (View pill : pills) {
            View row = pillRow(pill);
            if (row == null) continue;
            hiddenPill = new WeakReference<>(pill);
            return row;
        }
        return null;
    }

    /** The first view with [id] in [at] that shows, passing over the views that don't and all they hold. */
    @Nullable
    private static View shownView(View at, int id) {
        if (at.getVisibility() != View.VISIBLE) return null;
        if (at.getId() == id) return at;
        if (!(at instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) at;
        for (int i = 0, n = group.getChildCount(); i < n; i++) {
            View found = shownView(group.getChildAt(i), id);
            if (found != null) return found;
        }
        return null;
    }

    /**
     * The view Instagram draws a hidden pill picture's pill on: the first after it in its bar, or in one after it,
     * that shows a fill and is over half the bar wide. Null when there's none.
     */
    @Nullable
    static View pillRow(View pill) {
        ViewParent up = pill.getParent();
        if (!(up instanceof ViewGroup)) return null;
        ViewGroup bar = (ViewGroup) up;
        int half = bar.getWidth() / 2;
        for (int i = bar.indexOfChild(pill) + 1, n = bar.getChildCount(); i < n; i++) {
            View found = filled(bar.getChildAt(i), half, 1);
            if (found != null) return found;
        }
        return null;
    }

    @Nullable
    private static View filled(View view, int half, int depth) {
        if (!view.isShown() || view.getWidth() <= half) return null;
        if (GlassTopBar.boxShowing(view) || paints(view.getBackground())) return view;
        if (depth >= ROW_DEPTH || !(view instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0, n = group.getChildCount(); i < n; i++) {
            View found = filled(group.getChildAt(i), half, depth + 1);
            if (found != null) return found;
        }
        return null;
    }

    private static boolean paints(@Nullable Drawable fill) {
        if (fill == null) return false;
        if (fill instanceof ColorDrawable) return Color.alpha(((ColorDrawable) fill).getColor()) != 0;
        if (fill instanceof GradientDrawable) {
            ColorStateList colour = ((GradientDrawable) fill).getColor();
            return colour == null || Color.alpha(colour.getDefaultColor()) != 0;
        }
        return true;
    }

    private static boolean shown(WeakReference<View> reference) {
        View view = reference.get();
        return view != null && view.isShown();
    }

    /** Whether the glass is wanted on the row drawing the pill: only while the pill's picture stays hidden. */
    private static BooleanSupplier onWhileHidden(View pill) {
        WeakReference<View> hidden = new WeakReference<>(pill);
        return () -> on() && !shown(hidden);
    }

    private static void dress(View container, Activity activity) {
        GlassTopBar.glazeChat(container, id(activity, MESSAGES), id(activity, MESSAGE_LIST), id(activity, LAZY_LIST),
                id(activity, PINNED), GlassChat::topBarOn);
        View box = messageBox(activity);
        View hidden = hiddenPill.get();
        if (box != null && hidden != null) {
            GlassTopBar.glazeRow(box, id(activity, MESSAGES), onWhileHidden(hidden), FamilyNames.GLASS_CHAT,
                    Settings.GLASS_CHAT_BOX_OPACITY, id(activity, MESSAGE_BOX_BUTTON));
        } else {
            GlassTopBar.glazeBox(box, id(activity, MESSAGES), false, GlassChat::on, FamilyNames.GLASS_CHAT,
                    Settings.GLASS_CHAT_BOX_OPACITY, id(activity, MESSAGE_BOX_BUTTON));
        }
        shadeNames(container, activity);
        if (!Settings.GLASS_CHAT_BUTTONS.get()) {
            // A plain blur, Instagram's own look, with no glass behind the buttons (#684).
            takeDiscsOff();
            return;
        }
        boolean night = (container.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        float density = container.getResources().getDisplayMetrics().density;
        View left = container.findViewById(id(activity, BACK));
        if (left != null) disc(left, night, density);
        View right = container.findViewById(id(activity, BUTTONS));
        if (right instanceof ViewGroup) {
            ViewGroup row = (ViewGroup) right;
            for (int i = 0; i < row.getChildCount(); i++) disc(row.getChildAt(i), night, density);
        }
    }

    /**
     * Puts a soft shadow behind the chat's name and the line under it while Shadow behind a chat's name is on, so
     * they stay readable over messages passing under the glass (#966): dark behind light text, a light glow behind
     * dark text. Off, each text gets back the shadow it had.
     */
    private static void shadeNames(View container, Activity activity) {
        if (!nameShadowOn()) {
            takeShadowsOff();
            return;
        }
        float density = container.getResources().getDisplayMetrics().density;
        for (String name : new String[] {TITLE, SUBTITLE}) {
            int id = id(activity, name);
            if (id != 0) shade(container.findViewById(id), density, 0);
        }
    }

    private static void shade(@Nullable View view, float density, int depth) {
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            float radius = NAME_SHADOW_DP * density;
            float drop = NAME_SHADOW_DROP_DP * density;
            int colour = light(text.getCurrentTextColor()) ? NAME_SHADOW_DARK : NAME_SHADOW_LIGHT;
            if (!shadowed.containsKey(text)) {
                shadowed.put(text, new Shadow(text));
                HookStatus.counted(FamilyNames.GLASS_CHAT, COUNT_NAMES);
            }
            if (text.getShadowRadius() != radius || text.getShadowDx() != 0f || text.getShadowDy() != drop
                    || text.getShadowColor() != colour) {
                text.setShadowLayer(radius, 0f, drop, colour);
            }
            return;
        }
        if (!(view instanceof ViewGroup) || depth >= NAME_DEPTH) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) shade(group.getChildAt(i), density, depth + 1);
    }

    /** Whether text in [colour] is light, so a dark shadow lifts it. */
    static boolean light(int colour) {
        return Color.red(colour) * 299 + Color.green(colour) * 587 + Color.blue(colour) * 114 > 128_000;
    }

    /** Gives every text the name's shadow went on the shadow it had. */
    static void takeShadowsOff() {
        for (Map.Entry<TextView, Shadow> entry : shadowed.entrySet()) {
            Shadow had = entry.getValue();
            entry.getKey().setShadowLayer(had.radius, had.dx, had.dy, had.colour);
        }
        shadowed.clear();
    }

    /** A text's shadow as it was before the name's shadow went on. */
    private static final class Shadow {
        final float radius;
        final float dx;
        final float dy;
        final int colour;

        Shadow(TextView text) {
            radius = text.getShadowRadius();
            dx = text.getShadowDx();
            dy = text.getShadowDy();
            colour = text.getShadowColor();
        }
    }

    private static void disc(View button, boolean night, float density) {
        if (!putDisc(button, night, density)) return;
        discs.add(new WeakReference<>(button));
        HookStatus.counted(FamilyNames.GLASS_CHAT, COUNT_DISCS);
    }

    /**
     * Puts a glass disc under [button]'s background, the one a chat's header buttons sit on, for the other
     * screens' buttons to wear too (#912): Home's header and a story's. A button that has one already only
     * takes the new shade. A round chip Instagram drew on the button ({@link #chipSize}) gives way to the disc,
     * which takes its size, so no ring of the disc shows round it (#1083). Answers whether a disc went on now; the
     * caller keeps the button to take it off.
     */
    public static boolean putDisc(View button, boolean night, float density) {
        Drawable now = button.getBackground();
        if (now instanceof Rim) {
            Rim rim = (Rim) now;
            if (rim.disc.night == night) return false;
            rim.disc.night = night;
            rim.invalidateSelf();
            return false;
        }
        int chip = chipSize(now);
        button.setBackground(new Rim(new Disc(night, density, chip), now, chip > 0));
        return true;
    }

    /**
     * How wide [background] is when it's a round chip Instagram drew itself: one oval of a set size in a plain layer,
     * as each of Home's header buttons wears while Instagram floats them over the feed you scroll (#1083), or 0.
     * Under it the disc showed a thin ring round the chip, like an outline left behind.
     */
    static int chipSize(@Nullable Drawable background) {
        if (background == null || background.getClass() != LayerDrawable.class) return 0;
        LayerDrawable layers = (LayerDrawable) background;
        if (layers.getNumberOfLayers() != 1 || !(layers.getDrawable(0) instanceof GradientDrawable)) return 0;
        if (((GradientDrawable) layers.getDrawable(0)).getShape() != GradientDrawable.OVAL) return 0;
        int wide = layers.getLayerWidth(0);
        return wide > 0 && wide == layers.getLayerHeight(0) ? wide : 0;
    }

    /** Takes the disc {@link #putDisc} put on [button] off, giving back the background it had. */
    public static void takeDisc(@Nullable View button) {
        if (button == null) return;
        Drawable now = button.getBackground();
        if (now instanceof Rim) button.setBackground(((Rim) now).original);
    }

    /** Whether [button] wears a disc now. */
    public static boolean hasDisc(View button) {
        return button.getBackground() instanceof Rim;
    }

    /** How wide the disc [button] wears draws at its size now, in pixels, or 0 with none. */
    public static float discDiameter(View button) {
        Drawable now = button.getBackground();
        if (!(now instanceof Rim)) return 0f;
        return ((Rim) now).disc.diameter(new Rect(0, 0, button.getWidth(), button.getHeight()));
    }

    /** Takes every disc off and gives back the backgrounds under them, and forgets the header. */
    static void restore() {
        takeDiscsOff();
        takeShadowsOff();
        header = new WeakReference<>(null);
        messageBox = new WeakReference<>(null);
        hiddenPill = new WeakReference<>(null);
        searchedAt = -SEARCH_EVERY_MS;
        boxSearchedAt = -SEARCH_EVERY_MS;
    }

    /** Takes every disc off and gives back the backgrounds under them. */
    static void takeDiscsOff() {
        for (WeakReference<View> reference : discs) takeDisc(reference.get());
        discs.clear();
    }

    /**
     * The disc: a round piece of glass as wide as the button up to {@link #DISC_DP}, over the header's blur. A
     * light fill, a sheen down from the top and a rim lit at the top left and the bottom right, with a soft
     * shadow under it on a light screen.
     */
    static final class Disc extends Drawable {
        boolean night;
        private final float density;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
        /** Where the gradients were last made for, so a still disc doesn't make them every frame. */
        private float shapedX = Float.NaN;
        private float shapedY = Float.NaN;
        private float shapedRadius = Float.NaN;
        private boolean shapedNight;
        /** The widest the disc draws, in pixels: {@link #DISC_DP}, or the size of the chip it stands in for. */
        private final float widest;

        Disc(boolean night, float density) {
            this(night, density, 0);
        }

        /** A disc at most [chip] pixels wide when that's more than 0, the round chip it takes the place of. */
        Disc(boolean night, float density, int chip) {
            this.night = night;
            this.density = density;
            widest = chip > 0 ? chip : DISC_DP * density;
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Math.max(1f, density));
            shade.setColor(SHADE_LIGHT);
        }

        /** The diameter drawn in [bounds], its shadow included: {@link #DISC_GAP_DP} in from its nearest sides. */
        float diameter(Rect bounds) {
            float side = Math.min(bounds.width(), bounds.height()) - 2f * DISC_GAP_DP * density;
            return Math.max(0f, Math.min(side, widest));
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;
            float x = bounds.exactCenterX();
            float y = bounds.exactCenterY();
            float radius = diameter(bounds) / 2f;
            if (!night) {
                // The shadow sits a little low and the glass a little in from it, so both stay in the button.
                canvas.drawCircle(x, y + density / 2f, radius - density / 2f, shade);
                radius -= density;
            }
            if (radius <= 0f) return;
            shape(x, y, radius);
            fill.setColor(night ? FILL_DARK : FILL_LIGHT);
            canvas.drawCircle(x, y, radius, fill);
            canvas.drawCircle(x, y, radius, sheen);
            canvas.drawCircle(x, y, radius - rim.getStrokeWidth() / 2f, rim);
        }

        /** Makes the sheen's and the rim's gradients again when the disc moved, changed size or changed shade. */
        private void shape(float x, float y, float radius) {
            if (x == shapedX && y == shapedY && radius == shapedRadius && night == shapedNight) return;
            shapedX = x;
            shapedY = y;
            shapedRadius = radius;
            shapedNight = night;
            sheen.setShader(new LinearGradient(0f, y - radius, 0f, y + radius * 0.2f,
                    night ? SHEEN_DARK : SHEEN_LIGHT, 0x00ffffff, Shader.TileMode.CLAMP));
            float corner = radius * 0.7071f;
            int[] colors = night
                    ? new int[] {RIM_LIT_DARK, RIM_FAINT_DARK, RIM_FAINT_DARK, RIM_BACK_DARK}
                    : new int[] {RIM_LIT_LIGHT, RIM_FAINT_LIGHT, RIM_FAINT_LIGHT, RIM_BACK_LIGHT};
            rim.setShader(new LinearGradient(x - corner, y - corner, x + corner, y + corner,
                    colors, new float[] {0f, 0.4f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(@Nullable ColorFilter colorFilter) { }
        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * A button's background while it has a disc: the disc under the background it had, kept as it was, or the disc
     * alone in place of a round chip Instagram drew ([replaces], #1083), which comes back with the disc's removal.
     */
    static final class Rim extends LayerDrawable {
        final Disc disc;
        @Nullable final Drawable original;

        Rim(Disc disc, @Nullable Drawable original, boolean replaces) {
            super(original == null || replaces ? new Drawable[] {disc} : new Drawable[] {disc, original});
            this.disc = disc;
            this.original = original;
        }

        /**
         * Never drawn as a projection, though the press ripple under it may be one (#1286). Our own header buttons
         * wear a borderless ripple, and a layer list holding one asks to be projected whole: the disc was then
         * drawn on the header's background instead of in the button, past the fade and the clip of the row it
         * sits in, so on Home it stayed at the top right over the feed once the header slid up and away.
         */
        @Override
        public boolean isProjected() {
            return false;
        }
    }

    private static final class Watcher implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityResumed(Activity activity) {
            follow(activity);
        }

        @Override public void onActivityPaused(Activity activity) {
            if (watched.get() == activity) unfollow();
        }

        @Override public void onActivityCreated(Activity activity, Bundle state) { }
        @Override public void onActivityStarted(Activity activity) { }
        @Override public void onActivityStopped(Activity activity) { }
        @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
        @Override public void onActivityDestroyed(Activity activity) { }
    }

    static void follow(Activity activity) {
        unfollow();
        try {
            watched = new WeakReference<>(activity);
            ViewTreeObserver.OnPreDrawListener listener = () -> {
                check(activity);
                lookAgainLater(activity);
                return true;
            };
            activity.getWindow().getDecorView().getViewTreeObserver().addOnPreDrawListener(listener);
            drawListener = listener;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_CHAT, HOOK, failure);
        }
    }

    /**
     * Looks again once a search a frame skipped is due. A chat that opens on a frame too soon after the last
     * search and then sits still draws nothing more, so its header and message bar stayed Instagram's own until
     * something moved (#513). Never throws.
     */
    private static void lookAgainLater(Activity activity) {
        boolean skipped = putOff;
        putOff = false;
        if (!skipped || lookAgain != null) return;
        try {
            Runnable later = () -> {
                lookAgain = null;
                putOff = false;
                if (watched.get() != activity) return;
                check(activity);
                lookAgainLater(activity);
            };
            lookAgain = later;
            activity.getWindow().getDecorView().postDelayed(later, SEARCH_EVERY_MS);
        } catch (Throwable failure) {
            lookAgain = null;
            HookStatus.threw(FamilyNames.GLASS_CHAT, HOOK, failure);
        }
    }

    /** A search of another part of the chat was skipped this frame: look again once it's due, as for the header's. */
    static void lookAgainSoon() {
        putOff = true;
    }

    static void unfollow() {
        Activity activity = watched.get();
        ViewTreeObserver.OnPreDrawListener listener = drawListener;
        Runnable later = lookAgain;
        drawListener = null;
        lookAgain = null;
        putOff = false;
        watched = new WeakReference<>(null);
        storiesSearchedAt = -SEARCH_EVERY_MS;
        try {
            restore();
            HeldMessageBlur.forget();
            ChatBackground.forget();
            if (activity == null) return;
            View decor = activity.getWindow().getDecorView();
            if (later != null) decor.removeCallbacks(later);
            if (listener == null) return;
            ViewTreeObserver observer = decor.getViewTreeObserver();
            if (observer.isAlive()) observer.removeOnPreDrawListener(listener);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_CHAT, HOOK, failure);
        }
    }
}
