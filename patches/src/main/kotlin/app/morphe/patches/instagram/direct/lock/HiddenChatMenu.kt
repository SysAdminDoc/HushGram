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
import app.morphe.patches.instagram.direct.preview.DEBUG_LABEL
import app.morphe.patches.instagram.direct.preview.PREVIEW_OFFER
import app.morphe.patches.instagram.direct.preview.chatMenuBuilder
import app.morphe.patches.instagram.direct.seen.ChatMenuActionsFingerprint
import app.morphe.patches.instagram.direct.seen.THREAD_KEY
import app.morphe.patches.instagram.direct.seen.visualCode
import app.morphe.patches.instagram.direct.seen.visualReference
import app.morphe.patches.instagram.direct.seen.visualString
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.parameterRegister
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.patches.instagram.misc.extension.uniqueMethod
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/** Hide chat and Unhide chat in a chat's long press menu (#661). */
internal const val HIDDEN_CHATS_MENU = "$EXTENSION_PACKAGE/direct/HiddenChatsMenu;"
internal const val MENU_OFFER = "$HIDDEN_CHATS_MENU->offer(Ljava/util/List;Ljava/lang/Object;)V"
internal const val MENU_SHOWN = "$HIDDEN_CHATS_MENU->shown(Ljava/lang/Object;Ljava/lang/String;)V"
internal const val MENU_LABEL = "$HIDDEN_CHATS_MENU->label(Ljava/util/List;[Ljava/lang/String;)V"
internal const val MENU_TAP = "$HIDDEN_CHATS_MENU->tap(Ljava/lang/Object;Ljava/lang/Object;)Z"

/** The shortcut chat's row (#988), which Hide chat's offer brings and which moves last once the menu has its rows. */
internal const val SHORTCUT_CHAT = "$EXTENSION_PACKAGE/direct/ShortcutChat;"
internal const val ROWS_LAST = "$SHORTCUT_CHAT->moveLast(Ljava/util/List;)V"

/**
 * Instagram's Details row of the chat menu. The release app builds it in the menu enum without
 * keeping it in a field, so nothing in the app can name it, offer it or act on it.
 */
internal const val DETAILS_ROW = "DETAILS"

private const val MENU_THREAD_ID = "threadId"
private const val LIST = "Ljava/util/List;"
private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val LABELS = "[Ljava/lang/String;"
private const val ITERABLE = "Ljava/lang/Iterable;"

private fun refuseMenu(why: String): Nothing = throw PatchException("$LOCK_PATCH: $why")
private fun Method.isStatic() = AccessFlags.STATIC.isSet(accessFlags)

internal class HiddenChatMenuTargets(
    val menu: String,
    /** The builder of a chat's menu, its list of rows, where the offer goes in and the locals it borrows there. */
    val builder: MutableMethod,
    val builderRows: Int,
    val builderAt: Int,
    val builderLocals: List<Int>,
    /** Where each caller of the builder hands the menu its finished rows; empty when none does it the known way. */
    val handovers: List<RowsHandover>,
    /** The method that shows a chat's menu, with the chat's key, the name over it and the locals the hook borrows. */
    val show: MutableMethod,
    val showKey: Int,
    val showTitle: Int,
    val showLocals: List<Int>,
    /** The menu's label builder, its rows, the return the label hook goes before and the labels it returns. */
    val labels: MutableMethod,
    val labelRows: Int,
    val labelAt: Int,
    val labelArray: Int,
    /** The menu's tap handler, the row it's handed, the chat key and the locals the hook borrows. */
    val action: MutableMethod,
    val chosen: Int,
    val key: Int,
    val actionLocals: List<Int>,
    /** The extension's reader of a chat key's id and the key's id field it reads. */
    val threadId: MutableMethod,
    val idField: FieldReference,
)

/** A caller of the menu builder, the instruction handing its finished rows to the menu, and the register holding them. */
internal class RowsHandover(val method: MutableMethod, val at: Int, val rows: Int)

/**
 * [findHiddenChatMenu], or null with a warning in the patch log when this build's menu has moved:
 * the menu row is the one part of the lock that can be left out, and the rest goes on without it.
 */
