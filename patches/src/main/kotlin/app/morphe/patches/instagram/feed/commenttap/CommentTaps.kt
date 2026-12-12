/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.commenttap

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.util.reachingWrites
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/**
 * The name of the reason a comment row records when a tap on it starts a reply. The enum holding
 * it (`LX/0DEy` on 386314341, with REPLY_BUTTON, COMPOSER_TAP and KEYBOARD_AUTO_SHOW) builds that
 * constant in its static initializer.
 */
internal const val TAP_TO_REPLY = "TAP_TO_REPLY"

/** What a comment row's tap listener extends. */
internal const val GESTURE_LISTENER = "Landroid/view/GestureDetector\$SimpleOnGestureListener;"

/** The listener method a single tap lands in, once Android knows it wasn't a double tap. */
internal const val SINGLE_TAP = "onSingleTapConfirmed"

internal const val MOTION_EVENT = "Landroid/view/MotionEvent;"
internal const val ACTIVITY = "Landroid/app/Activity;"
private const val STRING = "Ljava/lang/String;"

/** How far past the name the constant may be stored. */
private const val CONSTANT_REACH = 6

/**
 * One comment row's tap listener, [listener], whose single tap ends by starting a reply with the
 * [tapToReply] reason. Its own field [row] holds the row, whose fields [activity] and [comment] hold
 * the screen and the comment the row shows. Only references, so a site stays good after either
 * patch has changed the method.
 */
internal class CommentTapSite(
    val listener: String,
    val tapToReply: FieldReference,
    val row: FieldReference,
    val activity: FieldReference,
    val comment: FieldReference,
)

/** The static field the reply reasons' enum stores its [TAP_TO_REPLY] constant in. */
internal fun BytecodePatchContext.tapToReplyConstant(patch: String): FieldReference {
    val found = classesLoadingString(TAP_TO_REPLY).flatMap { classDef ->
        classDef.methods.filter { it.name == "<clinit>" }.mapNotNull { clinit ->
            val code = clinit.code()
            val at = code.indices.singleOrNull { stringLoadedAt(code, it) == TAP_TO_REPLY } ?: return@mapNotNull null
            val store = (at + 1 until minOf(code.size, at + 1 + CONSTANT_REACH)).firstOrNull { code[it].opcode == Opcode.SPUT_OBJECT }
                ?: return@mapNotNull null
            code[store].field()?.takeIf { it.definingClass == classDef.type && it.type == classDef.type }
        }
    }
    return found.singleOrNull() ?: throw PatchException("$patch: expected one enum constant named \"$TAP_TO_REPLY\", found ${found.size}")
}

/**
 * Where in [code] a tap starts its reply: the one read of [constant] followed at once by a call
 * that hands it on first, with two Strings after it, the comment's IDs, and answers nothing, then a
 * return. -1 when there's no such place, or more than one.
 */
internal fun replyAt(code: List<Instruction>, constant: FieldReference): Int {
    val found = code.indices.filter { at ->
        val read = code[at]
        val call = code.getOrNull(at + 1)
        val reference = call?.call()
        read.opcode == Opcode.SGET_OBJECT && read.field().sameAs(constant) &&
            (call?.opcode == Opcode.INVOKE_INTERFACE || call?.opcode == Opcode.INVOKE_VIRTUAL) && reference != null &&
            reference.returnType == "V" && reference.parameters() == listOf(constant.type, STRING, STRING) &&
            (call as FiveRegisterInstruction).registerCount == 4 && call.registerD == (read as OneRegisterInstruction).registerA &&
            code.getOrNull(at + 2)?.opcode == Opcode.RETURN
    }
    return found.singleOrNull() ?: -1
}

/** Whether [method] is a single tap's handler: `onSingleTapConfirmed(MotionEvent)Z`, with a body. */
internal fun isSingleTap(method: Method) = method.name == SINGLE_TAP && method.returnType == "Z" &&
    method.parameters() == listOf(MOTION_EVENT) && method.implementation != null &&
    !AccessFlags.STATIC.isSet(method.accessFlags)

/**
 * Finds every comment row's tap listener. [TAP_TO_REPLY] is a constant of the enum whose static
 * initializer names it, and a row's listener is a [GESTURE_LISTENER] whose single tap reads that
 * constant and hands it, with the comment's two IDs, to the screen's reply ([replyAt]). On
 * 386314341 those are `LX/0EcE` and `LX/0Ecb`, one for each of the two comment rows.
 *
 * Each listener's single tap also says where the row's pieces are. The first of the two IDs is read
 * from the comment, that comment from the row, and the row from the listener's own field, each
 * register reaching the read after it from that one write; the row's Activity field is the one the tap reads to
 * hide the keyboard. Fails naming [patch] before anything changes when any of that isn't so.
 */
