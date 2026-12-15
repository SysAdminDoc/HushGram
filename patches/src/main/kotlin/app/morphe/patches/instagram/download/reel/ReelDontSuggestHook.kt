/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download.reel

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.comment.replace
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.util.RegisterLiveness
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

internal const val REEL_DONT_SUGGEST = "$EXTENSION_PACKAGE/download/ReelDontSuggest;"

/** Handed the adder's own arguments as the reel menu's adder of one row is handed Not interested. */
internal const val DONT_SUGGEST_ROW =
    "$REEL_DONT_SUGGEST->row(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"

/** Asked first thing in the reel menu's handler whether the tapped option is our row. */
internal const val DONT_SUGGEST_ASKED = "$REEL_DONT_SUGGEST->asked(Ljava/lang/Object;)Z"

/** Asked right before the sheet after Not interested shows, with its pick handler and its dict. */
internal const val DONT_SUGGEST_PICK = "$REEL_DONT_SUGGEST->pick(Ljava/lang/Object;Ljava/lang/Object;)Z"

/** The stubs the patch fills with the sheet's calls, by name and shape. */
internal val DONT_SUGGEST_STUBS = mapOf(
    "followUpOptions" to "(Ljava/lang/Object;)Ljava/util/List;",
    "followUpId" to "(Ljava/lang/Object;)Ljava/lang/String;",
    "followUpChoose" to "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V",
)

/** Answers true once the sheet after Not interested was found, so the switch is offered. */
internal const val REEL_DONT_SUGGEST_STATUS = "reelDontSuggest"

/**
 * The marker the builder of the sheet after a reel's Not interested loads as it lists the sheet's
 * answers, beside [AUTHOR_OPTION], the id of the answer about the reel's account.
 */
internal const val FOLLOW_UP_MARKER = "android_purge_26_q3_ClipsFollowUpBottomSheetManager_getClipsFollowUpOptions"
internal const val AUTHOR_OPTION = "dislike_author"

internal const val DEMOTION_DICT = "Lcom/instagram/api/schemas/FeedDemotionControlDictIntf;"
internal const val FOLLOW_UP_OPTION = "Lcom/instagram/api/schemas/FollowUpOptionIntf;"
internal const val FOLLOW_UP_ID = "$FOLLOW_UP_OPTION->getId()Ljava/lang/String;"
private const val ACTIVITY = "Landroid/app/Activity;"
private const val FRAGMENT = "Landroidx/fragment/app/Fragment;"
private const val SEE_FEWER_OPTION = "$OPTION->$SEE_FEWER:$OPTION"

/**
 * Not interested as 458's redesigned reel menu names it: that menu lists its rows from the reduced
 * list (0AEb.A07 on 386421780), which holds NOT_INTERESTED, where the older menu used [SEE_FEWER].
 */
internal const val NOT_INTERESTED_NAME = "NOT_INTERESTED"
private const val NOT_INTERESTED_OPTION = "$OPTION->$NOT_INTERESTED_NAME:$OPTION"

private const val WHAT = "Download any reel, Don't suggest in the reel menu"

/**
 * Where the sheet after Not interested is built, [method]: at [put] it hands the sheet its pick
 * handler from register [listener], whose interface's [handler] takes the sheet's dict and an
 * answer, the dict being in register [dict], and at [show] it shows the sheet. [scratch] is a local
 * nothing reads after [put] or [show] before writing it. [options] is the dict's getter of its
 * answers. [method] is the builder loading the sheet's marker up to 457, and on 458 the method that
 * builder hands the Activity and the dict to.
 */
internal class FollowUpSheet(
    val method: Method,
    val put: Int,
    val show: Int,
    val listener: Int,
    val dict: Int,
    val scratch: Int,
    val handler: String,
    val options: String,
)

/** What the row and the tap need: the reel menu's handler of a tapped option and its adder of one row. */
internal class DontSuggestSites(val sheet: FollowUpSheet, val handler: Method, val adder: Method)

/**
 * Finds the sheet that follows a reel's Not interested: the one static method returning nothing
 * that loads [FOLLOW_UP_MARKER] and [AUTHOR_OPTION]. In it, the one object put in a field whose type
 * is an interface with a pick handler taking the sheet's dict and an answer, the sheet's dict
 * handed to the same sheet before that, and the first call after it taking an Activity and the
 * sheet, which shows it ([showsSheet]). 458's builder lists the answers and leaves the sheet to the one method
 * it hands an Activity and the dict to ([sheetOpener], LX/0nPH;->A01 there), so the put, the dict and
 * the show are looked for in that one when the builder puts no pick handler itself. The hook goes
 * right after the put, which nothing jumps to, and needs the handler and the dict in registers a
 * plain call can name and a local nothing reads after the put or after the show. Fails naming
 * what's missing.
 */
