/*
 * Copyright 2025 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * File-Specific License Notice (GPLv3 Section 7 Terms)
 *
 * This file is part of the Morphe patches project and is licensed under
 * the GNU General Public License version 3 (GPLv3), with the Additional
 * Terms under Section 7 described in the Morphe patches
 * LICENSE file: https://github.com/MorpheApp/morphe-patches/blob/main/NOTICE
 *
 * https://www.gnu.org/licenses/gpl-3.0.html
 *
 * File-Specific Exception to Section 7b:
 * -------------------------------------
 * Section 7b (Attribution Requirement) of the Morphe patches LICENSE
 * does not apply to THIS FILE. Use of this file does NOT require any
 * user-facing, in-application, or UI-visible attribution.
 *
 * For this file only, attribution under Section 7b is satisfied by
 * retaining this comment block in the source code of this file.
 *
 * Distribution and Derivative Works:
 * ----------------------------------
 * This comment block MUST be preserved in all copies, distributions,
 * and derivative works of this file, whether in source or modified
 * form.
 *
 * All other terms of the Morphe Patches LICENSE, including Section 7c
 * (Project Name Restriction) and the GPLv3 itself, remain fully
 * applicable to this file.
 */


/*
 * Forked from:
 * https://github.com/icysymmetra/tiktok-patches-for-morphe/blob/main/patches/src/main/kotlin/app/morphe/util/PatchListGenerator.kt
 */
package app.morphe.util

import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.Patch
import app.morphe.patcher.patch.loadPatchesFromJar
import app.morphe.patches.shared.compat.AppCompatibilities
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import java.io.File
import java.net.URLClassLoader
import java.util.jar.Manifest
import kotlin.reflect.KClass
import kotlin.reflect.KType

typealias PackageName = String
typealias VersionName = String

internal fun main(args: Array<String>) {
    require(args.size == 1) { "Expected the current patch bundle version" }
    val patchFile = File("build/libs/patches-${args.single()}.mpp")
    require(patchFile.isFile) { "Current patch bundle not found: ${patchFile.path}" }
    val patchFiles = setOf(patchFile)
    val loadedPatches = loadPatchesFromJar(patchFiles)
    val patchClassLoader = URLClassLoader(patchFiles.map { it.toURI().toURL() }.toTypedArray())
    val manifest = patchClassLoader.getResources("META-INF/MANIFEST.MF")

    while (manifest.hasMoreElements()) {
        Manifest(manifest.nextElement().openStream())
            .mainAttributes
            .getValue("Version")
            ?.let {
                generatePatchList(it, loadedPatches)
            }
    }
}

/**
 * Emits `version`, root-level `appNames` (package to label), and `patches` with
 * `compatiblePackages`, **`compatibility`** (full `Compatibility` metadata for Manager UI),
 * and options. Requires morphe-patcher 1.3.x and `compatibleWith(Compatibility(...))` in patches.
 */
@Suppress("DEPRECATION")
private fun generatePatchList(version: String, patches: Set<Patch>) {
    val listJson = File("../patches-list.json")

    val appNames = patches
        .asSequence()
        .flatMap { it.compatibility.orEmpty().asSequence() }
        .mapNotNull { c ->
            val pkg = c.packageName ?: return@mapNotNull null
            val label = c.name ?: return@mapNotNull null
            pkg to label
        }
        .toMap()

    val patchesMap = patches.sortedBy { it.name }.map {
        JsonPatch(
            it.name!!,
            it.description,
            it.category,
            it.default,
            // The patch's own name, not its Kotlin class. Every entry used to read
            // "BytecodePatch", which made the only machine-readable dependency record say
            // nothing at all. Internal patches with no name keep the class name.
            //
            // Deduplicated and sorted, because this is a set written down as a list. Two patches
            // reached the same unnamed dependency twice and their rows said "BytecodePatch,
            // BytecodePatch", which reads as two things and is one, and the order everywhere else
            // was whatever the traversal happened to produce, so an unrelated edit could move
            // rows about and make the catalog diff say more than the change did.
            it.dependencies
                .map { dependency -> dependency.name ?: dependency.javaClass.simpleName }
                .distinct()
                .sorted(),
            it.compatibility?.mapNotNull { c -> c.legacyPackage() }?.toMap(),
            it.compatibility.orEmpty().map { c -> c.toJsonCompatibility() },
            it.options.values.map { option ->
                JsonPatch.Option(
                    option.key,
                    option.title,
                    option.description,
                    option.required,
                    optionTypeName(option.type),
                    option.default,
                    option.values,
                )
            },
        )
    }

    val gsonBuilder = catalogGson()

    val jsonObject = JsonObject()
    jsonObject.addProperty("version", "v$version")
    jsonObject.add("appNames", gsonBuilder.toJsonTree(appNames))
    jsonObject.add("patches", gsonBuilder.toJsonTree(patchesMap))

    listJson.writeText(
        gsonBuilder.toJson(jsonObject)
    )
}

