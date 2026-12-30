/*
 * Forked from:
 * https://github.com/icysymmetra/tiktok-patches-for-morphe/blob/main/patches/src/main/kotlin/app/morphe/patches/shared/compat/AppCompatibilities.kt
 *
 * Modified for Hushfacebook (Facebook), 2026, and for HushGram (Instagram), 2026.
 *
 * Central Morphe `Compatibility` metadata so Morphe Manager shows human-readable app names.
 */
package app.morphe.patches.shared.compat

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.SupportedAbi

internal object AppCompatibilities {
    /** Instagram's magenta, the middle of its icon gradient. */
    private const val INSTAGRAM_COLOR = 0xE1306C

    const val INSTAGRAM_PACKAGE = "com.instagram.android"

    /**
     * SHA-256 of Instagram's original signing certificate (CN=Kevin Systrom, O=Instagram Inc): the
     * "certificate SHA-256 digest" `apksigner verify --print-certs` prints for the v3.0 signer of a
     * genuine build, which Android 7 to 12L check. Instagram's own trust table holds it as
     * `Xz5Q9DVYPJrmJjAqcfc0AEQIen4sYK2s_CVCBamT4wU`. Morphe Manager holds an APK picked from storage
     * to these and warns before patching one another key signed.
     */
    const val INSTAGRAM_SIGNER_SHA256 = "5f3e50f435583c9ae626302a71f7340044087a7e2c60adacfc254205a993e305"

    /**
     * SHA-256 of Meta's newer certificate (CN=Meta Platforms Inc.), the APK Signature Scheme v3.1
     * signer Android 13 and newer check. Its lineage is authorized by the original key, and
     * Instagram's trust table holds it as `OhDFDBi6k3UGwodekEe-dPj9i4b64v-f6qUKgfy0wBQ`.
     */
    const val META_ROTATED_SIGNER_SHA256 = "3a10c50c18ba937506c2875e9047be74f8fd8b86fae2ff9feaa50a81fcb4c014"

    /** The Instagram build every patch here was applied to and read against. */
    const val INSTAGRAM_TARGET_VERSION = "460.0.0.45.74"

    /**
     * The version code of the arm64-v8a build of [INSTAGRAM_TARGET_VERSION]: APKMirror's
     * (arm64-v8a) (320-640dpi) (Android 9.0+) bundle of that release, the one the fixtures hold as
     * a bundle and the README points most phones at.
     */
    const val INSTAGRAM_TARGET_VERSION_CODE = 386614099

    /**
     * The other ABIs' builds the fixture tests read beside [INSTAGRAM_TARGET_VERSION_CODE], one
     * series with it: armeabi-v7a 386614098, x86 386614100 and x86_64 386614101, the build
     * emulators and x86 Chromebooks install (the 32-bit two list Android 8.0 as their floor, which
     * HushGram's own Android 9 floor overrides).
     */
    const val INSTAGRAM_TARGET_VERSION_CODE_ARMEABI_V7A = 386614098
    const val INSTAGRAM_TARGET_VERSION_CODE_X86 = 386614100
    const val INSTAGRAM_TARGET_VERSION_CODE_X86_64 = 386614101

    /**
     * The ABI of every build of [INSTAGRAM_TARGET_VERSION] the patches were checked against.
     *
     * APKMirror lists 17 builds of 460.0.0.45.74, and they hold 11 sets of code: within a set only
     * the version code in the manifest and classes.dex differs. Besides the fixture series above,
     * Morphe's API suggests the lowest code of each ABI once Manager is told no code, so those
     * four were patched whole and passed the register check (arm64-v8a 386614042, armeabi-v7a
     * 386614048, x86 386614043, x86_64 386614051), and so was arm64-v8a 386614084, whose code is
     * its own. The rest share the code of one of them: 386614055 and 386614125 are 386614042's,
     * 386614054 and 386614108 are 386614098's, and 386614056 and 386614085 are 386614100's. Not
     * yet recorded: arm64-v8a 386614049 and x86 386614050, whose code is their own.
     */
    val INSTAGRAM_BUILD_ABIS: Map<Int, SupportedAbi> = listOf(
        INSTAGRAM_TARGET_VERSION_CODE, 386614042, 386614055, 386614125, 386614084,
    ).associateWith { SupportedAbi.ARM64_V8A } + listOf(
        INSTAGRAM_TARGET_VERSION_CODE_ARMEABI_V7A, 386614048, 386614054, 386614108,
    ).associateWith { SupportedAbi.ARMEABI_V7A } + listOf(
        INSTAGRAM_TARGET_VERSION_CODE_X86, 386614043, 386614056, 386614085,
    ).associateWith { SupportedAbi.X86 } + listOf(
        INSTAGRAM_TARGET_VERSION_CODE_X86_64, 386614051,
    ).associateWith { SupportedAbi.X86_64 }

    /** Each supported version name and the version codes of its checked builds, by ABI, arm64 and the fixture build first. */
    val VERSIONS: Map<String, List<Int>> = mapOf(INSTAGRAM_TARGET_VERSION to INSTAGRAM_BUILD_ABIS.keys.toList())

    /**
     * The build codes Manager is told for one version name: one per ABI, which it hands its APK
     * download helper and checks a picked APK against (#346). Null when a build's ABI isn't
     * recorded or an ABI has more than one build, since Manager holds one code per ABI and no code
     * means any build of that version. 460's several builds per ABI land here, so Manager takes
     * any 460.0.0.45.74 APK and the patch-time check refuses one that isn't recorded.
     */
    fun exactCodes(codes: List<Int>, abis: Map<Int, SupportedAbi> = INSTAGRAM_BUILD_ABIS): Map<SupportedAbi, Int>? {
        val byAbi = codes.groupBy { abis[it] ?: return null }
        if (byAbi.values.any { it.size != 1 }) return null
        return byAbi.mapValues { it.value.single() }
    }

    /** "460.0.0.45.74 APK (version code 386614099, 386614042 or 386614051)", joined with " or " across version names. */
    fun supportedApks(versions: Map<String, List<Int>> = VERSIONS): String =
        versions.entries.joinToString(" or ") { (name, codes) ->
            val listed = if (codes.size == 1) "${codes.single()}"
                else "${codes.dropLast(1).joinToString(", ")} or ${codes.last()}"
            "$name APK (version code $listed)"
        }

    /** Instagram's own floor, Android 9. */
    const val INSTAGRAM_TARGET_MIN_SDK = 28

    /** Every ABI loading HushGram's extensions needs Android 9 APIs. */
    const val INSTAGRAM_RUNTIME_MIN_SDK = 28

    fun instagram(): Array<Compatibility> = arrayOf(
        Compatibility(
            name = "Instagram",
            packageName = INSTAGRAM_PACKAGE,
            apkFileType = ApkFileType.APK,
            appIconColor = INSTAGRAM_COLOR,
            signatures = setOf(INSTAGRAM_SIGNER_SHA256, META_ROTATED_SIGNER_SHA256),
            targets = VERSIONS.map { (name, codes) ->
                AppTarget(
                    version = name,
                    versionCodes = exactCodes(codes),
                    minSdk = INSTAGRAM_TARGET_MIN_SDK,
                )
            },
        ),
    )
}
