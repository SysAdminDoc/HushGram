/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.glass

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patches.instagram.direct.glass.GLASS_TOP_BAR
import app.morphe.patches.instagram.direct.glass.PADDING_VALUES_IMPL
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Glass tab bar"

/** The test tag Instagram's Messages inbox gives its Compose list of chats. */
internal const val INBOX_LIST_TAG = "inbox_thread_list"

/** The name the inbox hands its list's layout with that list, beside the tag. */
internal const val INBOX_LIST_NAME = "DirectInbox"

/** The extension's hook on each padding the inbox builds for its list of chats (#1285). */
internal const val INBOX_PADDING = "$GLASS_TOP_BAR->inboxPadding(Ljava/lang/Object;)V"

/** The extension's hook on the top of a padding of Compose's own class, in dp (#1285). */
internal const val COMPOSE_TOP_PADDING = "$GLASS_TOP_BAR->composeTopPadding(Ljava/lang/Object;F)F"

/** Where the inbox has built its list's padding: the index right after, and the register holding the padding. */
internal class InboxPadding(val method: Method, val at: Int, val register: Int)

/** PaddingValuesImpl's top padding: the index of its return, the register returned and the one holding `this`. */
internal class ComposeTop(val method: Method, val returnAt: Int, val value: Int, val self: Int)

internal class InboxPaddingSites(val made: InboxPadding, val top: ComposeTop)

private fun refuse(why: String): Nothing = throw PatchException("$PATCH: $why")

/**
 * Instagram 460 lays the Messages inbox's Compose list of chats out below the inbox's top bar, and builds the padding
 * of its content as a plain PaddingValuesImpl(0, top, 0, bottom) in the composable holding the list, the one method
 * loading both [INBOX_LIST_TAG] and [INBOX_LIST_NAME]: through a static factory and its
 * move-result on 386614099 and 386614101, inlined as `new-instance` and the constructor on 386614098 and 386614100.
 * Answers that one place, where nothing jumps to the instruction after it, with PaddingValuesImpl's top padding, the
 * method returning the field its four-float constructor keeps its second float in. Null with a note when any of it
 * isn't exactly one. Refuses without the extension's hooks.
 */
internal fun findInboxPadding(): InboxPaddingSites? {
    fun none(why: String): InboxPaddingSites? {
        patchLog.info(
            "$PATCH: $why, so the Messages inbox's top bar stays as it is under Glass top bars on Explore, profiles " +
                "and Messages",
        )
        return null
    }
    val lists = classesLoadingString(INBOX_LIST_TAG).flatMap { it.methods }
        .filter { loadsString(it, INBOX_LIST_TAG) && loadsString(it, INBOX_LIST_NAME) }
    val list = lists.singleOrNull() ?: return none("found ${lists.size} Messages inbox lists")
    val made = madeIn(list) ?: return none("found no one padding the Messages inbox list is given")
    val impl = classDefByOrNull(PADDING_VALUES_IMPL) ?: return none("found no PaddingValuesImpl")
    val top = topOf(impl) ?: return none("found no top padding on PaddingValuesImpl")
    for (hook in listOf(INBOX_PADDING, COMPOSE_TOP_PADDING)) {
        if (classDefByOrNull(GLASS_TOP_BAR)?.methods?.any {
                "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == hook &&
                    AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
            } != true
        ) {
            refuse("the extension has no public static $hook")
        }
    }
    return InboxPaddingSites(made, top)
}

/**
 * Each padding the inbox builds for its list of chats goes to GlassTopBar.inboxPadding right after it's built, and the
 * top PaddingValuesImpl answers goes through GlassTopBar.composeTopPadding before it's returned, which adds the room
 * the glass gives the chats under the inbox's top bar to the inbox's own paddings only (#1285). The extension only
 * pulls the inbox's list up under the bar once its padding came through, so without this the inbox stays as before.
 */
