/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.seen

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.direct.keep.USER_SESSION
import app.morphe.patches.instagram.misc.extension.uniqueMethod
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

internal const val LOCAL_CURSOR = "$THREAD_SEEN->localCursor(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"

private const val OBJECT_TYPE = "Ljava/lang/Object;"
private const val TEXT_TYPE = "Ljava/lang/String;"
private const val LIST_TYPE = "Ljava/util/List;"
private const val LONG_TYPE = "Ljava/lang/Long;"

private fun refuse(why: String): Nothing = throw PatchException("$THREAD_SEEN_PATCH: $why")
private fun <T> Collection<T>.one(what: String): T = singleOrNull() ?: refuse("expected one $what, found $size")
private fun Method.parameters() = parameterTypes.map(Any::toString)
private fun Instruction.call() = visualReference() as? MethodReference
private fun Instruction.field() = visualReference() as? FieldReference
private fun Instruction.type() = (visualReference() as? TypeReference)?.type

internal class LocalCursorTargets(
    /** Instagram's read of the chat's own read cursor, which also decides where its New Messages divider goes. */
    val read: MutableMethod,
    /** The instruction the hook goes in front of: the first one past the cursor being fetched. */
    val at: Int,
    val bridges: List<ChatBridge>,
)

/**
 * What the cursor read is made of, as the method spells it. The fetch asks the chat's thread for the
 * account's own cursor (the id of its last seen item) and keeps it. Then the reader finds
 * the first message from someone else past that cursor in the chat's items, and that is where
 * the divider goes. With none past it, the chat shows no divider and no jump.
 */
private class CursorShape(
    val cursor: FieldReference,
    val session: FieldReference,
    val store: FieldReference,
    val storeType: String,
    val thread: MethodReference,
    val items: FieldReference,
    val itemType: String,
    val cursorType: String,
    val threadType: String,
    val index: MethodReference,
    val firstRead: Int,
)

/** A fetch of a thread's cursor by the account id, the interface call that answers it. */
private fun Instruction.fetchesCursor() = opcode == Opcode.INVOKE_INTERFACE && call()?.let {
    it.parameterTypes.map(Any::toString) == listOf(TEXT_TYPE) && it.returnType.startsWith("L") && it.returnType != TEXT_TYPE
} == true

private fun Instruction.readsUserId() = opcode == Opcode.IGET_OBJECT && field()?.let { it.definingClass == USER_SESSION && it.name == "userId" } == true

/**
 * The same fetch outlined: 460's armeabi-v7a 386614098 makes it in a static handed the session, the
 * thread source and a switch between two lookups (`LX/03t8;->A02`), where the other builds write it out.
 */
private fun Instruction.fetchesCursorInAStatic(source: String) = opcode == Opcode.INVOKE_STATIC && call()?.let {
    it.parameterTypes.map(Any::toString) == listOf(USER_SESSION, source, "Z") && it.returnType.startsWith("L") && it.returnType != TEXT_TYPE
} == true

/** The cheap part of the shape, enough to pick the method out of the app. */
private fun looksLikeCursorRead(method: Method): Boolean {
    if (AccessFlags.STATIC.isSet(method.accessFlags)) return false
    val code = method.visualCode()
    val source = method.parameterTypes.first().toString()
    if (code.none { it.fetchesCursorInAStatic(source) } && (code.none { it.readsUserId() } ||
            code.none { it.opcode == Opcode.INVOKE_INTERFACE && it.call()?.parameterTypes?.map(Any::toString) == listOf(TEXT_TYPE) })) return false
    // The lookup of the cursor's place: a static call on 453, an ask of the chat store on 454.
    return code.any {
        it.opcode == Opcode.INVOKE_STATIC && it.call()?.let { c -> c.returnType == "I" && c.parameterTypes.size == 2 } == true ||
            it.opcode == Opcode.INVOKE_INTERFACE && it.call()?.let { c ->
                c.returnType == "J" && c.parameterTypes.size == 2 && c.parameterTypes[1].toString() == THREAD_KEY
            } == true
    } && code.any { it.opcode == Opcode.IGET_OBJECT && it.field()?.type == LONG_TYPE }
}

/**
 * Instagram's read of the account's own cursor in a chat: the instance method taking the thread
 * source and the chat key, answering the chat's messages, that fetches the cursor by the account id.
 */
internal object CursorReadFingerprint : Fingerprint(
    returnType = LIST_TYPE,
    parameters = listOf("L", THREAD_KEY),
    custom = { method, _ -> looksLikeCursorRead(method) },
)

