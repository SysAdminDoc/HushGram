/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.extension

import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A model's held fields found through the cases of its refresh: each case reads the holder and the
 * tree, loads a field's hash right before it asks the tree with it, and writes the answer into the holder.
 */
class HeldFieldTest {
    /** The holder and the tree read before the hash is loaded right before the ask. */
    @Test
    fun aCaseLoadingTheHashRightBeforeItsAskIsStillFound() {
        assertHeld(classes(Layout.LOADED_BEFORE_ASK))
    }

    /**
     * 460's armeabi-v7a refresh hands a value to the holder's own setter (08aH.A09 calls 009H.ABf on
     * 386614098), which says the field. The write is the call, so a filter goes right before it.
     */
    @Test
    fun aCaseWritingThroughTheHoldersSetterIsFoundAndFiltered() {
        val classes = classes(Layout.THROUGH_SETTER)
        assertHeld(classes)

        val context = PatchContexts.of(classes)
        assertTrue(filterHeldWrite(MODEL, FIELD, FILTER))
        val refresh = context.mutableClassDefBy(MODEL).methods.single { it.name == "refresh" }.implementation!!.instructions.toList()
        val calls = refresh.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }.map { "${it.definingClass}->${it.name}" }
        assertEquals(listOf("$LIVE_TREE->getOptionalBooleanValueByHashCode", FILTER.substringBefore("("), "$VALUES->set"), calls)
        val filter = refresh.single { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.name == "filter" } as RegisterRangeInstruction
        assertEquals("the value the setter takes", 0, filter.startRegister)
    }

    /** A setter doing more than storing its one parameter doesn't say which field the case is for. */
    @Test
    fun aSetterDoingMoreIsNotTheField() {
        val classes = classes(Layout.SETTER_DOES_MORE)
        assertNull(classes.held())
        assertTrue(!PatchContexts.of(classes).let { _ -> filterHeldWrite(MODEL, FIELD, FILTER) })
    }

    private fun List<ClassDef>.held() = heldFieldIn(model(), FIELD) { type -> singleOrNull { it.type == type } }

    private fun assertHeld(classes: List<ClassDef>) {
        val held = requireNotNull(classes.held()) { "the held field wasn't found" }
        assertEquals("$MODEL->values:$VALUES", held.holder.text())
        assertEquals("$VALUES->ayf:$BOOLEAN", held.value.text())
        assertEquals("refresh", held.refresh.name)

        val context = PatchContexts.of(classes)
        val getter = heldGetter(MODEL, FIELD, BOOLEAN)
        assertNotNull("no getter was written for the held field", getter)
        val reads = getter!!.implementation!!.instructions.mapNotNull { (it as? ReferenceInstruction)?.reference as? FieldReference }
        assertEquals(listOf("$MODEL->values:$VALUES", "$VALUES->ayf:$BOOLEAN"), reads.map { it.text() })
    }

    private fun List<ClassDef>.model() = single { it.type == MODEL }

    private fun FieldReference.text() = "$definingClass->$name:$type"

    private enum class Layout { LOADED_BEFORE_ASK, THROUGH_SETTER, SETTER_DOES_MORE }

    private companion object {
        const val MODEL = "Lcom/example/held/Model;"
        const val VALUES = "Lcom/example/held/Values;"
        const val BOOLEAN = "Ljava/lang/Boolean;"
        const val FIELD = "is_ayf_media"
        const val FILTER = "Lcom/example/held/Filter;->filter($BOOLEAN)$BOOLEAN"
        val static = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value
        val final = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value

        /** The ask, its answer and the write into the holder, the same in every layout. */
        val ASK = listOf(
            "invoke-virtual {v1, v0}, $LIVE_TREE->getOptionalBooleanValueByHashCode(I)$BOOLEAN",
            "move-result-object v0",
            "iput-object v0, v2, $VALUES->ayf:$BOOLEAN",
            "return-void",
        )
        val READS = listOf("iget-object v2, p0, $MODEL->values:$VALUES", "iget-object v1, p0, $MODEL->tree:$LIVE_TREE")

        fun classes(layout: Layout): List<ClassDef> {
            val hash = "const v0, ${FIELD.hashCode()}"
            val body = when (layout) {
                Layout.LOADED_BEFORE_ASK -> READS + hash + ASK
                Layout.THROUGH_SETTER, Layout.SETTER_DOES_MORE ->
                    READS + hash + ASK.map { if (it.startsWith("iput-object")) "invoke-virtual {v2, v0}, $VALUES->set($BOOLEAN)V" else it }
            }
            val refresh = method("refresh", listOf(MODEL, "[I"), 4, body)
            val model = ImmutableClassDef(
                MODEL, final, "Ljava/lang/Object;", emptyList(), null, null,
                listOf(ImmutableField(MODEL, "values", VALUES, final, null, null, null), ImmutableField(MODEL, "tree", LIVE_TREE, final, null, null, null)),
                listOf(refresh),
            )
            val setter = MutableMethod(
                ImmutableMethod(
                    VALUES, "set", listOf(ImmutableMethodParameter(BOOLEAN, null, null)), "V", final, null, null,
                    ImmutableMethodImplementation(2, emptyList(), null, null),
                ),
            )
            val counted = listOf("invoke-virtual {p0}, Ljava/lang/Object;->notifyAll()V").takeIf { layout == Layout.SETTER_DOES_MORE }.orEmpty()
            setter.addInstructions(0, (counted + listOf("iput-object p1, p0, $VALUES->ayf:$BOOLEAN", "return-void")).joinToString("\n"))
            val values = ImmutableClassDef(
                VALUES, final, "Ljava/lang/Object;", emptyList(), null, null,
                listOf(ImmutableField(VALUES, "ayf", BOOLEAN, AccessFlags.PUBLIC.value, null, null, null)), listOf(ImmutableMethod.of(setter)),
            )
            return listOf(model, values)
        }

        fun method(name: String, parameters: List<String>, registers: Int, body: List<String>): Method {
            val mutable = MutableMethod(
                ImmutableMethod(
                    MODEL, name, parameters.map { ImmutableMethodParameter(it, null, null) }, "V", static, null, null,
                    ImmutableMethodImplementation(registers + parameters.size, emptyList(), null, null),
                ),
            )
            mutable.addInstructions(0, body.joinToString("\n"))
            return ImmutableMethod.of(mutable)
        }
    }
}
