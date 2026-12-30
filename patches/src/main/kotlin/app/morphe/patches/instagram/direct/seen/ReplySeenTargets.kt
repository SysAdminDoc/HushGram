/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.seen

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.util.ControlFlow
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction

internal const val REPLIED = "$THREAD_SEEN->replied(Ljava/lang/Object;Ljava/lang/Object;I)V"
internal const val SENT = "$THREAD_SEEN->sent(Ljava/lang/Object;Ljava/lang/Object;I)V"

/** The name the text message's queued task answers, which Redex pools on some builds. */
internal const val SEND_TEXT_MESSAGE = "send_text_message"
private const val CHAT_KEYS = "Ljava/util/List;"
private const val ONE_CHAT = "Ljava/util/Collections;->singletonList(Ljava/lang/Object;)Ljava/util/List;"

private const val EDITABLE = "Landroid/text/Editable;"
private const val LONG_TYPE = "Ljava/lang/Long;"
private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"

/** What the composer's send logs, and what its scheduled send logs, which only that method holds together. */
private const val COMPOSER_SEND = "direct_composer_send_text"
private const val COMPOSER_SCHEDULE = "direct_schedule_message"
private const val OPEN_THREAD = "open_thread_id"

/**
 * The composer's send: takes the typed text, a time and a string, answers whether it went. Redex
 * pools the send's name on some 456 builds (386214562 asks `LX/0000;->A00(I)` for it), so the send
 * is found among that string's loaders, pooled or not. 457 pools the scheduled send's name too
 * (`LX/0061;->A00(I)` on 386314341).
 */
private fun composerSends(): List<Method> = classesLoadingString(COMPOSER_SEND).flatMap { owner ->
    owner.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "Z" &&
            method.parameterTypes.map(Any::toString) == listOf(EDITABLE, LONG_TYPE, STRING) &&
            loadsString(method, COMPOSER_SCHEDULE) && loadsString(method, COMPOSER_SEND)
    }
}

/** What Mark a chat seen when you reply needs from this build, resolved before any edit. */
internal data class ReplySeenTargets(
    val send: MutableMethod,
    /** The return that answers the send, and the register it answers from. */
    val returnAt: Int,
    val answer: Int,
    /** Where the composer keeps the account and the object it names its chat by. */
    val session: FieldReference,
    val source: FieldReference,
    val scratch: List<Int>,
    val bridges: List<ChatBridge>,
)

private fun Instruction.call() = (this as? ReferenceInstruction)?.reference as? MethodReference
private fun Instruction.field() = (this as? ReferenceInstruction)?.reference as? FieldReference
private fun Method.static() = AccessFlags.STATIC.isSet(accessFlags)
private fun Method.key() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"
private fun MethodReference.key() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun ClassDef.publicClass() = AccessFlags.PUBLIC.isSet(accessFlags)

/**
 * Resolves the composer's send, the field it keeps the account in, the field it keeps its chat's
 * handle in and the static call that reads a thread id off that handle, which the send itself logs
 * as open_thread_id. Null when this build's composer doesn't show them, which leaves the switch
 * with nothing to hook: the receipt then stays held, as it does when a reply can't be matched.
 * Throws when two methods answer for the composer.
 */