internal fun BytecodePatchContext.findHiddenChatMenuOrSkip(): HiddenChatMenuTargets? = try {
    findHiddenChatMenu()
} catch (e: PatchException) {
    patchLog.warning("${e.message}. Hide chat stays out of the chat menu, and the rest of the lock goes on.")
    null
}

/** Everything the Hide chat row needs, all proved before any edit. */
internal fun BytecodePatchContext.findHiddenChatMenu(): HiddenChatMenuTargets {
    val menuInit = uniqueMethod(LOCK_PATCH, "chat menu action enum", ChatMenuActionsFingerprint)
    val menu = menuInit.definingClass
    requireUnofferedRow(menuInit, menu)

    val methods = mutableListOf<Method>()
    classDefForEach { owner -> owner.methods.asSequence().map(Method::readOnly).filterTo(methods) { it.implementation != null } }

    // The builder, where the row goes in: Instagram's own list of a chat's rows, the one Preview
    // chats offers its row in. The menu that shows them gets a read-only copy. Preview's offer stays
    // the builder's first call, so when Preview chats went first the row goes in straight after it.
    val builder = mutable(chatMenuBuilder(LOCK_PATCH, menuInit, methods))
    val builderRows = builder.parameters().indexOf(LIST)
    val builderAt = builder.visualCode().indexOfFirst { it.visualReference()?.toString() == PREVIEW_OFFER } + 1
    if (builderAt in builder.jumpTargets()) refuseMenu("a jump reaches the start of the chat menu builder")
    val builderLocals = builder.freeLocalsAt(LOCK_PATCH, builderAt, 2)

    // Where the shortcut chat's row moves last (#988): Instagram adds more rows after the builder
    // (Add labels, Block, Delete, Mute) before its caller hands the finished list to the menu.
    val handovers = rowsHandovers(builder, methods)
    if (handovers.isEmpty()) {
        patchLog.warning("$LOCK_PATCH: no caller of the chat menu builder hands the menu its rows the known way. The shortcut chat's row stays where the builder puts it.")
    }

    // The labels: the static method handing back the menu's labels for its rows, the one that
    // labels the debug row.
    val labelsRef = classesLoadingString(DEBUG_LABEL).flatMap { owner ->
        owner.methods.filter { method ->
            method.isStatic() && method.returnType == LABELS && method.parameters().count { it == LIST } == 1 &&
                loadsString(method, DEBUG_LABEL)
        }
    }.one("chat menu label builder")
    val labels = mutable(labelsRef)
    val labelRows = labels.parameters().indexOf(LIST)
    val labelCode = labels.visualCode()
    val labelAt = labelCode.indices.filter { labelCode[it].opcode == Opcode.RETURN_OBJECT }.one("return of the chat menu labels")
    val labelArray = (labelCode[labelAt] as OneRegisterInstruction).registerA
    labels.requireParameterIntact(LOCK_PATCH, labelRows, listOf(labelAt))
    if (labelArray > 15 || labels.parameterRegisterNumber(labelRows) > 15) {
        refuseMenu("the chat menu label builder keeps its rows or labels past v15")
    }

    // The menu itself: the static method taking the chat's key, its rows and the name over the menu,
    // which labels its rows through the label builder. The name is its first String.
    val labelsCall = labelsRef.signature()
    val showRef = methods.filter { method ->
        val parameters = method.parameters()
        method.isStatic() && method.returnType == "V" && parameters.count { it == THREAD_KEY } == 1 &&
            parameters.count { it == LIST } == 1 && STRING in parameters &&
            method.visualCode().any { (it.visualReference() as? MethodReference)?.signature() == labelsCall }
    }.distinctBy { it.signature() }.one("chat menu that labels its rows")
    val show = mutable(showRef)
    val showParameters = show.parameters()
    if (0 in show.jumpTargets()) refuseMenu("a jump reaches the start of the chat menu")
    val showLocals = show.freeLocalsAt(LOCK_PATCH, 0, 2)

    // The tap handler: the one instance method handed one row of the menu enum and the chat's key.
    val actionRef = methods.filter { method ->
        !method.isStatic() && method.name != "<init>" && method.returnType == "V" && method.parameters().count { it == menu } == 1
    }.distinctBy { it.signature() }.one("chat menu action handler")
    val action = mutable(actionRef)
    val actionParameters = action.parameters()
    if (actionParameters.count { it == THREAD_KEY } != 1) refuseMenu("the chat menu action handler doesn't take one chat key")
    if (0 in action.jumpTargets()) refuseMenu("a jump reaches the start of the chat menu action handler")
    val actionLocals = action.freeLocalsAt(LOCK_PATCH, 0, 2)

    val keyClass = classDefByOrNull(THREAD_KEY) ?: refuseMenu("$THREAD_KEY is missing")
    val idField = threadIdField(keyClass)
    requirePublic(THREAD_KEY, idField)

    val extension = mutableClassDefBy(HIDDEN_CHATS_MENU)
    fun hook(name: String, parameters: List<String>, returns: String) = extension.methods.filter {
        it.name == name && it.parameters() == parameters && it.returnType == returns &&
            AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
    }.one("extension's public static $name")
    hook("offer", listOf(LIST, OBJECT), "V")
    hook("shown", listOf(OBJECT, STRING), "V")
    hook("label", listOf(LIST, LABELS), "V")
    hook("tap", listOf(OBJECT, OBJECT), "Z")
    val threadId = hook(MENU_THREAD_ID, listOf(OBJECT), STRING)
    mutableClassDefBy(SHORTCUT_CHAT).methods.filter {
        it.name == "moveLast" && it.parameters() == listOf(LIST) && it.returnType == "V" &&
            AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
    }.one("extension's public static moveLast")

    return HiddenChatMenuTargets(
        menu,
        builder, builderRows, builderAt, builderLocals, handovers,
        show, showParameters.indexOf(THREAD_KEY), showParameters.indexOf(STRING), showLocals,
        labels, labelRows, labelAt, labelArray,
        action, actionParameters.indexOf(menu), actionParameters.indexOf(THREAD_KEY), actionLocals,
        threadId, idField,
    )
}

