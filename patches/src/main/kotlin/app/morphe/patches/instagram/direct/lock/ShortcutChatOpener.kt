/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.lock

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.direct.seen.visualCode
import app.morphe.patches.instagram.direct.seen.visualReference
import app.morphe.patches.instagram.direct.seen.visualString
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation

/**
 * Instagram's screen for its direct-thread links. A link naming a chat ends there in the app's own
 * call that opens a chat over the current screen, which the shortcut chat's tab makes straight (#988).
 */
internal const val DIRECT_URL_HANDLER = "Lcom/instagram/urlhandlers/direct/DirectUrlHandlerActivity;"
internal const val SHORTCUT_OPEN_NAME = "openThread"
internal val SHORTCUT_OPEN_PARAMETERS = listOf("Ljava/lang/Object;", "Ljava/lang/Object;", "Ljava/lang/String;")

private const val ACTIVITY = "Landroid/app/Activity;"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
private const val TEXT = "Ljava/lang/String;"
private val NUMBERS = setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST)

private fun refuseOpener(why: String): Nothing = throw PatchException("$LOCK_PATCH: $why")

/** The entry point the link screen names: a loaded string, or a number a static (I)String decoder turns into one. */
internal class EntryPoint(val text: String?, val decoder: MethodReference?, val number: Int) {
    /** Smali writing the entry point into [register]. */
    fun smali(register: String): String = if (decoder == null) {
        "const-string $register, \"${text!!.replace("\\", "\\\\").replace("\"", "\\\"")}\""
    } else {
        "const $register, $number\ninvoke-static { $register }, ${decoder.signature()}\nmove-result-object $register"
    }
}

/**
 * How the link screen hands the launcher the chat's id: a static (launcher, String) call, or, on a
 * build where Redex inlined that call, the chat's target made from the id and stored on the launcher,
 * either with new-instance and its constructor or through a static (String) factory answering the
 * target (459's armeabi-v7a build, 0248.A0h on 386513438).
 */
internal class ThreadHandOff(
    /** The static (launcher, String) call, or null where it was inlined. */
    val call: MethodReference?,
    /** The inlined form's target constructor, taking the chat's id, or null where a factory makes it. */
    val target: MethodReference?,
    /** The launcher's field the inlined form stores the target in. */
    val field: FieldReference?,
    /** The static (String) factory making the target, where the inlined form calls one. */
    val factory: MethodReference? = null,
) {
    /** Smali handing the launcher in [launcher] the chat's id in [thread]; the inlined form makes its target in [scratch]. */
    fun smali(launcher: String, thread: String, scratch: String): String = when {
        call != null -> "invoke-static { $launcher, $thread }, ${call.signature()}"
        factory != null -> "invoke-static { $thread }, ${factory.signature()}\n" +
            "move-result-object $scratch\n" +
            "iput-object $scratch, $launcher, ${field!!.signature()}"
        else -> "new-instance $scratch, ${target!!.definingClass}\n" +
            "invoke-direct { $scratch, $thread }, ${target.signature()}\n" +
            "iput-object $scratch, $launcher, ${field!!.signature()}"
    }

    /** One string per hand-off, to tell two apart. */
    fun key(): String = call?.signature() ?: "${(factory ?: target)!!.signature()} ${field!!.signature()}"
}

/**
 * Instagram's own call that opens a chat over an activity, as its link screen makes it for a link
 * naming a chat: the launcher made from the activity, the screen's analytics module, the session and
 * an entry point, handed the chat's id, then started.
 */
internal class ShortcutChatOpenerTargets(
    /** The link screen's analytics module, a static field. */
    val module: FieldReference,
    val entry: EntryPoint,
    /** (Activity, module, UserSession, String) answering the launcher. */
    val launcher: MethodReference,
    /** How the launcher gets the chat's id. */
    val thread: ThreadHandOff,
    /** The launcher's start, taking nothing. */
    val start: MethodReference,
)

/**
 * [findShortcutChatOpener], or null with a note in the patch log when this build's link screen has
 * moved: the shortcut chat's tab then says it couldn't open the chat, and the rest goes on.
 */
internal fun findShortcutChatOpenerOrSkip(): ShortcutChatOpenerTargets? = try {
    findShortcutChatOpener()
} catch (e: PatchException) {
    patchLog.info("${e.message}. The shortcut chat's tab says it couldn't open the chat, and the rest of the lock goes on.")
    null
}

