/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.suggested

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.NAMED_USER as USER
import app.morphe.patches.instagram.profile.friendship.RELATIONSHIP
import app.morphe.patches.instagram.reels.lowviews.FOLLOWING_FIELD
import app.morphe.patches.instagram.reels.lowviews.PANDO_RELATIONSHIP
import app.morphe.patches.instagram.stories.seen.hashedIdGetters
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Only accounts you follow's post filter (#952): the stubs it reads a post's users through. */
class HomeFollowingHookTest {
    @Test
    fun theStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(FEED_SUGGESTIONS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (stub in listOf("following(Ljava/lang/Object;)I", "userId(Ljava/lang/Object;)Ljava/lang/String;")) {
            assertTrue("$stub is not in the extension: $declared", stub in declared)
        }
    }

    /** Without the User model the filter stays out and its stubs as built, so Home keeps every post. */
    @Test
    fun aBuildWithoutTheUserLeavesTheFilterOut() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(FEED_SUGGESTIONS)))
        assertNull(context.homeFollowingOrWarn())
        for (name in listOf("following", "userId")) {
            val built = ExtensionDex.classDef(FEED_SUGGESTIONS).methods.single { it.name == name }.code().map { it.opcode }
            assertEquals(name, built, context.stub(name).map { it.opcode })
        }
    }

    /**
     * On the declared build and each other build of its version, the friendship status getter, its
     * following answer and the user's id getter are found, and the stubs read them in p0 alone.
     */
    @Test
    fun everyBuildFillsTheFollowingAndIdStubs() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("the declared build and the others", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val USER = FixtureDex.models(bundle).user
            val where = "${bundle.parentFile.name}/${bundle.name}"
            val context = PatchContexts.of(
                FixtureDex.classes(bundle, setOf(USER, RELATIONSHIP, PANDO_RELATIONSHIP) + FixtureDex.models(bundle).holders).values.toList() +
                    ExtensionDex.classDef(FEED_SUGGESTIONS),
            )
            requireNotNull(context.homeFollowingOrWarn()) { "$where: the filter wasn't found" }.write()

            val following = context.stub("following")
            assertEquals(
                where,
                listOf(
                    Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.IF_EQZ,
                    Opcode.INVOKE_INTERFACE, Opcode.MOVE_RESULT_OBJECT, Opcode.IF_EQZ, Opcode.INVOKE_VIRTUAL,
                    Opcode.MOVE_RESULT, Opcode.ADD_INT_LIT8, Opcode.RETURN, Opcode.CONST_4, Opcode.RETURN,
                ),
                following.take(13).map { it.opcode },
            )
            assertEquals(where, USER, ((following[0] as ReferenceInstruction).reference as TypeReference).type)
            val status = (following[1] as ReferenceInstruction).reference as MethodReference
            assertEquals(where, USER, status.definingClass)
            assertEquals(where, RELATIONSHIP, status.returnType)
            val follows = (following[4] as ReferenceInstruction).reference as MethodReference
            assertEquals(where, RELATIONSHIP, follows.definingClass)
            assertEquals(where, "Ljava/lang/Boolean;", follows.returnType)
            val getter = context.classDefBy(PANDO_RELATIONSHIP).methods.single { it.name == follows.name && it.parameterTypes.isEmpty() }
            assertTrue("$where: following loads its field", getter.implementation?.instructions?.any {
                (it as? NarrowLiteralInstruction)?.narrowLiteral == FOLLOWING_FIELD.hashCode()
            } == true)
            assertEquals("$where: a followed account answers 2", 1, (following[9] as NarrowLiteralInstruction).narrowLiteral)
            for (test in listOf(3, 6)) assertEquals("$where: no status lands on 0", 11, following.targetOf(test))
            val p0 = (following[0] as OneRegisterInstruction).registerA
            assertTrue("$where: p0 alone", following.take(13).filterIsInstance<OneRegisterInstruction>().all { it.registerA == p0 })

            val id = context.stub("userId")
            assertEquals(
                where,
                listOf(Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT),
                id.take(4).map { it.opcode },
            )
            val read = (id[1] as ReferenceInstruction).reference as MethodReference
            assertEquals(where, USER, read.definingClass)
            assertEquals(where, "Ljava/lang/String;", read.returnType)
            assertTrue("$where: the id getter takes nothing", read.parameterTypes.isEmpty())
            val user = context.classDefBy(USER)
            val hash = user.methods.single { it.name == "hashCode" && it.parameterTypes.isEmpty() }
            assertTrue("$where: hashCode reads ${read.name}", read.name in hashedIdGetters(user.methods, hash))
        }
    }

    private fun BytecodePatchContext.stub(name: String): List<Instruction> =
        mutableClassDefBy(FEED_SUGGESTIONS).methods.single { it.name == name }.implementation!!.instructions.toList()

    private fun com.android.tools.smali.dexlib2.iface.Method.code(): List<Instruction> =
        implementation?.instructions?.toList() ?: emptyList()

    private fun List<Instruction>.targetOf(at: Int): Int {
        val units = runningFold(0) { sum, instruction -> sum + instruction.codeUnits }
        return units.indexOf(units[at] + (this[at] as OffsetInstruction).codeOffset)
    }
}
