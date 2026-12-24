/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.share;

import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.PopupWindow;

import java.util.Arrays;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * More people in the row a long press on a post's Share button opens (discussion #811). Instagram
 * puts four faces there: it takes four people off the top of the share sheet's list, draws no more
 * than four faces from whichever list it has, and makes the popup four faces wide. The patch asks
 * {@link #people(int)} for each of those fours instead, and with the switch on the answer is as many
 * faces as fit in the popup's box. Instagram's layout makes that box 345 dp wide on any screen, so
 * the bar can't grow past it: five faces on a phone, where six would need 368 dp.
 *
 * <p>The popup's layout only holds four slots, an avatar and its name each, laid over the bar by the
 * layout's constraints, and the face for each rank finds its slot by id. So {@link #addSlots} gives
 * each face past four a slot of its own, taken from a second copy of the same layout so it's drawn
 * just like Instagram's, and lines every slot up along the widened bar. The fifth takes the ids
 * Instagram already gives a fifth face; the rest get new ones, which {@link #avatarId} and
 * {@link #labelId} hand the rank lookup.
 */
public final class QuickSend {
    /** The popup's sizes on 456.1, in dp: each face, the gap between two, and the padding at each end. */
    static final float FACE_DP = 44f;
    static final float GAP_DP = 16f;
    static final float PADDING_DP = 12f;
    /** Room left clear at each side of a window narrower than the popup's box, so the row never runs off it. */
    static final float EDGE_DP = 20f;
    /** The dimen Instagram's layout gives the popup's box, which holds the bar. */
    static final String BOX = "quick_send_popup_window_container_width";
    /** That box's width on 456.1, for when the dimen can't be read. */
    static final float BOX_DP = 345f;
    /** The most faces the row takes, however wide the window. */
    static final int MOST = 10;
    /** The faces Instagram's layout has slots for. */
    static final int STOCK = 4;
    /** The names of a slot's avatar and name, each followed by the slot's number from 0. */
    static final String AVATAR = "avatar_image_view_";
    static final String LABEL = "avatar_label_text_";
    /** The bar the faces sit on. */
    static final String BAR = "quick_send_popup_window";

    /**
     * What the Diagnostics line for Hide group buttons on the share sheet counts about a hold on Share
     * (#889), so a report from a phone without the row says how far its holds got: what Instagram's
     * row test answered and what the switch made of it, what stopped a hold on a post before the row,
     * where the row took its people from, and whether it opened. Fixed text, no people.
     */
    static final String TEST_YES = "row test said yes";
    static final String TEST_TURNED_ON = "row test turned on";
    static final String TEST_NO = "row test said no";
    static final String UPDATE_PROMPT = "post hold showed the update prompt";
    static final String FEED_BUSY = "post hold turned away by the feed";
    static final String REACHED_ROW = "hold reached the row";
    static final String KEPT_ROW = "hold found a kept row";
    static final String LET_GO = "kept row let go";
    static final String FROM_SHEET = "row apps from the share sheet";
    static final String FETCHED_INSTEAD = "row people fetched in place of apps";
    static final String FETCHED = "row people fetched";
    static final String OPENED = "row opened";
    static final String NEVER_OPENED = "row never opened";
    /** Instagram's server tests on the way to the row, by id, for the log. */
    static final String ROW_TEST = "2081038900000e13";
    static final String FETCH_TEST = "810e7a000052d2";
    /** How long after a row is built the log and Diagnostics call it never opened. */
    static final long OPEN_CHECK_MS = 5000;

    private static boolean logged;
    /** Whether the log has said the switch turned the row on, and that a hold reached the row, once each. */
    private static boolean turnedOn;
    private static boolean reached;
    /** Whether the log has said Instagram's test said yes, and that it said no and the switch left it, once each. */
    private static boolean saidYes;
    private static boolean leftNo;
    /** How long a row Instagram just started may wait for its people before a hold lets it go. */
    static final long LOADING_MS = 2000;
    /** When the newest hold went on to build a row, in uptime milliseconds, zero before the first. */
    private static long built;
    /** The layout the newest popup was made from, for the copies its extra slots come from. */
    private static int layout;
    /** How many faces the newest popup had slots for, {@link #MOST} until one is made. */
    private static int room = MOST;
    /** The avatar's and the name's ids for each slot, by slot, zero for a slot there isn't. */
    private static final int[] avatarIds = new int[MOST];
    private static final int[] labelIds = new int[MOST];

    private QuickSend() { }

    /**
     * Injected after each read of Instagram's server test that gives an account the row a long press
     * on Share opens (#889), with the test's answer: yes while Turn on Hold Share to send is on, and
     * Instagram's own answer while it's off, paused, before the settings are ready or when anything
     * goes wrong, so an account that already has the row keeps it. Never throws.
     */
    public static boolean enabled(int answer) {
        boolean instagram = answer != 0;
        try {
            HookStatus.invoked(FamilyNames.SHARE_SHEET);
            if (paused()) return instagram;
            if (instagram) {
                count(TEST_YES);
                if (!saidYes) {
                    saidYes = true;
                    Logger.printDebug(() -> "Quick send: Instagram's row test " + ROW_TEST + " said yes");
                }
                return true;
            }
            if (!switchedOn()) {
                count(TEST_NO);
                if (!leftNo) {
                    leftNo = true;
                    Logger.printDebug(() -> "Quick send: Instagram's row test " + ROW_TEST + " said no, left as is");
                }
                return false;
            }
            count(TEST_TURNED_ON);
            if (!turnedOn) {
                turnedOn = true;
                Logger.printDebug(() -> "Quick send: turned on the hold row Instagram's test " + ROW_TEST + " leaves off");
            }
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARE_SHEET, "quick send test", failure);
            return instagram;
        }
    }

    /**
     * Injected where Instagram starts the row a hold on Share opens, for posts, reels and stories
     * (#889), with the row it kept from the last hold. Instagram builds no new row while it keeps
     * one, and only closing a row lets it go, but a row it had nobody to show in never opens, so it's
     * never closed and every hold after it does nothing until Instagram restarts. A row left showing
     * on a screen that's gone is kept the same way. With Turn on Hold Share to send on, a kept row
     * that isn't on screen is let go, so this hold builds a new one, unless the last one was built
     * under {@link #LOADING_MS} ago and may still be waiting for its people; otherwise, paused, before
     * the settings are ready or when anything goes wrong, the kept row comes back as it was. Never
     * throws.
     */
    public static PopupWindow keptRow(PopupWindow kept) {
        return keptRowAt(kept, SystemClock.uptimeMillis());
    }

    /** {@link #keptRow} at [now], in uptime milliseconds. */
    static PopupWindow keptRowAt(PopupWindow kept, long now) {
        try {
            HookStatus.invoked(FamilyNames.SHARE_SHEET);
            if (paused()) return kept;
            count(REACHED_ROW);
            if (!reached) {
                reached = true;
                Logger.printDebug(() -> "Quick send: a hold on Share reached Instagram's row");
            }
            if (kept == null) {
                built = now;
                return null;
            }
            if (onScreen(kept) || !switchedOn() || (built != 0 && now - built < LOADING_MS)) {
                count(KEPT_ROW);
                Logger.printDebug(() -> "Quick send: Instagram still keeps the last row, so this hold opens nothing");
                return kept;
            }
            count(LET_GO);
            Logger.printDebug(() -> "Quick send: let go of a row that never opened, so this hold builds a new one");
            built = now;
            return null;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARE_SHEET, "quick send row", failure);
            return kept;
        }
    }

    /** Whether [row] is open on a screen that's still there: shown and not yet closed, and in a window. */
    private static boolean onScreen(PopupWindow row) {
        View content = row.getContentView();
        return row.isShowing() && content != null && content.isAttachedToWindow();
    }

    /** Whether Turn on Hold Share to send is on, read only once the settings are ready and never while paused. */
    private static boolean switchedOn() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.QUICK_SEND.get();
    }

    /**
     * Whether HushGram is paused for this start. Paused, every hook here hands back Instagram's own
     * answer without counting or logging it, so a paused start reads as stock (#991).
     */
    private static boolean paused() {
        return Utils.settingsReady() && HushgramPause.isPaused();
    }

    /**
     * Injected in the long press on a post's Share button (#889) after Instagram asks whether to show
     * its prompt to update the app instead of the row, with the answer, which it passes on unchanged:
     * yes ends that hold at the prompt. The same question is asked by the share sheet and other
     * screens, so it's only counted here. Never throws.
     */
    public static int updateDialog(int answer) {
        try {
            HookStatus.invoked(FamilyNames.SHARE_SHEET);
            if (answer != 0 && !paused()) {
                count(UPDATE_PROMPT);
                Logger.printDebug(() -> "Quick send: a hold on a post's Share showed Instagram's update prompt instead of the row");
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARE_SHEET, "quick send update prompt", failure);
        }
        return answer;
    }

    /**
     * Injected in the long press on a post's Share button (#889) after it reads the feed's own flag
     * that turns a hold away, which the drag over the row reads too, with the flag, which it passes
     * on unchanged: set, the hold ends there. Never throws.
     */
    public static int pageAway(int answer) {
        try {
            HookStatus.invoked(FamilyNames.SHARE_SHEET);
            if (answer != 0 && !paused()) {
                count(FEED_BUSY);
                Logger.printDebug(() -> "Quick send: the feed turned a hold on a post's Share away before the row test");
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARE_SHEET, "quick send feed", failure);
        }
        return answer;
    }

    /**
     * Injected where the row's builder reads Instagram's server test {@link #FETCH_TEST} (#889),
     * with its answer: yes fetches the row's people after the hold, no takes the first buttons of the
     * share sheet, which on 457 are its apps (WhatsApp, Copy link and the rest), not people. While
     * Turn on Hold Share to send or More people when you hold Share is on, a no becomes a yes, so the
     * row fetches the people to send to the way Instagram's own yes does; off, paused, before the
     * settings are ready or failing, Instagram's answer passes on unchanged. A row with nobody in it
     * never opens. Never throws.
     */
    public static boolean fetched(int answer) {
        boolean fetch = answer != 0;
        try {
            HookStatus.invoked(FamilyNames.SHARE_SHEET);
            if (paused()) return fetch;
            if (!fetch && wantsPeople()) {
                count(FETCHED_INSTEAD);
                Logger.printDebug(() -> "Quick send: test " + FETCH_TEST
                        + " said no, so the row fetches its people in place of the share sheet's app buttons");
                return true;
            }
            count(fetch ? FETCHED : FROM_SHEET);
            Logger.printDebug(() -> "Quick send: test " + FETCH_TEST + " said " + (fetch
                    ? "yes, so the row fetches its people after the hold"
                    : "no, so the row takes the share sheet's app buttons"));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARE_SHEET, "quick send people", failure);
        }
        return fetch;
    }

    /**
     * Injected where the row's constructor reads {@link #FETCH_TEST} again to pick its layout, one for
     * people or one for app buttons. It has to say what {@link #fetched} said for the same row: people's
     * faces in the apps' layout crashed Instagram on accounts whose test says no (#889). Never throws.
     */
    public static boolean fetchedLayout(int answer) {
        boolean fetch = answer != 0;
        try {
            HookStatus.invoked(FamilyNames.SHARE_SHEET);
            return fetch || (!paused() && wantsPeople());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARE_SHEET, "quick send layout", failure);
            return fetch;
        }
    }

    /** Whether a Hold Share switch is on, so the row takes people in place of the share sheet's apps. */
    private static boolean wantsPeople() {
        return Utils.settingsReady() && (Settings.QUICK_SEND.get() || Settings.MORE_QUICK_SEND_PEOPLE.get());
    }

    /**
     * Injected at the end of the row's constructor with [stock], how far down the screen Instagram takes
     * the popup to start, which it places the row by: the last height it saw the status bar at, or none
     * when the bar was hidden from the start. {@link #fillTheScreen} starts the popup at the top of the
     * screen while the bar is hidden, and Android starts it under the bar while it shows. Never throws.
     */
    public static int startsAt(PopupWindow popup, int stock) {
        try {
            HookStatus.invoked(FamilyNames.SHARE_SHEET);
            if (paused()) return stock;
            View content = popup.getContentView();
            Context context = content == null ? null : content.getContext();
            if (!(context instanceof Activity)) return stock;
            WindowInsets insets = ((Activity) context).getWindow().getDecorView().getRootWindowInsets();
            if (insets == null) return stock;
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? insets.getInsets(WindowInsets.Type.statusBars()).top : insets.getSystemWindowInsetTop();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARE_SHEET, "quick send start", failure);
            return stock;
        }
    }

    /**
     * Injected where Instagram matches the finger to a face, with [stock], what it takes off the finger's
     * height on the screen to compare it with where the faces sit in the popup: how far down the screen
     * the popup really starts. Off by a status bar, letting go on a face sent nothing (#1181, #1231).
     * Never throws.
     */
    public static int rowTop(PopupWindow popup, int stock) {
        try {
            if (paused()) return stock;
            View content = popup.getContentView();
            if (content == null || !content.isAttachedToWindow()) return stock;
            int[] onScreen = new int[2];
            int[] inWindow = new int[2];
            content.getLocationOnScreen(onScreen);
            content.getLocationInWindow(inWindow);
            return onScreen[1] - inWindow[1];
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARE_SHEET, "quick send touch", failure);
            return stock;
        }
    }

    /** Counts [what] on the Diagnostics line of the share sheet's family. */
    private static void count(String what) {
        HookStatus.counted(FamilyNames.SHARE_SHEET, what);
    }

    /**
     * Counts whether a row Instagram just built opens, which it does only once it has people for it:
     * when its content goes into a window, or not within {@link #OPEN_CHECK_MS}.
     */
    private static void watch(PopupWindow popup) {
        View content = popup.getContentView();
        if (content == null) return;
        boolean[] opened = new boolean[1];
        content.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View view) {
                view.removeOnAttachStateChangeListener(this);
                opened[0] = true;
                count(OPENED);
                Logger.printDebug(() -> "Quick send: the row opened");
            }

            @Override
            public void onViewDetachedFromWindow(View view) { }
        });
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (opened[0]) return;
            count(NEVER_OPENED);
            Logger.printDebug(() -> "Quick send: the row never opened; Instagram opens it only once it has people for it");
        }, OPEN_CHECK_MS);
    }

    /**
     * Lets the popup reach under the camera cutout, as Instagram's own window does. The popup covers the
     * whole screen, and Instagram checks the finger against where it put the row, counted from the top of
     * the screen. While the status bar shows, Android starts the popup there. With the bar hidden (Full
     * screen Home, Reels or Messages) it starts the popup under the cutout instead, so the row was drawn a
     * status bar too low and letting go on the lower half of a face sent nothing (#1231). Set as the popup
     * attaches, before Android first places it, each time it opens.
     */
    private static void fillTheScreen(PopupWindow popup) {
        View content = popup.getContentView();
        if (content == null) return;
        content.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View view) {
                try {
                    View root = view.getRootView();
                    if (!(root.getLayoutParams() instanceof WindowManager.LayoutParams)) return;
                    WindowManager.LayoutParams params = (WindowManager.LayoutParams) root.getLayoutParams();
                    int mode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                            ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                            : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                    if (params.layoutInDisplayCutoutMode == mode) return;
                    params.layoutInDisplayCutoutMode = mode;
                    view.getContext().getSystemService(WindowManager.class).updateViewLayout(root, params);
                } catch (Throwable failure) {
                    HookStatus.threw(FamilyNames.SHARE_SHEET, "quick send cutout", failure);
                }
            }

            @Override
            public void onViewDetachedFromWindow(View view) { }
        });
    }

    /**
     * How many people the row shows where Instagram shows [stock]: [stock] while the switch is off,
     * before the settings are ready or when anything goes wrong, and otherwise as many as fit in the
     * popup's box, never fewer than [stock]. Never throws, and never waits for the settings.
     */
    public static int people(int stock) {
        try {
            HookStatus.invoked(FamilyNames.SHARE_SHEET);
            if (!Utils.settingsReady() || !Settings.MORE_QUICK_SEND_PEOPLE.get()) return stock;
            Activity activity = Utils.getActivity();
            int answer = Math.min(fit(stock, windowWidthDp(activity), boxWidthDp(activity)), Math.max(stock, room));
            if (!logged && answer != stock) {
                logged = true;
                Logger.printDebug(() -> "Quick send: room for " + answer + " people");
            }
            return answer;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARE_SHEET, "quick send", failure);
            return stock;
        }
    }

    /** Inflates the popup's layout as Instagram does, and remembers which layout it was. */
    public static View inflate(LayoutInflater inflater, int resource, ViewGroup root) {
        layout = resource;
        return inflater.inflate(resource, root);
    }

    /**
     * Makes room in a new popup for [faces] faces, the most its constructor kept, and answers how
     * many it has room for: [faces] when that's no more than Instagram's four, and otherwise four
     * plus each slot it could add. Answers four, adding nothing, when Instagram's slots or the bar
     * can't be found, so the row is never asked for a face it has no slot for. Never throws.
     */
    public static int addSlots(PopupWindow popup, int faces) {
        try {
            if (!paused()) {
                watch(popup);
                fillTheScreen(popup);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARE_SHEET, "quick send watch", failure);
        }
        if (faces <= STOCK) return faces;
        int made = STOCK;
        try {
            View content = popup.getContentView();
            Context context = content.getContext();
            Resources res = context.getResources();
            String pkg = context.getPackageName();
            View bar = content.findViewById(res.getIdentifier(BAR, "id", pkg));
            View[] avatars = new View[Math.min(faces, MOST)];
            View[] labels = new View[avatars.length];
            Arrays.fill(avatarIds, 0);
            Arrays.fill(labelIds, 0);
            for (int i = 0; i < STOCK; i++) {
                avatars[i] = content.findViewById(avatarIds[i] = res.getIdentifier(AVATAR + i, "id", pkg));
                labels[i] = content.findViewById(labelIds[i] = res.getIdentifier(LABEL + i, "id", pkg));
                if (avatars[i] == null || labels[i] == null) return give(STOCK);
            }
            ViewGroup avatarRow = parentOf(avatars[STOCK - 1]);
            ViewGroup labelRow = parentOf(labels[STOCK - 1]);
            if (bar == null || layout == 0 || avatarRow == null || labelRow == null || bar.getParent() != avatarRow) {
                return give(STOCK);
            }
            LayoutInflater inflater = LayoutInflater.from(context);
            View copy = null;
            int taken = STOCK;
            try {
                while (made < avatars.length) {
                    if (taken == STOCK) {
                        copy = inflater.inflate(layout, null, false);
                        taken = 0;
                    }
                    View avatar = copy.findViewById(res.getIdentifier(AVATAR + taken, "id", pkg));
                    View label = copy.findViewById(res.getIdentifier(LABEL + taken, "id", pkg));
                    taken++;
                    ViewGroup from = parentOf(avatar);
                    ViewGroup labelFrom = parentOf(label);
                    if (from == null || labelFrom == null) break;
                    int avatarId = idFor(res, pkg, AVATAR + made);
                    int labelId = idFor(res, pkg, LABEL + made);
                    from.removeView(avatar);
                    labelFrom.removeView(label);
                    avatar.setId(avatarId);
                    label.setId(labelId);
                    avatarRow.addView(avatar, avatar.getLayoutParams());
                    labelRow.addView(label, label.getLayoutParams());
                    avatars[made] = avatar;
                    labels[made] = label;
                    avatarIds[made] = avatarId;
                    labelIds[made] = labelId;
                    made++;
                }
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.SHARE_SHEET, "quick send slots", failure);
            }
            if (made > STOCK) {
                View[] placed = Arrays.copyOf(avatars, made);
                View[] named = Arrays.copyOf(labels, made);
                float density = res.getDisplayMetrics().density;
                avatarRow.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                        place(bar, placed, named, (FACE_DP + GAP_DP) * density, PADDING_DP * density));
            }
            return give(made);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARE_SHEET, "quick send slots", failure);
            return give(made);
        }
    }

    /** Back to how a fresh process starts: no popup made yet. For tests. */
    static void forget() {
        layout = 0;
        room = MOST;
        logged = false;
        turnedOn = false;
        reached = false;
        saidYes = false;
        leftNo = false;
        built = 0;
        Arrays.fill(avatarIds, 0);
        Arrays.fill(labelIds, 0);
    }

    /** Keeps [count] as the newest popup's room and answers it. */
    private static int give(int count) {
        room = count;
        if (count < MOST) {
            Arrays.fill(avatarIds, count, MOST, 0);
            Arrays.fill(labelIds, count, MOST, 0);
        }
        return count;
    }

    /**
     * Lines the faces up along [bar], [step] apart from the bar's start plus [padding], the way
     * Instagram's width works out, whatever the layout's own constraints made of them, and puts each
     * name over its face. Goes from the right in a right to left layout.
     */
    static void place(View bar, View[] avatars, View[] labels, float step, float padding) {
        boolean rtl = bar.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        for (int i = 0; i < avatars.length; i++) {
            View avatar = avatars[i];
            float left = rtl ? bar.getRight() - padding - i * step - avatar.getWidth() : bar.getLeft() + padding + i * step;
            avatar.setTranslationX(left - avatar.getLeft());
            View label = labels[i];
            if (label != null && label.getParent() == avatar.getParent()) {
                float middle = left + avatar.getWidth() / 2f;
                label.setTranslationX(middle - (label.getLeft() + label.getWidth() / 2f));
            }
        }
    }

    /** The avatar's id for a face's [rank], counted from 1, or zero when the popup has no slot for it. */
    public static int avatarId(int rank) {
        return rank >= 1 && rank <= MOST ? avatarIds[rank - 1] : 0;
    }

    /** The name's id for a face's [rank], counted from 1, or zero when the popup has no slot for it. */
    public static int labelId(int rank) {
        return rank >= 1 && rank <= MOST ? labelIds[rank - 1] : 0;
    }

    /** Instagram's own id by [name] when it has one, as it has for a fifth face, otherwise a new one. */
    private static int idFor(Resources res, String pkg, String name) {
        int id = res.getIdentifier(name, "id", pkg);
        return id != 0 ? id : View.generateViewId();
    }

    private static ViewGroup parentOf(View view) {
        return view != null && view.getParent() instanceof ViewGroup ? (ViewGroup) view.getParent() : null;
    }

    /**
     * How many faces fit in a popup box [boxDp] wide inside a window [windowDp] wide, the box kept
     * clear of the window's edges, between [stock] and {@link #MOST}.
     */
    static int fit(int stock, float windowDp, float boxDp) {
        float room = Math.min(boxDp, windowDp - 2 * EDGE_DP) - 2 * PADDING_DP + GAP_DP;
        int fits = room <= 0 ? 0 : (int) (room / (FACE_DP + GAP_DP));
        return Math.max(stock, Math.min(MOST, fits));
    }

    /** The width Instagram's layout gives the popup's box, or {@link #BOX_DP} when it can't be read. */
    static float boxWidthDp(Activity activity) {
        if (activity == null) return BOX_DP;
        Resources res = activity.getResources();
        int id = res.getIdentifier(BOX, "dimen", activity.getPackageName());
        if (id == 0) return BOX_DP;
        float width = res.getDimension(id) / res.getDisplayMetrics().density;
        return width > 0 ? width : BOX_DP;
    }

    /** The width of Instagram's window, which split screen narrows, or the screen's when there's no window yet. */
    private static float windowWidthDp(Activity activity) {
        if (activity != null) {
            int width = activity.getResources().getConfiguration().screenWidthDp;
            if (width > 0) return width;
        }
        DisplayMetrics metrics = Resources.getSystem().getDisplayMetrics();
        return metrics.widthPixels / metrics.density;
    }
}
