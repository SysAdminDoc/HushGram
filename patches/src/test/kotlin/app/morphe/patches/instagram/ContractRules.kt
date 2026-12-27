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
}
