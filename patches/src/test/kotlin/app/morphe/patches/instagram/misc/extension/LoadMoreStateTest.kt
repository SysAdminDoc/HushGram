/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.extension

import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a list's load more state calls whether it's loading, by its kept name or by the row's look picker. */
class LoadMoreStateTest {
    /** 460's 32-bit builds rename isLoading, so it's the question the picker asks before any other. */
    @Test
    fun aRenamedQuestionIsTheOneThePickerAsksFirst() {
        val renamed = anInterface(STATE, "Eci", "EXz")
        val row = classDef(ROW, listOf(STATE), listOf(answers(ROW, "Eci"), answers(ROW, "EXz")))
        val other = anInterface("Lfixture/Other;", "Eci")
        val context = PatchContexts.of(listOf(button(), picker("Eci", "EXz"), renamed, row, other))
        assertEquals("Eci", context.loadingQuestion(renamed))
        assertEquals("Eci", context.loadingQuestion(row))
        assertNull("no load more state", context.loadingQuestion(other))
        assertEquals("the kept name wins", IS_LOADING, context.loadingQuestion(anInterface(STATE, "EXz", IS_LOADING)))
    }

    /** Where a build keeps the name, the picker's first question is it, which is what names it where it's renamed. */
    @Test
    fun eachBuildsPickerAsksWhetherItsLoadingFirst() {
        val bundles = Fixtures.files { it.extension == "apks" && it.name.contains("-${Fixtures.VERSION}-") } + Fixtures.otherBuilds()
        var kept = 0
        for (bundle in bundles) {
            val classes = FixtureDex.loadMoreState(bundle)
            val state = classes.single { it.type == LOAD_MORE_BUTTON }.methods.single { it.name == SET_VIEW_TYPE }.parameterTypes.first().toString()
            val declared = FixtureDex.classes(bundle, setOf(state)).values.single()
            val first = classes.flatMap { it.methods }.single {
                it.returnType == "Ljava/lang/Integer;" && it.parameterTypes.map(CharSequence::toString) == listOf(state)
            }.firstQuestionOf(state)
            assertEquals("${bundle.name}: $state", first, PatchContexts.of(classes + declared).loadingQuestion(declared))
            if (declared.declaresQuestion(IS_LOADING)) {
                assertEquals("${bundle.name}: the kept name", IS_LOADING, first)
                kept++
            }
        }
        assertEquals("the arm64 bundle keeps the name", true, kept > 0)
    }

    private fun button() = classDef(LOAD_MORE_BUTTON, null, listOf(method(LOAD_MORE_BUTTON, SET_VIEW_TYPE, listOf(STATE, "Lfixture/Callback;"), "V", false, """
        invoke-static { p1 }, $PICKER->pick($STATE)Ljava/lang/Integer;
        return-void
    """)))

    private fun picker(vararg asks: String) = classDef(PICKER, null, listOf(method(PICKER, "pick", listOf(STATE), "Ljava/lang/Integer;", true,
        asks.joinToString("\n") { "invoke-interface { p0 }, $STATE->$it()Z\nmove-result v0" } + "\nconst/4 v0, 0x0\nreturn-object v0")))

    private fun answers(type: String, name: String) = method(type, name, emptyList(), "Z", false, "const/4 v0, 0x0\nreturn v0")

    private fun anInterface(type: String, vararg names: String): ClassDef = ImmutableClassDef(
        type, AccessFlags.PUBLIC.value or AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value, "Ljava/lang/Object;", null, null, null, emptyList(),
        names.map { ImmutableMethod(type, it, emptyList(), "Z", AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, null, null, null) },
    )

    private fun classDef(type: String, interfaces: List<String>?, methods: List<Method>): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", interfaces, null, null, emptyList(), methods)

    private fun method(type: String, name: String, parameters: List<String>, returns: String, static: Boolean, body: String): Method {
        val flags = AccessFlags.PUBLIC.value or if (static) AccessFlags.STATIC.value else 0
        val registers = 1 + parameters.size + if (static) 0 else 1
        val mutable = MutableMethod(ImmutableMethod(type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
            ImmutableMethodImplementation(registers, emptyList(), null, null)))
        mutable.addInstructions(0, body.trimIndent())
        return ImmutableMethod.of(mutable)
    }

    private companion object {
        const val STATE = "Lfixture/State;"
        const val PICKER = "Lfixture/Picker;"
        const val ROW = "Lfixture/Row;"
    }
}
