/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.likes

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.patches.instagram.feed.ViewIdFixture
import app.morphe.patches.shared.compat.AppCompatibilities
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Fly the heart to the Like button (#1280) rides on Change the like animation's hooks on the heart, which
 * ChangeLikeAnimationHookTest checks, and flies the heart to Instagram's own Like buttons, found by their
 * ids: every build of the version has to declare them all, the newer look's reel Like component and its
 * column of buttons too.
 */
class LikeHeartFlightIdsTest {
    private val flight = "Lapp/hushgram/extension/instagram/feed/LikeHeartFlight;"
    private val feed = ExtensionDex.stringConstant(flight, "FEED_LIKE_BUTTON")
    private val reels = ExtensionDex.stringConstant(flight, "REELS_LIKE_BUTTON")
    private val reelsComponent = ExtensionDex.stringConstant(flight, "REELS_COMPONENT_LIKE_BUTTON")
    private val reelButtons = ExtensionDex.stringConstant(flight, "REELS_COMPONENT_BUTTONS")

    @Test
    fun eachBuildDeclaresTheLikeButtons() {
        assertEquals("row_feed_button_like", feed)
        assertEquals("clips_ufi_like_button", reels)
        assertEquals("like_button", reelsComponent)
        assertEquals("clips_ufi_component", reelButtons)
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val builds = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("every build of the version", Fixtures.BUILDS, builds.size)
        for (apk in builds) {
            val name = if (apk.extension == "apk") apk.parentFile.name else apk.name
            assertEquals("$name: ids the build doesn't declare", emptyList<String>(),
                ViewIdFixture.missing(ViewIdFixture.resourceTable(apk), listOf(feed, reels, reelsComponent, reelButtons)))
        }
    }
}
