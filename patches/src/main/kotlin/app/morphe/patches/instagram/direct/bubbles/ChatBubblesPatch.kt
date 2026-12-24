/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.bubbles

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.direct.lock.PushDisplay
import app.morphe.patches.instagram.direct.lock.findPushDisplay
import app.morphe.patches.instagram.direct.lock.hookFirst
import app.morphe.patches.instagram.feed.confirm.publicStatic
import app.morphe.patches.instagram.misc.comment.code
import app.morphe.patches.instagram.misc.comment.writes
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal const val BUBBLES_PATCH = "Chat bubbles"

internal const val CHAT_BUBBLES = "$EXTENSION_PACKAGE/direct/ChatBubbles;"

/** What the push display hands the extension: the push's two notifications, the others it posts, and its labels. */
internal const val CHAT_BUBBLE = "$CHAT_BUBBLES->offer(Landroid/app/Notification;Landroid/app/Notification;" +
    "Ljava/util/Map;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V"

/** Where a screen a bubble opens is kept in the bubble: the context opening it and its finished intent. */
internal const val BUBBLE_STAY = "$CHAT_BUBBLES->stay(Landroid/content/Context;Landroid/content/Intent;)V"

/** What the one method building the intent for a full screen's activity puts in it. */
internal const val SCREEN_BACKSTACK = "initial_fragment_backstack_name"
internal const val SCREEN_SOURCE = "source_activity_arguments"

private const val INTENT = "Landroid/content/Intent;"
private const val CONTEXT = "Landroid/content/Context;"

/**
 * Gives a chat's message notification Android's bubble, on the conversation shortcut Instagram
 * already sets on it (#747). Included in the default selection with its switch off, so bubbles
 * are the user's pick.
 */
@Suppress("unused")
val chatBubblesPatch = bytecodePatch(
    name = "Chat bubbles",
    description = "Lets a chat's message notification open as an Android bubble that floats over other apps " +
        "(Android 11 or newer). Hidden and locked chats never get one. Starts off. Turn it on in HushGram " +
        "settings > Notifications.",
    default = true,
) {
    category("Interaction")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("chatBubbles")
        val display = findChatBubbles()
        val screen = findScreenIntent()
        display.hookFirst(display.hookCalling(CHAT_BUBBLE, answers = false))
        keepScreensInBubbles(screen)
        enableStatus("chatBubbles")
    }
}

/**
 * The push display the lock hooks too, checked the same way, once the extension is known to have
 * the hook. The hook reads the push before Instagram posts it, so the bubble goes out with the
 * notification, and answers nothing: a push it skips goes on as it was.
 */
internal fun BytecodePatchContext.findChatBubbles(): PushDisplay {
    val extension = classDefByOrNull(CHAT_BUBBLES) ?: throw PatchException("$BUBBLES_PATCH: the extension has no $CHAT_BUBBLES")
    extension.publicStatic(CHAT_BUBBLE) ?: throw PatchException("$BUBBLES_PATCH: the extension has no public static $CHAT_BUBBLE")
    return findPushDisplay(BUBBLES_PATCH)
}

/** The method building a screen's intent, where it returns, and the registers of the context and the intent. */
internal class ScreenIntent(val method: Method, val returns: Int, val context: Int, val intent: Int)

/**
 * The one method building the intent for a screen Instagram opens in an activity of its own, 460's
 * ModalActivity (LX/02CE;.A00 on 386614099). A chat's shortcut opens its chat through it, with the
 * flags sending the chat to the app's own task, which is where a bubble's chat went (#1072, #1242).
 */
internal fun BytecodePatchContext.findScreenIntent(): ScreenIntent {
    val extension = classDefByOrNull(CHAT_BUBBLES) ?: throw PatchException("$BUBBLES_PATCH: the extension has no $CHAT_BUBBLES")
    extension.publicStatic(BUBBLE_STAY) ?: throw PatchException("$BUBBLES_PATCH: the extension has no public static $BUBBLE_STAY")
    val builders = classesHolding(SCREEN_BACKSTACK, SCREEN_SOURCE).flatMap { it.methods }.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == INTENT &&
            method.parameterTypes.firstOrNull()?.toString() == CONTEXT && method.puts(SCREEN_BACKSTACK) && method.puts(SCREEN_SOURCE)
    }
    val builder = builders.singleOrNull()
        ?: throw PatchException("$BUBBLES_PATCH: expected one method building a screen's intent, found ${builders.size}")
    val code = builder.code()
    val returns = code.indices.singleOrNull { code[it].opcode == Opcode.RETURN_OBJECT }
        ?: throw PatchException("$BUBBLES_PATCH: the method building a screen's intent returns in more than one place")
    val context = builder.implementation!!.registerCount - builder.parameterTypes.size
    if (code.any { it.writes(context) }) throw PatchException("$BUBBLES_PATCH: the method building a screen's intent reuses its context")
    val intent = (code[returns] as OneRegisterInstruction).registerA
    if (context > 15 || intent > 15) throw PatchException("$BUBBLES_PATCH: the method building a screen's intent keeps it out of reach")
    return ScreenIntent(builder, returns, context, intent)
}

/** Hands [screen]'s finished intent to the extension right before it's returned. */
internal fun BytecodePatchContext.keepScreensInBubbles(screen: ScreenIntent) {
    val method = mutableClassDefBy(screen.method.definingClass).methods.single {
        it.name == screen.method.name && it.returnType == screen.method.returnType && it.parameterTypes == screen.method.parameterTypes
    }
    method.addInstructionsAtControlFlowLabel(
        screen.returns,
        "invoke-static { v${screen.context}, v${screen.intent} }, $BUBBLE_STAY",
    )
}

private fun Method.puts(key: String) =
    code().any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == key }
