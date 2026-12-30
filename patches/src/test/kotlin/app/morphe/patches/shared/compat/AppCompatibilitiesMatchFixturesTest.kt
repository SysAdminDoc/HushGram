/*
 * Modified for Hushfacebook (Facebook), 2026, and for HushGram (Instagram), 2026.
 * Copyright 2026 Hushfeed contributors
 * https://github.com/SysAdminDoc/hushfeed
 */
package app.morphe.patches.shared.compat

import app.morphe.Fixtures
import app.morphe.patcher.patch.SupportedAbi
import com.android.apksig.ApkVerifier
import com.android.apksig.apk.ApkUtils
import com.android.apksig.util.DataSources
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The signing certificates the bundle declares and the builds it records have to be the ones on
 * Instagram's own builds. Morphe Manager warns about a picked APK whose certificate differs, and
 * the patch-time check refuses a version code that isn't recorded, so a wrong value here would
 * warn or refuse every user who downloaded the genuine release.
 */
class AppCompatibilitiesMatchFixturesTest {

    @Test
    fun `every retained vendor build is signed by a declared certificate`() {
        val declared = AppCompatibilities.instagram().single().signatures.orEmpty()
        assertEquals(
            "declared signatures",
            setOf(AppCompatibilities.INSTAGRAM_SIGNER_SHA256, AppCompatibilities.META_ROTATED_SIGNER_SHA256),
            declared,
        )
        val undeclared = mutableMapOf<String, Set<String>>()
        var checked = 0
        for (fixture in Fixtures.files { it.extension == "apk" || it.extension == "apks" || it.extension == "xapk" }) {
            apksIn(fixture) { name, apk ->
                val result = ApkVerifier.Builder(apk).build().verify()
                assertTrue("$name does not verify: ${result.errors}", result.isVerified)
                // v3.1 rotation puts the newer key in its own block, for Android 13 and newer, so
                // the certificates of every v3 and v3.1 signer count beside the headline ones.
                val signers = (result.signerCertificates +
                    result.v3SchemeSigners.flatMap { it.certificates } +
                    result.v31SchemeSigners.flatMap { it.certificates })
                    .map { sha256(it.encoded) }.toSet()
                assertTrue("$name carries no signer", signers.isNotEmpty())
                val other = signers - declared
                if (other.isNotEmpty()) undeclared[name] = other
                checked++
            }
        }
        assertTrue("no fixture APK was checked", checked > 0)
        assertEquals("fixtures a certificate the bundle does not declare signed",
            emptyMap<String, Set<String>>(), undeclared)
    }

    @Test
    fun `every declared target's bundled fixture carries the recorded code and the declared floor`() {
        val targets = AppCompatibilities.instagram().single().targets
        assertEquals(
            "declared versions, newest first",
            listOf(AppCompatibilities.INSTAGRAM_TARGET_VERSION),
            targets.map { it.version },
        )
        var checked = 0
        for (target in targets) {
            val version = checkNotNull(target.version)
            val fixtures = Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }
            for (fixture in fixtures) {
                ZipFile(fixture).use { zip ->
                    val base = checkNotNull(zip.getEntry("base.apk")) { "${fixture.name} holds no base.apk" }
                    val copy = File.createTempFile("fixture-base", ".apk")
                    try {
                        zip.getInputStream(base).use { input -> copy.outputStream().use { input.copyTo(it) } }
                        // Each read walks the buffer to its end, so each one gets its own view.
                        val manifest = RandomAccessFile(copy, "r").use { file ->
                            ApkUtils.getAndroidManifest(DataSources.asDataSource(file))
                        }
                        assertEquals(
                            "${fixture.name} version code",
                            AppCompatibilities.INSTAGRAM_TARGET_VERSION_CODE,
                            ApkUtils.getVersionCodeFromBinaryAndroidManifest(manifest.duplicate()),
                        )
                        assertEquals(
                            "${fixture.name} minSdk",
                            target.minSdk,
                            ApkUtils.getMinSdkVersionFromBinaryAndroidManifest(manifest.duplicate()),
                        )
                        checked++
                    } finally {
                        copy.delete()
                    }
                }
            }
        }
        assertEquals("one retained fixture for each declared target", targets.size, checked)
    }

    @Test
    fun `every fixture build is recorded with the ABI of its own native libraries`() {
        // A 32-bit phone handed the arm64 build gets an APK with no library it can load and fails
        // with INSTALL_FAILED_NO_MATCHING_ABIS (#346), so each recorded code has to carry the ABI
        // its genuine build ships. The patch-time check and the codes Manager is told both read it.
        val libraryFolders = mapOf(
            SupportedAbi.ARM64_V8A to "arm64-v8a",
            SupportedAbi.ARMEABI_V7A to "armeabi-v7a",
            SupportedAbi.X86 to "x86",
            SupportedAbi.X86_64 to "x86_64",
        )
        val version = AppCompatibilities.INSTAGRAM_TARGET_VERSION
        val recorded = AppCompatibilities.VERSIONS.getValue(version)
        val bases = Fixtures.folder().listFiles().orEmpty()
            .filter { it.isDirectory && it.name.startsWith("instagram-$version-") }
            .map { File(it, "base.apk") }.filter { it.isFile }
        assertEquals("fixture builds of $version", Fixtures.BUILDS, bases.size)
        val abis = bases.map { base ->
            val manifest = RandomAccessFile(base, "r").use { file ->
                ApkUtils.getAndroidManifest(DataSources.asDataSource(file))
            }
            val code = ApkUtils.getVersionCodeFromBinaryAndroidManifest(manifest)
            assertEquals("${base.parentFile.name} version code", "instagram-$version-$code", base.parentFile.name)
            assertTrue("${base.parentFile.name} is not a recorded build of $version", code in recorded)
            val abi = checkNotNull(AppCompatibilities.INSTAGRAM_BUILD_ABIS[code]) { "build $code has no recorded ABI" }
            val libraries = ZipFile(base).use { zip ->
                zip.entries().asSequence().map { it.name }.filter { it.startsWith("lib/") }
                    .map { it.split('/')[1] }.toSet()
            }
            assertEquals("$code native library folders", setOf(libraryFolders.getValue(abi)), libraries)
            abi
        }
        assertEquals("one fixture build per ABI", libraryFolders.keys, abis.toSet())
        assertEquals(
            "the bundled arm64 fixture build",
            SupportedAbi.ARM64_V8A,
            AppCompatibilities.INSTAGRAM_BUILD_ABIS[AppCompatibilities.INSTAGRAM_TARGET_VERSION_CODE],
        )
    }

    /** Every APK a fixture holds: itself, or each split inside an .apks or .xapk, copied out to a temp file. */
    private fun apksIn(fixture: File, check: (String, File) -> Unit) {
        if (fixture.extension == "apk") return check(fixture.name, fixture)
        ZipFile(fixture).use { zip ->
            val apks = zip.entries().asSequence().filter { it.name.endsWith(".apk") }.toList()
            assertTrue("${fixture.name} holds no APK", apks.isNotEmpty())
            for (entry in apks) {
                val copy = File.createTempFile("fixture-split", ".apk")
                try {
                    zip.getInputStream(entry).use { input -> copy.outputStream().use { input.copyTo(it) } }
                    check("${fixture.name}!${entry.name}", copy)
                } finally {
                    copy.delete()
                }
            }
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
