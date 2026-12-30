/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Use the system photo picker: an entry in the new post gallery's album menu that opens Android's
 * photo picker ({@code ACTION_PICK_IMAGES}), so Instagram gets only the photo or video you pick.
 *
 * <p>Instagram already has the plumbing for an outside gallery. A factory builds a small entry
 * object (the intent it fires, its icon and its label) when Google Photos is on the phone, and the
 * album menu at the top of the new post gallery lists it when a server flag hands the menu an action
 * for it. The patch calls into this class at six places:
 * <ul>
 *   <li>{@link #showEntry}: the gallery's read of that server flag, answered yes while the picker is on.</li>
 *   <li>{@link #postMenu}: right before the gallery opens its album menu, with the action it hands over.
 *       A non-null action arms the next {@link #getPickerIntent} on this thread, so the entry turns into
 *       the picker on the post gallery only and every other caller of the factory keeps Google Photos.</li>
 *   <li>{@link #getPickerIntent}: first thing in the factory. The picker's intent while armed, else null,
 *       and the factory builds its own entry as before.</li>
 *   <li>{@link #entryIcon}: the menu's own icon for the entry, swapped for a gallery glyph when the
 *       entry is the picker's.</li>
 *   <li>{@link #launch}: first thing in Instagram's checked launcher. The picker's intent (it carries
 *       {@link #MARKER}) is started straight from the gallery fragment with Instagram's own request
 *       code, so the gallery's result handler imports the pick like any other.</li>
 *   <li>{@link #resultType}: the result handler's read of the picked item's MIME type, which the picker
 *       leaves out, filled in from the content resolver.</li>
 * </ul>
 *
 * <p>That menu opens only on the story and reels tabs. On the post tab the album name opens Instagram's
 * album sheet, which has a Google Photos row of its own behind a config argument. There the patch
 * calls in at eleven more places:
 * <ul>
 *   <li>{@link #armSheet}: first thing when the post gallery's album name is tapped, with the
 *       gallery's fragment and the request code its menu action starts with. The sheet is built
 *       inside that call (its transaction runs at once), so the arm has to come before it.</li>
 *   <li>{@link #cameraSheet}: right before the camera's own gallery tray opens the same sheet, with
 *       that gallery. The patch fills it in to hand {@link #armCameraSheet} the gallery's fragment and
 *       request code, which arms the sheet the same way.</li>
 *   <li>{@link #postTabSheet}: first thing when the album name on the camera's POST tab is tapped,
 *       with the tab's fragment and a request code of the patch's own. It arms the sheet with the
 *       tab itself under that code, which Instagram's handlers leave alone.</li>
 *   <li>{@link #postTabResult}: first thing in the tab's result handler. A pick that came back under
 *       that code goes on to Instagram's post flow.</li>
 *   <li>{@link #sheetConfig}: the sheet's config writer, with the arguments it fills in. Armed just
 *       now on this thread, it claims them for the gallery.</li>
 *   <li>{@link #sheetEntry}: the sheet's view model reading its Google Photos argument. Claimed
 *       arguments make it a picker sheet, which answers yes.</li>
 *   <li>{@link #sheetEmpty}, {@link #sheetHasEntry}, {@link #sheetLabel} and {@link #sheetIcon}: the
 *       section builder. A picker sheet goes on with no albums (no photo permission and no Meta
 *       albums), lists the row and gives it the picker's label and icon.</li>
 *   <li>{@link #sheetPick}: the controller's album pick. For the row it starts the picker through
 *       {@link #launch} from the gallery's fragment under that request code, so the gallery's result
 *       handler imports the pick, and the sheet closes.</li>
 * </ul>
 *
 * <p>Fails open: with the switch off, HushGram paused, the settings not read yet, Android older than
 * 13 or anything thrown, every call hands Instagram its own value back.
 */
public final class SystemPhotoPicker {
    /** Android's photo picker, by name so the extension builds against any SDK. API 33 and up. */
    static final String ACTION_PICK_IMAGES = "android.provider.action.PICK_IMAGES";

    /** An extra on the intent this class builds, so the launcher tells it from Instagram's own picker intents. */
    static final String MARKER = "app.hushgram.system_photo_picker";

    /** How long an armed menu waits for the factory. The menu calls it on the same pass, well inside this. */
    static final long ARMED_MS = 2_000L;

    /** The photo picker came in with Android 13. */
    static final int FIRST_SDK = 33;

    /** Counted each time the picker opens from the post gallery. */
    static final String OPENED = "photo picker opened";

    /** Counted each time a pick's missing MIME type is filled in. */
    static final String TYPED = "picked item types filled in";

    /** Counted each time a pick from the camera's POST tab goes on to the post flow. */
    static final String HANDED = "POST tab picks handed to the post flow";

    /**
     * Instagram's own way in for a photo or video shared to its Feed from another app. It opens the
     * post flow (crop, edit, caption) with the shared item, the way the older capture screen's outside
     * gallery does, and it's there on every build under this name, since other apps start it.
     */
    static final String FEED_SHARE = "com.instagram.share.handleractivity.ShareHandlerActivity";

    private static final String HOOK = "photo picker";

    /** The clock the arm is timed by; a test steps it. */
    interface Clock {
        long now();
    }

    static Clock clock = SystemClock::uptimeMillis;

    /** The thread that armed the factory, and when. */
    private static volatile Thread armedBy;
    private static volatile long armedAt;

    /** Whether the factory's last answer was the picker's entry, so the menu draws its icon. */
    private static volatile boolean lastWasPicker;

    /** The post gallery that is opening its album sheet, the thread it's on, and when. */
    private static volatile Gallery armedSheet;
    private static volatile Thread armedSheetBy;
    private static volatile long armedSheetAt;

    /**
     * The post gallery behind an album sheet: its fragment, held weakly since the fragment holds the
     * sheet (a strong value would keep both keys of the maps below alive), and its request code.
     */
    private static final class Gallery {
        final WeakReference<Object> fragment;
        final int request;
        final String from;

        Gallery(Object fragment, int request, String from) {
            this.fragment = new WeakReference<>(fragment);
            this.request = request;
            this.from = from;
        }
    }

    /** Which gallery armed a sheet, for the log. */
    static final String POST_GALLERY = "the post gallery";
    static final String CAMERA_GALLERY = "the camera's gallery";
    static final String POST_TAB = "the camera's POST tab";

    /** Album sheets the post gallery opened, by their arguments. */
    private static final Map<Bundle, Gallery> galleries = Collections.synchronizedMap(new WeakHashMap<>());

    /** The view models of sheets listing the picker, each with its post gallery. */
    private static final Map<Object, Gallery> pickerSheets = Collections.synchronizedMap(new WeakHashMap<>());

    /** The picker sheet opened last, whose row a pick comes from. */
    private static volatile WeakReference<Object> lastPickerSheet = new WeakReference<>(null);

    /** The request code the POST tab armed its sheet with last, 0 before it has. */
    private static volatile int postTabRequest;

    private SystemPhotoPicker() {
    }

    /**
     * The gallery's read of the server flag that hands its album menu an action for the outside
     * gallery entry. Yes while the picker is on and this phone has one, otherwise the flag as Instagram
     * read it. Takes the flag as an int (non-zero is yes).
     */
    public static boolean showEntry(int original) {
        try {
            HookStatus.invoked(FamilyNames.SYSTEM_PHOTO_PICKER);
            return original != 0 || pickerIntent() != null;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "entry flag", failure);
            return original != 0;
        }
    }

    /**
     * Right before the post gallery opens its album menu. A non-null [action] means the menu lists an
     * outside gallery entry, so the factory it calls next on this thread answers the picker's entry.
     * The menu opens instead of the album sheet, so the sheet's arm ({@link #armSheet}) is dropped.
     */
    public static void postMenu(@Nullable Object action) {
        try {
            armedSheet = null;
            if (action != null && pickerIntent() != null) {
                armedBy = Thread.currentThread();
                armedAt = clock.now();
            } else {
                armedBy = null;
            }
        } catch (Throwable failure) {
            armedBy = null;
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "album menu", failure);
        }
    }

    /**
     * First thing in the factory that builds the outside gallery entry. The picker's intent when the
     * post gallery's album menu armed it just now on this thread, and null otherwise, so the factory
     * builds its own Google Photos entry. Each arm answers once.
     */
    @Nullable
    public static Intent getPickerIntent() {
        try {
            Thread armed = armedBy;
            armedBy = null;
            Intent intent = null;
            if (armed == Thread.currentThread() && clock.now() - armedAt < ARMED_MS) intent = pickerIntent();
            lastWasPicker = intent != null;
            if (intent != null) Logger.printInfo(() -> "System photo picker: the album menu lists the photo picker");
            return intent;
        } catch (Throwable failure) {
            lastWasPicker = false;
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "picker intent", failure);
            return null;
        }
    }

    /** The label on the picker's entry. Only reached once {@link #getPickerIntent} has answered one. */
    public static String pickerLabel() {
        try {
            return L10n.t("Photo picker");
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "label", failure);
            return "Photo picker";
        }
    }

    /** The icon on the picker's entry: Android's gallery glyph, or a blank one if that won't load. */
    public static Drawable pickerIcon() {
        try {
            Context context = Utils.getContext();
            Drawable icon = context == null ? null : context.getDrawable(android.R.drawable.ic_menu_gallery);
            if (icon != null) return icon;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "icon", failure);
        }
        return new ColorDrawable(0);
    }

    /**
     * The icon the album menu loads for the outside gallery entry, right after the factory answered.
     * The picker's glyph when that answer was the picker's entry, otherwise Instagram's own icon.
     */
    public static Drawable entryIcon(Drawable original) {
        try {
            if (lastWasPicker && on()) return pickerIcon();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "menu icon", failure);
        }
        return original;
    }

    /**
     * First thing in Instagram's checked launcher, handed the intent, the fragment and the request
     * code. The picker's own intent is started straight from [fragment], so the result comes back to
     * that fragment under [request]; true then, and the launcher returns it. False for every other
     * intent, or if the start fails, and the launcher goes on as Instagram wrote it.
     */
    public static boolean launch(@Nullable Intent intent, @Nullable Object fragment, int request) {
        try {
            if (intent == null || fragment == null || !ACTION_PICK_IMAGES.equals(intent.getAction())
                    || !intent.getBooleanExtra(MARKER, false)) {
                return false;
            }
            Method start = fragment.getClass().getMethod("startActivityForResult", Intent.class, int.class);
            start.invoke(fragment, intent, request);
            HookStatus.counted(FamilyNames.SYSTEM_PHOTO_PICKER, OPENED);
            Logger.printInfo(() -> "System photo picker: opened the photo picker for request " + request);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "launch", failure);
            return false;
        }
    }

    /**
     * The post gallery's result handler, reading the picked item's MIME type off [data]. The photo
     * picker sends none, so for one of its items the content resolver's type is filled in while the
     * switch is on. Anything else gets [type] back as it was.
     */
    @Nullable
    public static String resultType(@Nullable Intent data, @Nullable String type) {
        try {
            if (type != null || data == null || !on()) return type;
            Uri uri = data.getData();
            if (!isPickerItem(uri)) return type;
            Context context = Utils.getContext();
            if (context == null) return type;
            String found = context.getContentResolver().getType(uri);
            if (found != null) {
                HookStatus.counted(FamilyNames.SYSTEM_PHOTO_PICKER, TYPED);
                Logger.printInfo(() -> "System photo picker: the pick is " + found);
            }
            return found;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "result type", failure);
            return type;
        }
    }

    /**
     * First thing when the post gallery's album name is tapped, with the gallery's [fragment] and the
     * [request] code its menu action starts the outside gallery with. The album sheet that tap opens
     * writes its config on this thread and is built inside the same call, its view model reading the
     * config before the call returns, so the gallery is armed first and {@link #sheetConfig} claims
     * the arguments. The story and reels tabs open the album menu instead, which drops the arm.
     */
    public static void armSheet(@Nullable Object fragment, int request) {
        arm(fragment, request, POST_GALLERY);
    }

    /**
     * Right before the camera's gallery tray opens the album sheet, with the [gallery]. The patch
     * fills this in: it hands the gallery's fragment and the request code its own outside gallery
     * launch starts with to {@link #armCameraSheet}. That fragment's result handler imports such a
     * pick, so the sheet's row starts the picker from it.
     */
    public static void cameraSheet(@Nullable Object gallery) {
    }

    /**
     * The camera gallery's [fragment] and [request] code, handed over by {@link #cameraSheet} right
     * before its album sheet opens inside the same call, as {@link #armSheet} is for the post gallery.
     */
    public static void armCameraSheet(@Nullable Object fragment, int request) {
        arm(fragment, request, CAMERA_GALLERY);
    }

    /**
     * First thing when the album name on the camera's POST tab (+ on Home, then POST under the
     * shutter) is tapped, with the tab's own fragment, [tab], and a [request] code of the patch's own.
     * The tab is a child of the camera's fragment, whose handler takes a pick under the camera's code
     * into the story gallery, which the POST tab never shows (S22 pass 8: the pick went nowhere). So
     * the sheet the tap opens is armed with the tab itself under [request], which Instagram's handlers
     * leave alone, and {@link #postTabResult} takes the pick from there. With no parent fragment, as in
     * the older capture screen, nothing is armed and the sheet keeps Instagram's rows.
     */
    public static void postTabSheet(@Nullable Object tab, int request) {
        try {
            boolean wanted = tab != null && pickerIntent() != null;
            Object parent = wanted ? tab.getClass().getMethod("getParentFragment").invoke(tab) : null;
            if (wanted && parent == null) {
                Logger.printDebug(() -> "System photo picker: a POST tab with no camera behind it keeps Instagram's rows");
            }
            if (parent != null) postTabRequest = request;
            arm(parent == null ? null : tab, request, POST_TAB);
        } catch (Throwable failure) {
            armedSheet = null;
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "post tab sheet", failure);
        }
    }

    /**
     * First thing in the POST tab's result handler, with the [tab], the [request] and [result] codes
     * and the result's [data]. A pick the photo picker brought back under the code {@link #postTabSheet}
     * armed goes on to Instagram's post flow through {@link #FEED_SHARE}, as if shared to the Feed, since
     * the tab's own import of an outside pick needs the older capture screen's activity. A line is
     * logged when the pick is handed over and when it can't be. Every other result is Instagram's.
     */
    public static void postTabResult(@Nullable Object tab, int request, int result, @Nullable Intent data) {
        try {
            int armed = postTabRequest;
            if (armed == 0 || request != armed) return;
            if (result != Activity.RESULT_OK) {
                Logger.printDebug(() -> "System photo picker: the photo picker closed with nothing picked for the POST tab");
                return;
            }
            Uri uri = data == null ? null : data.getData();
            Object host = tab == null ? null : tab.getClass().getMethod("getActivity").invoke(tab);
            if (uri == null || !(host instanceof Activity)) {
                String why = uri == null ? "no item came back" : "the POST tab has left its screen";
                Logger.printInfo(() -> "System photo picker: can't hand the pick to the post flow, " + why);
                return;
            }
            Activity activity = (Activity) host;
            String found = activity.getContentResolver().getType(uri);
            String type = found != null ? found : data.getType() != null ? data.getType() : "image/*";
            Intent post = new Intent(Intent.ACTION_SEND)
                    .setClassName(activity, FEED_SHARE)
                    .setType(type)
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            post.setClipData(ClipData.newRawUri(null, uri));
            activity.startActivity(post);
            HookStatus.counted(FamilyNames.SYSTEM_PHOTO_PICKER, HANDED);
            Logger.printInfo(() -> "System photo picker: handed the pick (" + type + ") to the post flow");
        } catch (Throwable failure) {
            Logger.printInfo(() -> "System photo picker: can't hand the pick to the post flow, " + failure);
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "post tab result", failure);
        }
    }

    private static void arm(@Nullable Object fragment, int request, String from) {
        try {
            if (fragment == null || pickerIntent() == null) {
                armedSheet = null;
                return;
            }
            armedSheetBy = Thread.currentThread();
            armedSheetAt = clock.now();
            armedSheet = new Gallery(fragment, request, from);
        } catch (Throwable failure) {
            armedSheet = null;
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "album sheet", failure);
        }
    }

    /**
     * The album sheet's config writer, with the [arguments] it fills in. Armed by the post gallery
     * just now on this thread, the arguments keep the gallery for as long as the sheet lives. Each
     * arm is claimed once.
     */
    public static void sheetConfig(@Nullable Bundle arguments) {
        try {
            if (arguments == null || armedSheetBy != Thread.currentThread()) return;
            Gallery gallery = armedSheet;
            armedSheet = null;
            if (gallery == null || clock.now() - armedSheetAt >= ARMED_MS || pickerIntent() == null) return;
            galleries.put(arguments, gallery);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "sheet arguments", failure);
        }
    }

    /**
     * The sheet's view model reading its Google Photos argument off [arguments]. Arguments the post
     * gallery's sheet claimed make [sheet] a picker sheet, and the answer is yes; any other sheet
     * gets the argument as Instagram read it (an int, non-zero is yes).
     */
    public static boolean sheetEntry(@Nullable Bundle arguments, int original, @Nullable Object sheet) {
        try {
            HookStatus.invoked(FamilyNames.SYSTEM_PHOTO_PICKER);
            if (sheet == null) return original != 0;
            Gallery gallery = arguments == null ? null : galleries.get(arguments);
            if (gallery == null || pickerIntent() == null) {
                pickerSheets.remove(sheet);
                if (on()) Logger.printDebug(() -> "System photo picker: an album sheet no post gallery armed keeps Instagram's rows");
                return original != 0;
            }
            pickerSheets.put(sheet, gallery);
            lastPickerSheet = new WeakReference<>(sheet);
            Logger.printInfo(() -> "System photo picker: the album sheet lists the photo picker for " + gallery.from);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "sheet entry", failure);
            return original != 0;
        }
    }

    /**
     * The section builder's test for no sections, after which it gives up without listing anything.
     * A picker sheet goes on, so its row shows with no photo permission and no Meta albums.
     */
    public static boolean sheetEmpty(int empty, @Nullable Object sheet) {
        try {
            return empty != 0 && !isPickerSheet(sheet);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "sheet sections", failure);
            return empty != 0;
        }
    }

    /** The section builder's check that Google Photos is on the phone: yes for a picker sheet. */
    public static boolean sheetHasEntry(int original, @Nullable Object sheet) {
        try {
            return original != 0 || isPickerSheet(sheet);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "sheet row", failure);
            return original != 0;
        }
    }

    /** The row's label: the picker's on a picker sheet, otherwise Instagram's. */
    public static String sheetLabel(String original, @Nullable Object sheet) {
        try {
            if (isPickerSheet(sheet)) return pickerLabel();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "sheet label", failure);
        }
        return original;
    }

    /** The row's icon, a drawable resource id: Android's gallery glyph on a picker sheet, otherwise Instagram's. */
    public static Integer sheetIcon(Integer original, @Nullable Object sheet) {
        try {
            if (isPickerSheet(sheet)) return android.R.drawable.ic_menu_gallery;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "sheet icon", failure);
        }
        return original;
    }

    /**
     * First thing in the controller's album pick, handed the picked album's id and the row's. For the
     * picker sheet's row it starts the picker from the post gallery's fragment under the gallery's
     * request code ({@link #launch}, as the menu's entry does), so the gallery's result handler
     * imports the pick, and answers true, so the sheet closes without switching albums (also when the
     * start fails). Anything else answers false and is Instagram's.
     */
    public static boolean sheetPick(int item, int row) {
        try {
            if (item != row || !on()) return false;
            Object sheet = lastPickerSheet.get();
            Gallery gallery = sheet == null ? null : pickerSheets.get(sheet);
            Object fragment = gallery == null ? null : gallery.fragment.get();
            Intent intent = fragment == null ? null : pickerIntent();
            if (intent == null) return false;
            Logger.printInfo(() -> "System photo picker: the album sheet opens the photo picker from " + gallery.from);
            launch(intent, fragment, gallery.request);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SYSTEM_PHOTO_PICKER, "sheet pick", failure);
            return false;
        }
    }

    private static boolean isPickerSheet(@Nullable Object sheet) {
        return sheet != null && on() && pickerSheets.containsKey(sheet);
    }

    /** Whether [uri] is one the photo picker hands out: content://media/picker/... and its variants. */
    static boolean isPickerItem(@Nullable Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme()) || !"media".equals(uri.getAuthority())) return false;
        List<String> segments = uri.getPathSegments();
        return !segments.isEmpty() && segments.get(0).startsWith("picker");
    }

    /**
     * The picker's intent, marked as this class's, while it's on and this phone has one; else null.
     * Every Android 13 and later phone has it in its media provider, so the version decides, as in
     * AndroidX's own check. Asking the package manager instead leaves it to package visibility,
     * which Instagram's manifest doesn't declare for this intent.
     */
    @Nullable
    private static Intent pickerIntent() {
        if (!on() || Build.VERSION.SDK_INT < FIRST_SDK) return null;
        return new Intent(ACTION_PICK_IMAGES).putExtra(MARKER, true);
    }

    private static boolean on() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.SYSTEM_PHOTO_PICKER.get();
    }

    /** Drops the arm, the last answer and every sheet, for tests. */
    static void resetForTests() {
        armedBy = null;
        armedAt = 0L;
        lastWasPicker = false;
        armedSheet = null;
        armedSheetBy = null;
        armedSheetAt = 0L;
        galleries.clear();
        pickerSheets.clear();
        lastPickerSheet = new WeakReference<>(null);
        postTabRequest = 0;
        clock = SystemClock::uptimeMillis;
    }
}
