/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.glass

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.reels.fastplay.LOCK_TOAST
import app.morphe.patches.instagram.reels.fastplay.findLockToasts
import app.morphe.patches.instagram.reels.fastplay.hideLockToasts
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction3rc
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Instagram's messages too (#1084): every Toast.makeText, show() and cancel() call in Instagram goes
 * to BarToast's stand-in, in place and on the same registers. A toast class's own super.show() and
 * the extension's real calls stay.
 */
class InstagramToastsHookTest {
    @Test
    fun theStandInsAreInTheExtension() {
        val declared = ExtensionDex.classDef(BAR_TOAST).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (standIn in TOAST_STAND_INS.values) {
            assertTrue("$standIn is not in the extension: $declared", standIn.substringAfter("->") in declared)
        }
    }

    @Test
    fun everyToastCallIsSwappedInPlace() {
        val context = PatchContexts.of(listOf(screen(), igToast(), extension()))
        assertEquals("both makeTexts, two shows and a cancel", 5, context.routeInstagramToasts())

        val moved = context.mutableClassDefBy(SCREEN).methods.single().implementation!!.instructions.toList()
        assertEquals(
            listOf(
                TOAST_STAND_INS.getValue(MAKE_TEXT), TOAST_STAND_INS.getValue(SHOW_TOAST), TOAST_STAND_INS.getValue(CANCEL_TOAST),
                TOAST_STAND_INS.getValue(MAKE_TEXT_ID), TOAST_STAND_INS.getValue(SHOW_TOAST),
            ),
            moved.calls(),
        )
        assertEquals("nothing moved", screen().methods.single().implementation!!.instructions.map { it.codeUnits }, moved.map { it.codeUnits })
        assertEquals(Opcode.INVOKE_STATIC, moved[0].opcode)
        assertEquals(listOf(0, 1, 2), moved[0].registers())
        assertEquals("the toast's answer is still read", Opcode.MOVE_RESULT_OBJECT, moved[1].opcode)
        assertEquals("the toast comes first", Opcode.INVOKE_STATIC to listOf(3), moved[2].opcode to moved[2].registers())
        assertEquals(Opcode.INVOKE_STATIC to listOf(3), moved[3].opcode to moved[3].registers())
        assertEquals(Opcode.INVOKE_STATIC_RANGE to listOf(16, 17, 18), moved[4].opcode to moved[4].registers())
        assertEquals(Opcode.INVOKE_STATIC_RANGE to listOf(16), moved[6].opcode to moved[6].registers())

        val own = context.mutableClassDefBy(IG_TOAST).methods.single().implementation!!.instructions.toList()
        assertEquals("the toast's own super.show() stays", Opcode.INVOKE_SUPER to listOf(SHOW_TOAST), own[0].opcode to own.calls())
        val extension = context.mutableClassDefBy(EXTENSION).methods.single().implementation!!.instructions.toList()
        assertEquals("the extension's real show stays", listOf(SHOW_TOAST), extension.calls())
    }

    @Test
    fun noShowToSwapFailsThePatch() {
        val context = PatchContexts.of(listOf(igToast(), extension()))
        val refusal = assertThrows(PatchException::class.java) { context.routeInstagramToasts() }
        assertTrue(refusal.message, refusal.message.orEmpty().contains("found no Toast.show call"))
    }

