/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.confirm

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.reel.rewriteStub
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCreating
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.methodsCalling
import app.morphe.patches.instagram.misc.settings.EXTENSION_ROOT
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

private const val STICKER_PATCH = "Ask before a like"

internal const val STICKER_CONFIRM = "$EXTENSION_PACKAGE/stories/StickerConfirm;"
internal const val HOLD_QUIZ = "$STICKER_CONFIRM->quiz(I[Ljava/lang/Object;)Z"
internal const val HOLD_SLIDER = "$STICKER_CONFIRM->slider(I[Ljava/lang/Object;)Z"
internal const val HOLD_POLL = "$STICKER_CONFIRM->poll(I[Ljava/lang/Object;)Z"

/** The extension's stub the patch fills: a second run of a handler by its number. */
internal const val STICKER_AGAIN_STUB = "again"

/** The paths each sticker's answer is sent to, which only its request builder loads. */
internal const val QUIZ_ANSWER_PATH = "media/%s/%s/story_quiz_answer/"
internal const val SLIDER_VOTE_PATH = "/story_slider_vote/"
internal const val POLL_VOTE_PATH = "media/%s/%s/story_poll_vote/"

/** Comments carry polls of their own, which aren't stickers, so their votes go unasked. */
internal const val COMMENTS_PACKAGE = "Lcom/instagram/comments/"

private const val SESSION = "Lcom/instagram/common/session/UserSession;"
private const val OBJECT = "Ljava/lang/Object;"
private const val OBJECTS = "[Ljava/lang/Object;"
private const val UNIT = "Lkotlin/Unit;"

/** The instance field reads, which the poll's request builder reads its vote with. */
private val FIELD_READS = setOf(
    Opcode.IGET, Opcode.IGET_WIDE, Opcode.IGET_OBJECT, Opcode.IGET_BOOLEAN, Opcode.IGET_BYTE, Opcode.IGET_CHAR, Opcode.IGET_SHORT,
)

/** What a sticker is, the hook its handlers ask, and what its answer is called in a refusal. */
internal enum class StickerKind(val hook: String, val what: String) {
    QUIZ(HOLD_QUIZ, "quiz answer"),
    SLIDER(HOLD_SLIDER, "slider vote"),
    POLL(HOLD_POLL, "poll vote"),
}

/** The boxes the hook puts a primitive argument in, and the getter the second run takes it out with. */
private val BOXES = mapOf(
    "I" to ("Ljava/lang/Integer;" to "intValue"),
    "Z" to ("Ljava/lang/Boolean;" to "booleanValue"),
    "F" to ("Ljava/lang/Float;" to "floatValue"),
    "D" to ("Ljava/lang/Double;" to "doubleValue"),
    "J" to ("Ljava/lang/Long;" to "longValue"),
)

/**
 * What every handler of one kind of sticker calls to send the answer: the quiz's request builder,
 * whose handler also makes the answer it's handed ([makes]), and the slider's and the poll's sends.
 */
internal class StickerSend(val kind: StickerKind, val send: MethodReference, val makes: String? = null)

/** One handler of a sticker's answer: what the sticker is, the handler, and its number in the second-run stub. */
internal class StickerHandler(val kind: StickerKind, val method: MutableMethod, val site: Int)

/** Every sticker handler, and the extension's second-run stub. */
internal class StickerTargets(val handlers: List<StickerHandler>, val again: MutableMethod)

private fun refuse(why: String): Nothing = throw PatchException("$STICKER_PATCH: $why")

private fun MethodReference.signature() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun width(type: String) = if (type == "J" || type == "D") 2 else 1

/** Whether [method] calls the method [signature] names. */
private fun calls(method: Method, signature: String) = method.implementation?.instructions?.any {
    ((it as? ReferenceInstruction)?.reference as? MethodReference)?.signature() == signature
} == true

/** Whether [method] makes a new [type]. */
private fun creates(method: Method, type: String) = method.implementation?.instructions?.any {
    it.opcode == Opcode.NEW_INSTANCE && ((it as ReferenceInstruction).reference as TypeReference).type == type
} == true

