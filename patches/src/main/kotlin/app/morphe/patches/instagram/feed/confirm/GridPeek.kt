/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.confirm

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.util.ControlFlow
import app.morphe.util.namedRegisters
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PEEK_PATCH = "Ask before a like"

/**
 * The name the controller of a post held up from a grid logs under, which only its class loads
 * (`LX/0Amb` on 386614099, GridQuickPreviewControllerImpl) (#603).
 */
internal const val PEEK_CONTROLLER = "GridQuickPreviewControllerImpl"

/** A key the request that likes a post files, which only the classes making such requests load. */
internal const val SOURCE_OF_LIKE = "source_of_like"

/** Asked first thing in the held post's Like: true holds it while the question is up. */
internal const val HOLD_PEEK_LIKE = "$LIKE_CONFIRM->holdPeek(Ljava/lang/Object;)Z"
internal const val LIKE_PEEK_AGAIN_STUB = "likePeekAgain"

internal const val PEEK_ITEMS = "$EXTENSION_PACKAGE/feed/PeekItems;"
/** Asked first thing where the held post's menu makes an item, with the item's icon: non-zero leaves it out. */
internal const val PEEK_LEFT_OUT = "$PEEK_ITEMS->leftOut(I)I"
/** Handed the held post's menu rows right before its popup gets them, to drop the ones left out. */
internal const val PEEK_ROWS = "$PEEK_ITEMS->rows(Ljava/util/List;)V"
internal const val PEEK_ITEMS_STATUS = "peekItems"

private const val POPUP_WINDOW = "Landroid/widget/PopupWindow;"
private const val CONTEXT = "Landroid/content/Context;"
private const val GET_DRAWABLE = "getDrawable"
private const val LIST = "Ljava/util/List;"
private const val OBJECT = "Ljava/lang/Object;"

/** What the menu's item maker takes: two colors, the tap, the label, the icon and a flag. */
private val ITEM_MAKER_PARAMETERS =
    listOf("Ljava/lang/Integer;", "Ljava/lang/Integer;", "Lkotlin/jvm/functions/Function0;", "I", "I", "Z")

/** Where the icon sits among the maker's registers: p5, after the object, two colors, the tap and the label. */
private const val ICON_PARAMETER = 5

private fun refusePeek(why: String): Nothing = throw PatchException("$PEEK_PATCH: $why")

/** The controller of a post held up from a grid. */
private fun BytecodePatchContext.peekController(): ClassDef = classesLoadingString(PEEK_CONTROLLER).singleOrNull()
    ?: refusePeek("expected one class loading \"$PEEK_CONTROLLER\", found ${classesLoadingString(PEEK_CONTROLLER).size}")

/** The Like of a post held up from a grid and the extension's stub calling it again. */
internal class PeekLikeTargets(val like: MutableMethod, val likeAgain: MutableMethod)

/**
 * Finds the Like of a post held up from a grid (#603) and checks it before anything changes: the
 * one public instance method taking and answering nothing, in a public class the controller keeps
 * and that keeps the controller, that calls a class filing [SOURCE_OF_LIKE]. The menu's Like row
 * and the heart under the post both run it (`LX/0Amd;->A01` on 386614099). It needs a local for the
 * answer and nothing may jump to its first instruction.
 */