    /**
     * In each declared build: every toast call outside a toast's own super.show() is swapped, after
     * Hide the 2x popup has handed its speed lock messages to its own hook, which keeps them.
     */
    @Test
    fun eachDeclaredBuildSwapsEveryToastCall() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: File, label: String) {
        val callers = FixtureDex.methodsWhere(bundle, { dex -> dex.stringSection.any { it == TOAST } }) { it.toastCalls().isNotEmpty() }
        val calls = callers.flatMap { method -> method.toastCalls().map { method.implementation!!.instructions.toList()[it].reference() } }
        for (kind in TOAST_STAND_INS.keys) assertTrue("$label: Instagram calls $kind", kind in calls)
        // Instagram's own toast class shows itself through super.show(), which stays.
        val ownShows = FixtureDex.methodsWhere(bundle, { dex -> dex.stringSection.any { it == TOAST } }) { method ->
            method.implementation?.instructions?.any { it.isSuperShow() } == true
        }
        assertTrue("$label: Instagram has its own toast class", ownShows.isNotEmpty())
        val types = callers.map { it.definingClass }.toSet() + ownShows.map { it.definingClass }
        val context = PatchContexts.of(FixtureDex.classes(bundle, types).values.toList())
        val lock = context.findLockToasts()
        context.hideLockToasts(lock)
        assertEquals("$label: every call but the speed lock's shows is swapped", calls.size - lock.size, context.routeInstagramToasts())
        var supers = 0
        var lockShows = 0
        for (type in types) {
            for (method in context.mutableClassDefBy(type).methods) {
                assertEquals("$label: $type->${method.name} still calls a toast", emptyList<Int>(), method.toastCalls())
                val code = method.implementation?.instructions.orEmpty()
                supers += code.count { it.isSuperShow() }
                lockShows += code.count { it.reference() == LOCK_TOAST }
            }
        }
        assertEquals("$label: the speed lock messages stay with their hook", lock.size, lockShows)
        val asBuilt = ownShows.sumOf { method -> method.implementation!!.instructions.count { it.isSuperShow() } }
        assertEquals("$label: Instagram's toast still shows itself through super.show()", asBuilt, supers)
    }

    private fun Instruction.reference(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Instruction.isSuperShow() = opcode == Opcode.INVOKE_SUPER && reference() == SHOW_TOAST

    private fun List<Instruction>.calls() = mapNotNull { it.reference()?.takeIf { ref -> "->" in ref && "(" in ref } }

    private fun Instruction.registers(): List<Int> = when (this) {
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        else -> emptyList()
    }

    private companion object {
        const val SCREEN = "Lfixture/Screen;"
        const val IG_TOAST = "Lfixture/IgToast;"
        const val EXTENSION = "Lapp/hushgram/extension/instagram/misc/BarToast;"

        fun reference(call: String): ImmutableMethodReference {
            val owner = call.substringBefore("->")
            val name = call.substringAfter("->").substringBefore("(")
            val parameters = Regex("\\[*(?:L[^;]+;|[ZBSCIJFD])").findAll(call.substringAfter("(").substringBefore(")")).map { it.value }.toList()
            return ImmutableMethodReference(owner, name, parameters, call.substringAfter(")"))
        }

        fun call(opcode: Opcode, call: String, registers: List<Int>) = ImmutableInstruction35c(
            opcode, registers.size, registers.getOrElse(0) { 0 }, registers.getOrElse(1) { 0 }, registers.getOrElse(2) { 0 }, 0, 0, reference(call),
        )

        fun method(owner: String, name: String, registers: Int, code: List<Instruction>, static: Boolean = false) = ImmutableMethod(
            owner, name, emptyList(), "V", AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0), null, null,
            ImmutableMethodImplementation(registers, code + ImmutableInstruction10x(Opcode.RETURN_VOID), null, null),
        )

        fun classOf(type: String, superclass: String, method: Method): ClassDef =
            ImmutableClassDef(type, AccessFlags.PUBLIC.value, superclass, null, null, null, null, listOf(method))

        /** A screen making a toast from words and showing and cancelling it, then one from a string id in registers past v15. */
        fun screen() = classOf(
            SCREEN, "Ljava/lang/Object;",
            method(
                SCREEN, "show", 20,
                listOf(
                    call(Opcode.INVOKE_STATIC, MAKE_TEXT, listOf(0, 1, 2)),
                    ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 3),
                    call(Opcode.INVOKE_VIRTUAL, SHOW_TOAST, listOf(3)),
                    call(Opcode.INVOKE_VIRTUAL, CANCEL_TOAST, listOf(3)),
                    ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE, 16, 3, reference(MAKE_TEXT_ID)),
                    ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 16),
                    ImmutableInstruction3rc(Opcode.INVOKE_VIRTUAL_RANGE, 16, 1, reference(SHOW_TOAST)),
                ),
            ),
        )

        /** Instagram's own toast class, whose show() calls Android's through super. */
        fun igToast() = classOf(IG_TOAST, TOAST, method(IG_TOAST, "show", 1, listOf(call(Opcode.INVOKE_SUPER, SHOW_TOAST, listOf(0)))))

        /** The extension's stand-in, which shows the real toast and must keep doing so. */
        fun extension() = classOf(EXTENSION, "Ljava/lang/Object;", method(EXTENSION, "offer", 1, listOf(call(Opcode.INVOKE_VIRTUAL, SHOW_TOAST, listOf(0))), static = true))
    }
}
