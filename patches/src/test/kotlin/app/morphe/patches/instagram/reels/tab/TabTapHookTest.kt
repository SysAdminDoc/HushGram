/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tab

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.ContractRules
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Favorites on the Reels tab (#643): the tab bar button's click handler, where a tap switches tabs
 * without the tab host's switch, hands its tab to the extension as soon as it reads it, and once it
 * knows whether that tab shows asks the extension whether the tap stops there, going to its end on yes.
 */
class TabTapHookTest {
    private val extensionType = TAB_TAPPED.substringBefore("->")

    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(extensionType).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(TAB_TAPPED, TAB_TAP_STOPS)) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    /** A build without the tab button refuses under the patch's name before anything changes. */
    @Test
    fun aBuildWithoutTheTabButtonRefuses() {
        PatchContexts.of(listOf(ExtensionDex.classDef(extensionType)))
        val refused = assertThrows(PatchException::class.java) { findTabTap("Lfixture/Tab;") }
        assertTrue(
            refused.message,
            refused.message!!.startsWith("Hide the Reels tab: expected one click listener loading \"$TAB_CLICK\", found 0"),
        )
    }

    /**
     * In the declared build and the other ABIs the button's onClick reads its tab once, asks right away
     * whether it shows, and calls its own handler for a tap on the tab showing once. Both hooks go in
     * there, with the rest of its code and every jump where they were, and the stop goes to its end.
     */
    @Test
    fun everyBuildHandsATapsTabToTheExtension() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("the declared build and the others", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val name = bundle.parentFile?.name ?: bundle.name
            // More than one enum loads the module name on some builds: the tabs are the one setting up REELS.
            val tabs = FixtureDex.classesHolding(bundle, REELS_MODULE).filter { it.superclass == "Ljava/lang/Enum;" }
                .single { enum -> enum.methods.any { m -> m.name == "<clinit>" && m.code().any { it.string() == REELS } } }
            val buttons = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, TAB_CLICK))
            val context = PatchContexts.of((buttons + tabs + ExtensionDex.classDef(extensionType)).distinctBy { it.type })

            val hooks = findTabTap(tabs.type)
            val stock = hooks.click.code()
            val read = stock[hooks.read]
            assertEquals("$name: the tab is read", Opcode.IGET_OBJECT, read.opcode)
            assertEquals("$name: from the button's tab field", tabs.type, ((read as ReferenceInstruction).reference as FieldReference).type)
            val check = stock[hooks.read + 1] as FiveRegisterInstruction
            assertEquals("$name: the check is handed the tab", hooks.tab, check.registerD)
            val reselect = stock[hooks.done - 1]
            assertEquals(
                "$name: the stop goes past the handler for a tap on the tab showing",
                listOf("Landroidx/fragment/app/Fragment;"),
                ((reselect as ReferenceInstruction).reference as MethodReference).parameterTypes.map(CharSequence::toString),
            )
            val stockCode = stock.map { it.describe() }
            val stockTargets = hooks.click.jumpTargets()

            hookTabTap(hooks, tabs.type)

            val patched = context.mutableClassDefBy(hooks.click.definingClass).methods.single {
                it.name == "onClick" && it.parameterTypes.map(CharSequence::toString) == listOf("Landroid/view/View;")
            }
            val now = patched.implementation!!.instructions.toList()
            val at = hooks.read
            assertEquals("$name: the tab is asked about first", Opcode.INVOKE_STATIC_RANGE, now[at + 1].opcode)
            assertEquals("$name: through tapped", TAB_TAPPED, (now[at + 1] as ReferenceInstruction).reference.toString())
            assertEquals(
                "$name: handing over the tab", listOf(hooks.tab, 1),
                (now[at + 1] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) },
            )
            assertEquals("$name: the answer takes the tab's place", Opcode.MOVE_RESULT_OBJECT, now[at + 2].opcode)
            assertEquals("$name: in the tab's register", hooks.tab, (now[at + 2] as OneRegisterInstruction).registerA)
            assertEquals("$name: cast back to a tab", Opcode.CHECK_CAST, now[at + 3].opcode)
            assertEquals("$name: to the tab enum", tabs.type, (now[at + 3] as ReferenceInstruction).reference.toString())

            assertEquals("$name: the button's tab is read again", Opcode.IGET_OBJECT, now[at + 6].opcode)
            assertEquals(
                "$name: from the button into a free local", listOf(hooks.scratch, hooks.owner),
                (now[at + 6] as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) },
            )
            assertEquals("$name: then the stop is asked", TAB_TAP_STOPS, (now[at + 7] as ReferenceInstruction).reference.toString())
            assertEquals(
                "$name: with the tab and whether it shows", listOf(hooks.scratch, hooks.showing),
                (now[at + 7] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD) },
            )
            assertEquals("$name: the answer is kept", Opcode.MOVE_RESULT, now[at + 8].opcode)
            assertEquals("$name: and branched on", Opcode.IF_NEZ, now[at + 9].opcode)
            assertEquals(
                "$name: yes goes to the handler's end", hooks.done + 7,
                (patched.implementation!!.instructions[at + 9] as BuilderOffsetInstruction).target.location.index,
            )
            val ownCode = now.filterIndexed { index, _ -> index !in (at + 1)..(at + 3) && index !in (at + 6)..(at + 9) }
            assertEquals("$name: onClick's own code", stockCode, ownCode.map { it.describe() })
            val moved = stockTargets.map { target ->
                when {
                    target <= at -> target
                    target <= at + 2 -> target + 3
                    else -> target + 7
                }
            }.toSet() + (hooks.done + 7)
            assertEquals("$name: onClick's jumps keep their places", moved, ImmutableMethod.of(patched).jumpTargets())
        }
    }

    @Test
    fun theContractsNameEachHook() {
        val lines = ContractRules.readLines().map { it.trim() }
        val rules = listOf(TAB_TAPPED, TAB_TAP_STOPS).map { hook ->
            "once-call $hook in instance (Landroid/view/View;)V holding $TAB_CLICK"
        }
        for (rule in rules) assertTrue("no rule: $rule", rule in lines)
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.string(): String? = ((this as? ReferenceInstruction)?.reference as? StringReference)?.string

    /** The instruction without its branch offset, a widened goto reading as a goto. */
    private fun Instruction.describe(): String = buildString {
        val kind = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode
        append("$kind")
        if (this@describe is OneRegisterInstruction) append(" v$registerA")
        if (this@describe is TwoRegisterInstruction) append(" v$registerB")
        if (this@describe is FiveRegisterInstruction) append(" {$registerCount: v$registerC v$registerD v$registerE v$registerF v$registerG}")
        if (this@describe is RegisterRangeInstruction) append(" {v$startRegister..${startRegister + registerCount}}")
        (this@describe as? ReferenceInstruction)?.reference?.let { append(" $it") }
    }
}
