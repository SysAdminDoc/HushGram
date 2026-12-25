/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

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
 *
 * <p>microG-RE 8.0 answers to app.morphe names and installs beside 7, which answers to app.revanced
 * ones. The patch picks one of the two and writes it into {@link #patchedVendor()}, and every name
 * here comes from that.
 */
public final class MicroG {
    /** The vendor prefix microG-RE 8.0 and later answers to. The patch's names for it match. */
    public static final String MICROG_8_VENDOR = "app.morphe";

    /** The vendor prefix microG-RE 7 and older answers to. */
    public static final String MICROG_7_VENDOR = "app.revanced";

    /** Stands in for the patch's choice in tests, null to read the build's. */
    @VisibleForTesting
    @Nullable
    public static volatile String vendorForTests;

    enum State { ON, OFF, MISSING, UNKNOWN }

    private MicroG() {
    }

    /**
     * The vendor prefix of the microG-RE the patch sent Instagram's requests to. The patch writes
     * its choice here. Unpatched, microG-RE 8's, the patch's default.
     */
    public static String patchedVendor() {
        return MICROG_8_VENDOR;
    }

    private static String vendor() {
        String chosen = vendorForTests;
        return chosen != null ? chosen : patchedVendor();
    }

    /** microG-RE's package, the one the patch sends Instagram's Play services requests to. */
    public static String packageName() {
        return vendor() + ".android.gms";
    }

    /** Whether microG-RE is installed and turned on, or UNKNOWN when Android wouldn't say. */
    static State state(@Nullable Context context) {
        if (context == null) return State.UNKNOWN;
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(packageName(), 0);
            return info.enabled ? State.ON : State.OFF;
        } catch (PackageManager.NameNotFoundException missing) {
            return State.MISSING;
        } catch (RuntimeException failure) {
            Logger.printInfo(() -> "Could not read microG-RE's package", failure);
            return State.UNKNOWN;
        }
    }

    /**
     * The settings row's summary: where the requests go, whether anything answers them, and the
     * package this build asks.
     */
    public static String summary(Context context) {
        return readiness(context) + "\n" + L10n.f(context, "This build was patched for %s.", packageName());
    }

    private static String readiness(Context context) {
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
        String name = packageName();
        switch (state(Utils.getContext())) {
            case ON:
                return String.format(Locale.ROOT, "microG-RE (%s) installed and on", name);
            case OFF:
                return String.format(Locale.ROOT, "microG-RE (%s) installed but turned off", name);
            case MISSING:
                return String.format(Locale.ROOT, "microG-RE (%s) not installed", name);
            default:
                return String.format(Locale.ROOT, "microG-RE (%s) state unknown", name);
        }
    }
}
