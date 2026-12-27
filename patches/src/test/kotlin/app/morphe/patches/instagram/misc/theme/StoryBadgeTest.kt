/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.theme

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.ContractRules
import app.morphe.patches.instagram.DetachedCopy
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Accent color hands the + badge on Your story to AccentColor.storyBadge as Instagram's look loads
 * it from the theme, so it takes the picked color (#1238).
 */
class StoryBadgeTest {
    @Test
    fun theBadgeTheThemeNamesGoesToTheExtension() {
        val stock = builder(BUILDER)
        val context = PatchContexts.of(listOf(stock, extension()))

        tintStoryBadge()

        val before = stock.methods.single { it.name == "A0J" }.code()
        val after = context.mutableClassDefBy(BUILDER).methods.single { it.name == "A0J" }.code()
        val load = after.indexOfFirst { it.loads(EMPTY_STORY_BADGE) }
        assertEquals("the hook once", 1, after.count { it.calls(STORY_BADGE) })
        val at = load + 3
        val loader = after[at] as FiveRegisterInstruction
        assertEquals("Instagram's loader, on the id the theme named", LOADER, after[at].called().toString())
        assertEquals(listOf(5, 0), listOf(loader.registerC, loader.registerD))
        assertEquals(Opcode.MOVE_RESULT_OBJECT, after[at + 1].opcode)
        assertEquals(0, (after[at + 1] as OneRegisterInstruction).registerA)
        assertTrue(after[at + 2].calls(STORY_BADGE))
        assertEquals(0, (after[at + 2] as FiveRegisterInstruction).registerC)
        assertEquals(Opcode.RETURN_OBJECT, after[at + 3].opcode)
        assertEquals(0, (after[at + 3] as OneRegisterInstruction).registerA)
        assertEquals("Instagram's code kept, its indigo paths too", before.map { it.kind() }, (after.take(at) + after.drop(at + 4)).map { it.kind() })
    }

    @Test
    fun noBuilderOrTwoLeaveTheBadgeAlone() {
        val two = PatchContexts.of(listOf(builder(BUILDER), builder(TWIN), extension()))
        tintStoryBadge()
        for (type in listOf(BUILDER, TWIN)) {
            assertTrue(type, two.mutableClassDefBy(type).methods.flatMap { it.code() }.none { it.calls(STORY_BADGE) })
        }
        PatchContexts.of(listOf(extension())).let { _ -> tintStoryBadge() }
    }

    /** Where the loader's call is where the indigo look's path lands too, the hook would reach it, so it's left out. */
    @Test
    fun aReadFallingIntoTheSharedLoadIsLeftAlone() {
        val context = PatchContexts.of(listOf(builder(BUILDER, fallsThrough = true), extension()))
        tintStoryBadge()
        assertTrue(context.mutableClassDefBy(BUILDER).methods.flatMap { it.code() }.none { it.calls(STORY_BADGE) })
    }

    @Test
    fun anExtensionWithoutTheHookFailsThePatch() {
        val failure = assertThrows(PatchException::class.java) {
            PatchContexts.of(listOf(builder(BUILDER), classOf(ACCENT_COLOR))).let { _ -> tintStoryBadge() }
        }
        assertTrue(failure.message!!, failure.message!!.contains(STORY_BADGE))
    }

    @Test
    fun theContractsHoldTheHook() {
        val rule = "once-call $STORY_BADGE in (Landroid/content/Context;*)Landroid/graphics/drawable/Drawable; holding const:0x7f0403ec"
        assertTrue("no rule: $rule", ContractRules.readLines().any { it.trim() == rule })
        assertEquals("the rule's number", "const:0x${Integer.toHexString(EMPTY_STORY_BADGE)}", rule.substringAfterLast(' '))
    }

    /**
     * On every build one method, answering a Drawable for a Context, loads emptyStoryBadge, and it takes
     * the hook once: right after the theme read, Instagram's loader loads the id read, and the badge it
     * answers goes to the extension and is returned. The loader is the one its other badges come from.
     */
    @Test
    fun everyBuildHandsYourStorysBadgeToTheExtension() {
        val checked = builds()
        assertTrue("no fixture builds", checked.isNotEmpty())
        for ((code, bundle) in checked) {
            val loading = mutableListOf<ClassDef>()
            FixtureDex.forEach(bundle) { dex ->
                for (classDef in dex.classes) {
                    if (classDef.methods.any { method -> method.code().any { it.loads(EMPTY_STORY_BADGE) } }) loading += DetachedCopy.of(classDef)
                }
            }
            val context = PatchContexts.of(loading + ExtensionDex.classDef(ACCENT_COLOR))
            tintStoryBadge()

            val hooked = loading.flatMap { stock ->
                context.mutableClassDefBy(stock.type).methods.filter { method -> method.code().any { it.calls(STORY_BADGE) } }
                    .map { method -> stock.methods.single { it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) } to method }
            }
            assertEquals("$code: one builder, ${hooked.map { "${it.first.definingClass}->${it.first.name}" }}", 1, hooked.size)
            val (stock, method) = hooked.single()
            val where = "$code: ${stock.definingClass}->${stock.name}"
            assertEquals("$where: answers a Drawable", DRAWABLE, method.returnType)
            assertEquals("$where: for a Context", CONTEXT, method.parameterTypes.first().toString())
            val before = stock.code()
            val after = method.code()
            assertEquals("$where: once", 1, after.count { it.calls(STORY_BADGE) })
            val load = after.indexOfFirst { it.loads(EMPTY_STORY_BADGE) }
            val read = after[load + 1]
            assertEquals("$where: the theme read", Opcode.INVOKE_STATIC, read.opcode)
            assertEquals("$where: a (Context, int)int", listOf(CONTEXT, "I"), read.called()!!.parameterTypes.map(Any::toString))
            assertEquals("$where: a (Context, int)int", "I", read.called()!!.returnType)
            val resolved = (after[load + 2] as OneRegisterInstruction).registerA
            assertEquals("$where: its answer kept", Opcode.MOVE_RESULT, after[load + 2].opcode)
            val at = load + 3
            val loader = after[at].called()!!
            assertEquals("$where: the loader", listOf(CONTEXT, "I"), loader.parameterTypes.map(Any::toString))
            assertEquals("$where: the loader", DRAWABLE, loader.returnType)
            assertEquals("$where: on the read's context and answer", listOf((read as FiveRegisterInstruction).registerC, resolved),
                (after[at] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD) })
            assertTrue("$where: the loader the other badges come from", before.count { it.called()?.toString() == loader.toString() } >= 2)
            assertEquals("$where: the badge", resolved, (after[at + 1] as OneRegisterInstruction).registerA)
            assertTrue("$where: to the extension", after[at + 2].calls(STORY_BADGE))
            assertEquals("$where: the badge", resolved, (after[at + 2] as FiveRegisterInstruction).registerC)
            assertEquals("$where: and returned", Opcode.RETURN_OBJECT, after[at + 3].opcode)
            assertEquals("$where: and returned", resolved, (after[at + 3] as OneRegisterInstruction).registerA)
            assertEquals("$where: Instagram's code kept", before.map { it.kind() }, (after.take(at) + after.drop(at + 4)).map { it.kind() })
        }
    }

    private fun builds(): Map<String, File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val declared = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
        return (declared + Fixtures.otherBuilds()).associateBy { file ->
            (if (file.extension == "apks") file.nameWithoutExtension else file.parentFile.name).substringAfterLast('-')
        }.toSortedMap()
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.loads(literal: Int) = (this as? NarrowLiteralInstruction)?.narrowLiteral == literal

    private fun Instruction.called(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.calls(reference: String) = called()?.toString() == reference

    /** An instruction as its opcode and what it names or loads, for comparing code. */
    private fun Instruction.kind(): String =
        "$opcode ${(this as? ReferenceInstruction)?.reference ?: (this as? NarrowLiteralInstruction)?.narrowLiteral ?: ""}"

    private companion object {
        const val CONTEXT = "Landroid/content/Context;"
        const val DRAWABLE = "Landroid/graphics/drawable/Drawable;"
        const val BUILDER = "LX/builder;"
        const val TWIN = "LX/twin;"
        const val LOADER = "LX/loader;->A00(Landroid/content/Context;I)Landroid/graphics/drawable/Drawable;"
        const val RESOLVE = "LX/theme;->A0X(Landroid/content/Context;I)I"

        fun extension(): ClassDef = classOf(
            ACCENT_COLOR,
            method(ACCENT_COLOR, "storyBadge", listOf(DRAWABLE), 0, "return-void", static = true),
        )

        /**
         * A badge builder like 460's: a server test's indigo look loads black, white or layered badges
         * by id, and Instagram's own look reads emptyStoryBadge's drawable id from the theme, then jumps
         * to the load the indigo look's plain badges share. With [fallsThrough] the read runs straight
         * into that load.
         */
        fun builder(type: String, fallsThrough: Boolean = false): ClassDef {
            val plain = """
                const v0, 0x7f0807e5
                if-eqz p3, :load
                const v0, 0x7f0807e7
            """
            val control = """
                const v0, 0x7f0403ec
                invoke-static { p1, v0 }, $RESOLVE
                move-result v0
            """
            val body = """
                invoke-static { }, LX/look;->A05()I
                move-result v1
                const/4 v0, 0x1
                if-ne v1, v0, :control
                if-eqz p2, :plain
                const v0, 0x7f0807e4
                invoke-static { p1, v0 }, $LOADER
                move-result-object v1
                return-object v1
            """ + if (fallsThrough) {
                """
                    :plain
                    $plain
                    goto :load
                    :control
                    $control
                """
            } else {
                """
                    :control
                    $control
                    goto :load
                    :plain
                    $plain
                """
            } + """
                :load
                invoke-static { p1, v0 }, $LOADER
                move-result-object v1
                return-object v1
            """
            val build = method(type, "A0J", listOf(CONTEXT, "Ljava/lang/Integer;", "Z"), 4, body.trimIndent(), static = false, returns = DRAWABLE)
            return classOf(type, build)
        }

        fun method(type: String, name: String, parameters: List<String>, locals: Int, body: String, static: Boolean, returns: String = "V"): Method {
            val registers = locals + parameters.size + if (static) 0 else 1
            return ImmutableMethod.of(
                MutableMethod(
                    ImmutableMethod(
                        type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns,
                        AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0), null, null,
                        ImmutableMethodImplementation(registers, emptyList(), null, null),
                    ),
                ).apply { addInstructions(0, body.trim()) },
            )
        }

        fun classOf(type: String, vararg methods: Method): ClassDef = ImmutableClassDef(
            type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, methods.toList(),
        )
    }
}
