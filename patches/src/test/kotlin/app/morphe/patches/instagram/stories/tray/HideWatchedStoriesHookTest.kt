/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.tray

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.stories.autoadvance.STORY_VIEWER
import app.morphe.patches.instagram.stories.seen.StoryTrayOrderHookTest
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Where Hide stories you've watched hands the tray's reels to the extension, and what its stubs read (#940). */
class HideWatchedStoriesHookTest {
    /** The hook is public and static in the extension the bundle ships, and both stubs are static. */
    @Test
    fun theHookAndTheStubsAreInTheExtension() {
        val methods = ExtensionDex.classDef(WATCHED_STORIES).methods
        val hook = methods.single { it.descriptor() == WATCHED_HIDE.substringAfter("->") }
        assertTrue("the hook isn't public and static", AccessFlags.PUBLIC.isSet(hook.accessFlags) && AccessFlags.STATIC.isSet(hook.accessFlags))
        val session = methods.single { it.name == "session" }
        assertEquals("session(Ljava/lang/Object;)Ljava/lang/Object;", session.descriptor())
        assertTrue(AccessFlags.STATIC.isSet(session.accessFlags))
        val seen = methods.single { it.name == "seen" }
        assertEquals("seen(Ljava/lang/Object;Ljava/lang/Object;)I", seen.descriptor())
        assertTrue(AccessFlags.STATIC.isSet(seen.accessFlags))
    }

    /**
     * On each declared build the tray controller's push gets the hook first, on its own list and the
     * controller, and the story viewer's reload gets it right after each of its two reads of the
     * tray. Nothing else in either method moves. The stubs read the account and ask the reel's own
     * seen check last, after every identity read and the live broadcast.
     */
    @Test
    fun eachDeclaredBuildHidesWatchedAccountsInTheTrayAndTheViewer() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var builds = 0
        for (version in versions) {
            val fixtures = Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } +
                Fixtures.otherBuilds().filter { it.parentFile.name.contains("-$version-") }
            for (bundle in fixtures) {
                checkBuild(bundle)
                builds++
            }
        }
        assertEquals("a retained build has no fixture", Fixtures.BUILDS, builds)
    }

    private fun checkBuild(bundle: File) {
        val label = bundle.parentFile.name.takeIf { bundle.name == "base.apk" } ?: bundle.name
        val classes = watchedClasses(bundle)
        val context = PatchContexts.of(classes)
        val found = findWatchedTray()
        assertEquals("$label: the push takes the controller and its list first", listOf(found.controller, LIST), found.pushParameters.take(2))
        fun ofPush(method: Method) = method.name == found.push && method.parameterTypes.map(Any::toString) == found.pushParameters
        fun ofReload(method: Method) = method.name == found.viewerMethod && method.parameterTypes.map(Any::toString) == found.viewerParameters
        val pushBefore = classes.single { it.type == found.controller }.methods.single(::ofPush)
        val reloadBefore = classes.single { it.type == STORY_VIEWER }.methods.single(::ofReload)
        assertEquals("$label: the viewer reads the tray twice", 2, found.reads.size)
        val lister = "${found.tray.store}->${found.tray.sites.first().lister}(ZZ)$LIST"
        for (read in found.reads) {
            assertEquals("$label: the read of the tray", lister, reloadBefore.code()[read.at - 2].referenceText())
            assertEquals("$label: its list", read.list, (reloadBefore.code()[read.at - 1] as OneRegisterInstruction).registerA)
        }

        PatchContexts.on(context) { hideWatchedStories(found) }

        val firstParameter = pushBefore.implementation!!.registerCount - found.pushParameters.size
        val pushAfter = context.mutableClassDefBy(found.controller).methods.single(::ofPush).code()
        val first = pushAfter[0] as RegisterRangeInstruction
        assertEquals("$label: the push asks the extension first", WATCHED_HIDE, pushAfter[0].referenceText())
        assertEquals("$label: with the controller and its list", listOf(firstParameter, 2), listOf(first.startRegister, first.registerCount))
        assertEquals("$label: and takes the answer as its list", Opcode.MOVE_RESULT_OBJECT, pushAfter[1].opcode)
        assertEquals("$label: in the list's register", firstParameter + 1, (pushAfter[1] as OneRegisterInstruction).registerA)
        assertEquals("$label: the rest of the push", shape(pushBefore.code()), shape(pushAfter).drop(2))

        val reloadAfter = context.mutableClassDefBy(STORY_VIEWER).methods.single(::ofReload).code()
        val hooked = reloadAfter.indices.filter { reloadAfter[it].referenceText() == WATCHED_HIDE }
        assertEquals("$label: one hook for each read of the tray", 2, hooked.size)
        for (at in hooked) {
            assertEquals("$label: right after a read of the tray", lister, reloadAfter[at - 2].referenceText())
            val list = (reloadAfter[at - 1] as OneRegisterInstruction).registerA
            assertEquals("$label: and its move-result-object", Opcode.MOVE_RESULT_OBJECT, reloadAfter[at - 1].opcode)
            assertEquals("$label: with the viewer and the list", listOf(found.viewer, list), (reloadAfter[at] as FiveRegisterInstruction).registers())
            assertEquals("$label: the answer is the list from there on", list, (reloadAfter[at + 1] as OneRegisterInstruction).registerA)
            assertEquals(Opcode.MOVE_RESULT_OBJECT, reloadAfter[at + 1].opcode)
        }
        val dropped = hooked.flatMap { listOf(it, it + 1) }.toSet()
        assertEquals("$label: the rest of the viewer's reload", shape(reloadBefore.code()), shape(reloadAfter.filterIndexed { at, _ -> at !in dropped }))
        assertEquals("$label: the hook goes nowhere else", 3, context.calls(WATCHED_HIDE))

        val extension = context.mutableClassDefBy(WATCHED_STORIES).methods
        val session = extension.single { it.name == "session" }.code().mapNotNull { it.referenceText() }
        for (required in listOf(found.controller, found.controllerSession.toString(), STORY_VIEWER, found.viewerSession.toString())) {
            assertTrue("$label: the session stub doesn't read $required: $session", required in session)
        }
        val seen = extension.single { it.name == "seen" }
        assertTrue("$label: the seen stub needs three locals", seen.implementation!!.registerCount >= 5)
        val stub = seen.code()
        val nativeSeen = stub.indexOfFirst { it.referenceText() == "${found.tray.reelClass}->${found.tray.seenCheck}($SESSION)Z" }
        assertEquals("$label: the reel's seen check is asked once", 1, stub.count { it.referenceText() == stub.getOrNull(nativeSeen)?.referenceText() })
        val identity = found.tray.identity
        for (read in listOf(found.broadcast.toString(), identity.kind.toString(), identity.owner.toString(), identity.userId.toString(),
                identity.sessionId.toString(), identity.reelId.toString(), "USER_REEL", "UNRECOGNIZED", "add_to_story", "highlightRewind:")) {
            val at = stub.indexOfFirst { it.referenceText() == read }
            assertTrue("$label: the seen stub reads $read before the seen check", at in 0 until nativeSeen)
        }
        assertTrue("$label: a live broadcast is kept", found.broadcast.type.startsWith("L"))
    }

    /** A build whose controller doesn't trace its refresh, or whose push is gone, leaves the switch out and hooks nothing. */
    @Test
    fun aMovedControllerLeavesTheSwitchOut() {
        val classes = firstBuild()
        val found = PatchContexts.of(classes).let { _ -> findWatchedTray() }
        val noTrace = classes.map { classDef ->
            if (classDef.type != found.controller) classDef else classDef.without { method ->
                method.code().any { (((it as? ReferenceInstruction)?.reference) as? StringReference)?.string == WATCHED_TRAY_REFRESH }
            }
        }
        val noPush = classes.map { classDef -> if (classDef.type != found.controller) classDef else classDef.without { it.name == found.push } }
        for (trimmed in listOf(noTrace, noPush)) refused(trimmed)
    }

    /** A story viewer without its reload of the tray leaves the switch out. */
    @Test
    fun aViewerWithoutItsReloadLeavesTheSwitchOut() {
        val classes = firstBuild()
        val found = PatchContexts.of(classes).let { _ -> findWatchedTray() }
        refused(classes.map { classDef -> if (classDef.type != STORY_VIEWER) classDef else classDef.without { it.name == found.viewerMethod } })
    }

    /** A reel whose live broadcast can't be told apart leaves the switch out, rather than hide an account live right now. */
    @Test
    fun aReelWithoutItsBroadcastLeavesTheSwitchOut() {
        val classes = firstBuild()
        val found = PatchContexts.of(classes).let { _ -> findWatchedTray() }
        refused(classes.map { classDef ->
            if (classDef.type != found.tray.reelClass) classDef else ImmutableClassDef(
                classDef.type, classDef.accessFlags, classDef.superclass, classDef.interfaces, classDef.sourceFile,
                classDef.annotations, classDef.fields.filterNot { it.name == found.broadcast.name && it.type == found.broadcast.type },
                classDef.methods,
            )
        })
    }

    private fun refused(classes: List<ClassDef>) {
        val context = PatchContexts.of(classes)
        assertThrows(PatchException::class.java) { findWatchedTray() }
        assertNull(findWatchedTrayOrWarn())
        assertEquals("a refusal hooks nothing", 0, context.calls(WATCHED_HIDE))
    }

    private fun ClassDef.without(drop: (Method) -> Boolean) = ImmutableClassDef(
        type, accessFlags, superclass, interfaces, sourceFile, annotations, fields, methods.filterNot(drop),
    )

    private fun firstBuild(): List<ClassDef> = first ?: watchedClasses(Fixtures.files { it.extension == "apks" }.first()).also { first = it }

    /**
     * The classes the finders read on [bundle]: those the tray order finders read, the tray's
     * controller, the story viewer and the classes above it, and the extension's own.
     */
    private fun watchedClasses(bundle: File): List<ClassDef> {
        val tray = StoryTrayOrderHookTest().trayClasses(bundle)
        val holders = FixtureDex.classesLoading(bundle, WATCHED_TRAY_REFRESH) + FixtureDex.classesLoading(bundle, WATCHED_VIEWER_SELECTED)
        val above = mutableListOf<ClassDef>()
        var at = (holders + tray).firstOrNull { it.type == STORY_VIEWER }?.superclass
        while (at != null && at.startsWith("L") && !at.startsWith("Landroid") && !at.startsWith("Ljava")) {
            val classDef = FixtureDex.classes(bundle, setOf(at))[at] ?: break
            above += classDef
            at = classDef.superclass
        }
        return (tray + FixtureDex.withStringPools(bundle, holders + above) + ExtensionDex.classDef(WATCHED_STORIES))
            .map { ImmutableClassDef.of(it) }.distinctBy { it.type }
    }

    /** Calls in Instagram's own classes (the extension's are left out). */
    private fun BytecodePatchContext.calls(reference: String): Int {
        var count = 0
        classDefForEach { classDef ->
            if (!classDef.type.startsWith("Lapp/hushgram/")) classDef.methods.forEach { method -> count += method.code().count { it.referenceText() == reference } }
        }
        return count
    }

    private fun shape(code: List<Instruction>) = code.filter { it.opcode != Opcode.NOP }.map {
        (if (it.opcode == Opcode.GOTO_16 || it.opcode == Opcode.GOTO_32) Opcode.GOTO else it.opcode) to it.referenceText()
    }

    private fun FiveRegisterInstruction.registers(): List<Int> =
        listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)

    private fun Method.descriptor() = "$name(${parameterTypes.joinToString("")})$returnType"

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.referenceText(): String? = when (val reference = (this as? ReferenceInstruction)?.reference) {
        is StringReference -> reference.string
        else -> reference?.toString()
    }

    private companion object {
        const val LIST = "Ljava/util/List;"
        const val SESSION = "Lcom/instagram/common/session/UserSession;"

        /** The first bundle's classes, read once for the refusal cases. */
        var first: List<ClassDef>? = null
    }
}