private fun BytecodePatchContext.methodsLoading(value: String): List<Method> =
    classesLoadingString(value).flatMap { holder -> holder.methods.filter { loadsString(it, value) } }

/**
 * The one static request builder taking the session and the answer that loads [path], as the quiz
 * answer's (0AHm.A00 on 460 arm64) and the slider vote's (0blF.A00) do.
 */
internal fun BytecodePatchContext.requestBuilder(path: String, kind: StickerKind): MethodReference {
    val builders = methodsLoading(path).filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.size == 2 && it.parameterTypes[0].toString() == SESSION &&
            it.parameterTypes[1].startsWith("L") && it.returnType.startsWith("L")
    }
    val builder = builders.singleOrNull()
        ?: refuse("expected one static ${kind.what} request builder taking the session and the answer, loading \"$path\", found ${builders.size}")
    return ImmutableMethodReference(builder.definingClass, builder.name, builder.parameterTypes, builder.returnType)
}

/**
 * The poll vote Instagram queues: the one kind of object whose fields the poll's request builder
 * reads besides its own (0K6A, read by 06ff on 460 arm64).
 */
internal fun BytecodePatchContext.pollVote(): String {
    // The builder takes the session first, which a pool of shared strings holding the path doesn't.
    val builders = methodsLoading(POLL_VOTE_PATH).filter { it.parameterTypes.firstOrNull()?.toString() == SESSION }
    val builder = builders.singleOrNull()
        ?: refuse("expected one poll vote request builder taking the session, loading \"$POLL_VOTE_PATH\", found ${builders.size}")
    val read = builder.implementation!!.instructions.mapNotNullTo(LinkedHashSet()) { instruction ->
        if (instruction.opcode !in FIELD_READS) return@mapNotNullTo null
        ((instruction as ReferenceInstruction).reference as FieldReference).definingClass.takeIf { it != builder.definingClass }
    }
    return read.singleOrNull() ?: refuse("the poll vote request builder reads ${read.size} kinds of object, expected the vote alone")
}

/**
 * What every sticker handler sends its answer through, found before anything changes. The quiz's
 * handler calls its request builder itself and makes the answer it hands it (the pending-answer store
 * calls it too, for an answer that failed before, and makes none). The slider's handlers hand their
 * vote to one void method taking the vote that calls the slider's builder (0DHz.A01 on 460 arm64).
 * The poll's vote goes into Instagram's queue of pending requests: the poll's request builder (06ff on
 * 460 arm64) reads the vote's fields, and the one void instance method making that vote (0IlU.A04) is
 * what every poll handler calls.
 */
internal fun BytecodePatchContext.stickerSends(): List<StickerSend> {
    val quiz = requestBuilder(QUIZ_ANSWER_PATH, StickerKind.QUIZ)

    val slider = requestBuilder(SLIDER_VOTE_PATH, StickerKind.SLIDER)
    val vote = slider.parameterTypes[1].toString()
    val sliderSends = methodsCalling(slider.definingClass, slider.name).filter { method ->
        method.returnType == "V" && method.parameterTypes.any { it.toString() == vote } && calls(method, slider.signature())
    }.distinctBy { ImmutableMethodReference.of(it).signature() }
    val sliderSend = sliderSends.singleOrNull()
        ?: refuse("expected one void method taking the slider vote $vote that sends it, found ${sliderSends.size}")

    val pollVote = pollVote()
    val pollSends = classesCreating(pollVote).flatMap { holder ->
        holder.methods.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && creates(it, pollVote) }
    }
    val pollSend = pollSends.singleOrNull() ?: refuse("expected one void instance method making the poll vote $pollVote, found ${pollSends.size}")

    return listOf(
        StickerSend(StickerKind.QUIZ, quiz, makes = quiz.parameterTypes[1].toString()),
        StickerSend(StickerKind.SLIDER, ImmutableMethodReference.of(sliderSend)),
        StickerSend(StickerKind.POLL, ImmutableMethodReference.of(pollSend)),
    )
}

