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
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hide the tab bar with one tab left: both of the main activity's methods that take its tab bar's
 * visibility hand it to the extension first thing, so screens and Instagram's own layout pass both get
 * GONE for the bar while one tab is left.
 */
class LoneTabBarHookTest {
    private val extensionType = BAR_VISIBILITY.substringBefore("->")

    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(extensionType).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$BAR_VISIBILITY is not in the extension: $declared", BAR_VISIBILITY.substringAfter("->") in declared)
    }

    /** A build without the main activity refuses under the patch's name before anything changes. */
    @Test
    fun aBuildWithoutTheActivityRefuses() {
        PatchContexts.of(listOf(ExtensionDex.classDef(extensionType)))
        val refused = assertThrows(PatchException::class.java) { findLoneTabBar() }
        assertTrue(refused.message, refused.message!!.startsWith("Hide the Reels tab: $MAIN_ACTIVITY isn't in the app"))
    }

    /**
     * In the declared build and the other ABIs the activity has one method screens show and hide the bar
     * through, it hands its int to one layout method of its own, and both take the hook first, with
     * every jump and the rest of their code where it was.
     */
    @Test
    fun everyBuildHandsTheBarsVisibilityToTheExtension() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("the declared build and the others", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val name = bundle.parentFile?.name ?: bundle.name
            val activity = FixtureDex.classes(bundle, setOf(MAIN_ACTIVITY)).values.single()
            val faces = FixtureDex.classes(bundle, activity.interfaces.toSet()).values
            val context = PatchContexts.of(listOf(activity) + faces + ExtensionDex.classDef(extensionType))

            val hooks = findLoneTabBar()
            assertEquals("$name: shown", listOf("I"), hooks.shown.parameters())
            assertEquals("$name: laid out", listOf("I", "I"), hooks.laidOut.parameters())
            assertNotEquals("$name: two methods", hooks.shown.name, hooks.laidOut.name)
            val handsOn = hooks.shown.code().count { instruction ->
                val called = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                instruction.opcode == Opcode.INVOKE_DIRECT && called?.name == hooks.laidOut.name &&
                    (instruction as FiveRegisterInstruction).registerD == hooks.shown.parameterRegisterNumber(0)
            }
            assertEquals("$name: shown hands its int to the layout once", 1, handsOn)
            // What the contract rule picks the layout method by: the activity's one instance (II)V method reading it.
            val readers = activity.methods.filter { method ->
                !AccessFlags.STATIC.isSet(method.accessFlags) && method.parameters() == listOf("I", "I") &&
                    method.code().any { (it as? WideLiteralInstruction)?.wideLiteral == LAYOUT_FLAG }
            }
            assertEquals("$name: the layout reads ${LAYOUT_FLAG.toString(16)}", listOf(hooks.laidOut.name), readers.map { it.name })
            val stock = listOf(hooks.shown, hooks.laidOut).map { it to (it.code().map { code -> code.describe() } to it.jumpTargets()) }

            hideLoneTabBar(hooks)

            for ((method, kept) in stock) {
                val (code, targets) = kept
                val patched = context.mutableClassDefBy(MAIN_ACTIVITY).methods.single {
                    it.name == method.name && it.parameters() == method.parameters()
                }
                val register = method.parameterRegisterNumber(0)
                val now = patched.implementation!!.instructions.toList()
                assertEquals("$name: ${method.name} asks first", Opcode.INVOKE_STATIC_RANGE, now[0].opcode)
                assertEquals("$name: ${method.name} asks the extension", BAR_VISIBILITY, (now[0] as ReferenceInstruction).reference.toString())
                assertEquals(
                    "$name: ${method.name} hands over its visibility", listOf(register, 1),
                    (now[0] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) },
                )
                assertEquals("$name: ${method.name} keeps the answer", Opcode.MOVE_RESULT, now[1].opcode)
                assertEquals("$name: ${method.name} in the same register", register, (now[1] as OneRegisterInstruction).registerA)
                assertEquals("$name: ${method.name}'s own code", code, now.drop(2).map { it.describe() })
                assertEquals(
                    "$name: ${method.name}'s jumps keep their places",
                    targets.map { it + 2 }.toSet(), ImmutableMethod.of(patched).jumpTargets(),
                )
            }
        }
    }

    @Test
    fun theContractsNameEachHook() {
        val lines = ContractRules.readLines().map { it.trim() }
        val rules = listOf("start-call", "once-call").flatMap { kind ->
            listOf(
                "$kind $BAR_VISIBILITY in instance (I)V calling instance $MAIN_ACTIVITY->*(II)V class-holding InstagramMainActivity.createTabButtons",
                "$kind $BAR_VISIBILITY in instance (II)V holding const:0x810b9d0007426f",
            )
        }
        for (rule in rules) assertTrue("no rule: $rule", rule in lines)
    }

    private companion object {
        /** The mobile config the layout method reads, which its contract rule names. */
        const val LAYOUT_FLAG = 0x810b9d0007426fL
    }

    private fun Method.parameters(): List<String> = parameterTypes.map(CharSequence::toString)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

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
