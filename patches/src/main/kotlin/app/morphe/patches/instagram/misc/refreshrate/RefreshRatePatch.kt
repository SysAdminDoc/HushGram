/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.refreshrate

import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.media.surface.videoSurfacePatch
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities

/**
 * Asks Android to run Instagram's windows at the display's fastest mode (#401, #396). See RefreshRate
 * in the extension.
 *
 * Writes no hook of its own: the application-start hook the settings patch already writes starts a
 * watcher that sets the window's preferred display mode as each activity resumes, and VideoFrameRate,
 * which votes a playing video's frame rate on its TextureView and asks the window for a display mode
 * that rate divides into (#868). This patch switches the status
 * method on, so the settings screen offers its switches and the extension acts. Smoother video playback
 * rides on the video surface hook (VideoSurface.surfaceOnly), which puts reels and feed videos on a
 * SurfaceView while it's on (#868).
 */
@Suppress("unused")
val refreshRatePatch = bytecodePatch(
    name = "Use the highest refresh rate",
    description = "Asks Android to run Instagram at your screen's fastest refresh rate, at the same resolution, " +
        "so scrolling looks smoother on a 90 or 120 Hz phone. Some phones keep their own limit for apps. " +
        "On Android 15 and up, a second switch tells Android a playing video's frame rate and asks for a " +
        "refresh rate that frame rate divides into, like 60 Hz for a 30 fps reel. A third, Smoother video " +
        "playback, plays reels and feed videos on a layer the screen times itself. All three start off. Turn " +
        "them on in HushGram settings > Layout.",
) {
    category("Fixes")
    dependsOn(settingsPatch, instagramExtensionPatch, videoSurfacePatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("refreshRate")
        enableStatus("refreshRate")
    }
}