internal fun BytecodePatchContext.findFollowUpSheet(): FollowUpSheet {
    val found = classesLoadingString(FOLLOW_UP_MARKER).flatMap { owner ->
        owner.methods.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && method.implementation != null &&
                loadsString(method, FOLLOW_UP_MARKER) && loadsString(method, AUTHOR_OPTION)
        }
    }
    val builder = found.singleOrNull()
        ?: refuse("expected one static builder of the sheet after Not interested loading $FOLLOW_UP_MARKER and $AUTHOR_OPTION, found ${found.size}")
    val listing = "${builder.definingClass}->${builder.name}"
    val listed = builder.implementation!!.instructions.toList()

    val method = if (handlerPuts(listed).isNotEmpty()) builder else sheetOpener(listed) ?: builder
    val where = "${method.definingClass}->${method.name}"
    val code = method.implementation!!.instructions.toList()

    val puts = handlerPuts(code)
    val (put, handler) = puts.singleOrNull()
        ?: refuse("expected one pick handler taking $DEMOTION_DICT and $FOLLOW_UP_OPTION put in $where, found ${puts.size}")
    val putting = code[put] as TwoRegisterInstruction
    val listener = putting.registerA
    val sheet = putting.registerB

    val handed = (put - 1 downTo 0).firstOrNull { at ->
        val call = code[at] as? FiveRegisterInstruction ?: return@firstOrNull false
        val called = (code[at] as ReferenceInstruction).reference as? MethodReference ?: return@firstOrNull false
        code[at].opcode == Opcode.INVOKE_VIRTUAL && call.registerCount == 2 && call.registerC == sheet &&
            called.parameterTypes.map(Any::toString) == listOf(DEMOTION_DICT)
    } ?: refuse("$where hands its sheet no $DEMOTION_DICT before its pick handler")
    val dict = (code[handed] as FiveRegisterInstruction).registerD
    if ((handed + 1 until put).any { dict in code[it].written() }) {
        refuse("$where writes over the dict in v$dict between handing it to its sheet and putting the pick handler")
    }

    val show = (put + 1 until code.size).firstOrNull { at -> showsSheet(code[at], sheet) }
        ?: refuse("$where never shows its sheet through a call taking an Activity and the sheet")
    if (show + 1 >= code.size) refuse("$where ends at the call that shows its sheet")
    if (code[show + 1].opcode in SHOW_RESULTS) refuse("$where keeps what showing its sheet answers")

    if (listener > 15 || dict > 15) refuse("$where keeps the pick handler or the dict above v15, in v$listener and v$dict")
    if (put + 1 in method.jumpTargets()) refuse("something in $where jumps to the instruction after its pick handler is put")
    val scratch = method.freeLocalsAt(WHAT, put + 1, 1, targets = listOf(show + 1), highest = 255).single()
    val after = RegisterLiveness.of(method).liveInto(show + 1)
    val unset = (put + 1..show).flatMap { code[it].written() }.filter { it in after }.distinct().sorted()
    if (unset.isNotEmpty()) refuse("$where reads ${unset.joinToString { "v$it" }} after showing its sheet, which skipping the show leaves unset")

    val options = listed.mapNotNull { instruction ->
        val called = (instruction as? ReferenceInstruction)?.reference as? MethodReference ?: return@mapNotNull null
        if (instruction.opcode != Opcode.INVOKE_INTERFACE || called.definingClass != DEMOTION_DICT) return@mapNotNull null
        if (called.parameterTypes.isNotEmpty() || called.returnType != "Ljava/util/List;") return@mapNotNull null
        "${called.definingClass}->${called.name}()${called.returnType}"
    }.distinct()
    val getter = options.singleOrNull() ?: refuse("expected one getter of the dict's answers in $listing, found $options")
    if (listed.none { it.opcode == Opcode.INVOKE_INTERFACE && it.referenceText() == FOLLOW_UP_ID }) {
        refuse("$listing never reads an answer's id through $FOLLOW_UP_ID")
    }
    return FollowUpSheet(method, put, show, listener, dict, scratch, handler, getter)
}

/**
 * Whether [instruction] shows the sheet in register [sheet]: a static call answering nothing that
 * takes an Activity, then the sheet, then one more, or, on 459's x86 build (`LX/0XNM;->A01` on
 * 386513440), a sheet builder's own show taking just the Activity and the sheet
 * (`LX/0RyX;->A03(Landroid/app/Activity;Landroidx/fragment/app/Fragment;)LX/0RyX;`).
 */