/**
 * Refuses unless the menu enum builds a [DETAILS_ROW] row and doesn't keep it in a field: a row the
 * app can't name is one it never offers, so the patch can have it. Up to 455 the enum builds each
 * row with its constructor; 456 builds them through a static factory on the enum that takes the
 * row's name and ordinal and answers the row.
 */
private fun requireUnofferedRow(init: Method, menu: String) {
    val code = init.visualCode()
    val named = code.indexOfFirst { it.visualString() == DETAILS_ROW }
    if (named < 0) refuseMenu("the chat menu enum has no $DETAILS_ROW row")
    val built = (named + 1 until code.size).firstOrNull { at ->
        val call = code[at].visualReference() as? MethodReference
        call?.definingClass == menu && (
            (code[at].opcode == Opcode.INVOKE_DIRECT || code[at].opcode == Opcode.INVOKE_DIRECT_RANGE) && call.name == "<init>" ||
                (code[at].opcode == Opcode.INVOKE_STATIC || code[at].opcode == Opcode.INVOKE_STATIC_RANGE) &&
                call.returnType == menu && call.parameterTypes.map { it.toString() } == listOf(STRING, "I")
            )
    } ?: refuseMenu("the chat menu enum never builds its $DETAILS_ROW row")
    val kept = if (code[built].opcode == Opcode.INVOKE_STATIC || code[built].opcode == Opcode.INVOKE_STATIC_RANGE) {
        if (code.getOrNull(built + 1)?.opcode != Opcode.MOVE_RESULT_OBJECT) refuseMenu("the chat menu enum drops its $DETAILS_ROW row")
        built + 2
    } else {
        built + 1
    }
    if (code.getOrNull(kept)?.opcode == Opcode.SPUT_OBJECT) {
        refuseMenu("the chat menu enum keeps its $DETAILS_ROW row in a field, so Instagram may offer it")
    }
}

/**
 * Where each caller of [builder] hands the menu its finished rows: its one static call taking the rows as an
 * Iterable and answering a list type of Instagram's own, whose answer goes straight into a new holder along
 * with a String, the name over the menu. On 457 that's the inbox row's binder (01XL), which adds Add labels,
 * Block, Delete and Mute after the builder and then makes the menu's read-only copy there. A caller with no
 * such call, or more than one, is left out.
 */