// The catalog's writer, on its own so PatchListGsonTest can hold a Gson update to the same output:
// keys in insertion order, nulls written out, and text (HTML characters, non-ASCII, surrogate
// pairs) left as it is rather than escaped.
internal fun catalogGson(): Gson = GsonBuilder()
    .serializeNulls()
    .disableHtmlEscaping()
    .setPrettyPrinting()
    .create()

// An option's type as the catalog has always written it, "kotlin.String" or "kotlin.Boolean".
// Patcher 2.7.0 stopped bringing kotlin-reflect along, and without it a KType prints its Java class
// with "(Kotlin reflection is not available)" after it. The plain KClass still knows the Kotlin names
// of the types options use, so the name is put together from it, arguments and nullability included.
internal fun optionTypeName(type: KType): String {
    val classifier = type.classifier as? KClass<*> ?: return type.toString()
    val name = classifier.qualifiedName ?: classifier.java.name
    val arguments = if (type.arguments.isEmpty()) "" else {
        type.arguments.joinToString(prefix = "<", postfix = ">") { argument -> argument.type?.let(::optionTypeName) ?: "*" }
    }
    return name + arguments + if (type.isMarkedNullable) "?" else ""
}

// Patcher 2.0 hides compatiblePackages and keeps the mapping behind it internal, so this is that
// mapping again: Manager 1.x still reads the field, and dropping it would empty every patch's
// supported versions there. Stable targets only, unless a package declares nothing but
// experimental ones; a null version anywhere means any version.
private fun Compatibility.legacyPackage(): Pair<PackageName, Set<VersionName>?>? {
    val pkg = packageName ?: return null
    val onlyExperimental = targets.none { !it.isExperimental }
    val counted = targets.filter { onlyExperimental || !it.isExperimental }
    if (counted.any { it.version == null }) return pkg to null
    return pkg to counted.mapNotNull { it.version }.toSet().ifEmpty { null }
}

private fun Compatibility.toJsonCompatibility() = JsonCompatibility(
    name = name ?: "",
    packageName = packageName ?: "",
    description = description?.takeUnless { it.isBlank() },
    appIconColor = appIconColor,
    // The certificates Morphe Manager holds a picked APK to. The patches template's generator
    // writes these and the per-target version codes; this one used to drop both, so the catalog
    // said nothing about what Manager actually checks.
    signatures = signatures?.sorted(),
    targets = targets?.map { t -> t.toJsonAppTarget(packageName) },
)

private fun AppTarget.toJsonAppTarget(packageName: String?) = JsonAppTarget(
    version = version ?: "",
    experimental = isExperimental,
    versionCodes = versionCodes?.entries?.sortedBy { it.key.name }?.associate { it.key.name to it.value },
    // Manager holds one code per ABI, so a version with several builds of one ABI is declared with
    // none and the patch-time check refuses a build that wasn't checked. The catalog still lists
    // those builds, by ABI, each ABI's fixture build first, so the release scripts know them.
    checkedVersionCodes = version?.takeIf { versionCodes == null && packageName == AppCompatibilities.INSTAGRAM_PACKAGE }
        ?.let { AppCompatibilities.VERSIONS[it] }
        ?.groupBy { AppCompatibilities.INSTAGRAM_BUILD_ABIS.getValue(it) }
        ?.entries?.sortedBy { it.key.name }?.associate { it.key.name to it.value },
)

@Suppress("unused")
private class JsonCompatibility(
    val name: String,
    val packageName: String,
    val description: String? = null,
    val appIconColor: Int?,
    val signatures: List<String>?,
    val targets: List<JsonAppTarget>?,
)

@Suppress("unused")
private class JsonAppTarget(
    val version: String,
    val experimental: Boolean = false,
    val versionCodes: Map<String, Int>? = null,
    val checkedVersionCodes: Map<String, List<Int>>? = null,
)

@Suppress("unused")
private class JsonPatch(
    val name: String? = null,
    val description: String? = null,
    val category: String? = null,
    val use: Boolean = true,
    val dependencies: List<String>,
    val compatiblePackages: Map<PackageName, Set<VersionName>?>? = null,
    val compatibility: List<JsonCompatibility>,
    val options: List<Option>,
) {
    class Option(
        val key: String,
        val title: String?,
        val description: String?,
        val required: Boolean,
        val type: String,
        val default: Any?,
        val values: Map<String, Any?>?,
    )
}