private fun showsSheet(instruction: Instruction, sheet: Int): Boolean {
    val call = instruction as? FiveRegisterInstruction ?: return false
    val called = (instruction as ReferenceInstruction).reference as? MethodReference ?: return false
    val taken = called.parameterTypes.map(Any::toString)
    return when (instruction.opcode) {
        Opcode.INVOKE_STATIC -> called.returnType == "V" && call.registerCount == 3 && taken.take(2) == listOf(ACTIVITY, FRAGMENT) && call.registerD == sheet
        Opcode.INVOKE_VIRTUAL -> call.registerCount == 3 && taken == listOf(ACTIVITY, FRAGMENT) && call.registerE == sheet
        else -> false
    }
}

/** What reads a call's answer: a show whose answer is kept can't be skipped on its own. */
private val SHOW_RESULTS = setOf(Opcode.MOVE_RESULT, Opcode.MOVE_RESULT_OBJECT, Opcode.MOVE_RESULT_WIDE)

/** Each put in [code] of an object into a field whose type has a pick handler ([pickHandler]): its index and that handler. */
private fun BytecodePatchContext.handlerPuts(code: List<Instruction>): List<Pair<Int, String>> = code.indices.mapNotNull { at ->
    val instruction = code[at]
    if (instruction.opcode != Opcode.IPUT_OBJECT) return@mapNotNull null
    val field = (instruction as ReferenceInstruction).reference as FieldReference
    pickHandler(field.type)?.let { at to it }
}

/**
 * The method a builder with the code [listed] leaves its sheet to: the one method with code of its
 * own that it calls on an object, returning nothing and taking an Activity and the sheet's dict.
 * Null when it calls none or more than one.
 */
private fun BytecodePatchContext.sheetOpener(listed: List<Instruction>): Method? {
    val calls = listed.filter { it.opcode == Opcode.INVOKE_VIRTUAL || it.opcode == Opcode.INVOKE_VIRTUAL_RANGE }
        .mapNotNull { (it as ReferenceInstruction).reference as? MethodReference }
        .filter { call ->
            val taken = call.parameterTypes.map(Any::toString)
            call.returnType == "V" && ACTIVITY in taken && DEMOTION_DICT in taken
        }
        .distinctBy { it.toString() }
    val call = calls.singleOrNull() ?: return null
    return classDefByOrNull(call.definingClass)?.methods?.singleOrNull { method ->
        method.name == call.name && method.returnType == "V" && method.implementation != null &&
            method.parameterTypes.map(Any::toString) == call.parameterTypes.map(Any::toString)
    }
}

/** The pick handler of [type] when it's an interface with exactly one, as a method reference, else null. */
private fun BytecodePatchContext.pickHandler(type: String): String? {
    val owner = classDefByOrNull(type) ?: return null
    if (!AccessFlags.INTERFACE.isSet(owner.accessFlags)) return null
    val handlers = owner.methods.filter { method ->
        method.returnType == "V" && method.parameterTypes.map(Any::toString) == listOf(DEMOTION_DICT, FOLLOW_UP_OPTION)
    }
    val handler = handlers.singleOrNull() ?: return null
    return "$type->${handler.name}($DEMOTION_DICT$FOLLOW_UP_OPTION)V"
}

/**
 * Finds all [addDontSuggest] needs: the extension's hooks and stubs, the sheet after Not interested
 * ([findFollowUpSheet]), and the reel menu's handler of a tapped option and adder of one row, which
 * Download any reel hooks too. Changes nothing.
 */
internal fun BytecodePatchContext.findDontSuggestSites(): DontSuggestSites {
    val extension = classDefByOrNull(REEL_DONT_SUGGEST) ?: refuse("the extension has no $REEL_DONT_SUGGEST")
    val shapes = listOf(DONT_SUGGEST_ROW, DONT_SUGGEST_ASKED, DONT_SUGGEST_PICK).map { it.substringAfter("->") } +
        DONT_SUGGEST_STUBS.map { (name, shape) -> "$name$shape" }
    for (shape in shapes) {
        if (extension.methods.none { it.isPublicStatic() && it.shape() == shape }) refuse("$REEL_DONT_SUGGEST has no public static $shape")
    }
    requireStatusMethod(REEL_DONT_SUGGEST_STATUS)
    val option = classDefByOrNull(OPTION) ?: refuse("the menu's options $OPTION are missing")
    for (name in listOf(SEE_FEWER, NOT_INTERESTED_NAME)) {
        if (option.fields.none { it.name == name && it.type == OPTION }) refuse("$OPTION has no $name")
    }

    val sheet = findFollowUpSheet()
    val handler = reelMenuHandler(WHAT)
    val adder = reelRowAdder(WHAT)
    if (handler.implementation!!.registerCount - 1 > 255) refuse("the menu's handler keeps its option above v255")
    return DontSuggestSites(sheet, handler, adder)
}

