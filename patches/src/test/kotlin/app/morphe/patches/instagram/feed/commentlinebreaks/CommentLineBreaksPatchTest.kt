/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.commentlinebreaks

import app.morphe.ExtensionDex
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import app.morphe.Fixtures
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction

/** Line breaks in comments (#1189): its own status, and a keyboard hook the extension really has. */
class CommentLineBreaksPatchTest {
    /**
     * On each build the comment field's onCreateInputConnection hands its EditorInfo (p1, nothing
     * writes it) to the hook right before each return, and nothing else in it changes.
     */
    @Test
    fun eachBuildHandsTheCommentFieldsKeyboardInfoOn() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        for (bundle in bundles) {
            val name = bundle.parentFile.name + "/" + bundle.name
            val context = PatchContexts.of(FixtureDex.classes(bundle, setOf(COMMENT_FIELD)).values)
            val stock = context.method(COMMENT_FIELD, "onCreateInputConnection").code()
            assertEquals("$name: one return", 1, context.handEditorInfoToLineBreaks())
            val method = context.mutableClassDefBy(COMMENT_FIELD).methods.first { it.name == "onCreateInputConnection" }
            val code = method.code()
            val hook = code.indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString() == EDITOR_INFO_HOOK }
            val editorInfo = method.implementation!!.registerCount - 1
            assertEquals("$name: the EditorInfo", editorInfo, (code[hook] as RegisterRangeInstruction).startRegister)
            assertEquals("$name: right before the return", Opcode.RETURN_OBJECT, code[hook + 1].opcode)
            assertEquals("$name: the rest is Instagram's", stock.map { it.opcode }, code.filterIndexed { at, _ -> at != hook }.map { it.opcode })
        }
        assertEquals("every build is read", Fixtures.BUILDS, bundles.size)
    }

    /** The patch switches its status method on and leaves the others as they were. */
    @Test
    fun theStatusMethodIsSwitchedOn() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)))
        commentLineBreaksPatch.execute(context)
        val status = context.method(SETTINGS_STATUS, COMMENT_LINE_BREAKS_STATUS).code()
        assertEquals(1, (status.first() as NarrowLiteralInstruction).narrowLiteral)
        val other = context.method(SETTINGS_STATUS, "commentKeyboard").code()
        assertEquals("another patch's status is still off", 0, (other.first() as NarrowLiteralInstruction).narrowLiteral)
    }

    /** The hook the patch writes is in the CommentLineBreaks the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(EDITOR_INFO_HOOK.substringBefore("->")).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$EDITOR_INFO_HOOK is not in the extension: $declared", EDITOR_INFO_HOOK.substringAfter("->") in declared)
    }

    private fun BytecodePatchContext.method(type: String, name: String): Method = classDefBy(type).methods.first { it.name == name }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()
}
