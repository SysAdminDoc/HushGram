/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import java.lang.reflect.Method;
import java.util.List;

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
     */
    public static void postMenu(@Nullable Object action) {
        try {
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

    /** Whether [uri] is one the photo picker hands out: content://media/picker/... and its variants. */
    static boolean isPickerItem(@Nullable Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme()) || !"media".equals(uri.getAuthority())) return false;
        List<String> segments = uri.getPathSegments();
        return !segments.isEmpty() && segments.get(0).startsWith("picker");
    }

    /** The picker's intent, marked as this class's, while it's on and this phone can open it; else null. */
    @Nullable
    private static Intent pickerIntent() {
        if (!on() || Build.VERSION.SDK_INT < FIRST_SDK) return null;
        Context context = Utils.getContext();
        if (context == null) return null;
        Intent intent = new Intent(ACTION_PICK_IMAGES).putExtra(MARKER, true);
        return intent.resolveActivity(context.getPackageManager()) == null ? null : intent;
    }

    private static boolean on() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.SYSTEM_PHOTO_PICKER.get();
    }

    /** Drops the arm and the last answer, for tests. */
    static void resetForTests() {
        armedBy = null;
        armedAt = 0L;
        lastWasPicker = false;
        clock = SystemClock::uptimeMillis;
    }
}
