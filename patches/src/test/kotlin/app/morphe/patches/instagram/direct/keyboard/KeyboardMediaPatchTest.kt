/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.keyboard

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.feed.commentlinebreaks.COMMENT_FIELD
import app.morphe.patches.instagram.feed.commentlinebreaks.EDITOR_INFO_HOOK
import app.morphe.patches.instagram.feed.commentlinebreaks.handEditorInfoToLineBreaks
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Keyboard GIFs and stickers in chats (#643): the message box's keyboard hook and the send screen it opens. */
class KeyboardMediaPatchTest {
    /**
     * On each build the message box field's onCreateInputConnection hands `this`, its EditorInfo and
     * its InputConnection to the hook right before its return, returns what the hook answers, and
     * nothing jumps past the hook onto the return. The patch's status goes on with it. Instagram's
     * send screen for shared media is there to open, and the extra naming a chat is in the app.
     * Line breaks in comments still finds its own hook site in the same method afterwards.
     */
    @Test
    fun eachBuildHandsTheMessageBoxConnectionOnAndHasTheSendScreen() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        for (bundle in bundles) {
            val name = bundle.parentFile.name + "/" + bundle.name
            val classes = FixtureDex.classes(bundle, setOf(COMMENT_FIELD, SEND_SCREEN))
            assertTrue("$name: Instagram's send screen for shared media", SEND_SCREEN in classes)
            assertTrue("$name: the extra naming a chat", FixtureDex.classesHolding(bundle, CHAT_EXTRA).isNotEmpty())
            val context = PatchContexts.of(classes.values + ExtensionDex.classDef(SETTINGS_STATUS))
            val stock = context.method(COMMENT_FIELD, "onCreateInputConnection").code()
            keyboardMediaPatch.execute(context)
            assertEquals("$name: the status is on", 1, (context.method(SETTINGS_STATUS, KEYBOARD_MEDIA_STATUS).code().first() as NarrowLiteralInstruction).narrowLiteral)

            val method = context.mutableClassDefBy(COMMENT_FIELD).methods.first { it.name == "onCreateInputConnection" }
            val code = method.code()
            val hook = code.indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString() == CONNECTION_HOOK }
            val call = code[hook] as FiveRegisterInstruction
            val registers = method.implementation!!.registerCount
            assertEquals("$name: three registers", 3, call.registerCount)
            assertEquals("$name: this", registers - 2, call.registerC)
            assertEquals("$name: the EditorInfo", registers - 1, call.registerD)
            assertEquals("$name: the answer comes back", Opcode.MOVE_RESULT_OBJECT, code[hook + 1].opcode)
            assertEquals("$name: into the connection", call.registerE, (code[hook + 1] as OneRegisterInstruction).registerA)
            assertEquals("$name: right before the return", Opcode.RETURN_OBJECT, code[hook + 2].opcode)
            assertEquals("$name: of the connection", call.registerE, (code[hook + 2] as OneRegisterInstruction).registerA)
            val landings = code.mapNotNull { (it as? BuilderOffsetInstruction)?.target?.location?.index }
            assertTrue("$name: nothing jumps past the hook onto the return: $landings", hook + 2 !in landings && hook + 1 !in landings)
            assertEquals("$name: the rest is Instagram's", stock.map { it.opcode },
                code.filterIndexed { at, _ -> at != hook && at != hook + 1 }.map { it.opcode })

            assertEquals("$name: Line breaks in comments still goes in", 1, handEditorInfoToLineBreaks())
            val both = method.code()
            val lineBreaks = both.indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString() == EDITOR_INFO_HOOK }
            assertEquals("$name: each hook once, then the return",
                listOf(CONNECTION_HOOK, "move-result", EDITOR_INFO_HOOK, "return"),
                both.subList(lineBreaks - 2, lineBreaks + 2).map { describe(it) })
        }
        assertEquals("every build is read", Fixtures.BUILDS, bundles.size)
    }

    /** A build with no field to hook keeps the switch hidden: the status stays off. */
    @Test
    fun noHookSiteLeavesTheStatusOff() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)))
        keyboardMediaPatch.execute(context)
        val status = context.method(SETTINGS_STATUS, KEYBOARD_MEDIA_STATUS).code()
        assertEquals(0, (status.first() as NarrowLiteralInstruction).narrowLiteral)
    }

    /** The hook the patch writes is in the KeyboardMedia the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(CONNECTION_HOOK.substringBefore("->")).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$CONNECTION_HOOK is not in the extension: $declared", CONNECTION_HOOK.substringAfter("->") in declared)
    }

    private fun describe(instruction: Instruction): String = when (instruction.opcode) {
        Opcode.MOVE_RESULT_OBJECT -> "move-result"
        Opcode.RETURN_OBJECT -> "return"
        else -> (instruction as? ReferenceInstruction)?.reference?.toString() ?: instruction.opcode.toString()
    }

    private fun BytecodePatchContext.method(type: String, name: String): Method = classDefBy(type).methods.first { it.name == name }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()
}
