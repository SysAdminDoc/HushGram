/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.lock

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/**
 * What the inbox's data load coordinator logs (01CE on 456.1's 386215122). The coordinator loads it,
 * and so do a few runnables of its own, none of them with a load more.
 */
internal const val INBOX_COORDINATOR = "DirectInboxDataLoadCoordinator"

/** Handed each inbox's load-more as the inbox makes it, so the hidden chats a double tap shows can page in the rest (#661). */
internal const val HIDDEN_PAGER = "$HIDDEN_CHATS->pager(Ljava/lang/Object;)V"

private const val HIDDEN_NEXT_PAGE = "nextPage"

/**
 * The inbox's load-more, what its list's scroll asks for the next page of chats near the end (01Lo
 * on 386215122): [init] its one constructor, with the index of each return there, [more] its call
 * for the next page, and [bridge] the extension's stub that makes that call. [holds] is null when the
 * class is the inbox's alone. 460 merged it with the load-mores of three other screens (0CUd on
 * 386614099), one class holding any object and a number for whose it is, and there [holds] is the
 * type the inbox's holds, which tells it from the others.
 */
internal class InboxPager(
    val init: MutableMethod,
    val returns: List<Int>,
    val more: String,
    val bridge: MutableMethod,
    val holds: String?,
)

private fun refusePages(why: String): Nothing = throw PatchException("$LOCK_PATCH: $why")

/**
 * [findInboxPager], or null with a warning in the patch log when this build's inbox has moved: the
 * hidden chats a double tap shows are then the ones the inbox has loaded, and the rest of the lock
 * goes on.
 */
internal fun BytecodePatchContext.findInboxPagerOrSkip(): InboxPager? = try {
    findInboxPager()
} catch (e: PatchException) {
    patchLog.warning("${e.message}. Shown hidden chats stay the ones the inbox has loaded, and the rest of the lock goes on.")
    null
}

/**
 * Finds the inbox's load-more before anything changes. The inbox's data load coordinator is the one
 * class loading [INBOX_COORDINATOR] with an instance load more answering a boolean and taking one
 * boolean (01CE.A0f on 456.1) or, from 457, one object, the enum of why it loads (01Po.A0g, taking
 * 09Fp on 386314341). The load-more is the one other class calling that with a constant (a yes, or
 * one of that enum's values) from an instance method taking and answering nothing, its next page
 * (01Lo.EvW, 01c0.EoU), with the isLoading()Z of the load-more interface it implements and one
 * constructor. 458's coordinator has three such methods (01PE.A0N and A0j taking the enum, A0O the
 * inbox's mode), so the load more is the one of them such a page asks (A0j, from 01d1.Eii on
 * 386421780). 460's page (0CUd.AMg, asking 07Dn.A0q) has no isLoading()Z and is one of four in a
 * merged class ([mergedHolder]). Fails when any of it isn't so.
 */
internal fun BytecodePatchContext.findInboxPager(): InboxPager {
    val candidates = classesLoadingString(INBOX_COORDINATOR).flatMap { owner ->
        owner.methods.filter { method ->
            !method.static() && method.returnType == "Z" && method.implementation != null &&
                method.parameterTypes.map(Any::toString).let { it == listOf("Z") || it.size == 1 && it[0].startsWith("L") }
        }.map { owner to it }
    }
    if (candidates.isEmpty()) {
        refusePages("expected one class loading \"$INBOX_COORDINATOR\" with an instance (Z)Z or (enum)Z load more, found 0")
    }
    val asked = candidates.flatMap { (coordinator, load) ->
        val takes = load.parameterTypes.map(Any::toString)
        classesCalling(coordinator.type, load.name, takes, "Z").filter { it.type != coordinator.type }.mapNotNull { owner ->
            val more = owner.methods.singleOrNull { method ->
                !method.static() && method.parameterTypes.isEmpty() && method.returnType == "V" && method.asksConstant(load)
            }
            val loading = owner.methods.any { it.name == "isLoading" && it.parameterTypes.isEmpty() && it.returnType == "Z" && !it.static() }
            val holds = if (more == null || loading) null else owner.mergedHolder(more, load)
            if (more == null || !loading && holds == null || owner.interfaces.isEmpty()) null else Triple(owner, more, holds)
        }
    }
    val (pager, more, holds) = asked.singleOrNull() ?: refusePages(
        "expected one load-more asking ${candidates.joinToString { (owner, load) -> "${owner.type}->${load.name}" }} for the next page, found ${asked.size}",
    )
    val inits = mutableClassDefBy(pager.type).methods.filter { it.name == "<init>" }
    val init = inits.singleOrNull() ?: refusePages("the inbox's load-more ${pager.type} has ${inits.size} constructors, not one")
    val returns = init.implementation!!.instructions.withIndex().filter { it.value.opcode == Opcode.RETURN_VOID }.map { it.index }
    if (returns.isEmpty()) refusePages("${pager.type}'s constructor never returns")
    if (holds != null && !init.onlyKeepsWhatItTakes()) {
        refusePages("the merged load-more ${pager.type}'s constructor does more than keep what it takes")
    }

    val extension = mutableClassDefBy(HIDDEN_CHATS).methods
    fun publicStatic(method: Method) = AccessFlags.STATIC.isSet(method.accessFlags) && AccessFlags.PUBLIC.isSet(method.accessFlags)
    val takesObject = listOf("Ljava/lang/Object;")
    if (extension.none { it.name == "pager" && it.parameterTypes.map(Any::toString) == takesObject && it.returnType == "V" && publicStatic(it) }) {
        refusePages("the extension has no $HIDDEN_PAGER")
    }
    val bridge = extension.singleOrNull {
        it.name == HIDDEN_NEXT_PAGE && it.parameterTypes.map(Any::toString) == takesObject && it.returnType == "V" && publicStatic(it)
    } ?: refusePages("the extension has no public static $HIDDEN_NEXT_PAGE bridge")
    return InboxPager(init, returns, "${pager.type}->${more.name}()V", bridge, holds)
}