internal fun findReplySeen(seen: ThreadSeenTargets): ReplySeenTargets? {
    val matches = composerSends()
    if (matches.isEmpty()) return null
    if (matches.size != 1) {
        throw app.morphe.patcher.patch.PatchException(
            "$THREAD_SEEN_PATCH: expected one composer send, found ${matches.joinToString { it.definingClass }}",
        )
    }
    val found = matches.single()
    val send = mutableClassDefBy(found.definingClass).methods.single { it.key() == found.key() }
    val classes = HashMap<String, ClassDef>()
    classDefForEach { classes[it.type] = it }
    val owner = classes[send.definingClass] ?: return null
    val code = send.implementation?.instructions?.toList() ?: return null

    // The thread id read off the composer's chat handle: a static call answering a String, whose
    // result the send logs right after as open_thread_id.
    val reads = code.indices.mapNotNull { at ->
        val name = code[at]
        if (name.opcode != Opcode.CONST_STRING && name.opcode != Opcode.CONST_STRING_JUMBO) return@mapNotNull null
        if (((name as ReferenceInstruction).reference as? com.android.tools.smali.dexlib2.iface.reference.StringReference)?.string != OPEN_THREAD) {
            return@mapNotNull null
        }
        if (at < 2) return@mapNotNull null
        if (code[at - 1].opcode != Opcode.MOVE_RESULT_OBJECT || code[at - 2].opcode != Opcode.INVOKE_STATIC) {
            return@mapNotNull loggedRead(code, at - 1, classes)
        }
        code[at - 2].call()?.takeIf { it.isThreadIdRead() }
    }.distinctBy { it.key() }
    val read = reads.singleOrNull() ?: return null
    val handle = read.parameterTypes.single().toString()
    val source = owner.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == handle }.singleOrNull() ?: return null
    val session = owner.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == USER_SESSION }.singleOrNull() ?: return null
    val readOwner = classes[read.definingClass] ?: return null
    val readMethod = readOwner.methods.firstOrNull { it.key() == read.key() } ?: return null
    if (!readOwner.publicClass() || !AccessFlags.PUBLIC.isSet(readMethod.accessFlags) || !readMethod.static()) return null
    val handleClass = classes[handle] ?: return null
    if (!handleClass.publicClass()) return null

    val returns = code.indices.filter { code[it].opcode == Opcode.RETURN }
    val returnAt = returns.lastOrNull() ?: return null
    val answer = (code[returnAt] as OneRegisterInstruction).registerA
    send.requireThisIntact(THREAD_SEEN_PATCH, listOf(returnAt))
    val scratch = send.freeLocalsAt(THREAD_SEEN_PATCH, returnAt, 3)

    val extension = classes[THREAD_SEEN] ?: return null
    requireHook(extension, "replied", listOf(OBJECT, OBJECT, "I"), "V")
    val bridges = mutableListOf<ChatBridge>()
    bridges += chatBridges(listOf(
        Triple("composerThread", listOf(OBJECT), STRING) to """
            check-cast p0, $handle
            invoke-static { p0 }, ${read.key()}
            move-result-object p0
            return-object p0
        """,
    ))
    receiptSender(seen, classes)?.let { field ->
        bridges += chatBridges(listOf(
            Triple("receiptSender", listOf(OBJECT), STRING) to """
                check-cast p0, ${seen.mutation}
                iget-object p0, p0, $field
                return-object p0
            """,
        ))
    }
    // Without the sender the receipt can't be sent again, so no reply may let it go.
    if (bridges.size != 2) return null
    return ReplySeenTargets(send, returnAt, answer, session, source, scratch, bridges)
}

private fun MethodReference.isThreadIdRead() = parameterTypes.size == 1 && returnType == STRING && parameterTypes[0].startsWith("L")

/**
 * The newer 460 builds (04Df.A0A on 386614048) log the thread id from a logger built for the send:
 * [got] reads a String field of an object made right there, whose constructor keeps one of its
 * String parameters in that field, and the send hands that parameter the answer of the static read
 * off the chat handle. Answers that read, or null for anything else.
 */
