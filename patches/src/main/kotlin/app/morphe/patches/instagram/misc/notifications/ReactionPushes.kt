/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.notifications

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderInstruction
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

internal const val REACTION_PUSHES_STATUS = "reactionPushes"

internal const val REACTION_PUSHES = "$EXTENSION_PACKAGE/misc/ReactionPushes;"
internal const val REACTION_PUSHES_NATIVE = "$EXTENSION_PACKAGE/misc/ReactionPushesNative;"

/** Handed Instagram's first answer for a push it is about to show, and the check it is for. */
internal const val REACTION_PUSHES_RESULT =
    "$REACTION_PUSHES->result(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"

/** The step Instagram logs once it has checked a push against its reasons to keep it out of the shade. */
internal const val PUSH_CHECKED = "suppression_checked"

/** The label Instagram's push prints its category under. */
internal const val PUSH_CATEGORY_LABEL = "mPushCategory"

/** Instagram's reason for keeping a push out of the shade when its Android channel is turned off. */
internal const val CHANNEL_OFF = "notification channel disabled"

private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"
private const val PATCH = "Group Instagram's notifications"

/**
 * Where Mute reaction notifications (#1248) goes in: the method checking a push before it shows
 * ([dispatch]), the check it makes ([check]) with the push it holds ([push]) and that push's
 * category ([category]), the check's answer ([answer]), Instagram's static answer that a push shows
 * ([shown]), and its static answer that one stays out ([suppressed]), with the number Instagram
 * gives [CHANNEL_OFF] ([code]).
 */
internal class ReactionPushSites(
    val dispatch: MethodReference,
    val check: String,
    val push: FieldReference,
    val category: FieldReference,
    val answer: String,
    val shown: MethodReference,
    val suppressed: MethodReference,
    val code: Int,
)

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * Finds everything Mute reaction notifications needs before anything changes. A push's category is
 * the String field its class prints right after [PUSH_CATEGORY_LABEL]. The method checking a push
 * is the one loading [PUSH_CHECKED] that takes a push and asks each of Instagram's reasons about a
 * check it makes and fills with the push: an instance call taking that check alone and answering
 * the answer's class. Before the reasons are asked it takes the answer that the push shows from a
 * static method of the answer's class taking nothing, and keeps it while it asks: that answer is
 * what the hook may swap. The answer that a push stays out is the static method of the answer's
 * class taking a reason and a number, as the reason [CHANNEL_OFF] makes it.
 */