/** Instagram's call that opens a chat, read off the link screen and proved reachable before any edit. */
internal fun findShortcutChatOpener(): ShortcutChatOpenerTargets {
    val screen = classDefByOrNull(DIRECT_URL_HANDLER) ?: refuseOpener("$DIRECT_URL_HANDLER is missing")
    val found = screen.methods.flatMap { method ->
        val code = method.visualCode()
        code.indices.mapNotNull { at -> threadOpenAt(code, at) }
    }.distinctBy { listOf(it.module.signature(), it.entry.smali("v0"), it.launcher.signature(), it.thread.key(), it.start.signature()) }
    val opener = found.singleOrNull()
        ?: refuseOpener("expected one place the direct link screen opens a chat by its id, found ${found.size}")

    requirePublic(opener.module.definingClass, opener.module)
    requirePublic(opener.launcher.definingClass, opener.launcher)
    opener.thread.call?.let { requirePublic(it.definingClass, it) }
    opener.thread.target?.let { requirePublic(it.definingClass, it) }
    opener.thread.factory?.let { requirePublic(it.definingClass, it) }
    opener.thread.field?.let { requirePublic(it.definingClass, it) }
    requirePublic(opener.start.definingClass, opener.start)
    opener.entry.decoder?.let { requirePublic(it.definingClass, it) }

    val extension = classDefByOrNull(SHORTCUT_CHAT) ?: refuseOpener("the extension has no $SHORTCUT_CHAT")
    if (extension.methods.none {
            it.name == SHORTCUT_OPEN_NAME && it.parameters() == SHORTCUT_OPEN_PARAMETERS && it.returnType == "Z" &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        }
    ) refuseOpener("the extension has no public static $SHORTCUT_OPEN_NAME")
    return opener
}

/**
 * The chat open at [code]'s instruction [at], or null: a static call taking (Activity, module,
 * UserSession, String) and answering the launcher, whose answer gets the chat's id straight after,
 * through a static call taking (launcher, String) or, where Redex inlined that call, as a target made
 * from a String and stored in one of the launcher's fields. Where Redex moved the call and the hand-off
 * into one helper, the call takes the chat's id as a fifth argument and [outlinedOpen] reads both from
 * its body. The module is read from a static field
 * and the entry point is a string the screen makes, both just before the call. The launcher's start
 * is the one call taking nothing on the launcher's class anywhere in [code].
 */
private fun threadOpenAt(code: List<Instruction>, at: Int): ShortcutChatOpenerTargets? {
    val make = code[at]
    if (make.opcode != Opcode.INVOKE_STATIC && make.opcode != Opcode.INVOKE_STATIC_RANGE) return null
    val called = make.visualReference() as? MethodReference ?: return null
    val parameters = called.parameterTypes.map(CharSequence::toString)
    if (parameters.size !in 4..5 || parameters[0] != ACTIVITY || parameters[2] != USER_SESSION || parameters.drop(3).any { it != TEXT }) return null
    val built = called.returnType
    if (!built.startsWith("L") || built.startsWith("Ljava/")) return null
    val result = code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } ?: return null
    val held = (result as OneRegisterInstruction).registerA

    // The chat's id goes in straight after, or inside the helper Redex made of the two.
    val (launcher, thread) = if (parameters.size == 5) outlinedOpen(called) ?: return null else {
        called to ((at + 2 until minOf(code.size, at + 8)).firstNotNullOfOrNull { next ->
            threadCallAt(code, next, built, held) ?: threadTargetAt(code, next, built, held) ?: threadFactoryAt(code, next, built, held)
        } ?: return null)
    }

    val arguments = make.registerList()
    val module = fieldReadInto(code, at, arguments[1], parameters[1]) ?: return null
    val entry = entryReadInto(code, at, arguments[3]) ?: return null

    val starts = code.mapNotNull { instruction ->
        val call = instruction.visualReference() as? MethodReference
        call?.takeIf {
            (instruction.opcode == Opcode.INVOKE_VIRTUAL || instruction.opcode == Opcode.INVOKE_VIRTUAL_RANGE) &&
                (it.definingClass == built || it.definingClass == launcher.definingClass) &&
                it.parameterTypes.isEmpty() && it.returnType == "V"
        }
    }.distinctBy { it.signature() }
    val start = starts.singleOrNull() ?: return null
    return ShortcutChatOpenerTargets(module, entry, launcher, thread, start)
}

