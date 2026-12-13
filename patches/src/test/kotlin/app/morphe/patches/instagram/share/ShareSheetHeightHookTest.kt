/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.share

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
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
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableExceptionHandler
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.ImmutableTryBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Hide people until you search fits the share sheet to the search bar and the buttons while the
 * people are hidden (#1074): each of the sheet's three answers to its container's height questions
 * goes through the extension on its way out, and the bridges read the sheet's view and send it to
 * the height it stretches to. Only the share sheet's own answers, so no other sheet changes.
 */
class ShareSheetHeightHookTest {
    /** The hook and both bridges are in the ShareSheet the bundle ships, public and static. */
    @Test
    fun theHookAndBridgesAreInTheExtension() {
        val declared = ExtensionDex.classDef(SHEET_HEIGHT_TYPE).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (wanted in listOf(SHEET_SHARE.substringAfter("->"), "$SHEET_VIEW_BRIDGE(Ljava/lang/Object;)$VIEW", "$EXPAND_SHEET_BRIDGE(Ljava/lang/Object;)V")) {
            assertTrue("$wanted is not in the extension: $declared", wanted in declared)
        }
    }

    /**
     * Shaped like 458's sheet: each return of its three answers hands the answer and the sheet to the
     * extension and returns what it says, a branch onto a return landing on the hook, and the bridges
     * read the view through the interface and call the static method that stretches the sheet.
     */
    @Test
    fun eachAnswerGoesThroughTheExtension() {
        val context = PatchContexts.of(classes())
        val heights = context.findSheetHeights()
        assertEquals(FACE, heights.face)
        assertEquals("Dez", heights.view)
        assertEquals(setOf("EGn", "EuU", "Exw"), heights.shares.map { it.name }.toSet())
        assertEquals("A0S", heights.expand)
        val stock = classes().single { it.type == SHARE_SHEET }.methods.associate { it.name to it.visible() }

        context.hookSheetHeights(heights)

        for (share in heights.shares) assertHooked("fixture ${share.name}", context.sheetMethod(share.name), stock.getValue(share.name))
        val opening = context.sheetMethod("EGn")
        val code = opening.implementation!!.instructions.toList()
        val branch = code.indexOfFirst { it.opcode == Opcode.IF_EQZ }
        val hook = code.indexOfFirst { it.names(SHEET_SHARE) }
        assertEquals("the branch onto the return lands on the hook", hook, (code[branch] as BuilderOffsetInstruction).target.location.index)
        assertBridges("fixture", context, heights)
    }

    /** A second interface asking the same leaves the sheet's height alone and the rest goes in. */
    @Test
    fun aSecondInterfaceAskingTheSameLeavesTheHeight() = assertLeft(classes(secondFace = true))

    /** An answer that writes over `this` can't hand the sheet over at its returns. */
    @Test
    fun anAnswerWritingOverThisLeavesTheHeight() = assertLeft(classes(writesThis = true))

    /** A return inside a try block would put a call where the catch can't follow it. */
    @Test
    fun aReturnInsideATryLeavesTheHeight() = assertLeft(classes(tryReturn = true))

    /** Without the one static method stretching the sheet there's nothing to send it to its height with. */
    @Test
    fun noStretchOrTwoLeaveTheHeight() {
        assertLeft(classes(stretches = 0))
        assertLeft(classes(stretches = 2))
    }

    /**
     * On each declared build the sheet's height questions are found and each answer hooked. On 458's
     * 386421780 that's LX/0mdF;, the view Dez and the answers EGn (the height it opens at), EuU (the
     * height it stretches to) and Exw, and the stretch is A0S, which the search bar's focus calls.
     */
    @Test
    fun eachDeclaredBuildFitsTheSheet() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                fits(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    @Test
    fun eachOtherBuildFitsTheSheetToo() {
        for (base in Fixtures.otherBuilds()) fits(base, base.parentFile.name)
    }

    private fun fits(bundle: File, label: String) {
        val sheet = FixtureDex.classes(bundle, setOf(SHARE_SHEET)).getValue(SHARE_SHEET)
        val faces = FixtureDex.classes(bundle, sheet.interfaces.toSet()).values
        val context = PatchContexts.of(listOf(sheet) + faces + ImmutableClassDef.of(ExtensionDex.classDef(SHEET_HEIGHT_TYPE)))
        val heights = context.findSheetHeights()
        if ("386421780" in label) {
            assertEquals("$label: the interface", "LX/0mdF;", heights.face)
            assertEquals("$label: the view", "Dez", heights.view)
            assertEquals("$label: the answers", setOf("EGn", "EuU", "Exw"), heights.shares.map { it.name }.toSet())
            assertEquals("$label: the stretch", "A0S", heights.expand)
        }
        val stock = heights.shares.associate { share ->
            share.name to sheet.methods.single { it.name == share.name && it.parameterTypes.map(CharSequence::toString) == share.parameters }.visible()
        }

        context.hookSheetHeights(heights)

        for (share in heights.shares) assertHooked("$label ${share.name}", context.sheetMethod(share.name), stock.getValue(share.name))
        val hooked = context.mutableClassDefBy(SHARE_SHEET).methods.sumOf { method -> method.implementation?.instructions?.count { it.names(SHEET_SHARE) } ?: 0 }
        val returns = heights.shares.sumOf { share -> stock.getValue(share.name).count { it.opcode == Opcode.RETURN } }
        assertEquals("$label: one hook per return of the answers and none elsewhere", returns, hooked)
        assertBridges(label, context, heights)
    }

    private fun assertLeft(classes: List<ClassDef>) {
        val context = PatchContexts.of(classes)
        assertThrows(PatchException::class.java) { context.findSheetHeights() }
        assertNull(context.findSheetHeightsOrWarn())
    }

    /**
     * Right before each return: one plain call handing the extension `this` and the register the
     * return returns, then a move of its answer into that register. Otherwise the stock code as it was.
     */
    private fun assertHooked(what: String, method: Method, stock: List<Instruction>) {
        val code = method.visible()
        val self = method.implementation!!.registerCount - 2
        val returns = code.indices.filter { code[it].opcode == Opcode.RETURN }
        assertEquals("$what: as many returns as before", stock.count { it.opcode == Opcode.RETURN }, returns.size)
        for (at in returns) {
            val answer = (code[at] as OneRegisterInstruction).registerA
            val call = code[at - 2]
            assertTrue("$what: the hook two before the return at $at", call.names(SHEET_SHARE))
            assertEquals("$what: a plain call", Opcode.INVOKE_STATIC, call.opcode)
            call as FiveRegisterInstruction
            assertEquals("$what: this and the answer", listOf(self, answer), listOf(call.registerC, call.registerD).take(call.registerCount))
            assertEquals("$what: the answer moved back", Opcode.MOVE_RESULT, code[at - 1].opcode)
            assertEquals("$what: into the returned register", answer, (code[at - 1] as OneRegisterInstruction).registerA)
        }
        val kept = code.filterIndexed { index, _ -> returns.none { index == it - 1 || index == it - 2 } }
        assertEquals("$what: the stock code kept", stock.map { it.kind() }, kept.map { it.kind() })
    }

    private fun assertBridges(what: String, context: BytecodePatchContext, heights: SheetHeights) {
        val bridges = context.mutableClassDefBy(SHEET_HEIGHT_TYPE).methods
        fun texts(name: String) = bridges.single { it.name == name }.visible().map { it.opcode to (it as? ReferenceInstruction)?.reference?.toString() }
        assertEquals(
            "$what: the view bridge",
            listOf(
                Opcode.CHECK_CAST to heights.face,
                Opcode.INVOKE_INTERFACE to "${heights.face}->${heights.view}()$VIEW",
                Opcode.MOVE_RESULT_OBJECT to null,
                Opcode.RETURN_OBJECT to null,
            ),
            texts(SHEET_VIEW_BRIDGE),
        )
        assertEquals(
            "$what: the stretch bridge",
            listOf(
                Opcode.CHECK_CAST to SHARE_SHEET,
                Opcode.INVOKE_STATIC to "$SHARE_SHEET->${heights.expand}($SHARE_SHEET)V",
                Opcode.RETURN_VOID to null,
            ),
            texts(EXPAND_SHEET_BRIDGE),
        )
    }

    private fun BytecodePatchContext.sheetMethod(name: String): Method =
        mutableClassDefBy(SHARE_SHEET).methods.single { it.name == name && it.returnType == "F" }

    private fun Instruction.names(reference: String) = (this as? ReferenceInstruction)?.reference?.toString() == reference

    private fun Instruction.kind(): Opcode = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode

    private fun Method.visible(): List<Instruction> = implementation!!.instructions.filter { it.opcode != Opcode.NOP }

    private companion object {
        const val VIEW = "Landroid/view/View;"
        const val FACE = "Lfixture/SheetHeights;"
        const val OTHER_FACE = "Lfixture/OtherHeights;"
        const val CONTEXT = "Lfixture/Context;"
        const val CONTAINER = "Lfixture/Container;"
        const val REASON = "Lfixture/Reason;"
        const val FRAGMENT = "Landroidx/fragment/app/Fragment;"

        val INSTANCE = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
        val STATIC = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value
        val ASKED = AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value
        val INTERFACE = AccessFlags.PUBLIC.value or AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value

        fun parameters(vararg types: String) = types.map { ImmutableMethodParameter(it, null, null) }

        fun method(name: String, parameters: List<ImmutableMethodParameter>, returns: String, registers: Int, body: String, flags: Int = INSTANCE): Method {
            val method = MutableMethod(
                ImmutableMethod(SHARE_SHEET, name, parameters, returns, flags, null, null, ImmutableMethodImplementation(registers, emptyList(), null, null)),
            )
            method.addInstructionsWithLabels(0, body.trimIndent())
            return ImmutableMethod.of(method)
        }

        /** An interface asking for a view and three shares of a height, with two questions of other shapes. */
        fun face(type: String) = ImmutableClassDef(
            type, INTERFACE, "Ljava/lang/Object;", null, null, null, null,
            listOf(
                ImmutableMethod(type, "Dez", null, VIEW, ASKED, null, null, null),
                ImmutableMethod(type, "EGn", parameters(CONTEXT), "F", ASKED, null, null, null),
                ImmutableMethod(type, "EuU", parameters(CONTEXT), "F", ASKED, null, null, null),
                ImmutableMethod(type, "Exw", parameters(CONTEXT), "F", ASKED, null, null, null),
                ImmutableMethod(type, "Hk2", parameters(CONTEXT), "Z", ASKED, null, null, null),
                ImmutableMethod(type, "AW2", parameters("I"), "I", ASKED, null, null, null),
            ),
        )

        /**
         * Shaped like 458's share sheet: the view, the height it opens at (zero without a session, a
         * branch onto its return), the height it stretches to, a third answer asked of a helper, the
         * static method stretching it through the activity's container, and another static method
         * reaching the container without a constant. Each variant breaks one thing.
         */
        fun classes(
            secondFace: Boolean = false,
            writesThis: Boolean = false,
            tryReturn: Boolean = false,
            stretches: Int = 1,
        ): List<ClassDef> {
            val stretched = """
                invoke-virtual {p0}, $FRAGMENT->getActivity()Landroidx/fragment/app/FragmentActivity;
                move-result-object v0
                if-eqz v0, :done
                invoke-static {v0}, $CONTAINER->A00(Landroid/app/Activity;)$CONTAINER
                move-result-object p0
                if-eqz p0, :done
                sget-object v0, $REASON->A0F:$REASON
                invoke-virtual {p0, v0}, $CONTAINER->A0n($REASON)V
                :done
                return-void
            """
            val opening = method(
                "EGn", parameters(CONTEXT), "F", 8,
                """
                    const/4 v5, 0x0
                    if-eqz p1, :none
                    const v5, 0x3f28f5c3
                    :none
                    return v5
                """,
            )
            val stretchedTo = method(
                "EuU", parameters(CONTEXT), "F", 3,
                if (writesThis) {
                    """
                        const/4 p0, 0x0
                        const/high16 v0, 0x3f800000
                        return v0
                    """
                } else {
                    """
                        const/high16 v0, 0x3f800000
                        return v0
                    """
                },
            )
            val third = method(
                "Exw", parameters(CONTEXT), "F", 3,
                """
                    invoke-static {p1, p0}, Lfixture/Shares;->A00($CONTEXT$FACE)F
                    move-result v0
                    return v0
                """,
            ).let { plain ->
                if (!tryReturn) {
                    plain
                } else {
                    val code = plain.implementation!!.instructions.toList()
                    val units = code.sumOf { it.codeUnits }
                    ImmutableMethod(
                        SHARE_SHEET, plain.name, parameters(CONTEXT), "F", INSTANCE, null, null,
                        ImmutableMethodImplementation(3, code, listOf(ImmutableTryBlock(0, units, listOf(ImmutableExceptionHandler(null, 0)))), null),
                    )
                }
            }
            val methods = listOf(
                method("Dez", emptyList(), VIEW, 2, "iget-object v0, p0, $FRAGMENT->mView:$VIEW\nreturn-object v0"),
                opening,
                stretchedTo,
                third,
                method(
                    "A0T", parameters(SHARE_SHEET), "V", 2,
                    """
                        invoke-virtual {p0}, $FRAGMENT->getActivity()Landroidx/fragment/app/FragmentActivity;
                        move-result-object v0
                        invoke-static {v0}, $CONTAINER->A00(Landroid/app/Activity;)$CONTAINER
                        move-result-object v0
                        invoke-virtual {v0}, $CONTAINER->A10()Z
                        return-void
                    """,
                    STATIC,
                ),
            ) + (0 until stretches).map { method(if (it == 0) "A0S" else "A0R", parameters(SHARE_SHEET), "V", 2, stretched, STATIC) }
            val faces = listOfNotNull(FACE, OTHER_FACE.takeIf { secondFace })
            return listOf(
                ImmutableClassDef(SHARE_SHEET, INSTANCE, "Ljava/lang/Object;", faces, null, null, null, methods),
                face(FACE),
                face(OTHER_FACE),
                ImmutableClassDef.of(ExtensionDex.classDef(SHEET_HEIGHT_TYPE)),
            )
        }
    }
}
