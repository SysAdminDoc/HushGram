/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tapvolume

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.reels.speed.FAST_PLAY_NUX_SHOWN
import app.morphe.patches.instagram.reels.speed.LONG_PRESS_EDGE
import app.morphe.patches.instagram.reels.speed.LOCK_UP_CANCELLED
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #1267: Instagram's test of whether a hold on a reel is at its edge, which both the 2x hold and the long
 * press sheet ask, asks LongPressButtons.middleHold first, so a hold in the middle third can open the buttons
 * where Instagram's server makes the whole width an edge.
 */
class ReelHoldEdgeHookTest {
    private val handler = "Lfixture/HoldHandler;"
    private val edges = "Lfixture/Edges;"
    private val other = "Lfixture/OtherEdges;"

    /** The hook the patch writes is in the LongPressButtons the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(LONG_PRESS_BUTTONS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { it.name + it.parameterTypes.joinToString("", "(", ")") + it.returnType }
        assertTrue("$LONG_PRESS_MIDDLE_HOLD is not in the extension: $declared", LONG_PRESS_MIDDLE_HOLD.substringAfter("->") in declared)
    }

    /**
     * The (owner, float) boolean the hold handler asks gets the hook first, handed its float, with a yes
     * answering no edge and a no going on to Instagram's own code, kept whole; the handler's other calls and
     * every other method stay as they were.
     */
    @Test
    fun theEdgeTestAsksTheHookFirst() {
        val classes = classes()
        val patch = PatchContexts.of(classes)
        val found = findReelHoldEdge()
        assertNotNull("the stand-in edge test", found)
        assertEquals("$edges->atEdge", "${found!!.definingClass}->${found.name}")
        val stock = classes.associate { it.type to it.methods.associate { method -> method.key() to method.code() } }
        applyReelHoldEdge(found)
        patch.edgeTest(edges, "atEdge").assertAsksFirst(edges, stock.getValue(edges).getValue(AT_EDGE_KEY))
        for (owner in classes) {
            for (method in patch.mutableClassDefBy(owner.type).methods) {
                if (owner.type == edges && method.key() == AT_EDGE_KEY) continue
                assertStockKept("${owner.type}->${method.name}", stock.getValue(owner.type).getValue(method.key()), method.code())
            }
        }
    }

    /** An edge test something jumps back to the start of isn't hooked: no hook at a branch target. */
    @Test
    fun aJumpToTheStartLeavesTheTestAlone() {
        assertNull(PatchContexts.of(classes(jumpToStart = true)).let { _ -> findReelHoldEdge() })
    }

    /** A hold handler asking two such tests, or none, finds nothing and changes nothing. */
    @Test
    fun twoTestsOrNoneFindNothing() {
        assertNull(PatchContexts.of(classes(secondTest = true)).let { _ -> findReelHoldEdge() })
        assertNull(PatchContexts.of(classes(holdAtEdge = false)).let { _ -> findReelHoldEdge() })
    }

    /**
     * In each declared build the hold handler's edge test is found, is the one measuring Instagram's fixed
     * 150 pixel edge, and starts with the hook, its own code kept after it.
     */
    @Test
    fun eachDeclaredBuildAsksTheHookInTheEdgeTest() {
        for (bundle in bundles()) {
            val name = bundle.label()
            val patch = PatchContexts.of(slice(bundle))
            val found = PatchContexts.on(patch) { findReelHoldEdge() }
            assertNotNull("$name: the reel hold's edge test", found)
            val stock = found!!.code()
            assertTrue("$name: ${found.id()} measures the 150 px edge", stock.any { it.literal() == EDGE_PX })
            PatchContexts.on(patch) { applyReelHoldEdge(found) }
            patch.edgeTest(found.definingClass, found.name).assertAsksFirst("$name: ${found.id()}", stock)
        }
    }

    /**
     * What scripts/injected-mutation-contracts.txt picks for the hook, the static (Redex class, float) boolean of the class holding
     * the lock's cancel reason and the fast play hint's impression, is on every declared build the method the
     * patch hooks and nothing else.
     */
    @Test
    fun theContractRulePicksTheHookedMethodAlone() {
        for (bundle in bundles()) {
            val name = bundle.label()
            val hooked = PatchContexts.of(slice(bundle)).let { _ -> findReelHoldEdge() }!!.id()
            val cancels = FixtureDex.classesHolding(bundle, LOCK_UP_CANCELLED).map { it.type }.toSet()
            val picked = FixtureDex.classesHolding(bundle, FAST_PLAY_NUX_SHOWN).filter { it.type in cancels }.flatMap { it.methods }.filter {
                val parameters = it.parameterTypes.map(Any::toString)
                AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "Z" && parameters.size == 2 &&
                    parameters[0].startsWith("LX/") && parameters[1] == "F" && it.implementation != null
            }.map { it.id() }
            assertEquals("$name: the rule picks the hooked edge test alone", listOf(hooked), picked)
        }
    }

