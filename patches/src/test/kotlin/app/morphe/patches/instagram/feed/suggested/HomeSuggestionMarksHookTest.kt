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
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA as MEDIA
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

/** The marks of a suggestion on a post (#989): the stubs Start Home on Following and Hide suggested posts read them through. */
class HomeSuggestionMarksHookTest {
    @Test
    fun theStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(FEED_SUGGESTIONS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (stub in listOf("inventorySource(Ljava/lang/Object;)Ljava/lang/String;", "suggestedFlag(Ljava/lang/Object;)I")) {
            assertTrue("$stub is not in the extension: $declared", stub in declared)
        }
    }

    /** Without the Media model the marks stay out and their stubs as built, so Following keeps every post. */
    @Test
    fun aBuildWithoutTheMediaLeavesTheMarksOut() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(FEED_SUGGESTIONS)))
        assertNull(context.homeSuggestionMarksOrWarn())
        for (name in listOf("inventorySource", "suggestedFlag")) {
            val built = ExtensionDex.classDef(FEED_SUGGESTIONS).methods.single { it.name == name }.code().map { it.opcode }
            assertEquals(name, built, context.stub(name).map { it.opcode })
        }
    }

    /**
     * On the declared build and each other build of its version, the post's inventory_source and
     * is_ayf_media getters are found by the hashes of their field names, and the stubs read them in p0 alone.
     */
    @Test
    fun everyBuildFillsTheMarkStubs() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("the declared build and the others", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val MEDIA = FixtureDex.models(bundle).media
            val where = "${bundle.parentFile.name}/${bundle.name}"
            val context = PatchContexts.of(
                FixtureDex.classes(bundle, setOf(MEDIA)).values.toList() + ExtensionDex.classDef(FEED_SUGGESTIONS),
            )
            requireNotNull(context.homeSuggestionMarksOrWarn()) { "$where: the marks weren't found" }.write()

            val source = context.stub("inventorySource")
            assertEquals(
                where,
                listOf(Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT),
                source.take(4).map { it.opcode },
            )
            assertEquals(where, MEDIA, ((source[0] as ReferenceInstruction).reference as TypeReference).type)
            val sourceGetter = (source[1] as ReferenceInstruction).reference as MethodReference
            assertEquals(where, MEDIA, sourceGetter.definingClass)
            assertEquals(where, "Ljava/lang/String;", sourceGetter.returnType)
            assertTrue("$where: the source getter loads its field", context.loads(sourceGetter, "inventory_source"))
            val sourceP0 = (source[0] as OneRegisterInstruction).registerA
            assertTrue("$where: p0 alone", source.take(4).filterIsInstance<OneRegisterInstruction>().all { it.registerA == sourceP0 })

            val flag = context.stub("suggestedFlag")
            assertEquals(
                where,
                listOf(
                    Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.IF_NEZ,
                    Opcode.CONST_4, Opcode.RETURN, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT, Opcode.RETURN,
                ),
                flag.take(9).map { it.opcode },
            )
            val flagGetter = (flag[1] as ReferenceInstruction).reference as MethodReference
            assertEquals(where, MEDIA, flagGetter.definingClass)
            assertEquals(where, "Ljava/lang/Boolean;", flagGetter.returnType)
            assertTrue("$where: the flag getter loads its field", context.loads(flagGetter, "is_ayf_media"))
            assertEquals("$where: a post that doesn't say answers 0", 0, (flag[4] as NarrowLiteralInstruction).narrowLiteral)
            assertEquals("$where: a flag that says lands on its unboxing", 6, flag.targetOf(3))
            val unbox = (flag[6] as ReferenceInstruction).reference as MethodReference
            assertEquals(where, "Ljava/lang/Boolean;->booleanValue()Z", "${unbox.definingClass}->${unbox.name}()${unbox.returnType}")
            val flagP0 = (flag[0] as OneRegisterInstruction).registerA
            assertTrue("$where: p0 alone", flag.take(9).filterIsInstance<OneRegisterInstruction>().all { it.registerA == flagP0 })
        }
    }

    private fun BytecodePatchContext.stub(name: String): List<Instruction> =
        mutableClassDefBy(FEED_SUGGESTIONS).methods.single { it.name == name }.implementation!!.instructions.toList()

    /** Whether [getter], a no-argument Media getter, loads [field]'s hash, as Instagram's tree-backed getters do. */
    private fun BytecodePatchContext.loads(getter: MethodReference, field: String): Boolean =
        classDefBy(MEDIA).methods.single { it.name == getter.name && it.parameterTypes.isEmpty() && it.returnType == getter.returnType }
            .implementation?.instructions?.any { (it as? NarrowLiteralInstruction)?.narrowLiteral == field.hashCode() } == true

    private fun com.android.tools.smali.dexlib2.iface.Method.code(): List<Instruction> =
        implementation?.instructions?.toList() ?: emptyList()

    private fun List<Instruction>.targetOf(at: Int): Int {
        val units = runningFold(0) { sum, instruction -> sum + instruction.codeUnits }
        return units.indexOf(units[at] + (this[at] as OffsetInstruction).codeOffset)
    }
}
