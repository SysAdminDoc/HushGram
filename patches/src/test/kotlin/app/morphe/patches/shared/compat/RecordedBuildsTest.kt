/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.shared.compat

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.SupportedAbi
import app.morphe.patches.instagram.misc.extension.refuseUnrecordedBuild
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Manager is told a code per ABI only while each ABI has one checked build; 460 has several, so it
 * is told none and the patch-time check refuses a build that was never checked.
 */
class RecordedBuildsTest {

    @Test
    fun exactCodesNameOneBuildPerAbiOrNone() {
        assertEquals(
            mapOf(SupportedAbi.ARM64_V8A to 386614099, SupportedAbi.ARMEABI_V7A to 386614098),
            AppCompatibilities.exactCodes(listOf(386614099, 386614098)),
        )
        assertNull("two arm64 builds", AppCompatibilities.exactCodes(listOf(386614099, 386614042)))
        assertNull("a build of no recorded ABI", AppCompatibilities.exactCodes(listOf(386614099, 1)))
        val declared = AppCompatibilities.instagram().single().targets.single()
        assertEquals(AppCompatibilities.INSTAGRAM_TARGET_VERSION, declared.version)
        assertNull("460 holds several builds per ABI", declared.versionCodes)
    }

    @Test
    fun aRecordedBuildPatchesAndAnyOtherIsRefusedNamingTheRecordedOnes() {
        for (code in AppCompatibilities.VERSIONS.values.flatten()) refuseUnrecordedBuild(code.toString())

        for (code in listOf("386614102", "386614097", "abc", null)) {
            val failure = assertThrows(PatchException::class.java) { refuseUnrecordedBuild(code) }
            val message = failure.message.orEmpty()
            assertTrue(message, message.startsWith("This Instagram build (version code ${code ?: "missing"}) isn't supported yet"))
            assertTrue(message, message.contains("Use an unmodified Instagram 460.0.0.45.74 APK (version code 386614099, "))
            assertTrue(message, message.contains(", 386614042, ") && message.contains(" or 386614051)"))
        }
    }
}