internal fun roomOverInboxList() {
    val sites = findInboxPadding() ?: return
    val made = sites.made
    val keep = if (made.register <= 15) "invoke-static { v${made.register} }" else "invoke-static/range { v${made.register} .. v${made.register} }"
    mutable(made.method).addInstructions(made.at, "$keep, $INBOX_PADDING")
    val top = sites.top
    mutable(top.method).addInstructionsAtControlFlowLabel(
        top.returnAt,
        """
            invoke-static { v${top.self}, v${top.value} }, $COMPOSE_TOP_PADDING
            move-result v${top.value}
        """,
    )
}

/**
 * The one place [method] builds a PaddingValuesImpl: a static call answering one, then its move-result-object, or the
 * class's constructor on a register. The index after it and the register holding the padding there, when nothing
 * jumps to that index. Null otherwise.
 */
private fun madeIn(method: Method): InboxPadding? {
    val code = method.code()
    val sites = code.indices.mapNotNull { at ->
        val called = (code[at] as? ReferenceInstruction)?.reference as? MethodReference ?: return@mapNotNull null
        when {
            (code[at].opcode == Opcode.INVOKE_STATIC || code[at].opcode == Opcode.INVOKE_STATIC_RANGE) &&
                called.returnType == PADDING_VALUES_IMPL -> {
                val result = code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction
                result?.let { InboxPadding(method, at + 2, it.registerA) } ?: InboxPadding(method, -1, -1)
            }
            (code[at].opcode == Opcode.INVOKE_DIRECT || code[at].opcode == Opcode.INVOKE_DIRECT_RANGE) &&
                called.definingClass == PADDING_VALUES_IMPL && called.name == "<init>" -> {
                val instance = (code[at] as? FiveRegisterInstruction)?.registerC ?: (code[at] as RegisterRangeInstruction).startRegister
                InboxPadding(method, at + 1, instance)
            }
            else -> null
        }
    }
    val site = sites.singleOrNull() ?: return null
    if (site.at < 0 || site.at >= code.size || site.at in method.jumpTargets()) return null
    return site
}

/**
 * [impl]'s top padding: the method taking nothing that reads the float field its four-float constructor keeps its
 * second parameter in from `this` and returns it (Compose's PaddingValuesImpl(start, top, end, bottom)), with both
 * registers in v0 to v15. Null when that isn't exactly one.
 */
private fun topOf(impl: ClassDef): ComposeTop? {
    val constructor = impl.methods.singleOrNull { it.name == "<init>" && it.parameterTypes.map(Any::toString) == listOf("F", "F", "F", "F") }
        ?: return null
    // this, start, top, end, bottom in the last five registers.
    val second = (constructor.implementation?.registerCount ?: return null) - 3
    val field = constructor.code().singleOrNull {
        it.opcode == Opcode.IPUT && (it as TwoRegisterInstruction).registerA == second
    }?.let { ((it as ReferenceInstruction).reference as FieldReference) } ?: return null
    val tops = impl.methods.mapNotNull { method ->
        val code = method.code()
        if (method.parameterTypes.isNotEmpty() || method.returnType != "F" || code.size != 2) return@mapNotNull null
        val read = code[0].takeIf { it.opcode == Opcode.IGET } as? TwoRegisterInstruction ?: return@mapNotNull null
        val reads = (read as ReferenceInstruction).reference as FieldReference
        val returned = code[1].takeIf { it.opcode == Opcode.RETURN } as? OneRegisterInstruction ?: return@mapNotNull null
        val self = (method.implementation?.registerCount ?: return@mapNotNull null) - 1
        if (reads.name != field.name || reads.definingClass != field.definingClass || read.registerB != self ||
            returned.registerA != read.registerA || read.registerA > 15 || self > 15
        ) {
            return@mapNotNull null
        }
        ComposeTop(method, 1, read.registerA, self)
    }
    return tops.singleOrNull()
}

private fun mutable(method: Method) = mutableClassDefBy(method.definingClass).methods.single {
    it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
        it.returnType == method.returnType
}

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList() ?: emptyList()
