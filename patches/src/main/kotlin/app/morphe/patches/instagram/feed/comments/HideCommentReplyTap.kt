/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.comments

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.feed.commenttap.call
import app.morphe.patches.instagram.feed.commenttap.code
import app.morphe.patches.instagram.feed.commenttap.field
import app.morphe.patches.instagram.feed.commenttap.TAP_TO_REPLY
import app.morphe.patches.instagram.feed.commenttap.sameAs
import app.morphe.patches.instagram.misc.comment.discovering
import app.morphe.patches.instagram.misc.comment.refuse
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

private const val TAP_PATCH = "Hide comments"

/**
 * The name of the reason a comment's Reply button records when a tap on it starts a reply. The enum
 * holding it, with TAP_TO_REPLY, COMPOSER_TAP and KEYBOARD_AUTO_SHOW (`LX/0CCZ` on 386614099),
 * builds that constant in its static initializer.
 */
internal const val REPLY_BUTTON = "REPLY_BUTTON"

/** Asked right before a comment's Reply button starts a reply: non-zero returns without one (#1082). */
internal const val COMMENT_REPLY_TAP_LEFT_OUT = "$EXTENSION_PACKAGE/feed/CommentReply;->tapLeftOut()I"

/** How far past the name the constant may be stored. */
private const val CONSTANT_REACH = 6

private const val STRING = "Ljava/lang/String;"
/** What may follow the call: the method's return, or a merged lambda's goto to where its cases end. */
private val NEXT = setOf(Opcode.RETURN_VOID, Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)

/**
 * One place a comment's Reply button starts a reply: [readAt] reads the [REPLY_BUTTON] constant, the
 * call after it hands the constant on with the comment's two IDs, and [nextAt] returns or goes to
 * where a merged lambda's cases end. [free] is a local the check may borrow. Plain text and numbers only.
 */
internal class ReplyTapSite(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val returnType: String,
    val readAt: Int,
    val free: Int,
    val nextAt: Int,
)

/**
 * The static field the reply reasons' enum stores its [REPLY_BUTTON] constant in. Other enums name a
 * REPLY_BUTTON too (a list row's parts, an assistant's composer), so only the one also building
 * [TAP_TO_REPLY] counts.
 */
private fun BytecodePatchContext.replyButtonConstant(): FieldReference {
    val found = classesLoadingString(REPLY_BUTTON).flatMap { classDef ->
        classDef.methods.filter { it.name == "<clinit>" }.mapNotNull { clinit ->
            val code = clinit.code()
            if (code.indices.none { stringLoadedAt(code, it) == TAP_TO_REPLY }) return@mapNotNull null
            val at = code.indices.singleOrNull { stringLoadedAt(code, it) == REPLY_BUTTON } ?: return@mapNotNull null
            val store = (at + 1 until minOf(code.size, at + 1 + CONSTANT_REACH)).firstOrNull { code[it].opcode == Opcode.SPUT_OBJECT }
                ?: return@mapNotNull null
            code[store].field()?.takeIf { it.definingClass == classDef.type && it.type == classDef.type }
        }
    }
    return found.singleOrNull() ?: refuse("expected one enum constant named \"$REPLY_BUTTON\", found ${found.size}")
}

private const val UNIT = "Lkotlin/Unit;"

/**
 * Whether [code] goes on at [at] the way a Reply tap ends: a [NEXT], or a merged lambda's own
 * return of Unit (the 386614100 build's component row ends its case so, where the others go to it).
 */
private fun endsAt(code: List<Instruction>, at: Int): Boolean {
    val next = code.getOrNull(at) ?: return false
    if (next.opcode in NEXT) return true
    val unit = next.field()
    val back = code.getOrNull(at + 1)
    return next.opcode == Opcode.SGET_OBJECT && unit?.definingClass == UNIT && unit.name == "INSTANCE" &&
        back?.opcode == Opcode.RETURN_OBJECT && (back as OneRegisterInstruction).registerA == (next as OneRegisterInstruction).registerA
}

/**
 * Where [code] starts a reply from the Reply button: a read of [constant] followed at once by a call
 * answering nothing that hands it on first with two Strings after it, then a return-void, a goto or
 * a return of Unit, or null.
 */