internal fun BytecodePatchContext.findCommentTaps(patch: String): List<CommentTapSite> {
    fun refuse(detail: String): Nothing = throw PatchException("$patch: $detail")
    val constant = tapToReplyConstant(patch)
    val taps = classesAccessing(constant.definingClass, constant.name, Opcode.SGET_OBJECT)
        .filter { it.superclass == GESTURE_LISTENER }
        .flatMap { listener -> listener.methods.filter(::isSingleTap) }
    if (taps.isEmpty()) refuse("no comment row's single tap reads ${constant.definingClass}->${constant.name}")
    return taps.map { tap ->
        val where = "${tap.definingClass}->$SINGLE_TAP"
        val code = tap.code()
        val at = replyAt(code, constant)
        if (at < 0) refuse("$where doesn't start one reply right after reading ${constant.name}")
        if (at in tap.jumpTargets()) refuse("$where jumps straight to its reply reason")
        val id = (code[at + 1] as FiveRegisterInstruction).registerE
        val start = tap.jumpTargets().filter { it < at }.maxOrNull() ?: 0
        val idReadAt = (start until at).lastOrNull { code[it].writes(id) }
        val idRead = idReadAt?.let { code[it] }
            ?.takeIf { it.opcode == Opcode.IGET_OBJECT && it.field()?.type == STRING }
            ?: refuse("$where doesn't read the comment's ID right before its reply")
        val commentType = idRead.field()!!.definingClass
        // 458 reads the second ID into the comment's own register after the first (`LX/0S6Y` on
        // 386421780), so the comment is the one write reaching the first ID's read, not the only one.
        val commentAt = onlyReaching(tap, code, (idRead as TwoRegisterInstruction).registerB, idReadAt)
        val comment = commentAt?.let { code[it] }
            ?.takeIf { it.opcode == Opcode.IGET_OBJECT && it.field()?.type == commentType }
            ?: refuse("$where doesn't read its comment once, from the row")
        val rowType = comment.field()!!.definingClass
        val self = tap.localRegisterCount()
        val row = onlyReaching(tap, code, (comment as TwoRegisterInstruction).registerB, commentAt)?.let { code[it] }
            ?.takeIf {
                it.opcode == Opcode.IGET_OBJECT && (it as TwoRegisterInstruction).registerB == self &&
                    it.field()?.let { field -> field.definingClass == tap.definingClass && field.type == rowType } == true
            }
            ?: refuse("$where doesn't read its row once, from its own field")
        val activities = code.filter { it.opcode == Opcode.IGET_OBJECT }.mapNotNull { it.field() }
            .filter { it.definingClass == rowType && it.type == ACTIVITY }.distinctBy { it.toString() }
        val activity = activities.singleOrNull() ?: refuse("expected one Activity of $rowType read in $where, found ${activities.size}")
        CommentTapSite(tap.definingClass, constant, row.field()!!, activity, comment.field()!!)
    }
}

private val sites = java.util.WeakHashMap<BytecodePatchContext, List<CommentTapSite>>()

/**
 * [findCommentTaps], read once per patching from the stock code, so the second of the two patches
 * gets the same sites whatever the first one wrote. A refusal isn't kept, and names [patch].
 */
internal fun BytecodePatchContext.commentTaps(patch: String): List<CommentTapSite> =
    synchronized(sites) { sites.getOrPut(this) { findCommentTaps(patch) } }

/**
 * The index of the one instruction of [code] whose write of [register] reaches [at] on every path
 * there, or null when the register can arrive unwritten or from more than one write.
 */
private fun onlyReaching(method: Method, code: List<Instruction>, register: Int, at: Int): Int? =
    reachingWrites(method, code, register, at).singleOrNull()

internal fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()
internal fun Instruction.call(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
internal fun Instruction.field(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference
private fun MethodReference.parameters(): List<String> = parameterTypes.map(Any::toString)
private fun Method.parameters(): List<String> = parameterTypes.map(Any::toString)
internal fun FieldReference?.sameAs(other: FieldReference) =
    this != null && definingClass == other.definingClass && name == other.name && type == other.type
private fun Instruction.writes(register: Int) = opcode.setsRegister() &&
    (this as? OneRegisterInstruction)?.let { it.registerA == register || opcode.setsWideRegister() && it.registerA + 1 == register } == true
