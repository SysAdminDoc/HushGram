/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.profilesaved

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patches.instagram.direct.seen.visualCode
import app.morphe.patches.instagram.direct.seen.visualReference
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/** The extension's Likes feed row (#1120), which opens Instagram's own liked feed. */
internal const val LIKED_FEED = "$EXTENSION_PACKAGE/misc/LikedFeed;"

/** The name Instagram's screen registry keeps its liked feed under, the name ModalActivity opens it by. */
internal const val LIKED_FEED_SCREEN = "liked_feed"

/** The contextual feed's type for the liked feed, which the screen's maker sets. */
internal const val LIKED_FEED_TYPE = "Liked_Feed"

/** The path the liked feed's own loader pages through. */
internal const val LIKED_FEED_PATH = "feed/liked/"

/** Instagram's activity that shows a screen named in its intent, and the two extras it reads the screen from. */
internal const val MODAL_SCREEN = "Lcom/instagram/modal/ModalActivity;"
internal const val SCREEN_NAME_EXTRA = "fragment_name"
internal const val SCREEN_ARGUMENTS_EXTRA = "fragment_arguments"

/** The arguments the liked feed's maker refuses to make the screen without, the ones the row hands it. */
internal val LIKED_FEED_ARGUMENTS = setOf(
    "ContextualFeedFragment.ARGUMENT_MEDIA_ID_LIST",
    "ContextualFeedFragment.ARGUMENT_MEDIA_INITIAL_POSITION",
    "ContextualFeedFragment.ARGUMENT_USERNAME",
)

private const val BUNDLE = "Landroid/os/Bundle;"
private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"
private const val SCREEN_ACTIVITY = "Landroidx/fragment/app/FragmentActivity;"
private const val SCREEN = "Landroidx/fragment/app/Fragment;"
private const val CONTEXTUAL_FEED = "/ContextualFeedFragment;"
private const val STRING_LIST_READ = "Landroid/os/Bundle;->getStringArrayList(Ljava/lang/String;)Ljava/util/ArrayList;"

private fun refuseLikedFeed(why: String): Nothing = throw PatchException("$SAVED_PATCH: $why")

/** The liked feed's maker, the (Bundle, FragmentActivity, session)Fragment method the registry keeps under its name. */
internal class LikedFeedTarget(val maker: Method)

/**
 * [findLikedFeed], or null with a note in the patch log when this build's liked feed has moved: the
 * Likes feed row then isn't offered, and the rest of the patch goes on.
 */
internal fun findLikedFeedOrSkip(): LikedFeedTarget? = try {
    findLikedFeed()
} catch (e: PatchException) {
    patchLog.info("${e.message}. The Likes feed row isn't offered, and the rest of the patch goes on.")
    null
}

/**
 * Instagram's liked feed, checked the way the extension's row opens it. The row starts ModalActivity
 * with the screen's registry name and a bundle of arguments, an empty list of posts among them, and
 * the feed then loads its first page through its own loader. So: one (Bundle, FragmentActivity,
 * session)Fragment maker loads both "Liked_Feed" and "liked_feed" and makes a contextual feed; the
 * arguments it refuses to go without are exactly the three the row hands it, the list read as a list
 * of strings; the registry keeps the maker under "liked_feed", which a method loads and hands on with
 * a number to an (Object, int) call; ModalActivity reads the screen's name and its arguments from its
 * intent; and a loader asks for "feed/liked/". Anything else refuses, so the row never opens a screen
 * this build can't make.
 */
