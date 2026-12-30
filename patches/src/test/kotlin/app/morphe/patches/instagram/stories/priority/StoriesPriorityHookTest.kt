/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.priority

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.NAMED_USER as USER
import app.morphe.patches.instagram.stories.seen.StoryTrayOrderHookTest
import app.morphe.patches.instagram.stories.seen.TRAY_ORDER
import app.morphe.patches.instagram.stories.seen.TRAY_RESPONDED
import app.morphe.patches.instagram.stories.seen.findStoryRings
import app.morphe.patches.instagram.stories.seen.findStoryTray
import app.morphe.patches.instagram.stories.seen.orderStoryTray
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Stories priority (#451) hands the lists the reel store gives out for the tray to StoryPriority, after
 * View stories anonymously' sort whichever of the two patches is applied first, and reads each reel's
 * username through the User model's getter.
 */
class StoriesPriorityHookTest {
    private val trays = StoryTrayOrderHookTest()

    @Test
    fun theHookAndTheStubsAreInTheExtension() {
        val methods = ExtensionDex.classDef(STORY_PRIORITY).methods
        val hook = methods.single { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == PRIORITY_ORDER.substringAfter("->") }
        assertTrue("the hook isn't public and static", AccessFlags.PUBLIC.isSet(hook.accessFlags) && AccessFlags.STATIC.isSet(hook.accessFlags))
        val seen = methods.single { it.name == "seen" }
        assertEquals(listOf(OBJECT, OBJECT), seen.parameterTypes.map(Any::toString))
        assertEquals("I", seen.returnType)
        for (name in listOf("username", "reelId")) {
            val stub = methods.single { it.name == name }
            assertEquals(listOf(OBJECT), stub.parameterTypes.map(Any::toString))
            assertEquals(STRING, stub.returnType)
        }
    }

    /** On each build the tray's two lists are hooked alone, in either order of the two patches, and the stubs read the reel and its user. */
    @Test
    fun eachDeclaredBuildPutsTheListedAccountsFirst() = with(trays) {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var builds = 0
        for (version in versions) {
            val bundles = Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } +
                Fixtures.otherBuilds().filter { it.parentFile.name.contains("-$version-") }
            for (bundle in bundles) {
                val USER = FixtureDex.models(bundle).user
                val classes = extended(bundle)
                for (variant in listOf("priority alone", "sort then priority", "priority then sort")) {
                    val at = "${bundle.name} $variant"
                    val context = PatchContexts.of(classes)
                    val sort = variant != "priority alone"
                    if (variant == "sort then priority") context.sort()
                    val tray = try { context.priority() } catch (e: PatchException) { throw AssertionError("$at: ${e.message}", e) }
                    if (variant == "priority then sort") context.sort()

                    val store = context.mutableClassDefBy(tray.store)
                    for (site in tray.sites) {
                        val lister = store.methods.single {
                            it.name == site.lister && it.parameterTypes.map(Any::toString) == site.parameters
                        }
                        val code = lister.code().filter { it.opcode != Opcode.NOP }
                        // 460's list for the feed's stories unit says it returns an ArrayList, so each answer is cast there.
                        val taken = listOf(Opcode.MOVE_RESULT_OBJECT) +
                            if (lister.returnType == "Ljava/util/ArrayList;") listOf(Opcode.CHECK_CAST) else emptyList()
                        val returning = code.indexOfFirst { it.opcode == Opcode.RETURN_OBJECT }
                        // The monitor-exit right before the return: 454's lister lets go of the store earlier on another path too.
                        val exit = code.subList(0, returning).indexOfLast { it.opcode == Opcode.MONITOR_EXIT }
                        val expected = (if (sort) listOf(TRAY_ORDER) else emptyList()) + PRIORITY_ORDER
                        val hooks = code.subList(exit + 1, returning).chunked(1 + taken.size)
                        assertEquals("$at ${site.lister}: the hooks between the monitor-exit and the return",
                            expected, hooks.map { it[0].referenceText() })
                        assertTrue("$at ${site.lister}: each answer is taken back",
                            hooks.all { hook -> hook.drop(1).map { it.opcode } == taken })
                    }
                    // #1271: the row's controller drawing from the store's own copy gets the same hooks, in the same order.
                    assertEquals("$at: the controller's reads of the store's copy", 2, tray.reads.size)
                    for (read in tray.reads) {
                        val code = context.mutableClassDefBy(read.owner).methods.single {
                            it.name == read.method && it.parameterTypes.map(Any::toString) == read.parameters
                        }.code()
                        val expected = (if (sort) listOf(TRAY_ORDER) else emptyList()) + PRIORITY_ORDER
                        val hooks = code.subList(read.at + 2, read.at + 2 + 3 * expected.size).chunked(3)
                        assertEquals("$at ${read.method}: the hooks right after the read", expected, hooks.map { it[0].referenceText() })
                        assertTrue("$at ${read.method}: each answer is taken back as an ArrayList", hooks.all { hook ->
                            hook.drop(1).map { it.opcode } == listOf(Opcode.MOVE_RESULT_OBJECT, Opcode.CHECK_CAST) &&
                                hook[2].referenceText() == "Ljava/util/ArrayList;"
                        })
                    }
                    assertEquals("$at: priority calls", 2 + tray.reads.size, context.calls(PRIORITY_ORDER))
                    assertEquals("$at: only the tray's own hook hears of a tray response", if (variant == "priority alone") 0 else 1, context.calls(TRAY_RESPONDED))
                    assertEquals("$at: sort calls", if (sort) 2 + tray.reads.size else 0, context.calls(TRAY_ORDER))

                    val references = context.mutableClassDefBy(STORY_PRIORITY).methods.filter { it.name == "seen" || it.name == "username" }
                        .flatMap { it.code() }.mapNotNull { it.referenceText() }
                    for (required in listOf(tray.identity.kind.toString(), tray.identity.owner.toString(), tray.identity.reelId.toString(), "USER_REEL")) {
                        assertTrue("$at: the bridges omit $required", required in references)
                    }
                    assertTrue("$at: the username isn't read from the User model",
                        references.any { it.startsWith("$USER->") && it.endsWith("()$STRING") })
                    assertEquals("$at: native seen is read once", 1,
                        references.count { it == "${tray.reelClass}->${tray.seenCheck}($USER_SESSION)Z" })
                    // #1271: the log line tells a highlight rewind apart by the reel's id.
                    val reelId = context.mutableClassDefBy(STORY_PRIORITY).methods.single { it.name == "reelId" }.code()
                    assertEquals("$at: the reel id stub checks the reel's class", tray.reelClass, reelId[0].referenceText())
                    assertEquals("$at: and answers its id", tray.identity.reelId.toString(), reelId[3].referenceText())
                    assertEquals("$at: as it is", Opcode.RETURN_OBJECT, reelId[5].opcode)
                }
                builds++
            }
        }
        assertEquals("a retained build has no fixture", Fixtures.BUILDS, builds)
    }

    /**
     * A build whose username can't be found is refused before anything is written. On 458 the
     * context puts a renamed model back into a slice cut from one bundle, so the slice is completed
     * here, User taken out, and the rest copied: a copy belongs to no bundle and stays as it is.
     */
    @Test
    fun aBuildWithoutTheUserModelFails() = with(trays) {
        val bundle = Fixtures.files { it.extension == "apks" }.first()
        val USER = FixtureDex.models(bundle).user
        val classes = FixtureDex.completeSlice(extended(bundle)).filter { it.type != USER }.map {
            ImmutableClassDef(it.type, it.accessFlags, it.superclass, it.interfaces, it.sourceFile, it.annotations, it.fields, it.methods)
        }
        val trimmed = PatchContexts.of(classes)
        val refused = assertThrows(PatchException::class.java) {
            val rings = findStoryRings()
            findStoryTray(rings.reelClass, STORY_PRIORITY, PRIORITY_ORDER)
        }
        assertTrue("refused for the User: ${refused.message}", refused.message.orEmpty().let { "User model" in it || "owner getter" in it })
        assertEquals("a refusal must not hook a list", 0, trimmed.calls(PRIORITY_ORDER))
    }

    private fun StoryTrayOrderHookTest.extended(bundle: File): List<ClassDef> =
        (trayClasses(bundle) + ExtensionDex.classDef(STORY_PRIORITY) + userModel(bundle)).map { ImmutableClassDef.of(it) }.distinctBy { it.type }

    private fun userModel(bundle: File): List<ClassDef> =
        app.morphe.patches.instagram.FixtureDex.models(bundle).let { app.morphe.patches.instagram.FixtureDex.classes(bundle, it.holders + it.user).values.toList() }

    private fun BytecodePatchContext.sort() {
        val rings = findStoryRings()
        orderStoryTray(findStoryTray(rings.reelClass))
    }

    private fun BytecodePatchContext.priority(): app.morphe.patches.instagram.stories.seen.StoryTrayTargets {
        val rings = findStoryRings()
        val tray = findStoryTray(rings.reelClass, STORY_PRIORITY, PRIORITY_ORDER)
        prioritizeStories(tray, findPriorityUsername(tray))
        return tray
    }

    private companion object {
        const val OBJECT = "Ljava/lang/Object;"
        const val STRING = "Ljava/lang/String;"
        const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
    }
}