/**
 * Writes Don't suggest in the reel menu. The adder of one row adds our row first when it's handed
 * Not interested ([DONT_SUGGEST_ROW]), as [SEE_FEWER] or as [NOT_INTERESTED_NAME], which 458's
 * redesigned menu uses, so the row sits right above it. The handler asks
 * [DONT_SUGGEST_ASKED] first thing and, for our row, runs on with Not interested in its option's
 * register, Download's ordinal our option carries never reaching Instagram's own branches. Right
 * after the sheet after Not interested is handed its pick handler, [DONT_SUGGEST_PICK] may answer
 * the sheet itself, and then the call that shows it is skipped. The stubs read the dict's answers
 * and their ids and call the pick handler. Only called once [findDontSuggestSites] found everything.
 */
internal fun BytecodePatchContext.addDontSuggest(sites: DontSuggestSites) {
    val found = sites.sheet
    val sheet = mutable(found.method)
    val after = sheet.getInstruction(found.show + 1)
    sheet.addInstructionsWithLabels(
        found.put + 1,
        """
            invoke-static { v${found.listener}, v${found.dict} }, $DONT_SUGGEST_PICK
            move-result v${found.scratch}
            if-nez v${found.scratch}, :shown
        """,
        ExternalLabel("shown", after),
    )

    val rows = mutable(sites.adder)
    rows.requireLocals(WHAT, 4)
    rows.addInstructionsWithLabels(
        0,
        """
            move-object/from16 v0, p2
            sget-object v1, $SEE_FEWER_OPTION
            if-eq v0, v1, :ours
            sget-object v1, $NOT_INTERESTED_OPTION
            if-ne v0, v1, :add
            :ours
            move-object/from16 v0, p0
            move-object/from16 v1, p1
            move-object/from16 v2, p3
            move-object/from16 v3, p4
            invoke-static/range { v0 .. v3 }, $DONT_SUGGEST_ROW
        """,
        ExternalLabel("add", rows.getInstruction(0)),
    )

    // A tap on our row runs as SEE_FEWER, which 458's handler takes down the same branch as NOT_INTERESTED.
    val menu = mutable(sites.handler)
    menu.requireLocals(WHAT, 1)
    menu.addInstructionsWithLabels(
        0,
        """
            move-object/from16 v0, p1
            invoke-static { v0 }, $DONT_SUGGEST_ASKED
            move-result v0
            if-eqz v0, :handle
            sget-object v0, $SEE_FEWER_OPTION
            move-object/from16 p1, v0
        """,
        ExternalLabel("handle", menu.getInstruction(0)),
    )

    val stubs = mutableClassDefBy(REEL_DONT_SUGGEST).methods
    fun stub(name: String): MutableMethod = stubs.single { it.isPublicStatic() && it.shape() == "$name${DONT_SUGGEST_STUBS.getValue(name)}" }
    replace(stub("followUpOptions"), 2, """
        check-cast p0, $DEMOTION_DICT
        invoke-interface { p0 }, ${found.options}
        move-result-object v0
        return-object v0
    """)
    replace(stub("followUpId"), 2, """
        check-cast p0, $FOLLOW_UP_OPTION
        invoke-interface { p0 }, $FOLLOW_UP_ID
        move-result-object v0
        return-object v0
    """)
    replace(stub("followUpChoose"), 3, """
        check-cast p0, ${found.handler.substringBefore("->")}
        check-cast p1, $DEMOTION_DICT
        check-cast p2, $FOLLOW_UP_OPTION
        invoke-interface { p0, p1, p2 }, ${found.handler}
        return-void
    """)
}

/**
 * Finds and writes Don't suggest in the reel menu, and turns its status on. A build whose sheet after
 * Not interested, or whose menu, has moved goes in without it, after the patch log says why, and the
 * switch isn't offered. Called after the rest of Download any reel is written.
 */
internal fun BytecodePatchContext.addDontSuggestWhereItFits() {
    val sites = try {
        findDontSuggestSites()
    } catch (moved: PatchException) {
        patchLog.warning("${moved.message}. Download any reel goes in without Don't suggest in the reel menu.")
        return
    }
    addDontSuggest(sites)
    enableStatus(REEL_DONT_SUGGEST_STATUS)
}

private fun BytecodePatchContext.mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.returnType == method.returnType &&
            it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
    }

private fun Method.isPublicStatic() = AccessFlags.PUBLIC.isSet(accessFlags) && AccessFlags.STATIC.isSet(accessFlags)

private fun Method.shape() = "$name(${parameterTypes.joinToString("")})$returnType"

private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

/** The registers this instruction writes, both halves of a wide value. */
private fun Instruction.written(): List<Int> {
    if (!opcode.setsRegister() || this !is OneRegisterInstruction) return emptyList()
    return if (opcode.setsWideRegister()) listOf(registerA, registerA + 1) else listOf(registerA)
}

private fun refuse(detail: String): Nothing = throw PatchException("$WHAT: $detail")