internal fun findLikedFeed(): LikedFeedTarget {
    val makers = classesLoadingString(LIKED_FEED_TYPE).flatMap { it.methods }.filter { method ->
        method.parameterTypes.size == 3 && method.parameterTypes[0].toString() == BUNDLE &&
            method.parameterTypes[1].toString() == SCREEN_ACTIVITY && method.returnType == SCREEN &&
            method.implementation != null && loadsString(method, LIKED_FEED_TYPE) && loadsString(method, LIKED_FEED_SCREEN)
    }
    val maker = makers.singleOrNull()
        ?: refuseLikedFeed("expected one maker of Instagram's liked feed, found ${makers.size}")
    val code = maker.visualCode()
    if (code.none { (it.visualReference() as? MethodReference)?.returnType?.endsWith(CONTEXTUAL_FEED) == true }) {
        refuseLikedFeed("the liked feed's maker makes no contextual feed")
    }
    if (code.none { (it.visualReference() as? MethodReference)?.toString() == STRING_LIST_READ }) {
        refuseLikedFeed("the liked feed's maker reads no list of post ids")
    }
    val required = requiredArguments(code)
    if (required != LIKED_FEED_ARGUMENTS) {
        refuseLikedFeed("the liked feed's maker requires ${required.sorted()}, where the row hands it ${LIKED_FEED_ARGUMENTS.sorted()}")
    }
    if (!registered()) refuseLikedFeed("no screen registry keeps the liked feed under \"$LIKED_FEED_SCREEN\"")
    val modal = classDefByOrNull(MODAL_SCREEN) ?: refuseLikedFeed("this build has no $MODAL_SCREEN")
    if (modal.methods.none { it.implementation != null && loadsString(it, SCREEN_NAME_EXTRA) } ||
        modal.methods.none { it.implementation != null && loadsString(it, SCREEN_ARGUMENTS_EXTRA) }
    ) refuseLikedFeed("ModalActivity reads no screen name and arguments from its intent")
    if (classesLoadingString(LIKED_FEED_PATH).isEmpty()) refuseLikedFeed("no loader asks for $LIKED_FEED_PATH")
    classDefByOrNull(LIKED_FEED) ?: refuseLikedFeed("the extension has no $LIKED_FEED")
    return LikedFeedTarget(maker)
}

/**
 * The arguments [code] refuses to go without: the name each static (Bundle, String)String or (Bundle,
 * Object, String)V check is handed last, the two shapes of Instagram's required-argument reads. A name
 * that can't be read counts as "?", which no row hands.
 */
internal fun requiredArguments(code: List<Instruction>): Set<String> = code.indices.mapNotNull { at ->
    val call = code[at].visualReference() as? MethodReference
    if ((code[at].opcode != Opcode.INVOKE_STATIC && code[at].opcode != Opcode.INVOKE_STATIC_RANGE) || call == null) {
        return@mapNotNull null
    }
    val shape = call.parameterTypes.map(Any::toString)
    val check = shape == listOf(BUNDLE, STRING) && call.returnType == STRING ||
        shape == listOf(BUNDLE, OBJECT, STRING) && call.returnType == "V"
    if (!check) return@mapNotNull null
    stringIn(code, at, code[at].handed().last()) ?: "?"
}.toSet()

/**
 * Whether a method keeps the liked feed in a screen registry: it loads "liked_feed" and, within the
 * next three instructions, hands it with a number to an (Object, int) call, the way 460's registry
 * fills the map of names ModalActivity's screens are found by. The maker hands the name to a
 * one-string call, so it doesn't count.
 */
private fun registered(): Boolean = classesLoadingString(LIKED_FEED_SCREEN).flatMap { it.methods }.any { method ->
    method.implementation != null && registers(method.visualCode())
}

internal fun registers(code: List<Instruction>): Boolean = code.indices.any { at ->
    if (stringLoadedAt(code, at) != LIKED_FEED_SCREEN) return@any false
    val name = (code.getOrNull(if (code[at].opcode == Opcode.INVOKE_STATIC) at + 1 else at) as? OneRegisterInstruction)?.registerA
        ?: return@any false
    (at + 1..minOf(at + 3, code.size - 1)).any { next ->
        val call = code[next].visualReference() as? MethodReference
        call != null && call.returnType == "V" && call.parameterTypes.map(Any::toString) == listOf(OBJECT, "I") &&
            (code[next].opcode == Opcode.INVOKE_VIRTUAL || code[next].opcode == Opcode.INVOKE_INTERFACE) &&
            code[next].handed().getOrNull(1) == name
    }
}

/** The string the last write of [register] before [at] loads, itself or from a Redex pool, or null. */
private fun stringIn(code: List<Instruction>, at: Int, register: Int): String? {
    for (back in at - 1 downTo 0) {
        val write = code[back]
        if (!write.opcode.setsRegister() || (write as? OneRegisterInstruction)?.registerA != register) continue
        return when (write.opcode) {
            Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO -> stringLoadedAt(code, back)
            Opcode.MOVE_RESULT_OBJECT -> if (back > 0) stringLoadedAt(code, back - 1) else null
            else -> null
        }
    }
    return null
}

/** The registers an invoke hands over, in order. */
private fun Instruction.handed(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}