/**
 * Hands the inbox's load-more to the extension right before its constructor returns, and writes the
 * extension's bridge asking it for the next page, the call its list's scroll makes near the end. A
 * merged class hands over only the ones holding what the inbox's holds. Its constructor is done with
 * what it took by then, so the check goes in the number's register.
 */
internal fun pageHiddenChats(found: InboxPager) {
    for (at in found.returns.sortedDescending()) {
        if (found.holds == null) {
            found.init.addInstructionsAtControlFlowLabel(at, "invoke-static/range { p0 .. p0 }, $HIDDEN_PAGER")
        } else {
            found.init.addInstructionsWithLabels(
                at,
                """
                    instance-of p2, p1, ${found.holds}
                    if-eqz p2, :another
                    invoke-static/range { p0 .. p0 }, $HIDDEN_PAGER
                """,
                ExternalLabel("another", found.init.getInstruction(at)),
            )
        }
    }
    found.bridge.addInstructions(
        0,
        """
            check-cast p0, ${found.more.substringBefore("->")}
            invoke-virtual { p0 }, ${found.more}
            return-void
        """,
    )
}

private fun Method.static() = AccessFlags.STATIC.isSet(accessFlags)

/**
 * What the inbox's load-more holds in a class merged from several (460), or null when this isn't such
 * a class. It keeps two things, a number for whose it is and an object, and its one constructor takes
 * the two. [more] casts that object to the inbox's presenter, asks it for the coordinator and calls
 * [load], and casts to the presenter nowhere else, so only the inbox's holds one.
 */
private fun ClassDef.mergedHolder(more: Method, load: Method): String? {
    val anything = "Ljava/lang/Object;"
    val kept = fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }
    if (kept.map { it.type }.sorted() != listOf("I", anything)) return null
    if (methods.filter { it.name == "<init>" }.map { init -> init.parameterTypes.map(Any::toString) } != listOf(listOf(anything, "I"))) return null
    val code = more.implementation?.instructions?.toList() ?: return null
    val self = more.implementation!!.registerCount - 1
    val asks = code.indices.singleOrNull { code[it].asks(load) } ?: return null
    if (asks < 5) return null
    val (read, cast, coordinator, answer) = code.subList(asks - 5, asks - 1)
    val keptIn = (read as? ReferenceInstruction)?.reference as? FieldReference ?: return null
    if (read.opcode != Opcode.IGET_OBJECT || keptIn.definingClass != type || keptIn.type != anything ||
        (read as TwoRegisterInstruction).registerB != self
    ) return null
    val held = (read as TwoRegisterInstruction).registerA
    if (cast.opcode != Opcode.CHECK_CAST || (cast as OneRegisterInstruction).registerA != held) return null
    val holds = (cast as ReferenceInstruction).reference.toString()
    val called = (coordinator as? ReferenceInstruction)?.reference as? MethodReference ?: return null
    if (coordinator.opcode != Opcode.INVOKE_VIRTUAL || called.definingClass != holds || called.returnType != load.definingClass ||
        called.parameterTypes.isNotEmpty() || (coordinator as FiveRegisterInstruction).registerC != held
    ) return null
    if (answer.opcode != Opcode.MOVE_RESULT_OBJECT ||
        (answer as OneRegisterInstruction).registerA != (code[asks] as FiveRegisterInstruction).registerC
    ) return null
    val casts = code.count { it.opcode == Opcode.CHECK_CAST && (it as ReferenceInstruction).reference.toString() == holds }
    return holds.takeIf { casts == 1 }
}

/** Whether this straight line constructor only stores what it takes, leaving its registers as they came. */
private fun Method.onlyKeepsWhatItTakes(): Boolean {
    val body = implementation ?: return false
    val code = body.instructions.toList()
    return body.registerCount <= 16 && code.lastOrNull()?.opcode == Opcode.RETURN_VOID &&
        code.dropLast(1).all { it.opcode == Opcode.IPUT || it.opcode == Opcode.IPUT_OBJECT || it.opcode == Opcode.INVOKE_DIRECT }
}

/** Whether this calls [load] on its coordinator. */
private fun Instruction.asks(load: Method): Boolean {
    val called = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    return opcode == Opcode.INVOKE_VIRTUAL && called.definingClass == load.definingClass && called.name == load.name &&
        called.parameterTypes.map(Any::toString) == load.parameterTypes.map(Any::toString) && called.returnType == "Z"
}

/**
 * Whether this calls [load] with a constant loaded right before the call: a yes when it takes a
 * boolean, or one of the values its object parameter's own class keeps (457's enum of why it loads).
 */
private fun Method.asksConstant(load: Method): Boolean {
    val takes = load.parameterTypes.map(Any::toString)
    val code = implementation?.instructions?.toList() ?: return false
    return code.indices.any { at ->
        val call = code[at]
        if (!call.asks(load)) return@any false
        val constant = code.getOrNull(at - 1) ?: return@any false
        if ((constant as? OneRegisterInstruction)?.registerA != (call as FiveRegisterInstruction).registerD) return@any false
        if (takes == listOf("Z")) {
            constant.opcode == Opcode.CONST_4 && (constant as NarrowLiteralInstruction).narrowLiteral == 1
        } else {
            val value = (constant as? ReferenceInstruction)?.reference as? FieldReference
            constant.opcode == Opcode.SGET_OBJECT && value?.definingClass == takes.single() && value.type == takes.single()
        }
    }
}
