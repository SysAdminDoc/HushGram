/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.resignedtrust

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #1191: the Spotify sign-ins that ask whether the Spotify app is installed, the Notes music link
 * among them, hand that answer to the extension right after reading it, on every declared build,
 * and nothing else in them changes.
 */
class SpotifyAppLoginHookTest {
    private val extensionClass = "Lapp/hushgram/extension/instagram/misc/SpotifyAppLogin;"

    @Test
    fun theAnswerIsInTheExtension() {
        val declared = ExtensionDex.classDef(extensionClass).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$SPOTIFY_APP_INSTALLED is not in the extension: $declared", SPOTIFY_APP_INSTALLED in declared)
    }

    @Test
    fun eachDeclaredBundleAsksTheExtension() {
        var checked = 0
        for (version in AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                hooks(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    @Test
    fun eachOtherBuildAsksTheExtension() {
        for (base in Fixtures.otherBuilds()) hooks(base, base.parentFile.name)
    }

    private fun Method.code(): List<Instruction> = implementation!!.instructions.toList()

    private fun hooks(bundle: File, label: String) {
        val kept = FixtureDex.withStringPools(bundle, FixtureDex.classesCreating(bundle, setOf(SPOTIFY_AUTH_REQUEST)))
            .map { ImmutableClassDef.of(it) }
        val context = PatchContexts.of(kept.distinctBy { it.type })
        val found = context.spotifyAppLogins()
        val names = found.map { "${it.definingClass}->${it.name}" }

        // The Notes music link and Meta's third party sign-in helper, each asking about Spotify.
        assertEquals("$label: $names", 2, found.size)
        assertEquals("$label: one opens Notes' sign-in page $names", 1, found.count { it.opensSpotifyWebAuth() })
        for (each in found) {
            val method = context.mutableClassDefBy(each.definingClass).methods.single { it.toString() == each.toString() }
            val what = "$label ${method.definingClass}->${method.name}"
            assertTrue("$what: asks about the Spotify app", context.loadsString(method, "com.spotify.music"))

            val stock = method.code()
            val at = method.appInstalledChecks().single()
            val call = stock[at] as FiveRegisterInstruction
            val result = (stock[at + 1] as OneRegisterInstruction).registerA

            method.askExtensionWhetherSpotifyIsInstalled()
            val patched = method.code()
            assertEquals("$what: two instructions added", stock.size + 2, patched.size)
            assertEquals("$what: the check is kept", stock[at].opcode, patched[at].opcode)
            assertEquals("$what: its answer is read", Opcode.MOVE_RESULT, patched[at + 1].opcode)
            val hook = patched[at + 2] as FiveRegisterInstruction
            assertEquals("$what: the extension", SPOTIFY_APP_INSTALLED, (hook as ReferenceInstruction).reference.toString())
            assertEquals("$what: PackageManager and answer", listOf(2, call.registerC, result),
                listOf(hook.registerCount, hook.registerC, hook.registerD))
            assertEquals("$what: read back", Opcode.MOVE_RESULT, patched[at + 3].opcode)
            assertEquals("$what: into the answer's register", result, (patched[at + 3] as OneRegisterInstruction).registerA)
            for (index in stock.indices) {
                val moved = if (index < at + 2) index else index + 2
                assertEquals("$what: instruction $index", stock[index].opcode, patched[moved].opcode)
            }
        }
    }

    // -- Shapes a later build could give the sign-in ---------------------------------------------

    private val check = "LX/0Chk;->A0e(Landroid/content/pm/PackageManager;Ljava/lang/String;Z)Z"

    private fun signIn(registers: Int, body: String): MutableMethod = MutableMethod(
        ImmutableMethod(
            "Lfixture/SpotifyFlow;", "open", emptyList(), "V",
            AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null,
            ImmutableMethodImplementation(registers, emptyList(), null, null),
        ),
    ).apply { addInstructionsWithLabels(0, body) }

    @Test
    fun `a check over a register range hands on its first register`() {
        val method = signIn(24, """
            invoke-static/range { v3 .. v5 }, $check
            move-result v2
            return-void
        """)
        method.askExtensionWhetherSpotifyIsInstalled()
        val hook = method.code()[2] as FiveRegisterInstruction
        assertEquals(listOf(3, 2), listOf(hook.registerC, hook.registerD))
        assertThrows(PatchException::class.java) {
            signIn(24, """
                invoke-static/range { v16 .. v18 }, $check
                move-result v2
                return-void
            """).askExtensionWhetherSpotifyIsInstalled()
        }
    }

    @Test
    fun `an answer read over the PackageManager or not read at once stops the patch`() {
        // Over the package name is fine: the name isn't handed on.
        val method = signIn(8, """
            invoke-static { v4, v3, v2 }, $check
            move-result v3
            return-void
        """)
        method.askExtensionWhetherSpotifyIsInstalled()
        val hook = method.code()[2] as FiveRegisterInstruction
        assertEquals(listOf(4, 3), listOf(hook.registerC, hook.registerD))
        assertThrows(PatchException::class.java) {
            signIn(8, """
                invoke-static { v4, v3, v2 }, $check
                move-result v4
                return-void
            """).askExtensionWhetherSpotifyIsInstalled()
        }
        assertThrows(PatchException::class.java) {
            signIn(8, """
                invoke-static { v4, v3, v2 }, $check
                const/4 v0, 0x0
                return-void
            """).askExtensionWhetherSpotifyIsInstalled()
        }
    }

    @Test
    fun `a jump to the hook's place or a second check stops the patch`() {
        assertThrows(PatchException::class.java) {
            signIn(8, """
                if-eqz v0, :after
                invoke-static { v4, v3, v2 }, $check
                move-result v5
                :after
                return-void
            """).askExtensionWhetherSpotifyIsInstalled()
        }
        assertThrows(PatchException::class.java) {
            signIn(8, """
                invoke-static { v4, v3, v2 }, $check
                move-result v5
                invoke-static { v4, v3, v2 }, $check
                move-result v5
                return-void
            """).askExtensionWhetherSpotifyIsInstalled()
        }
    }
}
