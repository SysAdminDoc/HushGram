/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.postpriority

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.reels.partnership.isStaticStub
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Post priority (#1279) hands each page of Home's feed items to PostPriority.order right before Home's
 * feed response parser keeps the list, and the loop filling the list leaves through the hook.
 */
class PostPriorityHookTest {
    private val anchor = "pull_to_refresh_window_ms"

    @Test
    fun theHookAndTheStubsAreInTheExtension() {
        val methods = ExtensionDex.classDef(POST_PRIORITY).methods
        val hook = methods.single { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == POST_PRIORITY_ORDER.substringAfter("->") }
        assertTrue("the hook isn't public and static", AccessFlags.PUBLIC.isSet(hook.accessFlags) && AccessFlags.STATIC.isSet(hook.accessFlags))
        assertEquals("the hook is overloaded", 1, methods.count { it.name == hook.name })
        for ((name, returns) in POST_STUBS) {
            assertTrue("no static $name(Object)$returns", methods.any { it.isStaticStub(name, listOf("Ljava/lang/Object;"), returns) })
        }
    }

    /**
     * On every build of the declared version, the hook goes in right before the store of the
     * feed_items list, on the list's register, and each branch that landed on the store lands on it.
     */
    @Test
    fun eachBuildHandsHomesPageToTheExtension() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
        val others = Fixtures.otherBuilds()
        assertTrue("no fixture of a declared build", bundles.isNotEmpty())
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, others.size)
        var checked = 0
        for (bundle in bundles + others) {
            val where = "${bundle.parentFile.name}/${bundle.name}"
            val classes = mutableListOf<ClassDef>()
            FixtureDex.forEach(bundle) { dex ->
                if (dex.stringSection.none { it == anchor }) return@forEach
                for (classDef in dex.classes) {
                    if (classDef.methods.any { it.holds(anchor) }) classes += ImmutableClassDef.of(classDef)
                }
            }
            PatchContexts.of(classes.distinctBy { it.type })

            val page = findHomePageList("test")
            val before = page.parser.code()
            val kept = before[page.store]
            val field = (kept as ReferenceInstruction).reference as FieldReference
            assertEquals("$where: the store keeps a List", "Ljava/util/List;", field.type)
            assertEquals("$where: the store keeps the list's register", page.register, (kept as TwoRegisterInstruction).registerA)
            val made = before.subList(0, page.store).indexOfLast {
                it.opcode == Opcode.NEW_INSTANCE && (it as OneRegisterInstruction).registerA == page.register
            }
            assertEquals("$where: the list is an ArrayList", "Ljava/util/ArrayList;", ((before[made] as ReferenceInstruction).reference as TypeReference).type)
            val landings = before.indices.filter { it < page.store && before[it].isBranch() && target(before, it) == page.store }
            assertTrue("$where: the loop filling the list leaves onto the store", landings.isNotEmpty())

            page.write()

            val after = page.parser.code()
            assertEquals("$where: three instructions in", before.size + 3, after.size)
            val hook = after[page.store]
            assertEquals("$where: the hook", Opcode.INVOKE_STATIC_RANGE, hook.opcode)
            assertEquals("$where: the hook calls order", POST_PRIORITY_ORDER, ((hook as ReferenceInstruction).reference as MethodReference).toString())
            assertEquals("$where: the hook takes the list", page.register, (hook as RegisterRangeInstruction).startRegister)
            assertEquals("$where: the hook takes the list alone", 1, hook.registerCount)
            val answer = after[page.store + 1]
            assertEquals("$where: the answer", Opcode.MOVE_RESULT_OBJECT, answer.opcode)
            assertEquals("$where: the answer replaces the list", page.register, (answer as OneRegisterInstruction).registerA)
            val cast = after[page.store + 2]
            assertEquals("$where: the cast", Opcode.CHECK_CAST, cast.opcode)
            assertEquals("$where: the cast", "Ljava/util/ArrayList;", ((cast as ReferenceInstruction).reference as TypeReference).type)
            val store = after[page.store + 3]
            assertEquals("$where: the store follows", Opcode.IPUT_OBJECT, store.opcode)
            assertEquals("$where: the same field", field.toString(), ((store as ReferenceInstruction).reference as FieldReference).toString())
            for (at in landings) assertEquals("$where: the branch at $at lands on the hook", page.store, target(after, at))
            checked++
        }
        assertEquals("every build was checked", bundles.size + others.size, checked)
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    private fun Method.holds(string: String): Boolean =
        code().any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == string }

    private fun Instruction.isBranch(): Boolean =
        this is OffsetInstruction && opcode != Opcode.PACKED_SWITCH && opcode != Opcode.SPARSE_SWITCH && opcode != Opcode.FILL_ARRAY_DATA

    /** The index of the instruction the branch at [at] lands on. */
    private fun target(code: List<Instruction>, at: Int): Int {
        val address = IntArray(code.size + 1)
        code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
        return address.indexOf(address[at] + (code[at] as OffsetInstruction).codeOffset)
    }
}
