/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.presence

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.direct.presence.HideActiveStatusHookTest.Companion.assertStatusHook
import app.morphe.patches.instagram.direct.presence.HideActiveStatusHookTest.Companion.code
import app.morphe.patches.instagram.direct.presence.HideActiveStatusHookTest.Companion.reference
import app.morphe.patches.instagram.direct.presence.HideActiveStatusHookTest.Companion.snapshot
import app.morphe.patches.instagram.direct.seen.NativeVisualSeenTest.Companion.fixtures
import app.morphe.patches.shared.compat.AppCompatibilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The status hook on each of 450's seven builds: the one constructor it lands in, and the proof that
 * only Instagram's presence writer, the class that opens the presence stream, builds a write request.
 */
class NativeActiveStatusTest {
    @Test fun everyBuildSendsItsStatusThroughTheHookAndOnlyThePresenceWriterBuildsTheRequest() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        val checked = mutableListOf<String>()
        for (bundle in bundles) {
            val name = bundle.absolutePath
            val classes = FixtureDex.classes(bundle, setOf(PRESENCE_WRITE_REQUEST, PRESENCE_STATUS))
            assertEquals(name, 2, classes.size)
            val context = PatchContexts.of(classes.values + ExtensionDex.classDef(ACTIVE_STATUS))
            val request = classes.getValue(PRESENCE_WRITE_REQUEST)
            val original = request.methods.single { it.name == "<init>" && it.parameterTypes.map(Any::toString) == PRESENCE_WRITE_PARAMETERS }
            val key = original.toString()
            val before = snapshot(request.methods.filter { it.toString() != key })
            context.sendIdleForActive()
            val methods = context.mutableClassDefBy(PRESENCE_WRITE_REQUEST).methods
            assertStatusHook(methods.single { it.toString() == key }, original.code())
            assertEquals("$name: the request's other methods changed", before, snapshot(methods.filter { it.toString() != key }))
            assertEquals("$name: the status enum changed", snapshot(classes.getValue(PRESENCE_STATUS).methods),
                snapshot(context.mutableClassDefBy(PRESENCE_STATUS).methods))

            val callers = FixtureDex.methodsWhere(bundle, { dex -> dex.methodSection.any { it.toString() == key } }) { method ->
                method.code().any { it.reference() == key }
            }
            assertEquals("$name: inside the request only its empty constructor calls it", listOf("$PRESENCE_WRITE_REQUEST-><init>()V"),
                callers.filter { it.definingClass == PRESENCE_WRITE_REQUEST }.map { it.toString() })
            val writers = callers.filter { it.definingClass != PRESENCE_WRITE_REQUEST }
            assertEquals("$name: the stream's open, update and close each build one", 3, writers.size)
            // Up to 457 the presence writer builds all three. 458 builds one inside a suspend block
            // (07uH.invokeSuspend on 386421780), so any class besides the writer is one.
            val writing = FixtureDex.classes(bundle, writers.map { it.definingClass }.toSet()).values
            val opens = writing.filter { writer ->
                writer.methods.any { method -> method.code().any { it.reference()?.startsWith("$PRESENCE_CLIENT->establishStream(") == true } }
            }
            assertEquals("$name: one presence writer builds the requests and opens the stream: $writers", 1, opens.size)
            for (other in writing.filter { it.type != opens.single().type }) {
                assertTrue("$name: ${other.type} builds a request outside the writer: $writers", writers.filter { it.definingClass == other.type }.all { it.name == "invokeSuspend" })
            }
            checked += name
        }
        for (code in BUILDS) assertTrue("no fixture of build $code among $checked", checked.any { it.contains("-$code") })
    }

    @Test fun dexBackedInstructionReReadsResolveTheSameConstructor() = fixtures { bundle ->
        val context = PatchContexts.of(FixtureDex.classesAsRead(bundle, setOf(PRESENCE_WRITE_REQUEST, PRESENCE_STATUS)).values +
            ExtensionDex.classDef(ACTIVE_STATUS))
        val found = context.findPresenceWrite()
        val original = found.code()
        context.sendIdleForActive()
        assertStatusHook(found, original)
    }

    private companion object {
        const val PRESENCE_CLIENT = "Lcom/instagram/distribgw/client/presence/IgDgwPresenceClientImpl;"
        val BUILDS = listOf(386513489)
    }
}
