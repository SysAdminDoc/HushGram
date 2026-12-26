/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram

import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.RepoFiles
import app.morphe.patcher.Patcher
import app.morphe.patcher.PatcherConfig
import app.morphe.patcher.patch.Patch
import app.morphe.patcher.patch.PatchResult
import app.morphe.patches.instagram.misc.extension.PatchLogCapture
import com.google.gson.JsonParser
import java.io.File
import java.lang.reflect.Modifier
import java.nio.file.Files
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import org.junit.Assert.assertEquals
import org.junit.Test
import app.morphe.patches.instagram.coexist.PATCH as SECOND_APP

/**
 * A default run of every patch on each declared build writes nothing to the patch log a person
 * would read as a problem. Morphe Manager 2.11 lists each warning of a run that worked as a numbered
 * problem, so a warning has to be one the person patching can act on, and none comes up with the
 * default options. A note at info level is a part of a patch the build lacks, and the declared
 * builds lack none: one here is a part that stopped matching the build it was written for.
 *
 * Each build's base APK is patched whole, as Morphe's CLI does before it writes the APK: every patch
 * but Install next to Instagram, which the release checks patch on their own since it makes a second
 * app, with every option at its default. Nothing is compiled or written outside the patcher's own
 * work folder, which is deleted after.
 */
class CleanPatchRunTest {
    @Test
    fun aDefaultRunOfEveryPatchLogsNoWarningAndLeavesNoPartOut() {
        val patches = shippedPatches().filterTo(LinkedHashSet()) { it.name != SECOND_APP }
        val found = Fixtures.baseApks().associate { apk ->
            val failed = mutableListOf<String>()
            val lines = PatchLogCapture.lines { failed += patch(apk, patches) }
            apk.parentFile.name to (failed + lines)
        }

        assertEquals(
            "a default run of every patch on each ${Fixtures.VERSION} build, what failed and what the patch log says",
            found.keys.associateWith { emptyList<String>() },
            found,
        )
    }

    /**
     * Every patch the catalog lists, as the bundle's classes declare them: each named patch a public
     * static field or getter of a top-level class holds, the way Morphe's patch loader finds them in
     * the bundle. The names have to be the catalog's, so a patch this misses fails here, not quietly.
     */
    private fun shippedPatches(): Set<Patch> {
        val classes = File(Class.forName(PATCH_LOG_OWNER).protectionDomain.codeSource.location.toURI())
        val loader = CleanPatchRunTest::class.java.classLoader
        val patches = classes.walkTopDown().filter { it.isFile && it.name.endsWith("Kt.class") }
            .map { it.relativeTo(classes).invariantSeparatorsPath.removeSuffix(".class").replace('/', '.') }
            .filter { it.startsWith("app.morphe.patches.") }
            .flatMap { name -> declaredPatches(Class.forName(name, true, loader)) }
            .filter { it.name != null }
            .toSet()
        val catalog = JsonParser.parseString(File(RepoFiles.root, "patches-list.json").readText()).asJsonObject
            .getAsJsonArray("patches").map { it.asJsonObject.get("name").asString }
        assertEquals("the named patches the classes hold, against the catalog", catalog.sorted(), patches.mapNotNull { it.name }.sorted())
        return patches
    }

    private fun declaredPatches(type: Class<*>): List<Patch> {
        val fields = type.declaredFields.filter { Modifier.isStatic(it.modifiers) && Modifier.isPublic(it.modifiers) }
            .filter { Patch::class.java.isAssignableFrom(it.type) }.map { it.get(null) as Patch }
        val getters = type.declaredMethods.filter { Modifier.isStatic(it.modifiers) && Modifier.isPublic(it.modifiers) }
            .filter { it.parameterCount == 0 && Patch::class.java.isAssignableFrom(it.returnType) }
            .map { it.invoke(null) as Patch }
        return fields + getters
    }

    /**
     * Applies [patches] to [apk] and answers each patch that failed, with why. The shared extension's
     * last step reads the bundle's version off the manifest of the JAR it runs from, and here the
     * patches run from the folder Gradle compiled them to, so that step fails and is left out. Its
     * hooks of Instagram's start have gone in by then, and the patcher finishes every other patch on
     * its own.
     */
    private fun patch(apk: File, patches: Set<Patch>): List<String> {
        val work = Files.createTempDirectory("hushgram-clean-run").toFile()
        return try {
            Patcher(PatcherConfig(apkFile = apk, temporaryFilesPath = work)).use { patcher ->
                patcher.plusAssign(patches)
                results(patcher).mapNotNull { result ->
                    result.exception?.takeUnless { result.patch.name == null && it.message == OUTSIDE_A_JAR }
                        ?.let { "FAILED ${result.patch.name}: ${it.message}" }
                }
            }
        } finally {
            PatchContexts.release()
            work.deleteRecursively()
        }
    }

    /**
     * Every patch's result, as the CLI collects them. Patcher 2.9.1 hands them over as a Flow, a
     * kotlinx.coroutines type this module doesn't compile against, so the flow is collected through
     * kotlinx's `runBlocking` and `toList`, reached by their JVM names.
     */
    private fun results(patcher: Patcher): List<PatchResult> {
        val flowType = Class.forName("kotlinx.coroutines.flow.Flow")
        val onStart: (Patch) -> Unit = {}
        val flow = Patcher::class.java.getMethod("invoke", Function1::class.java).invoke(patcher, onStart)
        val toList = Class.forName("kotlinx.coroutines.flow.FlowKt")
            .getMethod("toList", flowType, MutableList::class.java, Continuation::class.java)
        val runBlocking = Class.forName("kotlinx.coroutines.BuildersKt")
            .getMethod("runBlocking", CoroutineContext::class.java, Function2::class.java)
        val collect: (Any?, Any?) -> Any? = { _, continuation -> toList.invoke(null, flow, ArrayList<Any?>(), continuation) }
        return (runBlocking.invoke(null, EmptyCoroutineContext, collect) as List<*>).map { it as PatchResult }
    }

    private companion object {
        /** A class of the bundle's, to find the folder its classes were compiled to. */
        const val PATCH_LOG_OWNER = "app.morphe.patches.instagram.misc.extension.PartialTargetsKt"

        /** What the shared extension's version stamp throws when its classes aren't in a JAR. */
        const val OUTSIDE_A_JAR = "Not running from inside a JAR file."
    }
}