/**
 * Every handler of a sticker's answer, checked before anything changes: each method outside the
 * extension and the comments calling a kind's send (and for the quiz making its answer too). On 460
 * arm64 that's the interactive sticker delegate's quiz, slider and poll handlers (03yX.G9z, GPG and
 * G57), which stories in a reel's viewer and the feed use, and the story viewer's own slider and poll
 * handlers (034J.A0F and G58) with the poll vote its event flow hands on (0Kh5.A02). Each handler and
 * its class are public, takes public classes, objects and int, boolean, float, double or long only,
 * answers nothing or a Unit, has the locals the hook borrows and no jump onto its first instruction.
 */
internal fun BytecodePatchContext.findStickerHandlers(sends: List<StickerSend> = stickerSends()): StickerTargets {
    val handlers = mutableListOf<StickerHandler>()
    for (send in sends) {
        val target = send.send.signature()
        val found = methodsCalling(send.send.definingClass, send.send.name).filter { method ->
            !method.definingClass.startsWith(EXTENSION_ROOT) && !method.definingClass.startsWith(COMMENTS_PACKAGE) &&
                calls(method, target) && (send.makes == null || creates(method, send.makes))
        }.distinctBy { ImmutableMethodReference.of(it).signature() }
        if (found.isEmpty()) refuse("no ${send.kind.what} handler calls $target")
        for (method in found) handlers += StickerHandler(send.kind, checkedHandler(method, send.kind), handlers.size)
    }

    val extension = classDefByOrNull(STICKER_CONFIRM) ?: refuse("the extension has no $STICKER_CONFIRM")
    for (kind in StickerKind.entries) extension.publicStatic(kind.hook) ?: refuse("the extension has no public static ${kind.hook}")
    val again = mutableClassDefBy(STICKER_CONFIRM).staticStub(STICKER_AGAIN_STUB, listOf("I", OBJECTS), "V", 2)
        ?: refuse("$STICKER_CONFIRM has no static void $STICKER_AGAIN_STUB(int, Object[])")
    return StickerTargets(handlers, again)
}

/** [method] as the patch changes it, once it's checked. */
private fun BytecodePatchContext.checkedHandler(method: Method, kind: StickerKind): MutableMethod {
    val where = "the ${kind.what} handler ${method.definingClass}->${method.name}"
    val owner = classDefByOrNull(method.definingClass) ?: refuse("$where isn't in the app")
    if (!AccessFlags.PUBLIC.isSet(owner.accessFlags) || !AccessFlags.PUBLIC.isSet(method.accessFlags)) refuse("$where isn't public")
    if (AccessFlags.INTERFACE.isSet(owner.accessFlags)) refuse("$where is an interface's")
    val types = method.parameterTypes.map(Any::toString)
    for (type in types) {
        if (type in BOXES) continue
        if (!type.startsWith("L")) refuse("$where takes $type")
        if (type.startsWith("Ljava/") || type.startsWith("Landroid/") || type.startsWith("Lkotlin/")) continue
        val classDef = classDefByOrNull(type)
        if (classDef == null || !AccessFlags.PUBLIC.isSet(classDef.accessFlags)) refuse("$where takes $type, which isn't a public class in the app")
    }
    if (method.returnType != "V") {
        val unit = method.returnType == OBJECT && method.implementation?.instructions?.any {
            it.opcode == Opcode.SGET_OBJECT && ((it as ReferenceInstruction).reference as FieldReference).definingClass == UNIT
        } == true
        if (!unit) refuse("$where answers ${method.returnType}, not nothing or a Unit")
    }
    val mutable = mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.returnType == method.returnType && it.parameterTypes.map(Any::toString) == types
    }
    // The array and each argument go in through 8-bit registers.
    if (mutable.implementation!!.registerCount > 256) refuse("$where keeps its arguments above v255")
    val needs = if (types.any { it in BOXES }) 3 else 2
    if (mutable.localRegisterCount() < needs) refuse("$where has fewer than $needs locals for the arguments and the answer")
    if (0 in mutable.jumpTargets()) refuse("a jump or exception handler enters $where at its first instruction")
    return mutable
}