internal fun BytecodePatchContext.findPeekLike(): PeekLikeTargets {
    val controller = peekController()
    val likers = classesLoadingString(SOURCE_OF_LIKE).map { it.type }.toSet()
    val helpers = controller.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.map { it.type }.distinct()
        .mapNotNull { type -> classDefByOrNull(type) }
        .filter { helper -> helper.fields.any { it.type == controller.type && !AccessFlags.STATIC.isSet(it.accessFlags) } }
    val found = helpers.sortedBy { it.type }.flatMap { it.methods }.filter { method ->
        method.returnType == "V" && method.parameterTypes.isEmpty() && !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.code().any { (it as? ReferenceInstruction)?.reference.let { ref -> ref is MethodReference && ref.definingClass in likers } }
    }
    val tap = found.singleOrNull() ?: refusePeek("expected one Like beside ${controller.type} calling a class filing $SOURCE_OF_LIKE, found ${found.size}")
    val owner = classDefByOrNull(tap.definingClass) ?: refusePeek("${tap.definingClass} isn't in the app")
    val where = "${owner.type}->${tap.name}"
    if (!AccessFlags.PUBLIC.isSet(owner.accessFlags) || !AccessFlags.PUBLIC.isSet(tap.accessFlags)) refusePeek("$where isn't public")
    val like = mutableClassDefBy(owner.type).methods.single { it.name == tap.name && it.returnType == "V" && it.parameterTypes.isEmpty() }
    if (like.localRegisterCount() < 1) refusePeek("$where has no local for the answer")
    if (0 in like.jumpTargets()) refusePeek("a jump or exception handler enters $where at its first instruction")

    val extension = classDefByOrNull(LIKE_CONFIRM) ?: refusePeek("the extension has no $LIKE_CONFIRM")
    extension.publicStatic(HOLD_PEEK_LIKE) ?: refusePeek("the extension has no public static $HOLD_PEEK_LIKE")
    val stub = mutableClassDefBy(LIKE_CONFIRM).staticStub(LIKE_PEEK_AGAIN_STUB, listOf(OBJECT), "V", 1)
        ?: refusePeek("$LIKE_CONFIRM has no static void $LIKE_PEEK_AGAIN_STUB(Object)")
    return PeekLikeTargets(like, stub)
}

/** [findPeekLike], or null with a warning, so Ask before a like goes in without the held post's Like. */
internal fun BytecodePatchContext.findPeekLikeOrWarn(): PeekLikeTargets? = try {
    findPeekLike()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PEEK_PATCH goes in without asking for a post held up from a grid.")
    null
}

/**
 * Fills the stub with a call back into the held post's Like, then asks the extension first in it.
 * A yes returns before Instagram does anything.
 */
internal fun askBeforePeekLike(found: PeekLikeTargets) {
    val like = found.like
    found.likeAgain.addInstructions(
        0,
        """
            check-cast p0, ${like.definingClass}
            invoke-virtual { p0 }, ${like.definingClass}->${like.name}()V
            return-void
        """,
    )
    like.addInstructionsWithLabels(
        0,
        """
            invoke-static/range { p0 .. p0 }, $HOLD_PEEK_LIKE
            move-result v0
            if-eqz v0, :instagram
            return-void
        """,
        ExternalLabel("instagram", like.getInstruction(0)),
    )
}

/**
 * Where the held post's menu leaves items out: [maker] is the method that makes an item from its
 * label and icon ids, and [sites] each place, by class, method and index, its rows go to the popup.
 */
internal class PeekItemsTargets(val maker: MutableMethod, val sites: List<Triple<String, String, Int>>)

/**
 * Finds where the held post's menu (#603) makes its items and hands them to its popup, and checks
 * them before anything changes:
 * - the controller's one method taking [ITEM_MAKER_PARAMETERS] and answering an object, which loads
 *   its icon with Context.getDrawable from p5 (`LX/0Amb;->A03` on 386614099). Every row it makes
 *   goes straight to a list's add, or back out of a method that only passes it on and whose rows do,
 *   so an item it leaves out is a null in the list and nothing else;
 * - each call handing a list to the controller's popup (a PopupWindow the controller keeps), in a
 *   method reading that popup: in the controller and where it refreshes the rows.
 * Nothing may jump to an index the hooks go in front of.
 */
