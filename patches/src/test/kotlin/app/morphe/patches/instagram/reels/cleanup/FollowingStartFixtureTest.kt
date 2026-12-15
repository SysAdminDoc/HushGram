/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Start Reels on Following (#1055) takes Instagram's answer to whether Following was the last lane
 * picked, where the Reels tab is built, and the lane each lane switch goes to. These hold both places
 * on the real builds: the answer is tested at once and its yes reads a viewer source, and the lane is
 * Instagram's lane enum, whose Following lane is named FOLLOWING.
 */
class FollowingStartFixtureTest {
    @Test
    fun theExtensionTakesAnIntAndAnObject() {
        val type = ExtensionDex.classDef(FOLLOWING_START)
        val following = type.methods.single { it.name == "following" }
        assertEquals(listOf("I"), following.parameterTypes.map(Any::toString))
        assertEquals("Z", following.returnType)
        val lane = type.methods.single { it.name == "lane" }
        assertEquals(listOf("Ljava/lang/Object;"), lane.parameterTypes.map(Any::toString))
        assertEquals("V", lane.returnType)
        for (method in listOf(following, lane)) {
            assertTrue("public", AccessFlags.PUBLIC.isSet(method.accessFlags))
            assertTrue("static", AccessFlags.STATIC.isSet(method.accessFlags))
        }
        assertEquals(FOLLOWING_START_HOOK, "$FOLLOWING_START->following(I)Z")
        assertEquals(LANE_PICKED_HOOK, "$FOLLOWING_START->lane(Ljava/lang/Object;)V")
    }

    @Test
    fun eachDeclaredBuildStartsOnFollowing() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                startsOnFollowing(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildStartsOnFollowingToo() {
        val builds = Fixtures.otherBuilds()
        for (apk in builds) startsOnFollowing(apk, apk.parentFile.name)
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, builds.size)
    }

    private fun startsOnFollowing(bundle: File, label: String) {
        val slice = FixtureDex.classesLoadingAny(bundle, setOf(FOLLOWING_PICKED, LANE_SWITCH)) { it.tabChecks().isNotEmpty() || it.isLaneEnum() }
        // 386314286's tab asks the check through a static check of its own (0AIA.A01), which loads neither string.
        val asked = slice.flatMap { it.tabChecks() }.toSet() - slice.map { it.type }.toSet()
        val classes = slice + FixtureDex.classes(bundle, asked).values
        val context = PatchContexts.of(classes)
        val sites = context.findFollowingStart()
        val start = sites.start.code()
        val switch = sites.switch.code()

        // Stock: the check, its answer, the test of it, and the source the yes opens on.
        val call = start[sites.answerAt - 1]
        val check = (call as ReferenceInstruction).reference as MethodReference
        assertEquals("$label: the check answers a boolean", "Z", check.returnType)
        val answer = start[sites.answerAt]
        assertEquals("$label: takes the answer", Opcode.MOVE_RESULT, answer.opcode)
        assertEquals("$label: into its register", sites.answer, (answer as OneRegisterInstruction).registerA)
        val test = start[sites.answerAt + 1]
        assertEquals("$label: tests it", Opcode.IF_EQZ, test.opcode)
        assertEquals("$label: the same register", sites.answer, (test as OneRegisterInstruction).registerA)
        val source = (start[sites.answerAt + 2] as ReferenceInstruction).reference as FieldReference
        assertEquals("$label: the yes reads a viewer source", CLIPS_VIEWER_SOURCE, source.type)
        assertTrue("$label: the tab answers what it builds", sites.start.returnType.startsWith("L"))
        // Anything else testing the same check's answer the same way (459's onResume) answers no object.
        val alike = classes.flatMap { it.methods }.filter { method ->
            method != sites.start && method.code().let { code ->
                code.indices.any { at -> code[at].calls(check) && code.getOrNull(at + 2)?.opcode == Opcode.IF_EQZ && readsSource(code.getOrNull(at + 3)) }
            }
        }
        for (method in alike) assertTrue("$label: ${method.definingClass}->${method.name} answers no object", !method.returnType.startsWith("L"))

        // The lane is the one parameter of Instagram's lane enum, the one naming FOLLOWING.
        val types = sites.switch.parameterTypes.map(Any::toString)
        val lane = classes.single { it.type in types && it.isLaneEnum() }
        assertTrue("$label: the lane enum names Following", lane.namesFollowing())
        assertEquals("$label: one lane parameter", 1, types.count { it == lane.type })
        val laneAt = types.indexOf(lane.type)
        assertEquals("$label: its register", types.take(laneAt).sumOf { width(it) }, sites.laneParameter)

        context.startOnFollowing(sites)
        val startAfter = context.patched(sites.start).code()
        assertEquals("$label: two instructions added at the start", start.size + 2, startAfter.size)
        val hook = startAfter[sites.answerAt + 1]
        assertEquals("$label: the call", Opcode.INVOKE_STATIC_RANGE, hook.opcode)
        assertEquals("$label: the hook", FOLLOWING_START_HOOK, (hook as ReferenceInstruction).reference.toString())
        hook as RegisterRangeInstruction
        assertEquals("$label: with the answer", sites.answer, hook.startRegister)
        assertEquals("$label: and nothing else", 1, hook.registerCount)
        val back = startAfter[sites.answerAt + 2]
        assertEquals("$label: takes the new answer", Opcode.MOVE_RESULT, back.opcode)
        assertEquals("$label: into the same register", sites.answer, (back as OneRegisterInstruction).registerA)
        assertEquals("$label: then the test", Opcode.IF_EQZ, startAfter[sites.answerAt + 3].opcode)
        val startRest = startAfter.filterIndexed { at, _ -> at !in sites.answerAt + 1..sites.answerAt + 2 }
        assertEquals("$label: the tab's code as it was", start.map(::kind), startRest.map(::kind))

        val switchMethod = context.patched(sites.switch)
        val switchAfter = switchMethod.code()
        assertEquals("$label: one instruction added at the switch", switch.size + 1, switchAfter.size)
        val first = switchAfter[0]
        assertEquals("$label: the lane call first", Opcode.INVOKE_STATIC_RANGE, first.opcode)
        assertEquals("$label: the lane hook", LANE_PICKED_HOOK, (first as ReferenceInstruction).reference.toString())
        first as RegisterRangeInstruction
        val registers = switchMethod.implementation!!.registerCount
        val parameters = types.sumOf { width(it) }
        assertEquals("$label: with the lane", registers - parameters + sites.laneParameter, first.startRegister)
        assertEquals("$label: and nothing else", 1, first.registerCount)
        assertEquals("$label: the switch's code as it was", switch.map(::kind), switchAfter.drop(1).map(::kind))

        // The same classes without the one building the tab: nowhere to answer, so it isn't found. On
        // 459 the Reels tab's onResume, which tests the answer the same way and answers nothing, stays.
        val without = PatchContexts.of(classes.filter { it.type != sites.start.definingClass })
        val failure = assertThrows(PatchException::class.java) { without.findFollowingStart() }
        assertTrue("$label: ${failure.message}", failure.message!!.contains("found 0"))
        assertEquals("$label: and the patch goes in without it", null, without.findFollowingStartWhereItFits())
    }

    /**
     * The classes of the static session checks this class's methods test at once, with a yes that reads a
     * viewer source; any such class may build the tab.
     */
    private fun ClassDef.tabChecks(): Set<String> = methods.flatMap { method ->
        val code = method.code()
        code.indices.mapNotNull { at ->
            val called = (code[at] as? ReferenceInstruction)?.reference as? MethodReference
            called?.definingClass?.takeIf {
                (code[at].opcode == Opcode.INVOKE_STATIC || code[at].opcode == Opcode.INVOKE_STATIC_RANGE) && called.returnType == "Z" &&
                    called.parameterTypes.map(Any::toString) == listOf(SESSION) &&
                    code.getOrNull(at + 1)?.opcode == Opcode.MOVE_RESULT &&
                    code.getOrNull(at + 2)?.opcode == Opcode.IF_EQZ &&
                    code.getOrNull(at + 3)?.opcode == Opcode.SGET_OBJECT &&
                    ((code[at + 3] as ReferenceInstruction).reference as FieldReference).type == CLIPS_VIEWER_SOURCE
            }
        }
    }.toSet()

    /** An enum with a method answering a lane's viewer source for the session. */
    private fun ClassDef.isLaneEnum(): Boolean = superclass == "Ljava/lang/Enum;" && methods.any { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == CLIPS_VIEWER_SOURCE &&
            method.parameterTypes.map(Any::toString) == listOf(SESSION)
    }

    private fun ClassDef.namesFollowing(): Boolean = methods.single { it.name == "<clinit>" }.code().any {
        ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "FOLLOWING"
    }

    private fun app.morphe.patcher.patch.BytecodePatchContext.patched(found: Method): Method =
        mutableClassDefBy(found.definingClass).methods.single {
            it.name == found.name && it.parameterTypes.map(Any::toString) == found.parameterTypes.map(Any::toString) &&
                it.returnType == found.returnType
        }

    private fun width(type: String): Int = if (type == "J" || type == "D") 2 else 1

    /** The patcher may widen a jump the insert pushes past its reach, which changes nothing. */
    private fun kind(instruction: Instruction): Opcode = when (instruction.opcode) {
        Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
        else -> instruction.opcode
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.calls(method: MethodReference): Boolean =
        ((this as? ReferenceInstruction)?.reference as? MethodReference)?.toString() == method.toString()

    private fun readsSource(instruction: Instruction?): Boolean = instruction?.opcode == Opcode.SGET_OBJECT &&
        ((instruction as ReferenceInstruction).reference as FieldReference).type == CLIPS_VIEWER_SOURCE

    private companion object {
        const val FOLLOWING_START = "Lapp/hushgram/extension/instagram/reels/ReelsFollowingStart;"
        const val SESSION = "Lcom/instagram/common/session/UserSession;"
    }
}