private fun loggedRead(code: List<Instruction>, got: Int, classes: Map<String, ClassDef>): MethodReference? {
    if (code[got].opcode != Opcode.IGET_OBJECT) return null
    val field = code[got].field()?.takeIf { it.type == STRING } ?: return null
    val logger = (code[got] as TwoRegisterInstruction).registerB
    val made = (got - 1 downTo 0).firstOrNull { code[it].writes(logger) } ?: return null
    if (code[made].opcode != Opcode.NEW_INSTANCE || ((code[made] as ReferenceInstruction).reference as? TypeReference)?.type != field.definingClass) return null
    val built = (made + 1 until got).singleOrNull { at ->
        code[at].opcode == Opcode.INVOKE_DIRECT && code[at].call()?.let { it.name == "<init>" && it.definingClass == field.definingClass } == true &&
            (code[at] as FiveRegisterInstruction).registerC == logger
    } ?: return null
    val init = code[built].call()!!
    val constructor = classes[init.definingClass]?.methods?.singleOrNull { it.key() == init.key() } ?: return null
    val body = constructor.implementation?.instructions?.toList() ?: return null
    val kept = init.parameterTypes.indices.singleOrNull { index ->
        init.parameterTypes[index].toString() == STRING && body.any { stored ->
            stored.opcode == Opcode.IPUT_OBJECT && stored.field()?.let { it.name == field.name && it.definingClass == field.definingClass } == true &&
                (stored as TwoRegisterInstruction).registerA == constructor.parameterRegisterNumber(index) &&
                body.none { it.writes(constructor.parameterRegisterNumber(index)) }
        }
    } ?: return null
    if (init.parameterTypes.take(kept).any { it.toString() == "J" || it.toString() == "D" }) return null
    val call = code[built] as FiveRegisterInstruction
    val handed = listOf(call.registerD, call.registerE, call.registerF, call.registerG).getOrNull(kept) ?: return null
    val result = (built - 1 downTo 1).firstOrNull { code[it].writes(handed) } ?: return null
    if (code[result].opcode != Opcode.MOVE_RESULT_OBJECT || code[result - 1].opcode != Opcode.INVOKE_STATIC) return null
    return code[result - 1].call()?.takeIf { it.isThreadIdRead() }
}

/**
 * The field of the receipt mutation Instagram's live sender stores its fifth argument, the id of
 * the message's sender, in. Null unless that argument goes straight into one public String field of
 * the receipt's class.
 */
private fun receiptSender(seen: ThreadSeenTargets, classes: Map<String, ClassDef>): FieldReference? {
    val creator = seen.creator
    val code = creator.implementation?.instructions?.toList() ?: return null
    if (creator.parameterTypes.size != 5) return null
    val sender = creator.parameterRegisterNumber(4)
    // Instagram copies the argument into a scratch register before it stores it, so the stored
    // register counts when it is the parameter itself or the one copy of it that nothing rewrote.
    fun holdsSender(put: Int, register: Int): Boolean {
        if (register == sender) return code.subList(0, put).none { it.writes(sender) }
        val copyAt = code.indices.lastOrNull { at ->
            at < put && code[at].writes(register)
        } ?: return false
        val copy = code[copyAt]
        if (copy.opcode != Opcode.MOVE_OBJECT && copy.opcode != Opcode.MOVE_OBJECT_FROM16 && copy.opcode != Opcode.MOVE_OBJECT_16) return false
        if ((copy as com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction).registerB != sender) return false
        return code.subList(0, copyAt).none { it.writes(sender) }
    }
    val puts = code.indices.filter { at ->
        val put = code[at]
        put.opcode == Opcode.IPUT_OBJECT && put.field()?.let { it.definingClass == seen.mutation && it.type == STRING } == true &&
            holdsSender(at, (put as com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction).registerA)
    }
    val at = puts.singleOrNull() ?: return null
    val field = code[at].field() ?: return null
    val owner = classes[seen.mutation] ?: return null
    val declared = owner.fields.firstOrNull { it.name == field.name && it.type == field.type } ?: return null
    if (!owner.publicClass() || !AccessFlags.PUBLIC.isSet(declared.accessFlags)) return null
    return field
}

/**
 * After the composer answers that a message went, hands the extension the account, the chat handle
 * and the answer, so it can let the chat's held receipt through.
 */
internal fun writeReplySeen(found: ReplySeenTargets) {
    val send = found.send
    val (a, b, c) = found.scratch
    val self = send.localRegisterCount()
    send.addInstructionsAtControlFlowLabel(
        found.returnAt,
        """
            move-object/from16 v$a, v$self
            iget-object v$b, v$a, ${found.session}
            iget-object v$a, v$a, ${found.source}
            move/from16 v$c, v${found.answer}
            invoke-static { v$b, v$a, v$c }, $REPLIED
        """,
    )
    found.bridges.forEach { it.stub.addInstructions(0, it.body) }
}

/**
 * What Mark a chat seen when you reply needs to count everything else you send (a GIF, a sticker, a
 * photo or video, a voice message, the heart, a shared post or reel), resolved before any edit. All
 * of them, typed text too, are tasks Instagram's mutation queue takes through its one dispatch.
 */
