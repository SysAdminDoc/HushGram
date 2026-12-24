/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.savemenu

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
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
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #1138: the newer, Compose look of a feed post's row of buttons makes Like, Comment, Share, Repost
 * and Save as one class and hands all five to the call laying the row out. The Like button goes
 * through FeedSaveRow.likeButton and Save through FeedSaveRow.saveButton right before that call, so
 * Hide the Like button and Hide the Save button reach that look too.
 */
class ComposeFeedButtonsTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(SAVE_ROW).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(LIKE_BUTTON, SAVE_BUTTON)) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    @Test
    fun theLikeAndSaveButtonsGoThroughTheHooksRightBeforeTheRow() {
        val context = PatchContexts.of(fixture())
        val found = context.findComposeFeedButtons()

        assertEquals("$RENDER->render", "${found.method.definingClass}->${found.method.name}")
        assertEquals("the row's layout call", ROW_CALL, found.at)
        assertEquals("Like, the first button", 1, found.like)
        assertEquals("Save, the fifth", 5, found.save)
        assertEquals(BUTTON, found.type)

        found.write()

        assertHooked("fixture", found.method.code(), found)
    }

    @Test
    fun aRowOfFourButtonsIsNotTheComposeRow() {
        val context = PatchContexts.of(fixture(buttons = 4))
        assertThrows(PatchException::class.java) { context.findComposeFeedButtons() }
        assertNull(context.findComposeFeedButtonsOrWarn())
    }

    /** On each build the Compose render is found and both buttons are filtered right before its row. */
    @Test
    fun eachBuildFindsTheComposeRow() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        var checked = 0
        for (bundle in bundles) {
            builds(bundle, "${bundle.parentFile.name}/${bundle.name}")
            checked++
        }
        assertEquals("every build is read", Fixtures.BUILDS, checked)
    }

    private fun builds(bundle: File, label: String) {
        val states = FixtureDex.classesHolding(bundle, LIKE_COUNT_LABEL)
        val state = states.single().type
        val readers = HashSet<String>()
        FixtureDex.forEach(bundle) { dex ->
            if (dex.typeSection.none { it == state }) return@forEach
            for (classDef in dex.classes) {
                val reads = classDef.methods.any { method ->
                    method.implementation?.instructions?.any {
                        it.opcode == Opcode.IGET_BOOLEAN && ((it as ReferenceInstruction).reference as FieldReference).definingClass == state
                    } == true
                }
                if (reads && classDef.type != state) readers += classDef.type
            }
        }
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, states) + FixtureDex.classes(bundle, readers).values)

        val found = context.findComposeFeedButtons()
        val row = (found.method.code()[found.at] as ReferenceInstruction).reference as MethodReference
        assertEquals("$label: Like through Save", COMPOSE_ROW_BUTTONS, row.parameterTypes.count { it.toString() == found.type })

        found.write()

        assertHooked(label, found.method.code(), found)
    }

    /**
     * Six instructions right before the row's layout call: the Like button into likeButton, its answer
     * back over it and cast to the button class, then the same for Save. The call follows, unchanged.
     */
    private fun assertHooked(what: String, code: List<Instruction>, found: ComposeFeedButtons) {
        val likes = code.indices.filter { code[it].calls(LIKE_BUTTON) }
        assertEquals("$what: one Like hook", 1, likes.size)
        val start = likes.single()
        for ((offset, register, hook) in listOf(Triple(0, found.like, LIKE_BUTTON), Triple(3, found.save, SAVE_BUTTON))) {
            val call = code[start + offset]
            assertTrue("$what: $hook", call.calls(hook))
            assertEquals("$what: $hook takes one register", 1, (call as RegisterRangeInstruction).registerCount)
            assertEquals("$what: $hook's button", register, call.startRegister)
            assertEquals("$what: its answer", Opcode.MOVE_RESULT_OBJECT, code[start + offset + 1].opcode)
            assertEquals("$what: over the button", register, (code[start + offset + 1] as OneRegisterInstruction).registerA)
            assertEquals("$what: the cast", Opcode.CHECK_CAST, code[start + offset + 2].opcode)
            assertEquals("$what: to the button class", found.type,
                ((code[start + offset + 2] as ReferenceInstruction).reference as TypeReference).type)
        }
        val row = code[start + 6]
        assertEquals("$what: the row follows", Opcode.INVOKE_STATIC_RANGE, row.opcode)
        val parameters = ((row as ReferenceInstruction).reference as MethodReference).parameterTypes.map(CharSequence::toString)
        assertEquals("$what: Like is the row's first button", found.type, parameters[found.like - (row as RegisterRangeInstruction).startRegister])
        assertEquals("$what: one Save hook", 1, code.count { it.calls(SAVE_BUTTON) })
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    private fun Instruction.calls(reference: String) = (this as? ReferenceInstruction)?.reference?.toString() == reference

    private companion object {
        const val STATE = "Lfixture/RowState;"
        const val COMPOSER = "Lfixture/Composer;"
        const val BUTTON = "Lfixture/RowButton;"
        const val RENDER = "Lfixture/ComposeRow;"
        const val LAYOUT = "Lfixture/RowLayout;"
        const val COMPOSE_ROW_BUTTONS = 5
        /** Where [render] calls the row's layout. */
        const val ROW_CALL = 13
        val FINAL = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value

        fun fixture(buttons: Int = 5): List<ClassDef> = listOf(state(), render(buttons))

        /** Feed's action-row state: a liked flag and a toString printing the like count's label. */
        fun state(): ClassDef {
            val printer = method(STATE, "toString", emptyList(), "Ljava/lang/String;", 2, """
                const-string v0, "$LIKE_COUNT_LABEL"
                return-object v0
            """, AccessFlags.PUBLIC.value)
            val fields = listOf(ImmutableField(STATE, "liked", "Z", FINAL, null, null, null))
            return ImmutableClassDef(STATE, FINAL, "Ljava/lang/Object;", null, null, null, fields, listOf(printer))
        }

        /**
         * The Compose render: static, taking the composer and the state, reading the liked flag, making
         * [buttons] buttons in v1 up and handing them, after the composer, to the row's layout in one range.
         */
        fun render(buttons: Int): ClassDef {
            val made = (1..buttons).joinToString("\n") { "new-instance v$it, $BUTTON\ninvoke-direct { v$it }, $BUTTON-><init>()V" }
            val layout = "$LAYOUT->lay($COMPOSER${BUTTON.repeat(buttons)}I)V"
            val body = """
                iget-boolean v0, p1, $STATE->liked:Z
                $made
                move-object/from16 v0, p0
                const/4 v${buttons + 1}, 0x0
                invoke-static/range { v0 .. v${buttons + 1} }, $layout
                return-void
            """
            val flags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value
            return ImmutableClassDef(RENDER, FINAL, "Ljava/lang/Object;", null, null, null, emptyList(),
                listOf(method(RENDER, "render", listOf(COMPOSER, STATE), "V", buttons + 4, body, flags)))
        }

        fun method(
            owner: String,
            name: String,
            parameters: List<String>,
            result: String,
            registers: Int,
            body: String,
            flags: Int,
        ): Method =
            MutableMethod(ImmutableMethod(owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, result,
                flags, null, null, ImmutableMethodImplementation(registers, emptyList(), null, null))).apply {
                addInstructionsWithLabels(0, body.trimIndent().lines().map(String::trim).filter(String::isNotEmpty).joinToString("\n"))
            }.let(ImmutableMethod::of)
    }
}
