/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.comments

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hide the comment box on 457's Compose comment sheet (#850): on every 457 build the host handed the
 * screen's Fragment hands its test of the box's state to CommentBox.composerShown, whose answer its
 * own branch reads, and the composable the other host draws the box with asks
 * CommentBox.composerLeftOut first thing and returns on a yes, before it opens its group.
 */
class HideComposedCommentBoxTest {
    @Test
    fun theHooksAreInTheExtension() {
        for (hook in listOf(COMPOSER_SHOWN, COMPOSER_LEFT_OUT)) {
            val type = hook.substringBefore("->")
            val declared = ExtensionDex.classDef(type).methods
                .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
                .map { "$type->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
            assertTrue("$hook is not in the extension: $declared", hook in declared)
        }
    }

    @Test
    fun eachBuildLeavesOutTheComposedCommentBox() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every ${Fixtures.VERSION} build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) leavesOutTheBox(bundle, bundle.name)
    }

    /** Without the host handed a Fragment there's one host left: the find stops, and the warning route answers null. */
    @Test
    fun withoutBothHostsTheFindStops() {
        val classes = composerClasses(Fixtures.oneBuild())
        val plan = PatchContexts.of(classes).let { _ -> findComposedCommentBox() }
        val without = classes.filter { it.type != plan.checkType }
        val failure = runCatching { PatchContexts.of(without).let { _ -> findComposedCommentBox() } }.exceptionOrNull()
        assertTrue("the find went on: $failure", failure is PatchException)
        assertTrue(failure!!.message!!, failure.message!!.startsWith("Hide comments: ") && failure.message!!.contains(COMPOSER_PAGE))
        assertNull(PatchContexts.of(without).let { _ -> findComposedCommentBoxOrWarn() })
    }

    /** Without the composable drawing the box there's nothing to put the check in: the find stops. */
    @Test
    fun withoutTheBoxsComposableTheFindStops() {
        val classes = composerClasses(Fixtures.oneBuild())
        val plan = PatchContexts.of(classes).let { _ -> findComposedCommentBox() }
        val without = classes.filter { it.type != plan.bodyType }
        val failure = runCatching { PatchContexts.of(without).let { _ -> findComposedCommentBox() } }.exceptionOrNull()
        assertTrue("the find went on: $failure", failure is PatchException)
        assertNull(PatchContexts.of(without).let { _ -> findComposedCommentBoxOrWarn() })
    }

    private fun leavesOutTheBox(bundle: File, label: String) {
        val classes = composerClasses(bundle)
        val context = PatchContexts.of(classes)
        val plan = findComposedCommentBox()

        val host = context.mutableClassDefBy(plan.checkType).methods.single {
            it.name == plan.checkName && it.returnType == "V" && it.parameterTypes.map(CharSequence::toString) == plan.checkParameters
        }
        assertTrue("$label: the host is a static composable handed the Fragment and the comment list's view model",
            AccessFlags.STATIC.isSet(host.accessFlags) &&
                plan.checkParameters.containsAll(listOf("Landroidx/fragment/app/Fragment;", COMMENT_LIST_MODEL)))
        val stock = host.code()
        assertEquals("$label: the host's one test of the box's state", listOf(plan.checkAt),
            stock.indices.filter { stock[it].opcode == Opcode.INSTANCE_OF && stock[it].referenceText() == plan.state })
        assertEquals("$label: the test's answer", plan.checkRegister, (stock[plan.checkAt] as TwoRegisterInstruction).registerA)
        val branch = stock[plan.checkAt + 1]
        assertEquals("$label: a no branches on it", Opcode.IF_EQZ to plan.checkRegister, branch.opcode to (branch as OneRegisterInstruction).registerA)
        assertEquals("$label: nothing jumps onto the branch", 0, stock.jumpsInto(plan.checkAt + 1))
        val skipTo = (branch as BuilderOffsetInstruction).target.location.index
        val page = stock.indices.filter { stringLoadedAt(stock, it) == COMPOSER_PAGE }
        assertTrue("$label: a yes loads the box's page, a no skips it: $page, branch ${plan.checkAt + 1} to $skipTo",
            page.any { it in plan.checkAt + 2 until skipTo })

        val body = context.mutableClassDefBy(plan.bodyType).methods.single {
            it.name == plan.bodyName && it.returnType == "V" && it.parameterTypes.map(CharSequence::toString) == plan.bodyParameters
        }
        assertTrue("$label: the box's composable takes the state and the comment list's view model",
            plan.state in plan.bodyParameters && COMMENT_LIST_MODEL in plan.bodyParameters)
        val bodyStock = body.code()
        // The composer is the second parameter, after the View; before it opens the group, nothing but null checks.
        val composer = body.parameterTypes[1].toString()
        val opens = bodyStock.indexOfFirst { (it.reference() as? MethodReference)?.definingClass == composer }
        val open = bodyStock[opens].reference() as MethodReference
        assertEquals("$label: the composer's first call starts a group", listOf(Opcode.INVOKE_INTERFACE, listOf("I"), "V"),
            listOf(bodyStock[opens].opcode, open.parameterTypes.map(CharSequence::toString), open.returnType))
        assertTrue("$label: straight code and static void calls before it",
            bodyStock.take(opens).none { it is BuilderOffsetInstruction || (it.reference() is MethodReference && (it.opcode != Opcode.INVOKE_STATIC || (it.reference() as MethodReference).returnType != "V")) })
        assertEquals("$label: nothing jumps onto its start", 0, bodyStock.jumpsInto(0))

        hideComposedCommentBox(plan)

        val code = host.code()
        val asks = code.indices.filter { code[it].referenceText() == COMPOSER_SHOWN }
        assertEquals("$label: one ask, right after the test", listOf(plan.checkAt + 1), asks)
        assertEquals("$label: handed the test's answer", listOf(plan.checkRegister), code[plan.checkAt + 1].arguments())
        assertEquals("$label: its answer goes back in", Opcode.MOVE_RESULT to plan.checkRegister,
            code[plan.checkAt + 2].opcode to (code[plan.checkAt + 2] as OneRegisterInstruction).registerA)
        assertEquals("$label: the host's own branch reads it", Opcode.IF_EQZ to plan.checkRegister,
            code[plan.checkAt + 3].opcode to (code[plan.checkAt + 3] as OneRegisterInstruction).registerA)
        assertEquals("$label: and still skips the box", skipTo + 2, (code[plan.checkAt + 3] as BuilderOffsetInstruction).target.location.index)
        assertEquals("$label: the host's own code is kept", stock.shape(),
            code.filterIndexed { index, _ -> index != plan.checkAt + 1 && index != plan.checkAt + 2 }.shape())

        val drawn = body.code()
        assertEquals("$label: one check in the box's composable", listOf(0), drawn.indices.filter { drawn[it].referenceText() == COMPOSER_LEFT_OUT })
        assertEquals("$label: the check", Opcode.INVOKE_STATIC to 0, drawn[0].opcode to (drawn[0] as FiveRegisterInstruction).registerCount)
        val answer = (drawn[1] as OneRegisterInstruction).registerA
        assertEquals("$label: its answer", Opcode.MOVE_RESULT to plan.free, drawn[1].opcode to answer)
        assertTrue("$label: in a local", answer < body.implementation!!.registerCount - 1 - body.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 as Int })
        assertEquals("$label: a no goes on", Opcode.IF_EQZ to answer, drawn[2].opcode to (drawn[2] as OneRegisterInstruction).registerA)
        assertEquals("$label: to the stock start", 4, (drawn[2] as BuilderOffsetInstruction).target.location.index)
        assertEquals("$label: a yes returns", Opcode.RETURN_VOID, drawn[3].opcode)
        assertEquals("$label: the composable's own code follows", bodyStock.shape(), drawn.drop(4).shape())
    }

    /**
     * The classes loading the composer page, the classes their methods handed the comment list's view
     * model call, and the classes those classes' methods handed the view model call in turn.
     */
    private fun composerClasses(bundle: File): List<ClassDef> {
        val page = FixtureDex.classesLoading(bundle, COMPOSER_PAGE)
        val first = FixtureDex.classes(bundle, calledBy(page) - page.map { it.type }.toSet()).values
        val second = FixtureDex.classes(bundle, calledBy(first) - (page + first).map { it.type }.toSet()).values
        return FixtureDex.withStringPools(bundle, (page + first + second).distinctBy { it.type })
    }

    private fun calledBy(classes: Collection<ClassDef>): Set<String> = classes.flatMap { it.methods }
        .filter { method -> method.parameterTypes.any { it.toString() == COMMENT_LIST_MODEL } }
        .flatMap { method -> method.code().mapNotNull { (it.reference() as? MethodReference)?.definingClass } }
        .filter { it.startsWith("LX/") }.toSet()

    private fun List<Instruction>.jumpsInto(at: Int) = count { (it as? BuilderOffsetInstruction)?.target?.location?.index == at }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference

    private fun Instruction.referenceText(): String? = reference()?.toString()

    private fun Instruction.arguments(): List<Int> = when (this) {
        is RegisterRangeInstruction -> List(registerCount) { startRegister + it }
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        else -> emptyList()
    }

    /** Opcodes and references without padding, with a widened goto read as a goto. */
    private fun List<Instruction>.shape() = filter { it.opcode != Opcode.NOP && !it.opcode.format.isPayloadFormat }
        .map { kind(it.opcode) to it.referenceText() }

    private fun kind(opcode: Opcode) = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode
}