internal data class SentSeenTargets(
    val dispatch: MutableMethod,
    /** The dispatch's one return, which answers whether the queue took the task, and its register. */
    val returnAt: Int,
    val answer: Int,
    /** Where the queue keeps the account it belongs to. */
    val session: FieldReference,
    /** The class every message sent into a chat extends, and its list of the chats' keys. */
    val message: String,
    val chats: FieldReference,
    val scratch: List<Int>,
    val bridges: List<ChatBridge>,
)

/**
 * The queue's dispatch: an instance method taking a [task], the class the seen receipt's handler
 * takes its task as, and answering whether the queue took it, traced as MutationManager.dispatch.
 */
private fun mutationDispatches(task: String): List<Method> = classesLoadingString(DISPATCH_ANCHOR).flatMap { owner ->
    owner.methods.filter { method ->
        !method.static() && method.returnType == "Z" && method.parameterTypes.map(Any::toString) == listOf(task) &&
            loadsString(method, DISPATCH_ANCHOR)
    }
}

/**
 * The class every message Instagram sends into a chat extends (0AvD on 386314341), and the field
 * it keeps the keys of the chats it goes to in: the task class the text message's task extends,
 * found by the name it answers, send_text_message. It extends [task] itself, has one List field and
 * a constructor that takes a single chat key and stores it there as a list of one. A reaction, a
 * seen receipt or a forward is a task of another kind. Null unless all of that holds and the class
 * and the field are public, so the extension can read them.
 */
private fun messageBase(task: String, classes: Map<String, ClassDef>): Pair<ClassDef, FieldReference>? {
    val texts = classesLoadingString(SEND_TEXT_MESSAGE).filter { text ->
        text.methods.any { !it.static() && it.parameterTypes.isEmpty() && it.returnType == STRING && loadsString(it, SEND_TEXT_MESSAGE) }
    }
    val base = texts.mapNotNull { it.superclass }.distinct().mapNotNull { classes[it] }.filter { it.superclass == task }
        .singleOrNull() ?: return null
    val list = base.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == CHAT_KEYS }.singleOrNull() ?: return null
    val filled = base.methods.any { init ->
        init.name == "<init>" && init.parameterTypes.any { it.toString() == THREAD_KEY } && init.storesOneChat(list)
    }
    if (!filled || !base.publicClass() || !AccessFlags.PUBLIC.isSet(list.accessFlags)) return null
    return base to list
}

/** Whether this constructor stores Collections.singletonList's answer in [list], nothing rewriting it on the way. */
private fun Method.storesOneChat(list: FieldReference): Boolean {
    val code = implementation?.instructions?.toList() ?: return false
    return code.indices.any { at ->
        if (code[at].call()?.key() != ONE_CHAT) return@any false
        val result = code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction ?: return@any false
        val rest = code.drop(at + 2)
        val putAt = rest.indexOfFirst { put ->
            put.opcode == Opcode.IPUT_OBJECT && (put as com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction).registerA == result.registerA &&
                put.field()?.let { it.definingClass == definingClass && it.name == list.name && it.type == list.type } == true
        }
        putAt >= 0 && rest.take(putAt).none { it.writes(result.registerA) }
    }
}

/**
 * Resolves the mutation queue's dispatch, the field it keeps the account in, its return and the
 * class of the messages sent into a chat with the list of chats they go to. Null when this build
 * doesn't show them, which leaves only typed text counting as a reply, as before. Throws when two
 * methods answer for the dispatch, or when the dispatch rewrites the task or itself before it
 * answers, since the hook reads both there.
 */