    private fun bundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("every declared build", Fixtures.BUILDS, bundles.size)
        return bundles
    }

    /** The classes loading the edge's string and the owners of the static (owner, float) booleans they ask. */
    private fun slice(bundle: File): List<ClassDef> {
        val holders = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, LONG_PRESS_EDGE))
        val owners = holders.flatMap { it.methods }.flatMap { it.code() }.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
            .filter { it.returnType == "Z" && it.parameterTypes.map(Any::toString) == listOf(it.definingClass, "F") }.map { it.definingClass }.toSet()
        val have = holders.mapTo(HashSet()) { it.type }
        return holders + FixtureDex.classes(bundle, owners - have).values
    }

    private fun File.label(): String = if (extension == "apk") parentFile.name else name

    private fun Method.id(): String = "$definingClass->$name"

    private fun BytecodePatchContext.edgeTest(owner: String, name: String): MutableMethod =
        mutableClassDefBy(owner).methods.single { it.name == name && it.returnType == "Z" && AccessFlags.STATIC.isSet(it.accessFlags) }

    /**
     * The edge test starts with the hook handed the float through the range form, a branch past an early no
     * edge onto the stock code when the hook says no, and then the stock code.
     */
    private fun MutableMethod.assertAsksFirst(what: String, stock: List<Instruction>) {
        val code = code()
        assertEquals("$what: the hook comes first", Opcode.INVOKE_STATIC_RANGE, code[0].opcode)
        assertEquals("$what: the hook", LONG_PRESS_MIDDLE_HOLD, code[0].reference().toString())
        val range = code[0] as RegisterRangeInstruction
        assertEquals("$what: the float, its last register", listOf(implementation!!.registerCount - 1), listOf(range.startRegister))
        assertEquals("$what: one register", 1, range.registerCount)
        assertEquals("$what: the answer", Opcode.MOVE_RESULT, code[1].opcode)
        val answer = (code[1] as OneRegisterInstruction).registerA
        assertEquals("$what: a no goes on", Opcode.IF_EQZ, code[2].opcode)
        assertEquals("$what: on the answer", answer, (code[2] as OneRegisterInstruction).registerA)
        assertEquals("$what: a yes answers false", Opcode.CONST_4, code[3].opcode)
        assertEquals("$what: false", 0L, (code[3] as WideLiteralInstruction).wideLiteral)
        assertEquals("$what: returned", Opcode.RETURN, code[4].opcode)
        assertEquals("$what: the false returned", (code[3] as OneRegisterInstruction).registerA, (code[4] as OneRegisterInstruction).registerA)
        val branch = implementation!!.instructions.elementAt(2) as BuilderOffsetInstruction
        assertEquals("$what: a no lands on Instagram's first instruction", 5, branch.target.location.index)
        assertStockKept(what, stock, code.drop(5))
    }

    private fun assertStockKept(what: String, stock: List<Instruction>, kept: List<Instruction>) {
        fun kinds(code: List<Instruction>) = code.map { it.opcode.kind() to it.reference()?.toString() }.filter { it.first != Opcode.NOP }
        assertEquals("$what: Instagram's own code is kept", kinds(stock), kinds(kept))
    }

    private fun Opcode.kind(): Opcode = if (this == Opcode.GOTO_16 || this == Opcode.GOTO_32) Opcode.GOTO else this

    private fun Instruction.literal(): Long? = if (opcode == Opcode.CONST_HIGH16) (this as WideLiteralInstruction).wideLiteral else null

    // ---- a stand-in shaped like Instagram 460's ------------------------------------------------

    /**
     * Fast play's hold handler, loading the edge's string and asking the edge test with the finger's x, and a
     * static of another shape; the edge test, measuring 150 px from each side; and, when asked, a second test the
     * handler asks too.
     */
    private fun classes(jumpToStart: Boolean = false, secondTest: Boolean = false, holdAtEdge: Boolean = true): List<ClassDef> {
        val hold = classDef(handler, listOf(
            method(handler, "invoke", listOf(edges, "F"), "V", 1, static = false, body = """
                const-string v0, "${if (holdAtEdge) LONG_PRESS_EDGE else "long_press_start"}"
                invoke-static { p1, p2 }, $edges->atEdge(${edges}F)Z
                move-result v0
                invoke-static { p2 }, $edges->speed(F)Z
                move-result v0
                ${if (secondTest) "invoke-static { p1, p2 }, $other->nearEdge(${other}F)Z" else ""}
                return-void
            """),
        ))
        val test = classDef(edges, listOf(
            method(edges, "atEdge", listOf(edges, "F"), "Z", 3, static = true, body = """
                ${if (jumpToStart) ":start" else ""}
                const/high16 v0, 0x43160000
                const/4 v1, 0x0
                cmpg-float v2, v1, p1
                ${if (jumpToStart) "if-gtz v2, :start" else ""}
                if-gtz v2, :no
                cmpg-float v2, p1, v0
                if-gtz v2, :no
                const/4 v1, 0x1
                :no
                return v1
            """),
            method(edges, "speed", listOf("F"), "Z", 1, static = true, body = """
                const/4 v0, 0x0
                return v0
            """),
        ))
        val second = classDef(other, listOf(
            method(other, "nearEdge", listOf(other, "F"), "Z", 1, static = true, body = """
                const/4 v0, 0x1
                return v0
            """),
        ))
        return listOf(hold, test, second)
    }

    private fun method(owner: String, name: String, parameters: List<String>, returns: String, registers: Int, static: Boolean, body: String): Method {
        val total = registers + (if (static) 0 else 1) + parameters.sumOf { if (it == "J" || it == "D") 2 else 1 }
        val flags = AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0)
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(total, emptyList(), null, null),
            ),
        )
        mutable.addInstructions(0, body.trimIndent())
        return ImmutableMethod.of(mutable)
    }

    private fun classDef(type: String, methods: List<Method>): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, emptyList(), methods)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Method.key(): String = name + parameterTypes.joinToString("", "(", ")")

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference

    private companion object {
        const val AT_EDGE_KEY = "atEdge(Lfixture/Edges;F)"

        /** 150.0f, the fixed edge Instagram measures with one of its flags on. */
        const val EDGE_PX = 0x43160000L
    }
}
