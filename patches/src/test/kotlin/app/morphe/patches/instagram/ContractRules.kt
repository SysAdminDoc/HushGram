/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram

import java.io.File

/**
 * The DexDiff rules a patched Instagram is held to, read the way scripts/DexDiff.java reads them:
 * scripts/injected-mutation-contracts.txt, then every injected-mutation-contracts.txt a patch keeps in
 * its own source folder under patches/src/main/kotlin, sorted by their paths from the repository root.
 * A test asking whether a rule is in the contracts asks this, so a rule kept beside its patch counts.
 */
object ContractRules {
    const val NAME = "injected-mutation-contracts.txt"

    /** The repository root, from either working directory a test task runs in. */
    val root: File
        get() = listOf(File(".."), File(".")).firstOrNull { File(it, "scripts/$NAME").isFile }
            ?: error("could not find scripts/$NAME from ${File(".").absolutePath}")

    /** The main file, then each feature file in path order. */
    fun files(root: File = this.root): List<File> {
        val features = File(root, "patches/src/main/kotlin").walkTopDown()
            .filter { it.isFile && it.name == NAME }
            .sortedBy { it.relativeTo(root).invariantSeparatorsPath }
            .toList()
        return listOf(File(root, "scripts/$NAME")) + features
    }

    /** Every line of every contract file, in the order DexDiff reads them. */
    fun readLines(): List<String> = files().flatMap { it.readLines() }

    /**
     * The rules that hold on the build with [versionCode], picked the way DexDiff picks them: every rule,
     * but one written after "on" only when its codes include [versionCode], and one after "except" only
     * when they don't, each without that scope and with its spaces evened out. A rule scoped away from
     * the builds whose code moved is still the rule on the rest, so a test holding a hook to its rule on
     * one build asks this rather than for the line as written.
     */
    fun holdingOn(versionCode: Int): List<String> = readLines().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .mapNotNull { line ->
            val parts = line.split(SPACES)
            if (parts[0] != "on" && parts[0] != "except") return@mapNotNull parts.joinToString(" ")
            val named = parts[1].split(",").map(String::toInt)
            if ((versionCode in named) == (parts[0] == "on")) parts.drop(2).joinToString(" ") else null
        }

    /** Every version code an "on" or "except" scope names: the builds whose rules can differ from the rest. */
    fun scopedVersionCodes(): Set<Int> = readLines().map { it.trim().split(SPACES) }
        .filter { it.size > 2 && (it[0] == "on" || it[0] == "except") }
        .flatMap { parts -> parts[1].split(",").map(String::toInt) }
        .toSortedSet()

    /** The version code a fixture folder or bundle is named for, instagram-<version>-<code> with any extension. */
    fun versionCodeOf(fixture: String): Int = fixture.substringAfterLast('-').substringBefore('.').toInt()

    private val SPACES = Regex("\\s+")
}