/**
 * Asks the extension first thing in each handler, with the handler's number and an array of what it
 * was handed, itself first and each primitive boxed, and fills the second-run stub. A yes returns
 * before the handler sends or shows anything, with a Unit where the handler answers one.
 */
internal fun BytecodePatchContext.askBeforeStickers(found: StickerTargets) {
    for (handler in found.handlers) askFirst(handler)
    fillStickerAgain(found)
}

/** v1 the array, v0 its length, each index and the answer, v2 a boxed primitive. */
private fun askFirst(handler: StickerHandler) {
    val method = handler.method
    val static = AccessFlags.STATIC.isSet(method.accessFlags)
    val types = method.parameterTypes.map(Any::toString)
    val stores = StringBuilder()
    var slot = 0
    var register = 0
    if (!static) {
        stores.append("const/16 v0, 0\naput-object p0, v1, v0\n")
        slot = 1
        register = 1
    }
    for (type in types) {
        stores.append("const/16 v0, $slot\n")
        val box = BOXES[type]
        if (box == null) {
            stores.append("aput-object p$register, v1, v0\n")
        } else {
            stores.append("invoke-static/range { p$register .. p${register + width(type) - 1} }, ${box.first}->valueOf($type)${box.first}\n")
            stores.append("move-result-object v2\naput-object v2, v1, v0\n")
        }
        slot++
        register += width(type)
    }
    val held = if (method.returnType == "V") "return-void" else "sget-object v0, $UNIT->INSTANCE:$UNIT\nreturn-object v0"
    method.addInstructionsWithLabels(
        0,
        """
            const/16 v0, $slot
            new-array v1, v0, $OBJECTS
            $stores
            const/16 v0, ${handler.site}
            invoke-static { v0, v1 }, ${handler.kind.hook}
            move-result v0
            if-eqz v0, :instagram
            $held
        """,
        ExternalLabel("instagram", method.getInstruction(0)),
    )
}

/**
 * Writes the second-run stub anew: by the handler's number, the arguments taken back out of the array
 * into a register each (two for a double or a long), unboxed where the hook boxed them, and the handler
 * called with them. p0 holds the number, then each index once it's been compared.
 */
private fun BytecodePatchContext.fillStickerAgain(found: StickerTargets) {
    val locals = maxOf(2, found.handlers.maxOf { handler ->
        (if (AccessFlags.STATIC.isSet(handler.method.accessFlags)) 0 else 1) + handler.method.parameterTypes.sumOf { width(it.toString()) }
    })
    val body = StringBuilder("move/from16 v0, p0\n")
    for (handler in found.handlers) {
        val method = handler.method
        val static = AccessFlags.STATIC.isSet(method.accessFlags)
        val types = method.parameterTypes.map(Any::toString)
        body.append("const/16 v1, ${handler.site}\nif-ne v0, v1, :not_${handler.site}\n")
        var slot = 0
        var register = 0
        if (!static) {
            body.append("const/16 p0, 0\naget-object v0, p1, p0\ncheck-cast v0, ${method.definingClass}\n")
            slot = 1
            register = 1
        }
        for (type in types) {
            body.append("const/16 p0, $slot\naget-object v$register, p1, p0\n")
            val box = BOXES[type]
            if (box == null) {
                if (type != OBJECT) body.append("check-cast v$register, $type\n")
            } else {
                body.append("check-cast v$register, ${box.first}\n")
                body.append("invoke-virtual/range { v$register .. v$register }, ${box.first}->${box.second}()$type\n")
                body.append(if (width(type) == 2) "move-result-wide v$register\n" else "move-result v$register\n")
            }
            slot++
            register += width(type)
        }
        val invoke = if (static) "invoke-static/range" else "invoke-virtual/range"
        body.append("$invoke { v0 .. v${register - 1} }, ${method.definingClass}->${method.name}(${types.joinToString("")})${method.returnType}\n")
        body.append("return-void\n:not_${handler.site}\n")
    }
    body.append("return-void\n")
    rewriteStub(mutableClassDefBy(STICKER_CONFIRM), found.again, locals, body.toString())
}