private fun replyTapAt(code: List<Instruction>, constant: FieldReference): Int? = code.indices.singleOrNull { at ->
    val read = code[at]
    val call = code.getOrNull(at + 1)
    val reference = call?.call()
    read.opcode == Opcode.SGET_OBJECT && read.field().sameAs(constant) &&
        (call?.opcode == Opcode.INVOKE_INTERFACE || call?.opcode == Opcode.INVOKE_VIRTUAL) && reference != null &&
        reference.returnType == "V" && reference.parameterTypes.map(Any::toString) == listOf(constant.type, STRING, STRING) &&
        (call as FiveRegisterInstruction).registerCount == 4 && call.registerD == (read as OneRegisterInstruction).registerA &&
        endsAt(code, at + 2)
}

/**
 * Every place a comment's Reply button starts a reply (#1082): the Compose comment row's delegate
 * (0CkZ.GDl on 386614099, which the reply icon calls, merged into a function reference's invoke() on
 * 386614100) and the component row's merged lambda (a case of 0TH7.invoke there) read the [REPLY_BUTTON] reason and hand it with the comment's two IDs to the
 * comment list, then return or go to where the lambda's cases end. The check borrows a local nothing
 * reads after it, and nothing may jump onto the read. Every refusal happens here, before anything changes.
 */
internal fun BytecodePatchContext.findReplyTaps(): List<ReplyTapSite> = discovering(TAP_PATCH) {
    val constant = replyButtonConstant()
    val sites = classesAccessing(constant.definingClass, constant.name, Opcode.SGET_OBJECT)
        .flatMap { it.methods }
        .mapNotNull { method -> replyTapAt(method.code(), constant)?.let { method to it } }
    if (sites.isEmpty()) refuse("no method starts a reply right after reading ${constant.definingClass}->${constant.name}")
    sites.map { (method, at) -> site(method, at) }
}

private fun site(method: Method, at: Int): ReplyTapSite {
    val where = "${method.definingClass}->${method.name}"
    // A jump onto the call past the read hands on another reason (386614100 shares the call with a
    // tap that passes none). The check in front of the read never sees that path, which stays as it was.
    if (at in method.jumpTargets()) refuse("$where jumps straight to its Reply reason")
    val free = method.freeLocalsAt("$TAP_PATCH: Reply tap in $where", at, 1, listOf(at + 2), 255).single()
    return ReplyTapSite(
        method.definingClass, method.name, method.parameterTypes.map(Any::toString), method.returnType, at, free, at + 2,
    )
}

/** [findReplyTaps], or null with a warning, so Hide comments goes in leaving the Reply button's tap alone. */
internal fun BytecodePatchContext.findReplyTapsOrWarn(): List<ReplyTapSite>? = try {
    findReplyTaps()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $TAP_PATCH goes in leaving a tap on a comment's Reply as it is.")
    null
}

/**
 * Puts a [COMMENT_REPLY_TAP_LEFT_OUT] check in front of each site's read of the reason: a yes goes
 * on past the call to the return or goto after it, so no reply starts, and a no reads the reason and
 * starts it as before.
 */
internal fun BytecodePatchContext.leaveReplyTapsOut(sites: List<ReplyTapSite>) = discovering(TAP_PATCH) {
    for (site in sites) {
        val method = mutableClassDefBy(site.type).methods.single {
            it.name == site.name && it.returnType == site.returnType && it.parameterTypes.map(Any::toString) == site.parameters
        }
        if (method.getInstruction(site.readAt).opcode != Opcode.SGET_OBJECT || !endsAt(method.code(), site.nextAt)) {
            refuse("${site.type}->${site.name} changed before its Reply tap could be hooked")
        }
        method.addInstructionsWithLabels(
            site.readAt,
            """
                invoke-static { }, $COMMENT_REPLY_TAP_LEFT_OUT
                move-result v${site.free}
                if-nez v${site.free}, :skip
            """,
            ExternalLabel("skip", method.getInstruction(site.nextAt)),
        )
    }
}