internal fun BytecodePatchContext.findReactionPushes(): ReactionPushSites {
    requireExtension()

    val categories = classesLoadingString(PUSH_CATEGORY_LABEL).flatMap { holder ->
        holder.methods.flatMap { method ->
            val code = method.code()
            code.indices.filter { stringLoadedAt(code, it) == PUSH_CATEGORY_LABEL }.mapNotNull { at ->
                code.drop(at + 1).take(4).firstOrNull { it.opcode == Opcode.IGET_OBJECT }?.field()
                    ?.takeIf { it.definingClass == holder.type && it.type == STRING }
            }
        }
    }.distinctBy { it.toString() }
    val category = categories.singleOrNull()
        ?: refuse("expected one push category printed after $PUSH_CATEGORY_LABEL, found ${categories.size}")
    val push = category.definingClass
    requirePublic(push, category)

    class Found(val method: Method, val call: Int, val check: String, val answer: String)
    val found = classesLoadingString(PUSH_CHECKED).flatMap { holder ->
        holder.methods.flatMap methods@{ method ->
            if (method.parameterTypes.none { it.toString() == push }) return@methods emptyList()
            val code = method.code()
            if (code.indices.none { stringLoadedAt(code, it) == PUSH_CHECKED }) return@methods emptyList()
            code.indices.mapNotNull { at ->
                val call = code[at].takeIf { it.opcode == Opcode.INVOKE_VIRTUAL }?.method() ?: return@mapNotNull null
                val check = call.parameterTypes.singleOrNull()?.toString() ?: return@mapNotNull null
                val answer = call.returnType
                if (!answer.startsWith("L") || answer == OBJECT || answer == check) return@mapNotNull null
                val made = code.any { it.opcode == Opcode.NEW_INSTANCE && it.referenceText() == check }
                val filled = code.any { it.opcode == Opcode.IPUT_OBJECT && it.field()?.let { f -> f.definingClass == check && f.type == push } == true }
                if (made && filled) Found(method, at, check, answer) else null
            }
        }
    }
    val site = found.singleOrNull()
        ?: refuse("expected one push check asked of Instagram's reasons in a method loading $PUSH_CHECKED, found ${found.size}")
    val code = site.method.code()

    val shownAt = (site.call - 1 downTo 0).firstOrNull { at ->
        val call = code[at].takeIf { it.opcode == Opcode.INVOKE_STATIC }?.method()
        call != null && call.definingClass == site.answer && call.parameterTypes.isEmpty() && call.returnType == site.answer &&
            code.getOrNull(at + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT
    } ?: refuse("${site.method.definingClass}->${site.method.name} takes no answer that a push shows before it asks")
    val shown = code[shownAt].method()!!
    val kept = (code[shownAt + 1] as OneRegisterInstruction).registerA
    val checkRegister = (code[site.call] as FiveRegisterInstruction).registerD
    if (kept > 15 || checkRegister > 15) refuse("the answer or the check sits above v15 in ${site.method.name}")
    val made = (shownAt - 1 downTo 0).firstOrNull { at ->
        code[at].opcode == Opcode.NEW_INSTANCE && (code[at] as OneRegisterInstruction).registerA == checkRegister
    } ?: refuse("the check isn't made before the answer that a push shows")
    if (code[made].referenceText() != site.check || (made + 1 until site.call).any { code[it].writes(checkRegister) }) {
        refuse("the register holding the check changes before Instagram's reasons are asked")
    }
    val mutable = mutableClassDefBy(site.method.definingClass).methods.single { it.sameAs(site.method) }
    if ((mutable.implementation!!.instructions[shownAt + 2] as BuilderInstruction).location.labels.isNotEmpty()) {
        refuse("something jumps to right after the answer that a push shows")
    }

    val checkClass = classDefByOrNull(site.check) ?: refuse("${site.check} isn't in this build")
    val pushFields = checkClass.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == push }
    val pushField = pushFields.singleOrNull()
        ?.let { ImmutableFieldReference(it.definingClass, it.name, it.type) }
        ?: refuse("expected one push on ${site.check}, found ${pushFields.size}")
    requirePublic(site.check, pushField)

    val (suppressed, number) = channelOffAnswer(site.answer)
    requirePublic(site.answer, null)
    return ReactionPushSites(
        site.method.reference(), site.check, pushField, category, site.answer, shown, suppressed, number,
    )
}

/** [findReactionPushes], or null with a warning, so the patch goes in without Mute reaction notifications. */
internal fun BytecodePatchContext.findReactionPushesOrWarn(): ReactionPushSites? = try {
    findReactionPushes()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PATCH goes in without Mute reaction notifications.")
    null
}

/**
 * Fills the extension's readers and hands Instagram's first answer for each push, with the check,
 * to [REACTION_PUSHES_RESULT] right after Instagram takes it, putting what comes back in its place.
 * The extension answers the same answer unless the switch is on and the push is a reaction's.
 */
internal fun BytecodePatchContext.applyReactionPushes(sites: ReactionPushSites) {
    fillStub(REACTION_PUSHES_NATIVE, "category", STRING, 2, """
        instance-of v0, p0, ${sites.check}
        if-eqz v0, :none
        check-cast p0, ${sites.check}
        iget-object p0, p0, ${sites.push}
        if-eqz p0, :none
        iget-object p0, p0, ${sites.category}
        return-object p0
        :none
        const/4 v0, 0x0
        return-object v0
    """)
    fillStub(REACTION_PUSHES_NATIVE, "suppressed", OBJECT, 2, """
        const-string v0, "$CHANNEL_OFF"
        const v1, ${sites.code}
        invoke-static { v0, v1 }, ${sites.suppressed}
        move-result-object v0
        return-object v0
    """, emptyList())

    val dispatch = mutableClassDefBy(sites.dispatch.definingClass).methods.single { it.sameAs(sites.dispatch) }
    val code = dispatch.implementation!!.instructions.toList()
    val call = code.indices.single { at ->
        code[at].opcode == Opcode.INVOKE_VIRTUAL && code[at].method()?.let {
            it.parameterTypes.singleOrNull()?.toString() == sites.check && it.returnType == sites.answer
        } == true
    }
    val shownAt = (call - 1 downTo 0).first { code[it].referenceText() == sites.shown.toString() }
    val kept = (code[shownAt + 1] as OneRegisterInstruction).registerA
    val check = (code[call] as FiveRegisterInstruction).registerD
    dispatch.addInstructions(shownAt + 2, """
        invoke-static { v$kept, v$check }, $REACTION_PUSHES_RESULT
        move-result-object v$kept
        check-cast v$kept, ${sites.answer}
    """)
}

