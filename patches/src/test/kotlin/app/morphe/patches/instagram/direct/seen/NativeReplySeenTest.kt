/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.seen

import app.morphe.ExtensionDex
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.direct.seen.NativeThreadSeenTest.Companion.threadClasses
import app.morphe.patches.instagram.direct.seen.NativeVisualSeenTest.Companion.fixtures
import app.morphe.patches.instagram.direct.seen.NativeVisualSeenTest.Companion.otherBuilds
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.util.ControlFlow
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Mark a chat seen when you reply, on each build's own composer and receipt classes. */
class NativeReplySeenTest {
    @Test fun declaredBuildsHookTheComposerSend() = fixtures { check(it) }

    @Test fun eachOtherBuildHooksTheComposerSend() = otherBuilds { check(it) }

    private fun check(bundle: File) {
        val classes = threadClasses(bundle).toMutableMap()
        // Some builds ask a Redex pool for the send's name, so the slice takes the pool too. 457 pools
        // the scheduled send's name as well.
        val loading = FixtureDex.classesLoading(bundle, "direct_composer_send_text")
        val scheduling = FixtureDex.classesLoading(bundle, "direct_schedule_message").associateBy { it.type }
        val composers = loading.filter { candidate -> candidate.methods.any { it.isComposerSend(scheduling) } }.associateBy { it.type }
        assertEquals("one class has the composer's send", 1, composers.size)
        classes += loading.associateBy { it.type } + scheduling
        val send = composers.values.single().methods.single { it.isComposerSend(scheduling) }
        // The static call reading the thread id, its class and the chat handle's.
        val needs = mutableSetOf<String>()
        for (instruction in send.visualCode()) {
            val call = instruction.visualReference() as? MethodReference ?: continue
            if (instruction.opcode == Opcode.INVOKE_STATIC && call.parameterTypes.size == 1 && call.returnType == "Ljava/lang/String;" &&
                call.parameterTypes[0].startsWith("LX/")
            ) {
                needs += call.definingClass
                needs += call.parameterTypes[0].toString()
            }
        }
        classes += FixtureDex.classes(bundle, needs - classes.keys)
        classes[INSTAGRAM_CHATS] = ImmutableClassDef.of(ExtensionDex.classDef(INSTAGRAM_CHATS))

        // The receipt's own class holds the sender field, so it joins the slice once the finder names it.
        val first = PatchContexts.of(classes.values).findThreadSeen()
        classes += FixtureDex.classes(bundle, setOf(first.mutation) - classes.keys)
        val context = PatchContexts.of(classes.values)
        val seen = context.findThreadSeen()
        val found = context.findReplySeen(seen)
        assertNotNull("${bundle.parentFile.name}: the composer's send resolves", found)
        found!!
        assertEquals(send.definingClass, found.send.definingClass)
        assertEquals(Opcode.RETURN, found.send.getInstruction(found.returnAt).opcode)
        val before = found.send.visualCode().size
        writeReplySeen(found)
        val after = found.send.visualCode()
        val hooked = after.indexOfFirst { (it.visualReference() as? MethodReference)?.toString() == REPLIED }
        assertTrue("the hook calls the extension before the return", hooked in 0 until after.size - 1)
        assertEquals("the original return follows the hook", Opcode.RETURN, after[hooked + 1].opcode)
        assertTrue("only the hook's five instructions were added", after.count { it.opcode != Opcode.NOP } - before >= 5)
        val bridges = context.mutableClassDefBy(INSTAGRAM_CHATS).methods.associateBy { it.name }
        assertTrue(bridges.getValue("composerThread").visualCode().any { it.opcode == Opcode.INVOKE_STATIC })
        assertTrue(bridges.getValue("receiptSender").visualCode().any { it.opcode == Opcode.IGET_OBJECT })
    }

    @Test fun declaredBuildsHookTheQueuedSend() = fixtures { checkQueued(it) }

    @Test fun eachOtherBuildHooksTheQueuedSend() = otherBuilds { checkQueued(it) }

