/*
 * Modified for Hushfacebook (Facebook), 2026, and for HushGram (Instagram), 2026.
 * Copyright 2026 Hushfeed contributors
 * https://github.com/SysAdminDoc/hushfeed
 */
package app.morphe

import app.morphe.patcher.patch.SupportedAbi
import app.morphe.patches.shared.compat.AppCompatibilities
import java.io.File
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue

/**
 * The vendor Instagram builds the fixture tests read, from the folder `HUSHGRAM_FIXTURE_DIR`
 * names.
 *
 * Unset, every fixture test skips and says which variable to set: the APKs are hundreds of
 * megabytes each and are not in the repository. Set, the folder has to hold what the test reads.
 * A variable pointing at a missing or empty folder is a broken setup, and skipping there would
 * read as a pass. There is no default folder: one used to be a path on the maintainer's machine,
 * which skipped quietly everywhere else and published that machine's layout.
 */
internal object Fixtures {
    const val VARIABLE = "HUSHGRAM_FIXTURE_DIR"

    /**
     * How many builds of the declared Instagram version the fixture folder holds: the declared
     * build and the others. The one number a new variant drop changes; a test that checks every
     * build asserts against it, so a missing fixture still fails it.
     */
    const val BUILDS = 4

    /**
     * The builds besides the arm64 one each target's bundle fixture holds. Every ABI's build is
     * declared to Manager (#346), but only the arm64 build is kept as a bundle; the rest are read
     * from their folders. Zero while APKMirror lists only the declared version's arm64 build.
     */
    val OTHER_BUILDS = BUILDS - AppCompatibilities.instagram().flatMap { it.targets }.count { it.versionCodes.orEmpty().containsKey(SupportedAbi.ARM64_V8A) }

    /** The declared version, for assertion messages. */
    val VERSION: String = AppCompatibilities.INSTAGRAM_TARGET_VERSION

    /** The files in the fixture folder that [accept] takes, sorted by name. */
    fun files(accept: (File) -> Boolean): List<File> {
        val directory = folder()
        val found = directory.listFiles()?.filter { it.isFile && accept(it) }?.sortedBy { it.name }.orEmpty()
        if (found.isEmpty()) fail("$VARIABLE names $directory, which holds none of the Instagram files this test reads.")
        return found
    }

    /**
     * The base APKs of the other builds of each declared Instagram version, sorted by build. Each
     * is in a folder named `instagram-<version>-<version code>` in the fixture folder, and the
     * declared build's own folder is left out. Instagram ships one version as several builds
     * (460.0.0.45.74 as arm64-v8a 386614099, armeabi-v7a 386614098, x86 386614100 and x86_64
     * 386614101), each compiled on its own, and the patches find what they change by its shape,
     * so these are read too (#77, #95). Empty while [OTHER_BUILDS] is zero.
     */
    fun otherBuilds(): List<File> {
        val directory = folder()
        val found = buildFolders(directory).filter { !it.second }.map { File(it.first, "base.apk") }.filter { it.isFile }
        if (found.isEmpty() && OTHER_BUILDS > 0) {
            fail("$VARIABLE names $directory, which holds no instagram-<version>-<version code> folder with another build's base.apk.")
        }
        return found
    }

    /**
     * One build's base APK, for a test that reads a single build where any of the declared version
     * will do: the first of [otherBuilds], or the declared arm64 build's own folder while there is
     * no other build.
     */
    fun oneBuild(): File {
        otherBuilds().firstOrNull()?.let { return it }
        val directory = folder()
        return buildFolders(directory).filter { it.second }.map { File(it.first, "base.apk") }.firstOrNull { it.isFile }
            ?: throw AssertionError("$VARIABLE names $directory, which holds no instagram-<version>-<version code> folder with the declared build's base.apk.")
    }

    /**
     * The base APK of every build of each declared version, the declared arm64 build's first, for a
     * test that patches each build whole. A folder holding fewer than [BUILDS] of them fails it.
     */
    fun baseApks(): List<File> {
        val directory = folder()
        val found = buildFolders(directory).sortedByDescending { it.second }.map { File(it.first, "base.apk") }.filter { it.isFile }
        if (found.size != BUILDS) {
            fail("$VARIABLE names $directory, which holds ${found.size} instagram-<version>-<version code> folders with a base.apk, not $BUILDS.")
        }
        return found
    }

    /**
     * The `instagram-<version>-<version code>` folders of each declared version, sorted by name,
     * each paired with whether it is the declared arm64 build's own.
     */
    private fun buildFolders(directory: File): List<Pair<File, Boolean>> {
        val folders = directory.listFiles()?.filter { it.isDirectory }.orEmpty()
        return AppCompatibilities.instagram().flatMap { it.targets }.flatMap { target ->
            val version = target.version ?: return@flatMap emptyList()
            val bundled = target.versionCodes.orEmpty()[SupportedAbi.ARM64_V8A]?.let { "instagram-$version-$it" }
            folders.filter { it.name.startsWith("instagram-$version-") }.map { it to (it.name == bundled) }
        }.sortedBy { it.first.name }
    }

    /**
     * The fixture folder; skips the test when [VARIABLE] isn't set. A new test class's first read ends
     * the last class's patch run here, before it reads a build ([PatchContexts.enterTestClass]).
     */
    fun folder(): File {
        PatchContexts.enterTestClass()
        val configured = System.getenv(VARIABLE)
        assumeTrue(
            "$VARIABLE is not set, so the Instagram fixture tests skip. Point it at the folder " +
                "that holds the vendor Instagram APKs to run them.",
            !configured.isNullOrBlank(),
        )
        val directory = File(configured!!)
        if (!directory.isDirectory) fail("$VARIABLE names $directory, which is not a folder.")
        return directory
    }

    /** Every Instagram APK or bundle in the fixture folder. */
    fun apks(): List<File> = files { it.extension == "apk" }
}
