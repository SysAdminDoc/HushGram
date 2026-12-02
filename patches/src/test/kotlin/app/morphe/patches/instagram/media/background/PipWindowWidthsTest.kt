/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.media.background

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * After picture in picture (#909): the extension declares the forget stub, and in every build the
 * patch finds the one map Instagram keeps the window's width in and fills the stub to empty it.
 */
class PipWindowWidthsTest {
    @Test
    fun theStubIsInTheExtension() {
        val stub = ExtensionDex.classDef(PIP_WINDOW_WIDTHS).methods.filter { it.name == "forget" }
        assertEquals("one forget", 1, stub.size)
        assertTrue("public static", AccessFlags.PUBLIC.isSet(stub[0].accessFlags) && AccessFlags.STATIC.isSet(stub[0].accessFlags))
        assertEquals("()V", "(${stub[0].parameterTypes.joinToString("")})${stub[0].returnType}")
    }

    @Test
    fun eachBuildEmptiesTheWindowWidths() {
        var checked = 0
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val declared = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
        for (bundle in declared + Fixtures.otherBuilds()) {
            val label = bundle.name
            val readers = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it == "Landroid/view/WindowMetrics;" } }) { method ->
                method.implementation?.instructions?.any { instruction ->
                    val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                    call?.name == "getCurrentWindowMetrics" && call.definingClass == "Landroid/view/WindowManager;"
                } == true
            }
            assertTrue("$label: something reads the window's metrics", readers.isNotEmpty())
            val classes = FixtureDex.classes(bundle, readers.mapTo(HashSet()) { it.definingClass }).values
            val context = PatchContexts.of(classes.toList() + ExtensionDex.classDef(PIP_WINDOW_WIDTHS))

            val map = context.findWindowWidths("test")
            assertEquals("$label: a WeakHashMap", "Ljava/util/WeakHashMap;", map.type)
            val owner = classes.single { it.type == map.definingClass }
            assertTrue("$label: a static field of its class", owner.staticFields.any { it.name == map.name && it.type == map.type })

            context.forgetWindowWidths(map)
            val stub = context.mutableClassDefBy(PIP_WINDOW_WIDTHS).methods.single { it.name == "forget" }
            val code = stub.implementation!!.instructions.filter { it.opcode != Opcode.NOP }
            assertEquals("$label: reads the map", Opcode.SGET_OBJECT, code[0].opcode)
            assertEquals("$label: Instagram's", "$map", "${(code[0] as ReferenceInstruction).reference}")
            assertEquals("$label: skips a missing one", Opcode.IF_EQZ, code[1].opcode)
            assertEquals("$label: and empties it", "Ljava/util/WeakHashMap;->clear()V", "${(code[2] as ReferenceInstruction).reference}")
            assertEquals("$label: then returns", Opcode.RETURN_VOID, code[3].opcode)
            assertEquals("$label: nothing else", 4, code.size)
            checked++
        }
        assertEquals("every build is read", Fixtures.BUILDS, checked)
    }
}