internal fun BytecodePatchContext.findPeekItems(): PeekItemsTargets {
    val controller = peekController()
    val makers = controller.methods.filter { method ->
        method.parameterTypes.map(Any::toString) == ITEM_MAKER_PARAMETERS && method.returnType.startsWith("L") &&
            !AccessFlags.STATIC.isSet(method.accessFlags)
    }
    val maker = makers.singleOrNull() ?: refusePeek("expected one menu item maker in ${controller.type}, found ${makers.size}")
    val where = "${controller.type}->${maker.name}"
    if (!loadsIconFrom(maker, ICON_PARAMETER)) refusePeek("$where doesn't load its icon from p$ICON_PARAMETER")
    if (maker.localRegisterCount() < 1) refusePeek("$where has no local for the answer")
    if (0 in maker.jumpTargets()) refusePeek("a jump or exception handler enters $where at its first instruction")
    rowsOnlyAdded(controller, maker)

    val popups = controller.fields.filter { field ->
        !AccessFlags.STATIC.isSet(field.accessFlags) && classDefByOrNull(field.type)?.superclass == POPUP_WINDOW
    }
    val popup = popups.singleOrNull() ?: refusePeek("${controller.type} keeps ${popups.size} popups, not one")
    val sites = classesAccessing(controller.type, popup.name, Opcode.IGET_OBJECT).sortedBy { it.type }.flatMap { classDef ->
        classDef.methods.flatMap { method ->
            val code = method.code()
            code.indices.filter { at ->
                val call = code[at]
                val reference = (call as? ReferenceInstruction)?.reference as? MethodReference
                (call.opcode == Opcode.INVOKE_VIRTUAL || call.opcode == Opcode.INVOKE_VIRTUAL_RANGE) && reference != null &&
                    reference.definingClass == popup.type && reference.returnType == "V" &&
                    reference.parameterTypes.map(Any::toString) == listOf(LIST)
            }.map { at ->
                if (at in method.jumpTargets()) refusePeek("${method.definingClass}->${method.name} jumps straight to its rows' popup call")
                Triple(method.definingClass, method.name + method.parameterTypes.joinToString("", "(", ")") + method.returnType, at)
            }
        }
    }
    if (sites.isEmpty()) refusePeek("nothing hands ${popup.type} the rows of ${controller.type}")

    classDefByOrNull(PEEK_ITEMS)?.let { extension ->
        extension.publicStatic(PEEK_LEFT_OUT) ?: refusePeek("the extension has no public static $PEEK_LEFT_OUT")
        extension.publicStatic(PEEK_ROWS) ?: refusePeek("the extension has no public static $PEEK_ROWS")
    } ?: refusePeek("the extension has no $PEEK_ITEMS")
    return PeekItemsTargets(mutableClassDefBy(controller.type).methods.single { it.sameShape(maker) }, sites)
}

/** [findPeekItems], or null with a warning, so Ask before a like goes in without leaving the held post's items out. */
internal fun BytecodePatchContext.findPeekItemsOrWarn(): PeekItemsTargets? = try {
    findPeekItems()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PEEK_PATCH goes in with every item in the menu of a post held up from a grid.")
    null
}

/**
 * Asks [PEEK_LEFT_OUT] first thing in the maker, with the icon: a yes answers null instead of a row.
 * Then each popup call first hands its list to [PEEK_ROWS], which drops those nulls.
 */
internal fun BytecodePatchContext.leavePeekItemsOut(found: PeekItemsTargets) {
    val maker = found.maker
    maker.addInstructionsWithLabels(
        0,
        """
            invoke-static/range { p$ICON_PARAMETER .. p$ICON_PARAMETER }, $PEEK_LEFT_OUT
            move-result v0
            if-eqz v0, :make
            const/4 v0, 0x0
            return-object v0
        """,
        ExternalLabel("make", maker.getInstruction(0)),
    )
    // From the last index back, so a hook in front of one call doesn't move another in the same method.
    for ((type, shape, at) in found.sites.sortedByDescending { it.third }) {
        val method = mutableClassDefBy(type).methods.single { it.name + it.parameterTypes.joinToString("", "(", ")") + it.returnType == shape }
        val call = method.getInstruction(at)
        val rows = call.namedRegisters()[1]
        method.addInstructions(at, "invoke-static/range { v$rows .. v$rows }, $PEEK_ROWS")
    }
}