    /**
     * A GIF, a sticker, a photo or video, a voice message, the heart and a shared reel all go through
     * the mutation queue's dispatch as a message task, the way typed text does (#922).
     */
    private fun checkQueued(bundle: File) {
        val classes = threadClasses(bundle).toMutableMap()
        // The text message's task answers its name, pooled on some builds, and extends the class
        // every message sent into a chat does.
        val texts = FixtureDex.classesLoading(bundle, SEND_TEXT_MESSAGE)
        classes += texts.associateBy { it.type }
        classes += FixtureDex.classes(bundle, texts.mapNotNull { it.superclass }.toSet() - classes.keys)
        classes[INSTAGRAM_CHATS] = ImmutableClassDef.of(ExtensionDex.classDef(INSTAGRAM_CHATS))
        val first = PatchContexts.of(classes.values).findThreadSeen()
        classes += FixtureDex.classes(bundle, setOf(first.mutation) - classes.keys)
        val context = PatchContexts.of(classes.values)
        val seen = context.findThreadSeen()
        val found = context.findSentSeen(seen)
        val name = bundle.parentFile.name + "/" + bundle.name
        assertNotNull("$name: the queue's dispatch resolves", found)
        found!!
        val task = found.dispatch.parameterTypes.single().toString()
        assertEquals("$name: the dispatch takes the task the receipt's handler does", seen.handler.parameterTypes[2].toString(), task)
        assertEquals("Z", found.dispatch.returnType)
        val message = classes.getValue(found.message)
        assertEquals("$name: every message sent into a chat is a task", task, message.superclass)
        assertTrue("$name: the text message is one", texts.any { it.superclass == found.message })
        assertEquals("Ljava/util/List;", found.chats.type)
        assertEquals(found.message, found.chats.definingClass)
        assertEquals(USER_SESSION, found.session.type)
        assertEquals(found.dispatch.definingClass, found.session.definingClass)

        val stock = found.dispatch.visualCode()
        assertEquals(Opcode.RETURN, stock[found.returnAt].opcode)
        assertEquals("the dispatch answers once", 1, stock.count { it.opcode == Opcode.RETURN })
        val flow = ControlFlow.of(found.dispatch)
        assertTrue("$name: no try block covers the return", flow.exceptional[found.returnAt].isEmpty())
        assertTrue("$name: nor the instruction before it", flow.exceptional[found.returnAt - 1].isEmpty())
        writeSentSeen(found)
        val after = found.dispatch.visualCode()
        val hooked = after.indices.filter { (after[it].visualReference() as? MethodReference)?.toString() == SENT }
        assertEquals("$name: the dispatch calls the extension once", 1, hooked.size)
        val at = hooked.single()
        assertEquals("the original return follows the hook", Opcode.RETURN, after[at + 1].opcode)
        assertEquals(found.answer, (after[at + 1] as OneRegisterInstruction).registerA)
        assertEquals("only the hook's five instructions were added", 5,
            after.count { it.opcode != Opcode.NOP } - stock.count { it.opcode != Opcode.NOP })
        val (session, handed, answer) = (after[at] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD, it.registerE) }
        val self = found.dispatch.localRegisterCount()
        assertEquals(Opcode.MOVE_OBJECT_FROM16, after[at - 4].opcode)
        assertEquals("the account comes off the queue itself", self, (after[at - 4] as TwoRegisterInstruction).registerB)
        assertEquals(found.session.toString(), (after[at - 3].visualReference() as FieldReference).toString())
        assertEquals(session, (after[at - 3] as TwoRegisterInstruction).registerA)
        assertEquals("the task is the dispatch's own parameter", found.dispatch.parameterRegisterNumber(0),
            (after[at - 2] as TwoRegisterInstruction).registerB)
        assertEquals(handed, (after[at - 2] as TwoRegisterInstruction).registerA)
        assertEquals("the answer is the one the return gives", found.answer, (after[at - 1] as TwoRegisterInstruction).registerB)
        assertEquals(answer, (after[at - 1] as TwoRegisterInstruction).registerA)

        val bridges = context.mutableClassDefBy(INSTAGRAM_CHATS).methods.associateBy { it.name }
        val check = bridges.getValue("isSentMessage").visualCode().first()
        assertEquals(Opcode.INSTANCE_OF, check.opcode)
        assertEquals(found.message, (check.visualReference() as TypeReference).type)
        val read = bridges.getValue("sentChats").visualCode()
        assertEquals(found.message, (read[0].visualReference() as TypeReference).type)
        assertEquals(found.chats.toString(), (read[1].visualReference() as FieldReference).toString())
    }

    private companion object {
        fun com.android.tools.smali.dexlib2.iface.Method.isComposerSend(pools: Map<String, ClassDef>) =
            returnType == "Z" && parameterTypes.map(Any::toString) == listOf("Landroid/text/Editable;", "Ljava/lang/Long;", "Ljava/lang/String;") &&
                FixtureDex.loads(this, "direct_schedule_message", pools)
    }
}
