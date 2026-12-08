/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.profilesaved

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.direct.lock.requirePublic
import app.morphe.patches.instagram.direct.lock.signature
import app.morphe.patches.instagram.direct.seen.visualCode
import app.morphe.patches.instagram.direct.seen.visualReference
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation

/** The extension's Likes row (#1030), whose open the patch writes. */
internal const val LIKES_SHORTCUT = "$EXTENSION_PACKAGE/misc/LikesShortcut;"
internal const val LIKES_OPEN_NAME = "openBloks"
internal val LIKES_OPEN_PARAMETERS = listOf("Ljava/lang/Object;", "Ljava/lang/Object;", "Ljava/lang/Object;")

/**
 * The host Instagram's link handler compares a link's host with right beside its Bloks branch, the
 * string the handler's class is found by, and the Bloks branch's own host.
 */
internal const val BLOKS_QUERY_HOST = "bloks_screen_query"
internal const val BLOKS_HOST = "bloks"

private const val CONTEXT = "Landroid/content/Context;"
private const val URI = "Landroid/net/Uri;"
private const val FRAGMENT_ACTIVITY = "Landroidx/fragment/app/FragmentActivity;"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
private val HANDLER_SHAPE = listOf(URI, FRAGMENT_ACTIVITY, USER_SESSION)
private val LAUNCH_SHAPE = listOf(CONTEXT, URI, USER_SESSION, "I")

private fun refuseLikes(why: String): Nothing = throw PatchException("$SAVED_PATCH: $why")

/**
 * Instagram's launch for a Bloks screen named by a link, as its link handler calls it: a static
 * (Context, Uri, UserSession, int) call that reads the link's app id, makes the screen's data from it
 * through the same maker Your activity's hub calls with Likes' id, and shows the screen. [flag] is the
 * number the handler hands it last.
 */
internal class LikesOpenerTarget(val launch: MethodReference, val flag: Int)

/**
 * [findLikesOpener], or null with a warning in the patch log when this build's link handler has moved:
 * Likes in the profile menu then isn't offered, and the rest of the patch goes on.
 */
internal fun BytecodePatchContext.findLikesOpenerOrSkip(): LikesOpenerTarget? = try {
    findLikesOpener()
} catch (e: PatchException) {
    patchLog.warning("${e.message}. Likes in the profile menu isn't offered, and the rest of the patch goes on.")
    null
}

/**
 * The launch Instagram's handler for its links makes on a link whose host is "bloks": the handler is a
 * (Uri, FragmentActivity, UserSession)Z method of a class loading "bloks_screen_query", and right after it
 * compares the host with "bloks" it hands the launch the activity, the link, the session and a number.
 * Proved reachable from the extension before any edit.
 */
internal fun BytecodePatchContext.findLikesOpener(): LikesOpenerTarget {
    val handlers = classesLoadingString(BLOKS_QUERY_HOST).flatMap { classDef ->
        classDef.methods.filter { method ->
            method.parameterTypes.map(Any::toString) == HANDLER_SHAPE && method.returnType == "Z" &&
                method.implementation != null && loadsString(method, BLOKS_HOST)
        }
    }
    val found = handlers.mapNotNull { bloksLaunchIn(it) }.distinctBy { "${it.launch} ${it.flag}" }
    val target = found.singleOrNull()
        ?: refuseLikes("expected one place Instagram's link handler opens a Bloks screen, found ${found.size}")
    requirePublic(target.launch.definingClass, target.launch, SAVED_PATCH)

    val extension = classDefByOrNull(LIKES_SHORTCUT) ?: refuseLikes("the extension has no $LIKES_SHORTCUT")
    if (extension.methods.none {
            it.name == LIKES_OPEN_NAME && it.parameterTypes.map(Any::toString) == LIKES_OPEN_PARAMETERS &&
                it.returnType == "Z" && AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        }
    ) refuseLikes("the extension has no public static $LIKES_OPEN_NAME")
    return target
}

/**
 * The Bloks launch in [handler], or null: its one static (Context, Uri, UserSession, int)V call, handed
 * the handler's activity, link and session in that order and a number the handler set before it. The
 * handler loads "bloks" itself or, on a build whose Redex pools it, asks the pool for it, so the call
 * is found by its shape and arguments rather than by its place after the load.
 */
private fun bloksLaunchIn(handler: Method): LikesOpenerTarget? {
    val code = handler.visualCode()
    val first = handler.implementation!!.registerCount - HANDLER_SHAPE.size
    val (link, activity, session) = HANDLER_SHAPE.indices.map { first + it }
    val launches = code.indices.mapNotNull { at ->
        val call = code[at].visualReference() as? MethodReference
        if ((code[at].opcode != Opcode.INVOKE_STATIC && code[at].opcode != Opcode.INVOKE_STATIC_RANGE) || call == null ||
            call.returnType != "V" || call.parameterTypes.map(Any::toString) != LAUNCH_SHAPE
        ) return@mapNotNull null
        val arguments = code[at].registerList()
        if (arguments.take(3) != listOf(activity, link, session)) return@mapNotNull null
        LikesOpenerTarget(call, literalIn(code, at, arguments[3]) ?: return@mapNotNull null)
    }
    return launches.singleOrNull()
}

/** The number the last instruction before [at] writing [register] loads, or null when it loads none. */
private fun literalIn(code: List<Instruction>, at: Int, register: Int): Int? {
    for (back in at - 1 downTo 0) {
        val instruction = code[back]
        if (!instruction.opcode.setsRegister() || (instruction as? OneRegisterInstruction)?.registerA != register) continue
        return (instruction as? NarrowLiteralInstruction)?.narrowLiteral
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
 * Writes LikesShortcut.openBloks(context, link, session): Instagram's Bloks launch handed the context,
 * the link and the session with the handler's own number, then true. The stub has one local.
 */
internal fun BytecodePatchContext.writeLikesOpener(found: LikesOpenerTarget) {
    val owner = mutableClassDefBy(LIKES_SHORTCUT)
    val stub = owner.methods.single {
        it.name == LIKES_OPEN_NAME && it.parameterTypes.map(Any::toString) == LIKES_OPEN_PARAMETERS && it.returnType == "Z"
    }
    val body = listOf(
        "check-cast p0, $CONTEXT",
        "check-cast p1, $URI",
        "check-cast p2, $USER_SESSION",
        "const v0, ${found.flag}",
        "invoke-static { p0, p1, p2, v0 }, ${found.launch.signature()}",
        "const/4 v0, 0x1",
        "return v0",
    ).joinToString("\n")
    val replacement = ImmutableMethod(stub.definingClass, stub.name, stub.parameters, stub.returnType,
        stub.accessFlags, stub.annotations, stub.hiddenApiRestrictions,
        ImmutableMethodImplementation(1 + LIKES_OPEN_PARAMETERS.size, emptyList(), null, null)).toMutable().apply {
        addInstructions(0, body)
    }
    owner.methods.remove(stub)
    owner.methods.add(replacement)
}
