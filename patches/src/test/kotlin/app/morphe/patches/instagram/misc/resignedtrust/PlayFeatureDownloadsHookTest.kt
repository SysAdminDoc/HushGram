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
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #876: Play Core's split install service builder asks the extension, not PackageManager, whether
 * the Play Store is there and turned on, on every declared build, and nothing else in it changes.
 */
class PlayFeatureDownloadsHookTest {
    private val extensionClass = "Lapp/hushgram/extension/instagram/misc/PlayFeatureDownloads;"

    @Test
    fun theCheckIsInTheExtension() {
        val declared = ExtensionDex.classDef(extensionClass).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$PLAY_STORE_INFO is not in the extension: $declared", PLAY_STORE_INFO in declared)
    }

    @Test
    fun eachDeclaredBundleAsksTheExtension() {
        var checked = 0
        for (version in AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                routes(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    @Test
    fun eachOtherBuildAsksTheExtension() {
        for (base in Fixtures.otherBuilds()) routes(base, base.parentFile.name)
    }

    private fun Method.code(): List<Instruction> = implementation!!.instructions.toList()

    private fun routes(bundle: File, label: String) {
        val kept = FixtureDex.withStringPools(bundle, FixtureDex.classesLoadingAny(bundle, setOf(SPLIT_INSTALL_BIND, PLAY_STORE_UNSIGNED)))
            .map { ImmutableClassDef.of(it) }
        val context = PatchContexts.of(kept.distinctBy { it.type })
        val found = context.splitInstallServiceBuilder()
        val builder = context.mutableClassDefBy(found.definingClass).methods.single { it.toString() == found.toString() }
        val what = "$label ${builder.definingClass}->${builder.name}"

        // The builder it found checks the Play Store: it names it, and reads whether it's turned on
        // right after the lookup, which is the answer the extension changes.
        assertTrue("$what: names the Play Store", with(context) { loadsString(builder, "com.android.vending") })
        val stock = builder.code()
        val at = builder.applicationInfoCalls().single()
        assertTrue("$what: reads enabled off the answer", stock.subList(at + 1, minOf(stock.size, at + 4)).any {
            it.opcode == Opcode.IGET_BOOLEAN && (it as ReferenceInstruction).reference.toString() ==
                "Landroid/content/pm/ApplicationInfo;->enabled:Z"
        })
        val registers = (stock[at] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD, it.registerE) }

        builder.checkPlayStoreThroughExtension()
        val patched = builder.code()
        assertEquals("$what: nothing added or taken away", stock.size, patched.size)
        assertEquals("$what: the check", Opcode.INVOKE_STATIC, patched[at].opcode)
        assertEquals("$what: the extension", PLAY_STORE_INFO, (patched[at] as ReferenceInstruction).reference.toString())
        val call = patched[at] as FiveRegisterInstruction
        assertEquals("$what: same registers, PackageManager first", registers, listOf(call.registerC, call.registerD, call.registerE))
        assertEquals("$what: the answer is read as before", Opcode.MOVE_RESULT_OBJECT, patched[at + 1].opcode)
        assertTrue("$what: no PackageManager check left", builder.applicationInfoCalls().isEmpty())
        for (index in stock.indices) {
            if (index != at) assertEquals("$what: instruction $index", stock[index].opcode, patched[index].opcode)
        }
    }

    // -- Shapes a later build could give the builder ---------------------------------------------

    private fun builder(registers: Int, body: String): MutableMethod = MutableMethod(
        ImmutableMethod(
            "Lfixture/SplitInstallProvider;", "get", emptyList(), "Ljava/lang/Object;",
            AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null,
            ImmutableMethodImplementation(registers, emptyList(), null, null),
        ),
    ).apply { addInstructionsWithLabels(0, body) }

    @Test
    fun `a check over a register range keeps its range`() {
        val method = builder(24, """
            invoke-virtual/range { v18 .. v20 }, $GET_APPLICATION_INFO
            move-result-object v0
            return-object v0
        """)
        method.checkPlayStoreThroughExtension()
        val call = method.code()[0] as RegisterRangeInstruction
        assertEquals(Opcode.INVOKE_STATIC_RANGE, call.opcode)
        assertEquals(18, call.startRegister)
        assertEquals(3, call.registerCount)
        assertEquals(PLAY_STORE_INFO, (call as ReferenceInstruction).reference.toString())
    }

    @Test
    fun `no check or a second one stops the patch`() {
        assertThrows(PatchException::class.java) {
            builder(4, """
                const/4 v0, 0x0
                return-object v0
            """).checkPlayStoreThroughExtension()
        }
        assertThrows(PatchException::class.java) {
            builder(4, """
                invoke-virtual { v0, v1, v2 }, $GET_APPLICATION_INFO
                invoke-virtual { v0, v1, v2 }, $GET_APPLICATION_INFO
                const/4 v0, 0x0
                return-object v0
            """).checkPlayStoreThroughExtension()
        }
    }
}
