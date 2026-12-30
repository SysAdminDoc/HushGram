/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.reels

import app.morphe.ExtensionDex
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bridges every switch keyed on a chat's Reels viewer reads it through (#804): where the viewer
 * was opened, and the chat's data its config holds. Also the chat reels bridge telling whether that
 * chat has disappearing messages on, which the data's toString appends right after ", isCutoverOrDm="
 * (ClipsViewerDirectData->A0A on 386614099, filled from the chat's disappearing messages mode, #979).
 */
class ViewerChatPatchTest {
    private val text = "Ljava/lang/String;"
    private val append = "Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;"
    private val appendFlag = "Ljava/lang/StringBuilder;->append(Z)Ljava/lang/StringBuilder;"
    private val flagRead = "iget-boolean v2, p0, $DIRECT_DATA->dm:Z"
    private val flagLabel = "const-string v1, \"$DISAPPEARING_LABEL\""

    /**
     * The chat data's toString as 460 has it (386614099): every field read up front, whether the chat
     * has disappearing messages on among them, then each appended after its label.
     */
    private val disappearingText = listOf(
        flagRead,
        "iget-object v3, p0, $DIRECT_DATA->other:$text",
        "new-instance v0, Ljava/lang/StringBuilder;",
        "invoke-direct {v0}, Ljava/lang/StringBuilder;-><init>()V",
        "const-string v1, \"ClipsViewerDirectData(otherId=\"",
        "invoke-virtual {v0, v1}, $append",
        "invoke-virtual {v0, v3}, $append",
        flagLabel,
        "invoke-virtual {v0, v1}, $append",
        "invoke-virtual {v0, v2}, $appendFlag",
    ).joinToString("\n")

    @Test
    fun theBridgesAreInTheExtension() {
        val declared = ExtensionDex.classDef(VIEWER_CHAT).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (bridge in listOf("viewerSource(Ljava/lang/Object;)Ljava/lang/Object;", "chatData(Ljava/lang/Object;)Ljava/lang/Object;")) {
            assertTrue("$bridge is not in the extension: $declared", bridge in declared)
        }
    }

    @Test
    fun aViewersSourceAndChatAreReadOffItsConfig() {
        val context = context()
        val found = findViewerChat()
        assertEquals("$VIEWER_CONFIG->source:$VIEWER_SOURCE", found.source)
        assertEquals("$VIEWER_CONFIG->direct:$DIRECT_DATA", found.direct)

        readViewerChats(found)
        val bridges = context.mutableClassDefBy(VIEWER_CHAT).methods.groupBy { it.name }
        for ((bridge, field) in listOf("viewerSource" to found.source, "chatData" to found.direct)) {
            val code = bridges.getValue(bridge).single().code()
            assertEquals(bridge, listOf(VIEWER_CONFIG, field, null), code.take(3).map { it.text() })
            assertEquals(bridge, Opcode.RETURN_OBJECT, code[2].opcode)
        }
    }

    @Test
    fun aBuildItCantReadFailsBeforeAnythingChanges() {
        val cases = listOf(
            context(sources = 2) to "$VIEWER_CONFIG holds 2 $VIEWER_SOURCE fields, not one",
            context(directs = 0) to "$VIEWER_CONFIG holds 0 $DIRECT_DATA fields, not one",
        )
        for ((context, expected) in cases) {
            val refusal = assertThrows(PatchException::class.java) { PatchContexts.on(context) { findViewerChat() } }
            assertTrue("${refusal.message} should name $expected", refusal.message!!.contains(expected))
            assertTrue(refusal.message!!.startsWith("Reels viewers from chats: "))
            val stubs = context.mutableClassDefBy(VIEWER_CHAT).methods.single { it.name == "chatData" }.code()
            assertEquals("nothing changed", ExtensionDex.classDef(VIEWER_CHAT).methods.single { it.name == "chatData" }
                .implementation!!.instructions.count(), stubs.size)
        }
    }

    /** Whether the chat has disappearing messages on is the boolean toString appends right after its label, read plain, through a copy or after a pooled label. */
    @Test
    fun aChatsDisappearingMessagesAreWhatToStringAppendsAfterTheirLabel() {
        val copied = disappearingText.swap(flagRead, "iget-boolean v1, p0, $DIRECT_DATA->dm:Z\nmove v2, v1")
        val pooled = disappearingText.swap(flagLabel, "const/4 v1, 0x2\ninvoke-static {v1}, $POOL->A00(I)$text\nmove-result-object v1")
        for ((what, segment) in listOf("plain" to disappearingText, "copied" to copied, "pooled" to pooled)) {
            val context = context(disappearing = segment)
            val found = findDisappearingChat()
            assertEquals(what, "$VIEWER_CONFIG->direct:$DIRECT_DATA", found.direct)
            assertEquals(what, "$DIRECT_DATA->dm:Z", found.flag)
            readDisappearingChats(found)
            val bridge = context.mutableClassDefBy(CHAT_REELS).methods.single { it.name == "disappearingChat" }.code()
            assertEquals(what, listOf(VIEWER_CONFIG, found.direct, null, null, null, found.flag, null), bridge.take(7).map { it.text() })
            assertEquals(
                "$what: a config holding no chat answers false",
                listOf(Opcode.IF_NEZ, Opcode.CONST_4, Opcode.RETURN), bridge.subList(2, 5).map { it.opcode },
            )
            assertEquals("$what: false", 0, (bridge[3] as NarrowLiteralInstruction).narrowLiteral)
            assertEquals("$what: the flag's answer", Opcode.RETURN, bridge[6].opcode)
            val address = IntArray(bridge.size + 1)
            bridge.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
            assertEquals("$what: the chat goes on to its flag", 5, address.indexOf(address[2] + (bridge[2] as OffsetInstruction).codeOffset))
        }
    }

    @Test
    fun aChatsDisappearingMessagesItCantReadFailBeforeAnythingChanges() {
        val cases = listOf(
            context(directs = 0) to "$VIEWER_CONFIG holds 0 $DIRECT_DATA fields, not one",
            context(disappearing = disappearingText.swap(flagLabel, "const-string v1, \", isCutover=\"")) to
                "names \"$DISAPPEARING_LABEL\" 0 times, not once",
            context(disappearing = disappearingText.swap(flagLabel, "$flagLabel\nconst-string v1, \"x\"")) to
                "doesn't append \"$DISAPPEARING_LABEL\" right after loading it",
            context(disappearing = disappearingText.swap(appendFlag, "Ljava/lang/StringBuilder;->append(I)Ljava/lang/StringBuilder;")) to
                "doesn't append a boolean right after \"$DISAPPEARING_LABEL\"",
            context(disappearing = disappearingText.swap(flagRead, "const/4 v2, 0x1")) to "that isn't one of its own fields",
            context(disappearing = disappearingText.swap(flagRead, "$flagRead\nif-eqz v2, :flag\nnop\n:flag")) to
                "branches between reading the chat's disappearing messages and appending them",
            context(disappearing = disappearingText.swap(flagRead, "iget-boolean v2, p0, $VIEWER_CONFIG->dm:Z")) to "not a boolean field of its own",
        )
        val stub = ExtensionDex.classDef(CHAT_REELS).methods.single { it.name == "disappearingChat" }.implementation!!.instructions.count()
        for ((context, expected) in cases) {
            val refusal = assertThrows(PatchException::class.java) { PatchContexts.on(context) { findDisappearingChat() } }
            assertTrue("${refusal.message} should name $expected", refusal.message!!.contains(expected))
            assertTrue(refusal.message!!.startsWith("Swipe through a chat's reels: "))
            val bridge = context.mutableClassDefBy(CHAT_REELS).methods.single { it.name == "disappearingChat" }.code()
            assertEquals("nothing changed", stub, bridge.size)
        }
    }

    /** This text with [find], which it holds exactly once, replaced by [put]. */
    private fun String.swap(find: String, put: String): String {
        assertEquals("\"$find\" in the fixture", 1, split(find).size - 1)
        return replace(find, put)
    }

    /**
     * Shaped like 460's ClipsViewerDirectData.toString: the fields read first, then each appended after
     * its label. The config holds [sources] viewer sources and [directs] chat data fields. The toString
     * up to its result is [disappearing], whose pooled label is asked of a Redex string pool by number,
     * as 386314286 has its labels.
     */
    private fun context(
        sources: Int = 1,
        directs: Int = 1,
        disappearing: String = disappearingText,
    ): BytecodePatchContext {
        val body = """
            $disappearing
            invoke-virtual {v0}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;
            move-result-object v0
            return-object v0
        """
        val flags = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
        val toString = method(DIRECT_DATA, "toString", text, 4, flags, body)
        val poolFlags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value
        val ask = method(POOL, "A00", text, 1, poolFlags, POOL_CASES, listOf("I"))
        val configFields = List(sources) { ImmutableField(VIEWER_CONFIG, if (it == 0) "source" else "source$it", VIEWER_SOURCE, flags, null, null, null) } +
            List(directs) { ImmutableField(VIEWER_CONFIG, if (it == 0) "direct" else "direct$it", DIRECT_DATA, flags, null, null, null) } +
            ImmutableField(VIEWER_CONFIG, "thread", text, flags, null, null, null) +
            ImmutableField(VIEWER_CONFIG, "NONE", VIEWER_CONFIG, flags or AccessFlags.STATIC.value, null, null, null)
        val dataFields = listOf("thread", "other").map { ImmutableField(DIRECT_DATA, it, text, flags, null, null, null) } +
            ImmutableField(DIRECT_DATA, "dm", "Z", flags, null, null, null)
        val classes: List<ClassDef> = listOf(
            classDef(VIEWER_CONFIG, emptyList(), configFields),
            classDef(DIRECT_DATA, listOf(toString), dataFields),
            classDef(POOL, listOf(ask), emptyList()),
            ImmutableClassDef.of(ExtensionDex.classDef(VIEWER_CHAT)),
            ImmutableClassDef.of(ExtensionDex.classDef(CHAT_REELS)),
        )
        return PatchContexts.of(classes)
    }

    private fun method(
        owner: String,
        name: String,
        returns: String,
        registers: Int,
        flags: Int,
        body: String,
        parameters: List<String> = emptyList(),
    ): Method {
        val count = registers + parameters.size + if (AccessFlags.STATIC.isSet(flags)) 0 else 1
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(count, emptyList(), null, null),
            ),
        )
        mutable.addInstructions(0, body.lines().filter { it.isNotBlank() }.joinToString("\n") { it.trim() })
        return ImmutableMethod.of(mutable)
    }

    private fun classDef(type: String, methods: List<Method>, fields: List<ImmutableField>): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", emptyList(), null, null, fields, methods)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    private fun Instruction.text(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private companion object {
        const val POOL = "Lfixture/Pool;"

        /** A Redex pool's switch: 0 the first label, 1 the chat id's, 2 the disappearing messages'. */
        val POOL_CASES = """
            packed-switch p0, :cases
            const/4 v0, 0x0
            return-object v0
            :other
            const-string v0, "ClipsViewerDirectData(otherId="
            return-object v0
            :thread
            const-string v0, ", threadId="
            return-object v0
            :dm
            const-string v0, "$DISAPPEARING_LABEL"
            return-object v0
            :cases
            .packed-switch 0x0
                :other
                :thread
                :dm
            .end packed-switch
        """
    }
}