/** Whether [method] hands Context.getDrawable the int its parameter register p[parameter] holds, moved or not. */
private fun loadsIconFrom(method: Method, parameter: Int): Boolean {
    val implementation = method.implementation ?: return false
    val firstParameter = implementation.registerCount - (1 + method.parameterTypes.size)
    val icon = firstParameter + parameter
    val code = method.code()
    return code.indices.any { at ->
        val reference = (code[at] as? ReferenceInstruction)?.reference as? MethodReference
        if (reference?.name != GET_DRAWABLE || reference.parameterTypes.map(Any::toString) != listOf("I")) return@any false
        val id = code[at].namedRegisters().getOrNull(1) ?: return@any false
        id == icon || (at - 1 downTo maxOf(0, at - 4)).any { back ->
            val move = code[back]
            (move.opcode == Opcode.MOVE || move.opcode == Opcode.MOVE_FROM16 || move.opcode == Opcode.MOVE_16) &&
                (move as TwoRegisterInstruction).registerA == id && move.registerB == icon
        }
    } && classDefContextCall(code)
}

/** Whether the maker loads its icon through a Context, as the item rows do. */
private fun classDefContextCall(code: List<Instruction>): Boolean = code.any {
    ((it as? ReferenceInstruction)?.reference as? MethodReference)?.let { ref -> ref.definingClass == CONTEXT && ref.name == GET_DRAWABLE } == true
}

/**
 * Refuses unless every row [maker] makes goes to a list's add(Object): straight from the call, or
 * out of a method in [controller] that only returns it, whose own callers then add it.
 */
private fun rowsOnlyAdded(controller: ClassDef, maker: Method) {
    val passers = mutableListOf<Method>()
    for (method in controller.methods) {
        if (method.code().none { it.calls(maker) }) continue
        val flow = ControlFlow.of(method)
        val code = flow.instructions
        for (at in code.indices) {
            if (!code[at].calls(maker)) continue
            when (val next = firstUse(flow, at)) {
                "add" -> Unit
                "return" -> passers += method
                else -> refusePeek("a row ${controller.type}->${maker.name} makes in ${method.name} goes to $next, not a list")
            }
        }
    }
    for (passer in passers.distinct()) {
        for (method in controller.methods) {
            if (method.code().none { it.calls(passer) }) continue
            val flow = ControlFlow.of(method)
            for (at in flow.instructions.indices) {
                if (flow.instructions[at].calls(passer) && firstUse(flow, at) != "add") {
                    refusePeek("a row ${controller.type}->${passer.name} passes on in ${method.name} doesn't go to a list")
                }
            }
        }
    }
}

/**
 * Where the object answered by the call at [at] goes first: "add" for a list's add(Object) taking it,
 * "return" for a return-object of it, or what else reads it. Follows gotos, stops at a branch.
 */
private fun firstUse(flow: ControlFlow, at: Int): String {
    val code = flow.instructions
    val move = code.getOrNull(at + 1)
    if (move?.opcode != Opcode.MOVE_RESULT_OBJECT) return "nowhere"
    val row = (move as OneRegisterInstruction).registerA
    var index = at + 2
    repeat(32) {
        val instruction = code.getOrNull(index) ?: return "the end"
        if (row in instruction.namedRegisters()) {
            val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            return when {
                instruction.opcode == Opcode.RETURN_OBJECT -> "return"
                reference?.name == "add" && reference.parameterTypes.map(Any::toString) == listOf(OBJECT) &&
                    reference.returnType == "Z" && instruction.namedRegisters().indexOf(row) == 1 -> "add"
                else -> "${instruction.opcode}"
            }
        }
        index = flow.normal[index].singleOrNull() ?: return "a branch"
    }
    return "too far"
}

private fun Instruction.calls(method: Method): Boolean = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.let {
    it.definingClass == method.definingClass && it.name == method.name && it.returnType == method.returnType &&
        it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
} == true

private fun Method.sameShape(other: Method): Boolean = name == other.name && returnType == other.returnType &&
    parameterTypes.map(Any::toString) == other.parameterTypes.map(Any::toString)

private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()