/**
 * The launcher call and hand-off inside [helper], a static (Activity, module, UserSession, String,
 * String) call answering the launcher, where Redex moved both out of the link screen (0284.A0b on
 * 460's x86_64 build 386614101), or null: its body makes the launcher from its first four arguments,
 * hands that launcher the fifth, the chat's id, the way the link screen does elsewhere, and returns it.
 */
private fun outlinedOpen(helper: MethodReference): Pair<MethodReference, ThreadHandOff>? {
    val parameters = helper.parameterTypes.map(CharSequence::toString)
    val body = classDefByOrNull(helper.definingClass)?.methods?.singleOrNull {
        it.name == helper.name && AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == helper.returnType &&
            it.parameterTypes.map(CharSequence::toString) == parameters && it.implementation != null
    } ?: return null
    val code = body.visualCode()
    if (code.size < 4 || code.size > 8) return null
    val first = body.implementation!!.registerCount - parameters.size
    val make = code[0]
    if (make.opcode != Opcode.INVOKE_STATIC && make.opcode != Opcode.INVOKE_STATIC_RANGE) return null
    val launcher = (make.visualReference() as? MethodReference)?.takeIf {
        it.parameterTypes.map(CharSequence::toString) == parameters.take(4) && it.returnType == helper.returnType
    } ?: return null
    if (make.registerList() != (first until first + 4).toList()) return null
    val held = (code[1].takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction)?.registerA ?: return null
    val back = code.last()
    if (back.opcode != Opcode.RETURN_OBJECT || (back as OneRegisterInstruction).registerA != held) return null
    val built = helper.returnType
    val thread = threadCallAt(code, 2, built, held) ?: threadTargetAt(code, 2, built, held) ?: threadFactoryAt(code, 2, built, held)
        ?: return null
    // The hand-off takes the helper's last argument, the chat's id.
    if (code.subList(2, code.size - 1).none { first + 4 in it.registerList() }) return null
    return launcher to thread
}

/** The static (launcher, String) call at [next] handing the launcher in [held] the chat's id, or null. */
private fun threadCallAt(code: List<Instruction>, next: Int, built: String, held: Int): ThreadHandOff? {
    val instruction = code[next]
    if (instruction.opcode != Opcode.INVOKE_STATIC && instruction.opcode != Opcode.INVOKE_STATIC_RANGE) return null
    val call = instruction.visualReference() as? MethodReference ?: return null
    if (call.returnType != "V" || call.parameterTypes.map(CharSequence::toString) != listOf(built, TEXT)) return null
    if (instruction.registerList().firstOrNull() != held) return null
    return ThreadHandOff(call, null, null)
}

/**
 * The inlined hand-off starting at [next], or null: a new instance made with a constructor taking a
 * String, then stored straight away in a field of the launcher's class on the launcher in [held].
 */
private fun threadTargetAt(code: List<Instruction>, next: Int, built: String, held: Int): ThreadHandOff? {
    val made = code[next]
    if (made.opcode != Opcode.NEW_INSTANCE) return null
    val type = (made.visualReference() as? TypeReference)?.type ?: return null
    val instance = (made as OneRegisterInstruction).registerA
    val init = (next + 1 until minOf(code.size, next + 4)).firstOrNull { at ->
        code[at].opcode == Opcode.INVOKE_DIRECT || code[at].opcode == Opcode.INVOKE_DIRECT_RANGE
    } ?: return null
    val target = (code[init].visualReference() as? MethodReference)?.takeIf {
        it.definingClass == type && it.name == "<init>" && it.returnType == "V" &&
            it.parameterTypes.map(CharSequence::toString) == listOf(TEXT) && code[init].registerList().firstOrNull() == instance
    } ?: return null
    val store = code.getOrNull(init + 1)?.takeIf { it.opcode == Opcode.IPUT_OBJECT } ?: return null
    val registers = store as? TwoRegisterInstruction ?: return null
    if (registers.registerA != instance || registers.registerB != held) return null
    val field = (store.visualReference() as? FieldReference)?.takeIf { it.definingClass == built } ?: return null
    return ThreadHandOff(null, target, field)
}

/**
 * The inlined hand-off at [next] made through a factory, or null: a static call taking a String and
 * answering an object, its answer stored straight away in a field of the launcher's class on the
 * launcher in [held].
 */