private fun BytecodePatchContext.shapeOf(method: Method): CursorShape {
    val code = method.visualCode()
    val self = method.localRegisterCount()
    fun reads(at: Int) = (code[at] as? TwoRegisterInstruction)?.registerB == self

    val source = method.parameterTypes.first().toString()
    val fetch = code.indices.filter { code[it].fetchesCursor() || code[it].fetchesCursorInAStatic(source) }.one("fetch of the account's own cursor")
    if (code[fetch].opcode == Opcode.INVOKE_STATIC) requireFetchByUserId(code, fetch)
    val cursorType = code[fetch].call()!!.returnType
    val store = code.indices.drop(fetch + 1).take(2).singleOrNull { code[it].opcode == Opcode.IPUT_OBJECT }
        ?.takeIf { code[it].field()?.type == cursorType && reads(it) }
        ?: refuse("cursor fetch isn't kept on the reader")
    val cursor = code[store].field()!!
    val session = code.indices.filter { code[it].opcode == Opcode.IGET_OBJECT && reads(it) && code[it].field()?.type == USER_SESSION }
        .map { code[it].field()!! }.distinctBy { it.name }.one("session the reader keeps")

    // 452 and 453 walk the chat in the reader itself. 454 asks the chat store's interface where the
    // cursor sits (00rP.CI9 on 386014704), and the store's one implementation walks the chat the
    // same way (00rR.CI9), so there the walk's parts are read from that implementation.
    val asks = code.indices.filter { at ->
        code[at].opcode == Opcode.INVOKE_INTERFACE && code[at].call()?.let {
            it.returnType == "J" && it.parameterTypes.map(Any::toString) == listOf(cursorType, THREAD_KEY)
        } == true
    }
    val asked = if (asks.isEmpty()) null else storeAsked(code[asks.one("ask of the chat store where the cursor sits")].call()!!)
    val walk = asked?.second?.visualCode() ?: code

    val index = walk.indices.filter { at ->
        walk[at].opcode == Opcode.INVOKE_STATIC && walk[at].call()?.let {
            it.returnType == "I" && it.parameterTypes.map(Any::toString).let { p -> p.size == 2 && p[0] == cursorType }
        } == true
    }.map { walk[it].call()!! }.distinctBy { it.name }.one("lookup of the cursor's place in the chat")
    val threadType = index.parameterTypes[1].toString()

    val threadAt = walk.indices.filter { at ->
        walk[at].opcode == Opcode.INVOKE_VIRTUAL && walk[at].call()?.let {
            it.parameterTypes.map(Any::toString) == listOf(THREAD_KEY) && it.returnType == threadType
        } == true
    }.one("read of the chat's thread")
    val thread = walk[threadAt].call()!!
    val storeField = if (asked == null) {
        val castAt = (threadAt - 1 downTo maxOf(0, threadAt - 4)).firstOrNull { code[it].opcode == Opcode.CHECK_CAST && code[it].type() == thread.definingClass }
            ?: refuse("thread read isn't cast off the chat store")
        val storeAt = castAt - 1
        if (storeAt < 0 || code[storeAt].opcode != Opcode.IGET_OBJECT || !reads(storeAt) ||
            (code[storeAt] as OneRegisterInstruction).registerA != (code[castAt] as OneRegisterInstruction).registerA
        ) refuse("chat store isn't read off the reader")
        code[storeAt].field()!!
    } else {
        val (kind, walker) = asked
        if (thread.definingClass != walker.definingClass || (walk[threadAt] as FiveRegisterInstruction).registerC != walker.localRegisterCount()) {
            refuse("the chat store's walk doesn't read the chat's thread off the store itself")
        }
        code.indices.filter { code[it].opcode == Opcode.IGET_OBJECT && reads(it) && code[it].field()?.type == kind }
            .map { code[it].field()!! }.distinctBy { it.name }.one("chat store the reader asks")
    }

    val items = walk.indices.filter { walk[it].opcode == Opcode.IGET_OBJECT && walk[it].field()?.let { f -> f.definingClass == threadType && f.type == LIST_TYPE } == true }
        .map { walk[it].field()!! }.distinctBy { it.name }.one("list of the chat's items")

    val itemType = walk.indices.filter { at ->
        walk[at].opcode == Opcode.INVOKE_INTERFACE && walk[at].call()?.let { it.definingClass == LIST_TYPE && it.name == "get" } == true &&
            walk.getOrNull(at + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT && walk.getOrNull(at + 2)?.opcode == Opcode.CHECK_CAST
    }.mapNotNull { walk[it + 2].type() }.distinct().one("kind of item the reader walks")
    val firstRead = code.indices.firstOrNull { it > store && code[it].opcode == Opcode.IGET_OBJECT && reads(it) && code[it].field()?.type == LONG_TYPE }
        ?: refuse("reader never reads its boundary after fetching the cursor")
    return CursorShape(cursor, session, storeField, thread.definingClass, thread, items, itemType, cursorType, threadType, index, firstRead)
}

/**
 * The static the reader fetches the cursor in answers the thread's cursor for the account's id, as the
 * other builds' own code does: called with its switch on, it reads the id off the session it's handed,
 * asks the thread source for that id's cursor and answers it.
 */
private fun BytecodePatchContext.requireFetchByUserId(code: List<Instruction>, at: Int) {
    val call = code[at].call()!!
    val switch = (code[at] as FiveRegisterInstruction).registerE
    val on = code.subList(0, at).lastOrNull { it is OneRegisterInstruction && it.registerA == switch }
    if ((on as? NarrowLiteralInstruction)?.narrowLiteral != 1) refuse("the reader doesn't ask ${call.definingClass}->${call.name} for the account's own cursor")
    val helper = classDefByOrNull(call.definingClass)?.methods?.filter {
        it.name == call.name && it.parameters() == call.parameterTypes.map(Any::toString) && it.returnType == call.returnType
    }.orEmpty().one("static the reader fetches the cursor in")
    val steps = helper.visualCode()
    val first = helper.localRegisterCount()
    val id = (steps.getOrNull(0) as? TwoRegisterInstruction)?.takeIf { steps[0].readsUserId() && it.registerB == first }?.registerA
    val check = (steps.getOrNull(1) as? OneRegisterInstruction)?.takeIf { steps[1].opcode == Opcode.IF_EQZ }?.registerA
    val ask = (steps.getOrNull(2) as? FiveRegisterInstruction)?.takeIf { steps[2].fetchesCursor() && steps[2].call()?.returnType == call.returnType }
    val answer = (steps.getOrNull(3) as? OneRegisterInstruction)?.takeIf { steps[3].opcode == Opcode.MOVE_RESULT_OBJECT }?.registerA
    val back = (steps.getOrNull(4) as? OneRegisterInstruction)?.takeIf { steps[4].opcode == Opcode.RETURN_OBJECT }?.registerA
    if (id == null || check != first + 2 || ask == null || ask.registerC != first + 1 || ask.registerD != id || answer == null || back != answer) {
        refuse("${call.definingClass}->${call.name} doesn't answer the cursor of the account's id")
    }
}

/**
 * The chat store interface [ask] is made on and its one implementation's answer to [ask], the walk
 * of the chat. Only one class may implement the interface and no other interface may extend it, so
 * the bridge's cast of the reader's store to that class always holds.
 */
private fun BytecodePatchContext.storeAsked(ask: MethodReference): Pair<String, Method> {
    val kind = ask.definingClass
    val stores = mutableListOf<ClassDef>()
    var extended = false
    classDefForEach { classDef ->
        if (kind !in classDef.interfaces) return@classDefForEach
        if (AccessFlags.INTERFACE.isSet(classDef.accessFlags)) extended = true else stores += classDef
    }
    if (extended) refuse("another interface extends the chat store $kind")
    val store = stores.one("implementation of the chat store $kind")
    val walk = store.methods.filter {
        it.name == ask.name && it.parameters() == ask.parameterTypes.map(Any::toString) && it.returnType == ask.returnType && it.implementation != null
    }.one("walk of the chat answering ${ask.name}")
    return kind to walk
}

/**
 * Resolve, before any edit, where Instagram reads the account's own cursor in a chat. That cursor is
 * the server's idea of the last item this account saw, and with the seen receipt held it never moves,
 * so the chat opens with the New Messages divider and jumps up to it however often it's read here.
 * The bridges give the extension the cursor, the account, the chat's items, an item's id, and a way
 * to move the cursor.
 */
internal fun BytecodePatchContext.findLocalCursor(messageClass: String): LocalCursorTargets? {
    // A build without the reader has no divider to correct, so the hook is left out.
    if (CursorReadFingerprint.matchAllOrNull().orEmpty().isEmpty()) return null
    val read = uniqueMethod(THREAD_SEEN_PATCH, "read of the account's own cursor in a chat", CursorReadFingerprint)
    val shape = shapeOf(read)
    val owner = read.definingClass
    val cursorClass = classDefByOrNull(shape.cursorType) ?: refuse("cursor ${shape.cursorType} is missing")

    // The id lives on the cursor's own class or one it extends.
    val chain = generateSequence(cursorClass as ClassDef?) { it.superclass?.let(::classDefByOrNull) }.toList()
    val lookup = (classDefByOrNull(shape.threadType) ?: refuse("chat thread ${shape.threadType} is missing")).methods.filter {
        it.name == shape.index.name && it.parameters() == shape.index.parameterTypes.map(Any::toString) && it.returnType == "I"
    }.one("lookup of the cursor's place")
    val first = lookup.visualCode().firstOrNull() ?: refuse("cursor lookup is empty")
    val idField = first.field()?.takeIf {
        first.opcode == Opcode.IGET_OBJECT && it.type == TEXT_TYPE && chain.any { c -> c.type == it.definingClass }
    } ?: refuse("cursor lookup doesn't start from the cursor's item id")

    val types = listOf(owner, shape.storeType, shape.threadType, shape.cursorType, idField.definingClass)
    val byType = types.distinct().associateWith { classDefByOrNull(it) ?: refuse("$it is missing") }
    requirePublic(byType, owner, shape.cursor)
    requirePublic(byType, owner, shape.session)
    requirePublic(byType, owner, shape.store)
    requirePublic(byType, shape.storeType, shape.thread)
    requirePublic(byType, shape.threadType, shape.items)
    requirePublic(byType, shape.cursorType, null)
    requirePublic(byType, idField.definingClass, idField)
    // The extension reads an item's id through the bridge Mark as read already uses, so the items
    // the reader walks have to be the messages that bridge reads.
    if (shape.itemType != messageClass) refuse("the reader walks ${shape.itemType}, not the chat's messages ($messageClass)")

    val extension = classDefByOrNull(THREAD_SEEN) ?: refuse("extension is missing")
    requireHook(extension, "localCursor", listOf(OBJECT_TYPE, OBJECT_TYPE, OBJECT_TYPE), "V")
    val bridges = chatBridges(listOf(
        Triple("cursorOf", listOf(OBJECT_TYPE), OBJECT_TYPE) to """
            check-cast p0, $owner
            iget-object p0, p0, ${shape.cursor}
            return-object p0
        """,
        Triple("cursorSession", listOf(OBJECT_TYPE), OBJECT_TYPE) to """
            check-cast p0, $owner
            iget-object p0, p0, ${shape.session}
            return-object p0
        """,
        Triple("cursorItems", listOf(OBJECT_TYPE, OBJECT_TYPE), OBJECT_TYPE) to """
            check-cast p0, $owner
            iget-object p0, p0, ${shape.store}
            if-eqz p0, :none
            check-cast p0, ${shape.storeType}
            check-cast p1, $THREAD_KEY
            invoke-virtual { p0, p1 }, ${shape.thread.definingClass}->${shape.thread.name}($THREAD_KEY)${shape.threadType}
            move-result-object p0
            if-eqz p0, :none
            iget-object p0, p0, ${shape.items}
            return-object p0
            :none
            const/4 p0, 0x0
            return-object p0
        """,
        Triple("cursorItem", listOf(OBJECT_TYPE), TEXT_TYPE) to """
            check-cast p0, ${shape.cursorType}
            iget-object p0, p0, $idField
            return-object p0
        """,
        Triple("moveCursor", listOf(OBJECT_TYPE, TEXT_TYPE), "V") to """
            check-cast p0, ${shape.cursorType}
            iput-object p1, p0, $idField
            return-void
        """,
    ))
    read.requireThisIntact(THREAD_SEEN_PATCH, listOf(shape.firstRead))
    read.requireParameterIntact(THREAD_SEEN_PATCH, 0, listOf(shape.firstRead))
    read.requireParameterIntact(THREAD_SEEN_PATCH, 1, listOf(shape.firstRead))
    return LocalCursorTargets(read, shape.firstRead, bridges)
}

/**
 * Asks the extension, once the account's cursor is fetched and before the reader goes on to look
 * for the first message past it, to move the cursor to the newest message this phone opened the
 * chat to, when that is past the server's. The reader then finds nothing new past it, so the chat
 * shows no divider and doesn't jump. A branch to that read runs the call too. Then writes the
 * bridges' bodies.
 */
internal fun keepCursorLocal(found: LocalCursorTargets) {
    found.read.addInstructionsAtControlFlowLabel(
        found.at,
        "invoke-static/range { p0 .. p2 }, $LOCAL_CURSOR",
    )
    found.bridges.forEach { it.stub.addInstructions(0, it.body) }
}