internal fun findSentSeen(seen: ThreadSeenTargets): SentSeenTargets? {
    val matches = mutationDispatches(seen.handler.parameterTypes[2].toString())
    if (matches.isEmpty()) return null
    if (matches.size != 1) {
        throw app.morphe.patcher.patch.PatchException(
            "$THREAD_SEEN_PATCH: expected one mutation queue dispatch, found ${matches.joinToString { it.key() }}",
        )
    }
    val found = matches.single()
    val classes = HashMap<String, ClassDef>()
    classDefForEach { classes[it.type] = it }
    val owner = classes[found.definingClass] ?: return null
    val session = owner.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == USER_SESSION }.singleOrNull() ?: return null
    val (message, chats) = messageBase(found.parameterTypes.single().toString(), classes) ?: return null
    val extension = classes[THREAD_SEEN] ?: return null
    requireHook(extension, "sent", listOf(OBJECT, OBJECT, "I"), "V")

    val dispatch = mutableClassDefBy(found.definingClass).methods.single { it.key() == found.key() }
    val code = dispatch.implementation?.instructions?.toList() ?: return null
    val returnAt = code.indices.filter { code[it].opcode == Opcode.RETURN }.singleOrNull() ?: return null
    // The hook goes after the queue lets go of its lock, outside every try block: no handler of
    // the dispatch covers the return or the instruction before it.
    val flow = ControlFlow.of(dispatch)
    if (flow.exceptional[returnAt].isNotEmpty() || returnAt == 0 || flow.exceptional[returnAt - 1].isNotEmpty()) return null
    val answer = (code[returnAt] as OneRegisterInstruction).registerA
    dispatch.requireThisIntact(THREAD_SEEN_PATCH, listOf(returnAt))
    dispatch.requireParameterIntact(THREAD_SEEN_PATCH, 0, listOf(returnAt))
    val scratch = dispatch.freeLocalsAt(THREAD_SEEN_PATCH, returnAt, 3)

    val bridges = chatBridges(listOf(
        Triple("isSentMessage", listOf(OBJECT), "Z") to """
            instance-of p0, p0, ${message.type}
            return p0
        """,
        Triple("sentChats", listOf(OBJECT), OBJECT) to """
            check-cast p0, ${message.type}
            iget-object p0, p0, $chats
            return-object p0
        """,
    ))
    return SentSeenTargets(dispatch, returnAt, answer, session, message.type, chats, scratch, bridges)
}

/**
 * Once the queue answers whether it took a task, hands the extension the account, the task and
 * the answer, so a message sent into a chat lets that chat's held receipt through. The task is the
 * dispatch's parameter, which [findSentSeen] made sure nothing rewrites before the return.
 */
internal fun writeSentSeen(found: SentSeenTargets) {
    val dispatch = found.dispatch
    val (a, b, c) = found.scratch
    val self = dispatch.localRegisterCount()
    val task = dispatch.parameterRegisterNumber(0)
    dispatch.addInstructionsAtControlFlowLabel(
        found.returnAt,
        """
            move-object/from16 v$a, v$self
            iget-object v$b, v$a, ${found.session}
            move-object/from16 v$a, v$task
            move/from16 v$c, v${found.answer}
            invoke-static { v$b, v$a, v$c }, $SENT
        """,
    )
    found.bridges.forEach { it.stub.addInstructions(0, it.body) }
}

/** Whether this instruction puts a new value into the register (a rough test: any first-register write). */
private fun Instruction.writes(register: Int): Boolean {
    if (this !is OneRegisterInstruction || registerA != register) return false
    return when (opcode) {
        Opcode.IPUT, Opcode.IPUT_OBJECT, Opcode.IPUT_BOOLEAN, Opcode.IPUT_BYTE, Opcode.IPUT_CHAR, Opcode.IPUT_SHORT, Opcode.IPUT_WIDE,
        Opcode.SPUT, Opcode.SPUT_OBJECT, Opcode.SPUT_BOOLEAN, Opcode.SPUT_WIDE, Opcode.APUT, Opcode.APUT_OBJECT,
        Opcode.IF_EQ, Opcode.IF_NE, Opcode.IF_LT, Opcode.IF_GE, Opcode.IF_GT, Opcode.IF_LE, Opcode.IF_EQZ, Opcode.IF_NEZ,
        Opcode.RETURN, Opcode.RETURN_OBJECT, Opcode.THROW, Opcode.MONITOR_ENTER, Opcode.MONITOR_EXIT, Opcode.CHECK_CAST -> false
        else -> true
    }
}
