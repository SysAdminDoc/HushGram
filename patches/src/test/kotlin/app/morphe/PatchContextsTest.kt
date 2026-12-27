/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.PatcherContext
import app.morphe.patches.instagram.FixtureCache
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.File

/**
 * An area's test classes share one JVM, so each class's patch run ends with the class: what its
 * fingerprints last matched, the patcher's current run with the class pool behind it, and what it
 * kept of the builds it read. Otherwise every class leaves the last build it patched in the heap for
 * the classes after it.
 */
class PatchContextsTest {
    /** Calls from the class keep its run, what it matched and what it read; the first call from another class ends all three. */
    @Test
    fun theNextTestClassEndsTheLastClassRun() {
        val probe = Fingerprint(definingClass = PROBE, name = "run", returnType = "V")
        PatchContexts.of(listOf(probeClass()))
        val match = probe.match()
        val cache = FixtureCache<String>()
        val build = File("fixture-build.apk")
        cache.get(build) { "first read" }

        PatchContexts.enterTestClass(PatchContextsTest::class.java.name)
        assertSame("what this class matched, after its own later call", match, held(probe))
        assertNotNull("its run, after its own later call", currentRun())
        assertEquals("what it read, after its own later call", "first read", cache.get(build) { "read again" })

        PatchContexts.enterTestClass("fixture.NextTest")
        assertNull("what the last class matched, once the next class calls", held(probe))
        assertNull("the last class's run, once the next class calls", currentRun())
        assertEquals("what the last class read, once the next class calls", "read again", cache.get(build) { "read again" })
    }

    /** The class is the test JUnit called, through a lambda or a helper too, and none on a thread JUnit didn't start. */
    @Test
    fun theCallingClassIsTheTestJUnitRuns() {
        val test = PatchContextsTest::class.java.name
        val ask: () -> String? = { PatchContexts.callingTestClass() }
        assertEquals("from the test", test, PatchContexts.callingTestClass())
        assertEquals("from a lambda of the test", test, ask())
        assertEquals("through a helper object", test, Asker.ask())

        var fromThread: String? = "not asked"
        Thread { fromThread = PatchContexts.callingTestClass() }.apply { start(); join() }
        assertNull("from a thread JUnit didn't start", fromThread)
    }

    private fun probeClass(): ClassDef {
        val run = ImmutableMethod(
            PROBE, "run", emptyList(), "V", AccessFlags.PUBLIC.value, null, null,
            ImmutableMethodImplementation(1, listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)), null, null),
        )
        return ImmutableClassDef(PROBE, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", emptyList(), null, null, emptyList(), listOf(run))
    }

    /** What [fingerprint] holds as its last match, read without matching again. Pinned to morphe-patcher 2.9.1's field. */
    private fun held(fingerprint: Fingerprint): Any? =
        Fingerprint::class.java.getDeclaredField("_matchOrNull").apply { isAccessible = true }.get(fingerprint)

    private fun currentRun(): Any? = PatcherContext::class.java.getDeclaredField("current").apply { isAccessible = true }.get(null)

    private companion object {
        const val PROBE = "Lfixture/Probe;"
    }
}

/** A helper outside the test class, as a patch or fixture reader is. */
private object Asker {
    fun ask(): String? = PatchContexts.callingTestClass()
}
