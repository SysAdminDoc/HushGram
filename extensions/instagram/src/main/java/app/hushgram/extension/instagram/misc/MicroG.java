/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import androidx.annotation.Nullable;

import java.util.Locale;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;

/**
 * What the "GmsCore support" patch's settings row and the diagnostic report say about microG-RE.
 *
 * <p>The patch sends Instagram's requests for Google Play services, push notifications among them,
 * to microG-RE's package when you patch, so they only get answered while microG-RE is installed
 * and turned on. Nothing here changes where they go. It reads whether the package is there, which
 * the patch's query for it lets Instagram see on Android 11 and later.
 */
public final class MicroG {
    /** microG-RE's package, the one the patch sends Instagram's Play services requests to. */
    public static final String PACKAGE = "app.revanced.android.gms";

    enum State { ON, OFF, MISSING, UNKNOWN }

    private MicroG() {
    }

    /** Whether microG-RE is installed and turned on, or UNKNOWN when Android wouldn't say. */
    static State state(@Nullable Context context) {
        if (context == null) return State.UNKNOWN;
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(PACKAGE, 0);
            return info.enabled ? State.ON : State.OFF;
        } catch (PackageManager.NameNotFoundException missing) {
            return State.MISSING;
        } catch (RuntimeException failure) {
            Logger.printInfo(() -> "Could not read microG-RE's package", failure);
            return State.UNKNOWN;
        }
    }

    /** The settings row's summary: where the requests go, and whether anything answers them. */
    public static String summary(Context context) {
        switch (state(context)) {
            case ON:
                return L10n.t(context, "Push notifications and Instagram's other requests for Google Play "
                        + "services go to microG-RE, which is installed and turned on.");
            case OFF:
                return L10n.t(context, "Push notifications and Instagram's other requests for Google Play "
                        + "services go to microG-RE. It's turned off, so push notifications may not arrive until "
                        + "you turn it back on.");
            case MISSING:
                return L10n.t(context, "Push notifications and Instagram's other requests for Google Play "
                        + "services go to microG-RE. It isn't installed, so push notifications may not arrive "
                        + "until you install it.");
            default:
                return L10n.t(context, "Push notifications and Instagram's other requests for Google Play "
                        + "services go to microG-RE.");
        }
    }

    /** The diagnostic report's line under GmsCore support. */
    public static String reportLine() {
        switch (state(Utils.getContext())) {
            case ON:
                return String.format(Locale.ROOT, "microG-RE (%s) installed and on", PACKAGE);
            case OFF:
                return String.format(Locale.ROOT, "microG-RE (%s) installed but turned off", PACKAGE);
            case MISSING:
                return String.format(Locale.ROOT, "microG-RE (%s) not installed", PACKAGE);
            default:
                return String.format(Locale.ROOT, "microG-RE (%s) state unknown", PACKAGE);
        }
    }
}