private fun threadFactoryAt(code: List<Instruction>, next: Int, built: String, held: Int): ThreadHandOff? {
    val make = code[next]
    if (make.opcode != Opcode.INVOKE_STATIC && make.opcode != Opcode.INVOKE_STATIC_RANGE) return null
    val factory = (make.visualReference() as? MethodReference)?.takeIf {
        it.parameterTypes.map(CharSequence::toString) == listOf(TEXT) && it.returnType.startsWith("L") && !it.returnType.startsWith("Ljava/")
    } ?: return null
    val result = code.getOrNull(next + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } ?: return null
    val made = (result as OneRegisterInstruction).registerA
    val store = code.getOrNull(next + 2)?.takeIf { it.opcode == Opcode.IPUT_OBJECT } ?: return null
    val registers = store as? TwoRegisterInstruction ?: return null
    if (registers.registerA != made || registers.registerB != held) return null
    val field = (store.visualReference() as? FieldReference)?.takeIf { it.definingClass == built } ?: return null
    return ThreadHandOff(null, null, field, factory)
}

/** The static field of [type] that the last write of [register] before [at] reads, or null. */
private fun fieldReadInto(code: List<Instruction>, at: Int, register: Int, type: String): FieldReference? {
    val write = lastWrite(code, at, register) ?: return null
    if (code[write].opcode != Opcode.SGET_OBJECT) return null
    return (code[write].visualReference() as? FieldReference)?.takeIf { it.type == type }
}

/**
 * The String the last write of [register] before [at] makes: a loaded string, or a number a static
 * (I)String decoder turns into one, the way Redex builds keep their strings. Null for anything else.
 */
private fun entryReadInto(code: List<Instruction>, at: Int, register: Int): EntryPoint? {
    val write = lastWrite(code, at, register) ?: return null
    code[write].visualString()?.let { return EntryPoint(it, null, 0) }
    if (code[write].opcode != Opcode.MOVE_RESULT_OBJECT || write == 0) return null
    val decode = code[write - 1]
    val decoder = decode.visualReference() as? MethodReference ?: return null
    if ((decode.opcode != Opcode.INVOKE_STATIC && decode.opcode != Opcode.INVOKE_STATIC_RANGE) ||
        decoder.parameterTypes.map(CharSequence::toString) != listOf("I") || decoder.returnType != TEXT
    ) return null
    val number = lastWrite(code, write - 1, decode.registerList().single()) ?: return null
    if (code[number].opcode !in NUMBERS) return null
    return EntryPoint(null, decoder, (code[number] as NarrowLiteralInstruction).narrowLiteral)
}

/** The last instruction in the eight before [at] that writes [register], read straight back, or null. */
private fun lastWrite(code: List<Instruction>, at: Int, register: Int): Int? {
    for (back in at - 1 downTo maxOf(0, at - 8)) {
        val instruction = code[back]
        if (instruction.opcode.setsRegister() && (instruction as? OneRegisterInstruction)?.registerA == register) return back
    }
    return null
}

/** The registers an invoke hands over, in order. */
private fun Instruction.registerList(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}

/**
 * Writes ShortcutChat.openThread(activity, session, thread): Instagram's launcher made over the
 * activity with the link screen's module, the session and the link screen's entry point, handed the
 * chat's id and started, then true. The stub has one local, and the body takes two.
 */
internal fun writeShortcutChatOpener(found: ShortcutChatOpenerTargets) {
    val owner = mutableClassDefBy(SHORTCUT_CHAT)
    val stub = owner.methods.single {
        it.name == SHORTCUT_OPEN_NAME && it.parameters() == SHORTCUT_OPEN_PARAMETERS && it.returnType == "Z"
    }
    val body = listOf(
        "check-cast p0, $ACTIVITY",
        "check-cast p1, $USER_SESSION",
        "sget-object v0, ${found.module.signature()}",
        found.entry.smali("v1"),
        "invoke-static { p0, v0, p1, v1 }, ${found.launcher.signature()}",
        "move-result-object v0",
        found.thread.smali("v0", "p2", "v1"),
        "invoke-virtual { v0 }, ${found.start.signature()}",
        "const/4 v0, 0x1",
        "return v0",
    ).joinToString("\n")
    val replacement = ImmutableMethod(stub.definingClass, stub.name, stub.parameters, stub.returnType,
        stub.accessFlags, stub.annotations, stub.hiddenApiRestrictions,
        ImmutableMethodImplementation(2 + SHORTCUT_OPEN_PARAMETERS.size, emptyList(), null, null)).toMutable().apply {
        addInstructions(0, body)
    }
    owner.methods.remove(stub)
    owner.methods.add(replacement)
}