/**
 * Instagram's static answer that a push stays out of the shade, and the number it gives
 * [CHANNEL_OFF]: the call taking a reason and a number and answering [answer], in a method of
 * [answer]'s that loads [CHANNEL_OFF], with the number loaded as a constant right before.
 */
private fun BytecodePatchContext.channelOffAnswer(answer: String): Pair<MethodReference, Int> {
    val found = classesLoadingString(CHANNEL_OFF).flatMap { holder ->
        holder.methods.filter { it.returnType == answer }.flatMap { method ->
            val code = method.code()
            code.indices.filter { stringLoadedAt(code, it) == CHANNEL_OFF }.mapNotNull { at ->
                val callAt = (at + 1 until minOf(code.size, at + 6)).firstOrNull { index ->
                    val call = code[index].takeIf { it.opcode == Opcode.INVOKE_STATIC }?.method()
                    call != null && call.definingClass == answer && call.returnType == answer &&
                        call.parameterTypes.map(CharSequence::toString) == listOf(STRING, "I")
                } ?: return@mapNotNull null
                val numberRegister = (code[callAt] as FiveRegisterInstruction).registerD
                val number = (callAt - 1 downTo at + 1).firstOrNull { code[it].writes(numberRegister) }
                    ?.let { code[it] as? NarrowLiteralInstruction } ?: return@mapNotNull null
                code[callAt].method()!! to number.narrowLiteral
            }
        }
    }.distinctBy { "${it.first}/${it.second}" }
    val answerFound = found.singleOrNull()
        ?: refuse("expected one answer made for \"$CHANNEL_OFF\", found ${found.size}")
    val method = classDefByOrNull(answer)?.methods?.singleOrNull { it.sameAs(answerFound.first) }
        ?: refuse("$answer has no ${answerFound.first.name}")
    if (!AccessFlags.PUBLIC.isSet(method.accessFlags) || !AccessFlags.STATIC.isSet(method.accessFlags)) {
        refuse("${answerFound.first} isn't public and static")
    }
    return answerFound
}

private fun BytecodePatchContext.requireExtension() {
    val native = classDefByOrNull(REACTION_PUSHES_NATIVE) ?: refuse("$REACTION_PUSHES_NATIVE isn't in the extension")
    for ((name, parameters, returns) in listOf(Triple("category", listOf(OBJECT), STRING), Triple("suppressed", emptyList(), OBJECT))) {
        if (native.methods.none { it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == returns &&
                it.parameterTypes.map(CharSequence::toString) == parameters }) {
            refuse("$REACTION_PUSHES_NATIVE has no $name(${parameters.joinToString("")})$returns")
        }
    }
    val hook = classDefByOrNull(REACTION_PUSHES) ?: refuse("$REACTION_PUSHES isn't in the extension")
    val shape = REACTION_PUSHES_RESULT.substringAfter("->")
    if (hook.methods.none { AccessFlags.STATIC.isSet(it.accessFlags) && "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == shape }) {
        refuse("$REACTION_PUSHES has no $shape")
    }
}

/** Refuses unless [type], and [field] when given, can be read from the extension's package. */
private fun BytecodePatchContext.requirePublic(type: String, field: FieldReference?) {
    val classDef = classDefByOrNull(type) ?: refuse("$type isn't in this build")
    if (!AccessFlags.PUBLIC.isSet(classDef.accessFlags)) refuse("$type isn't public")
    if (field == null) return
    val declared = classDef.fields.singleOrNull { it.name == field.name && it.type == field.type }
        ?: refuse("$type has no ${field.name}")
    if (!AccessFlags.PUBLIC.isSet(declared.accessFlags)) refuse("$field isn't public")
}

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Instruction.method(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.field(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

/** Whether this instruction writes [register], as one register or the second half of a pair. */
private fun Instruction.writes(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val first = (this as? OneRegisterInstruction)?.registerA ?: return false
    return first == register || (opcode.setsWideRegister() && first + 1 == register)
}

private fun Method.reference(): MethodReference = ImmutableMethodReference(definingClass, name, parameterTypes, returnType)

private fun Method.sameAs(reference: MethodReference): Boolean =
    name == reference.name && returnType == reference.returnType &&
        parameterTypes.map(CharSequence::toString) == reference.parameterTypes.map(CharSequence::toString)

private fun Method.sameAs(other: Method): Boolean = sameAs(other.reference())
