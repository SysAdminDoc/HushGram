/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.commenttranslate

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Translate comments automatically (#920): on every 457 build the patch finds the one comment row
 * whose See translation it can ask for the way the row's tap does, hands the row to the extension
 * first in the row's render, and fills the bridges that read the comment and ask for it.
 */
class AutoTranslateCommentsPatchTest {
    private val enumType = "Ljava/lang/Enum;"

    /** A build without the comment rows stops the patch, naming it, with its status left off. */
    @Test
    fun aBuildItCantReadStopsThePatchWithItsStatusOff() {
        assertEquals("Translate comments automatically", autoTranslateCommentsPatch.name)
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS), ExtensionDex.classDef(AUTO_TRANSLATE_NATIVE)))
        val refusal = assertThrows(PatchException::class.java) { autoTranslateCommentsPatch.execute(context) }
        assertTrue(refusal.message, refusal.message!!.startsWith("Translate comments automatically: "))
        val code = context.classDefBy(SETTINGS_STATUS).methods.first { it.name == AUTO_TRANSLATE_STATUS }.code()
        assertEquals("still off", 0, (code.first() as NarrowLiteralInstruction).narrowLiteral)
    }

    /** The hook and the bridges the patch fills are in the extension the bundle ships, public and static. */
    @Test
    fun theHookAndBridgesAreInTheExtension() {
        fun declared(type: String) = ExtensionDex.classDef(type).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue(declared(AUTO_TRANSLATE).toString(), SHOWN.substringAfter("->") in declared(AUTO_TRANSLATE))
        val bridges = declared(AUTO_TRANSLATE_NATIVE)
        for (bridge in listOf(
            "comment(Ljava/lang/Object;)Ljava/lang/Object;", "state(Ljava/lang/Object;)Ljava/lang/Object;",
            "first(Ljava/lang/Object;)Ljava/lang/String;", "second(Ljava/lang/Object;)Ljava/lang/String;",
            "text(Ljava/lang/Object;)Ljava/lang/String;", "translate(Ljava/lang/Object;)I",
        )) {
            assertTrue("$bridge: $bridges", bridge in bridges)
        }
    }

    /**
     * Each 457 build has one such row (LX/0EC9 on 386314341, LX/0EGz on 385714286, LX/0EhK on
     * 386314340). Its render starts with the hook, handing over the row and nothing else, and goes
     * on as it was; the bridges read the fields the row's own See translation reads.
     */
    @Test
    fun eachBuildFindsTheCommentRowAndHooksItsRender() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every 457 build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val loading = FixtureDex.classesLoadingAny(bundle, setOf(SHOW_TRANSLATION))
            val enums = loading.filter { it.superclass == enumType }.mapTo(HashSet()) { it.type }
            val classes = FixtureDex.withStringPools(bundle, loading + touching(bundle, enums)) +
                ExtensionDex.classDef(AUTO_TRANSLATE_NATIVE) + ExtensionDex.classDef(SETTINGS_STATUS)
            val context = PatchContexts.of(classes)
            val rows = context.translateRows("test")
            assertSame("${bundle.name}: read once", rows, context.translateRows("again"))
            assertEquals("${bundle.name}: one comment row", 1, rows.size)
            val row = rows.single()
            val where = "${bundle.name} ${row.row}"

            assertEquals(where, row.row, row.comment.definingClass)
            assertEquals(where, row.comment.type, row.first.definingClass)
            assertEquals(where, row.comment.type, row.second.definingClass)
            assertEquals(where, row.comment.type, row.flag.definingClass)
            assertEquals(where, "Z", row.flag.type)
            assertEquals(where, row.original.definingClass, row.state.type)
            assertEquals(where, row.original.definingClass, row.translated.definingClass)
            assertNotEquals(where, row.original.name, row.translated.name)
            assertEquals(where, "Landroid/app/Activity;", row.activity.type)
            assertEquals(where, row.row, row.activity.definingClass)
            assertEquals(where, row.row, row.delegate.definingClass)
            assertEquals(where, row.delegate.type, row.translate.definingClass)
            assertEquals(where, listOf("Landroid/app/Activity;", row.original.definingClass, "Ljava/lang/String;", "Ljava/lang/String;"),
                row.translate.parameterTypes.map(Any::toString))
            assertEquals(where, "Ljava/lang/String;", row.text.type)
            assertEquals(where, row.comment.type, row.text.definingClass)

            val stock = context.classDefBy(row.row).methods.single { it.sameSignature(row.render) }.code()
            assertTrue("$where: the render reads the flag, then the state", (0 until stock.size - 1).any { at ->
                stock[at].opcode == Opcode.IGET_BOOLEAN && stock[at].field() == row.flag.toString() &&
                    stock[at + 1].opcode == Opcode.IF_EQZ
            })

            context.fillTranslateBridges(rows)
            context.noteShownComments(rows)

            val render = context.classDefBy(row.row).methods.single { it.sameSignature(row.render) }
            val code = render.code()
            assertEquals("$where: one hook", 1, code.count { it.method() == SHOWN })
            assertEquals(Opcode.INVOKE_STATIC_RANGE, code[0].opcode)
            assertEquals(SHOWN, code[0].method())
            val handed = code[0] as RegisterRangeInstruction
            val self = render.implementation!!.registerCount - render.parameters.size - 1
            assertEquals("$where: the row alone", 1, handed.registerCount)
            assertEquals("$where: the row, p0", self, handed.startRegister)
            assertEquals("$where: the render as it was", stock.unpadded(), code.drop(1).unpadded())

            val native = context.classDefBy(AUTO_TRANSLATE_NATIVE).methods
            fun bridge(name: String): List<Instruction> = native.single { it.name == name }.code()
            assertTrue(where, bridge("comment").any { it.field() == row.comment.toString() })
            assertTrue(where, bridge("state").any { it.field() == row.state.toString() })
            assertTrue(where, bridge("state").any { it.field() == row.flag.toString() })
            assertTrue(where, bridge("first").any { it.field() == row.first.toString() })
            assertTrue(where, bridge("second").any { it.field() == row.second.toString() })
            assertTrue(where, bridge("text").any { it.field() == row.text.toString() })
            val translate = bridge("translate")
            val ask = translate.single { it.method() == row.translate.toString() }
            assertEquals(Opcode.INVOKE_INTERFACE, ask.opcode)
            assertEquals("$where: delegate, activity, state, first, second", listOf(2, 1, 0, 3, 4),
                (ask as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD, it.registerE, it.registerF, it.registerG) })
            val asks = translate.indexOf(ask)
            assertEquals("$where: asks for the translation", row.translated.toString(), translate[asks - 1].field())
            assertTrue("$where: only while it shows as written", translate.any { it.field() == row.original.toString() })
            assertTrue("$where: and only when offered", translate.any { it.field() == row.flag.toString() })
        }
    }

    /** Every class with code reading or writing a field of [types] or one they declare. */
    private fun touching(bundle: File, types: Set<String>): List<ClassDef> {
        val found = LinkedHashMap<String, ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            if (dex.stringSection.none { it in types }) return@forEach
            for (classDef in dex.classes) {
                if (classDef.type in found) continue
                val touches = classDef.methods.any { method ->
                    method.implementation?.instructions?.any { instruction ->
                        val field = (instruction as? ReferenceInstruction)?.reference as? FieldReference
                        field != null && (field.type in types || field.definingClass in types)
                    } == true
                }
                if (touches) found[classDef.type] = ImmutableClassDef.of(classDef)
            }
        }
        return found.values.toList()
    }

    private fun Method.sameSignature(other: Method) = name == other.name && returnType == other.returnType &&
        parameterTypes.map(Any::toString) == other.parameterTypes.map(Any::toString)

    private fun Method.code(): List<Instruction> = implementation!!.instructions.toList()

    private fun Instruction.field(): String? = ((this as? ReferenceInstruction)?.reference as? FieldReference)?.toString()

    private fun Instruction.method(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.toString()

    /** The opcode and what it names; a goto the insert pushed out of reach widens, so every goto reads as one. */
    private fun Instruction.text(): String {
        val kind = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode
        return "$kind ${(this as? ReferenceInstruction)?.reference}"
    }

    /** The code as text without alignment nops, which a payload's move can add or drop. */
    private fun List<Instruction>.unpadded(): List<String> = filter { it.opcode != Opcode.NOP }.map { it.text() }
}
