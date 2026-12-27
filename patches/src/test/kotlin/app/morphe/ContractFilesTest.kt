/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.net.URLClassLoader
import javax.tools.ToolProvider

/**
 * A patch keeps its DexDiff rules in an injected-mutation-contracts.txt in its own source folder, and
 * scripts/DexDiff.java reads them after the main file's as if they were written there: a new patch's
 * rules then touch nobody else's file. These run DexDiff's own reader on small repositories.
 */
class ContractFilesTest {
    private val dexDiff: Class<*> by lazy {
        val compiler = ToolProvider.getSystemJavaCompiler()
        assertNotNull("this test runs on a JDK, which has javac", compiler)
        val out = kotlin.io.path.createTempDirectory("dexdiff").toFile()
        val jars = listOf("com.android.tools.smali.dexlib2.Opcode", "com.google.common.collect.ImmutableList")
            .mapNotNull { name -> runCatching { File(Class.forName(name).protectionDomain.codeSource.location.toURI()).path }.getOrNull() }
        val classPath = (listOf(System.getProperty("java.class.path")) + jars).joinToString(File.pathSeparator)
        val errors = ByteArrayOutputStream()
        val status = compiler.run(null, null, errors, "-encoding", "UTF-8", "-proc:none", "-nowarn",
            "-cp", classPath, "-d", out.path, File(RepoFiles.root, "scripts/DexDiff.java").path)
        assertEquals("javac DexDiff.java: $errors", 0, status)
        URLClassLoader(arrayOf(out.toURI().toURL()), javaClass.classLoader).loadClass("DexDiff")
    }

    /** DexDiff's rules from [main], each written out field by field. */
    private fun read(main: File): List<String> {
        val reader = dexDiff.getDeclaredMethod("readContracts", File::class.java, File::class.java).apply { isAccessible = true }
        val contracts = try {
            reader.invoke(null, main, File(main.parentFile, "no-such.apk")) as List<*>
        } catch (thrown: InvocationTargetException) {
            throw thrown.targetException
        }
        return contracts.map { contract ->
            contract!!.javaClass.declaredFields.filterNot { java.lang.reflect.Modifier.isStatic(it.modifiers) }
                .sortedBy { it.name }
                .joinToString(" | ") { field ->
                    field.isAccessible = true
                    val value = field.get(contract)
                    "${field.name}=" + if (value is Array<*>) value.contentDeepToString() else "$value"
                }
        }
    }

    /** A repository holding [main] as scripts/injected-mutation-contracts.txt and [features] beside their patches. */
    private fun repository(main: List<String>, features: Map<String, List<String>> = emptyMap(),
                           mainName: String = NAME): File {
        val root = kotlin.io.path.createTempDirectory("contracts").toFile()
        val file = File(root, "scripts/$mainName").apply { parentFile.mkdirs(); writeText(main.joinToString("\n", postfix = "\n")) }
        for ((folder, rules) in features) {
            File(root, "patches/src/main/kotlin/$folder/$NAME").apply { parentFile.mkdirs(); writeText(rules.joinToString("\n", postfix = "\n")) }
        }
        return file
    }

    private fun refusal(main: File): String {
        try {
            read(main)
        } catch (refused: IllegalArgumentException) {
            return refused.message.orEmpty()
        }
        fail("DexDiff took the rules in ${main.parentFile.parentFile}")
        error("unreachable")
    }

    @Test
    fun aRuleBesideItsPatchIsReadLikeTheSameRuleInTheMainFile() {
        val inMain = read(repository(listOf(START, ONCE, SINGLE)))
        val beside = read(repository(listOf(START), mapOf(FEATURE to listOf(ONCE), OTHER_FEATURE to listOf(SINGLE))))
        assertEquals(3, inMain.size)
        assertEquals(inMain, beside)
    }

    @Test
    fun featureFilesAreReadInPathOrderAfterTheMainFile() {
        val ordered = read(repository(listOf(START), mapOf(OTHER_FEATURE to listOf(SINGLE), FEATURE to listOf(ONCE))))
        assertEquals(read(repository(listOf(START, ONCE, SINGLE))), ordered)
    }

    @Test
    fun aRuleWrittenInTwoFilesStopsTheRun() {
        val message = refusal(repository(listOf(START, ONCE), mapOf(FEATURE to listOf("# its own copy", ONCE))))
        assertTrue(message, message.startsWith("Contract line 2 of patches/src/main/kotlin/$FEATURE/$NAME repeats line 2:"))
        val spaced = refusal(repository(listOf(START), mapOf(FEATURE to listOf(ONCE), OTHER_FEATURE to listOf(ONCE.replace(" ", "  ")))))
        assertTrue(spaced, spaced.startsWith("Contract line 1 of patches/src/main/kotlin/$OTHER_FEATURE/$NAME repeats line 1 of patches/src/main/kotlin/$FEATURE/$NAME:"))
    }

    @Test
    fun aBrokenRuleBesideItsPatchNamesItsFile() {
        val message = refusal(repository(listOf(START), mapOf(FEATURE to listOf("once-call nothing"))))
        assertTrue(message, message.startsWith("Invalid contract line 1 of patches/src/main/kotlin/$FEATURE/$NAME:"))
        // The main file's own messages read as they always did.
        val main = refusal(repository(listOf(START, "once-call nothing")))
        assertTrue(main, main.startsWith("Invalid contract line 2:"))
    }

    @Test
    fun aContractFileOfAnotherNameIsReadAlone() {
        val alone = read(repository(listOf(START), mapOf(FEATURE to listOf(ONCE)), mainName = "contracts.txt"))
        assertEquals(read(repository(listOf(START))), alone)
    }

    @Test
    fun theRealFilesAreTheMainOneThenEveryFeatureFileInPathOrder() {
        val lister = dexDiff.getDeclaredMethod("contractFiles", File::class.java).apply { isAccessible = true }
        val main = File(RepoFiles.root, "scripts/$NAME")
        @Suppress("UNCHECKED_CAST")
        val listed = (lister.invoke(null, main) as List<File>).map { RepoFiles.relative(it.absoluteFile) }
        val features = File(RepoFiles.root, "patches/src/main/kotlin").walkTopDown().filter { it.isFile && it.name == NAME }
            .map { RepoFiles.relative(it) }.sorted().toList()
        assertEquals(listOf("scripts/$NAME") + features, listed)
    }

    private companion object {
        const val NAME = "injected-mutation-contracts.txt"
        const val FEATURE = "app/morphe/patches/instagram/reels/one"
        const val OTHER_FEATURE = "app/morphe/patches/instagram/stories/two"
        const val START = "start-call Lapp/hushgram/extension/instagram/X;->hold()Z in instance (L*;)V holding some\\sstring"
        const val ONCE = "once-call Lapp/hushgram/extension/instagram/X;->hold()Z in instance (L*;)V holding some\\sstring"
        const val SINGLE = "single-call Lapp/hushgram/extension/instagram/Y;->onCreate()V in onCreate"
    }
}