private fun BytecodePatchContext.rowsHandovers(builder: Method, methods: List<Method>): List<RowsHandover> {
    val built = builder.signature()
    return methods.filter { method ->
        method.visualCode().any { (it.visualReference() as? MethodReference)?.signature() == built }
    }.distinctBy { it.signature() }.mapNotNull { caller ->
        val code = caller.visualCode()
        val at = code.indices.filter { handsOverRows(code, it) }.singleOrNull() ?: return@mapNotNull null
        RowsHandover(mutable(caller), at, code[at].registerList().single())
    }
}

/** Whether [code]'s instruction [at] turns a list of rows into the menu's own copy, which a new holder takes at once. */
private fun handsOverRows(code: List<Instruction>, at: Int): Boolean {
    val instruction = code[at]
    if (instruction.opcode != Opcode.INVOKE_STATIC && instruction.opcode != Opcode.INVOKE_STATIC_RANGE) return false
    val call = instruction.visualReference() as? MethodReference ?: return false
    val copyType = call.returnType
    if (call.parameterTypes.map(CharSequence::toString) != listOf(ITERABLE) || !copyType.startsWith("L") || copyType.startsWith("Ljava/")) {
        return false
    }
    val result = code.getOrNull(at + 1)
    if (result?.opcode != Opcode.MOVE_RESULT_OBJECT) return false
    val copy = (result as OneRegisterInstruction).registerA
    return (at + 2 until minOf(code.size, at + 5)).any { next ->
        val holder = code[next].visualReference() as? MethodReference
        (code[next].opcode == Opcode.INVOKE_DIRECT || code[next].opcode == Opcode.INVOKE_DIRECT_RANGE) && holder?.name == "<init>" &&
            holder.parameterTypes.map(CharSequence::toString).let { STRING in it && copyType in it } && copy in code[next].registerList()
    }
}

/** The registers an invoke hands over, in order. */
private fun Instruction.registerList(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}

private fun BytecodePatchContext.mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.parameters() == method.parameters() && it.returnType == method.returnType
    }

/**
 * Offers the row first thing in the menu builder (straight after Preview's offer, when that's there),
 * moves the shortcut chat's row last just before each caller hands the menu its rows, hands the
 * chat's key and its name to the extension first thing as a chat's menu opens, relabels the row as
 * the labels are handed back, and takes its tap first thing in the tap handler: a yes returns
 * before Instagram's own code for the row. Preview chats hooks the same builder, label return and tap
 * handler for its own row, in either order. Then writes the key reader's body.
 */
internal fun hookHiddenChatMenu(found: HiddenChatMenuTargets) {
    val (menuClass, rows) = found.builderLocals
    found.builder.addInstructions(
        found.builderAt,
        """
            const-class v$menuClass, ${found.menu}
            move-object/from16 v$rows, ${found.builder.parameterRegister(found.builderRows)}
            invoke-static { v$rows, v$menuClass }, $MENU_OFFER
        """,
    )
    // Every path to the handover runs the move first: a jump that landed on the handover lands on it.
    for (handover in found.handovers) {
        handover.method.addInstructionsAtControlFlowLabel(
            handover.at,
            "invoke-static/range { v${handover.rows} .. v${handover.rows} }, $ROWS_LAST",
        )
    }
    val (key, title) = found.showLocals
    found.show.addInstructions(
        0,
        """
            move-object/from16 v$key, ${found.show.parameterRegister(found.showKey)}
            move-object/from16 v$title, ${found.show.parameterRegister(found.showTitle)}
            invoke-static { v$key, v$title }, $MENU_SHOWN
        """,
    )
    found.labels.addInstructionsAtControlFlowLabel(
        found.labelAt,
        "invoke-static { ${found.labels.parameterRegister(found.labelRows)}, v${found.labelArray} }, $MENU_LABEL",
    )
    val (answer, chatKey) = found.actionLocals
    found.action.addInstructionsWithLabels(
        0,
        """
            move-object/from16 v$answer, ${found.action.parameterRegister(found.chosen)}
            move-object/from16 v$chatKey, ${found.action.parameterRegister(found.key)}
            invoke-static { v$answer, v$chatKey }, $MENU_TAP
            move-result v$answer
            if-eqz v$answer, :instagram
            return-void
        """,
        ExternalLabel("instagram", found.action.getInstruction(0)),
    )
    found.threadId.addInstructions(
        0,
        """
            check-cast p0, $THREAD_KEY
            iget-object p0, p0, ${found.idField.signature()}
            return-object p0
        """,
    )
}
