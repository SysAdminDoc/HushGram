/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.share

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patches.instagram.download.reel.rewriteStub
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val HEIGHT_PATCH = "Hide group buttons on the share sheet"

/** The extension class the sheet's height asks, and the bridges the patch writes into it. */
internal const val SHEET_HEIGHT_TYPE = "$EXTENSION_PACKAGE/share/ShareSheet;"
internal const val SHEET_SHARE = "$SHEET_HEIGHT_TYPE->sheetShare(Ljava/lang/Object;F)F"
internal const val SHEET_VIEW_BRIDGE = "sheetView"
internal const val EXPAND_SHEET_BRIDGE = "expandSheet"
internal const val SETTLE_SHEET_BRIDGE = "settleSheet"

private const val HEIGHT_VIEW = "Landroid/view/View;"
private const val HEIGHT_ACTIVITY = "Landroid/app/Activity;"

/**
 * What Hide people until you search needs to fit the share sheet to the search bar and the buttons
 * while it hides the people (#1074). Instagram's sheet container asks the sheet for its heights
 * through [face], an interface of the sheet's: [view], the sheet's view, whose height the container
 * takes as the whole, and three methods each answering a share of that height (on 386614099 EFu, the
 * height it opens at, EuF, the height it stretches to, and Exl), [shares], the sheet's own answers. [expand] is
 * the sheet's static method that sends it to the height it stretches to, which the sheet itself
 * calls when its search bar takes focus, and [settle] what sends it to the height it opens at.
 */
internal class SheetHeights(
    val face: String,
    val view: String,
    val shares: List<SheetMethod>,
    val expand: String,
    val settle: SheetSettle,
)

/**
 * How the sheet sends itself to the height it opens at, as it does when its top is tapped while it's
 * stretched: [activity] answers the sheet's activity, [container] is the static method answering
 * the sheet container for it, and the container's [settle] takes [reason], the constant [expand]
 * hands the container too, and true for a slide. On 386614099 Fragment.getActivity, 05pv.A00,
 * 05pv.A0s and 0UWf.A0F, INTERACTION_TAP. Each is a full reference.
 */
internal class SheetSettle(val activity: String, val container: String, val reason: String, val settle: String)

/**
 * Finds [SheetHeights] in [SHARE_SHEET]: exactly one interface it implements declaring one
 * `()View` method and three methods taking one object of a single type and answering a float; the
 * sheet's own body for each of the three, where the hook may read `this` at every return (nothing
 * writes it, no return sits in a try block, and `this` and each returned register sit where a plain
 * call reaches them); exactly one public static method of the sheet's, taking the sheet and
 * returning nothing, that hands its activity to a static method answering the sheet container and
 * then calls that container with one constant; and exactly one method of that container the sheet
 * calls with the constant's type and a boolean. Fails otherwise.
 */
internal fun findSheetHeights(): SheetHeights {
    val sheet = classDefByOrNull(SHARE_SHEET) ?: refuseHeight("$SHARE_SHEET isn't in this Instagram")
    val faces = sheet.interfaces.mapNotNull { name -> classDefByOrNull(name) }.mapNotNull { face ->
        val asked = face.methods.filter { AccessFlags.ABSTRACT.isSet(it.accessFlags) }
        val views = asked.filter { it.parameterTypes.isEmpty() && it.returnType == HEIGHT_VIEW }
        val shares = asked.filter { method ->
            method.returnType == "F" && method.parameterTypes.size == 1 && method.parameterTypes.single().toString().startsWith("L")
        }
        if (views.size == 1 && shares.size == 3 && shares.map { it.parameterTypes.single().toString() }.toSet().size == 1) {
            Triple(face, views.single(), shares)
        } else {
            null
        }
    }
    val (face, view, asked) = faces.singleOrNull()
        ?: refuseHeight("$SHARE_SHEET has ${faces.size} interfaces asking for its view and three shares of its height, expected one")
    if (!AccessFlags.PUBLIC.isSet(face.accessFlags)) refuseHeight("${face.type} isn't public")
    val shares = asked.map { wanted ->
        val answer = sheet.methods.singleOrNull { method ->
            method.name == wanted.name && method.heightParameters() == wanted.heightParameters() && method.returnType == "F" &&
                !AccessFlags.STATIC.isSet(method.accessFlags) && method.implementation != null
        } ?: refuseHeight("$SHARE_SHEET doesn't answer ${face.type}->${wanted.name} itself")
        checkShare(answer)
        SheetMethod(SHARE_SHEET, answer.name, answer.heightParameters())
    }
    val expand = findExpand(sheet)
    return SheetHeights(face.type, view.name, shares, expand.name, findSettle(sheet, expand))
}

/** Where the sheet's height is asked, or null with a note, so the people still go and the rest still goes in. */
internal fun findSheetHeightsOrWarn(): SheetHeights? = try {
    findSheetHeights()
} catch (refusal: PatchException) {
    patchLog.info("${refusal.message}. $HEIGHT_PATCH goes in without the share sheet fitting the buttons while the people are hidden.")
    null
}

/**
 * Hands each of the sheet's three answers to [SHEET_SHARE] right before it returns, with the sheet,
 * which answers it again; the extension keeps Instagram's answer unless it's hiding the people and
 * the sheet needs less. Then writes the bridges reading the sheet's view and sending it to the
 * height it stretches to or the one it opens at, each doing nothing when the sheet has no activity
 * or container.
 */
internal fun hookSheetHeights(heights: SheetHeights) {
    val sheet = mutableClassDefBy(SHARE_SHEET)
    for (share in heights.shares) {
        val method = sheet.methods.single { it.name == share.name && it.heightParameters() == share.parameters && it.returnType == "F" }
        val self = method.implementation!!.registerCount - 2
        val code = method.implementation!!.instructions.toList()
        // From the last return up, so the indexes of the ones above hold.
        for (at in code.indices.filter { code[it].opcode == Opcode.RETURN }.reversed()) {
            val answer = (code[at] as OneRegisterInstruction).registerA
            method.addInstructionsAtControlFlowLabel(
                at,
                """
                    invoke-static { v$self, v$answer }, $SHEET_SHARE
                    move-result v$answer
                """,
            )
        }
    }
    val bridges = mutableClassDefBy(SHEET_HEIGHT_TYPE)
    fun stub(name: String, returns: String) = bridges.methods.singleOrNull {
        it.name == name && it.heightParameters() == listOf("Ljava/lang/Object;") && it.returnType == returns &&
            AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuseHeight("the extension has no public static $name bridge")
    rewriteStub(
        bridges, stub(SHEET_VIEW_BRIDGE, HEIGHT_VIEW), 0,
        """
            check-cast p0, ${heights.face}
            invoke-interface { p0 }, ${heights.face}->${heights.view}()$HEIGHT_VIEW
            move-result-object p0
            return-object p0
        """,
    )
    rewriteStub(
        bridges, stub(EXPAND_SHEET_BRIDGE, "V"), 0,
        """
            check-cast p0, $SHARE_SHEET
            invoke-static { p0 }, $SHARE_SHEET->${heights.expand}($SHARE_SHEET)V
            return-void
        """,
    )
    val settle = heights.settle
    rewriteStub(
        bridges, stub(SETTLE_SHEET_BRIDGE, "V"), 3,
        """
            check-cast p0, $SHARE_SHEET
            invoke-virtual { p0 }, ${settle.activity}
            move-result-object v0
            if-eqz v0, :none
            invoke-static { v0 }, ${settle.container}
            move-result-object v0
            if-eqz v0, :none
            sget-object v1, ${settle.reason}
            const/4 v2, 0x1
            invoke-virtual { v0, v1, v2 }, ${settle.settle}
            :none
            return-void
        """,
    )
}

/**
 * Refuses [method] unless the hook can read `this` at each of its returns: there's at least one,
 * nothing in the method writes `this`, no return sits inside a try block, and `this` and each
 * returned register are v15 or below.
 */
private fun checkShare(method: Method) {
    val where = "$SHARE_SHEET->${method.name}"
    val implementation = method.implementation!!
    val self = implementation.registerCount - 2
    if (self > 15) refuseHeight("$where keeps this past v15")
    val code = implementation.instructions.toList()
    if (code.any { it.writesHeightRegister(self) }) refuseHeight("$where writes over this")
    val returns = code.indices.filter { code[it].opcode == Opcode.RETURN }
    if (returns.isEmpty()) refuseHeight("$where never returns a share")
    val address = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
    for (at in returns) {
        if ((code[at] as OneRegisterInstruction).registerA > 15) refuseHeight("$where returns a share past v15")
        val inTry = implementation.tryBlocks.any { block ->
            address[at] >= block.startCodeAddress && address[at] < block.startCodeAddress + block.codeUnitCount
        }
        if (inTry) refuseHeight("$where returns a share inside a try block")
    }
}

/**
 * The sheet's one public static `(sheet)V` method that hands an activity to a static method
 * answering a class, then calls a method of that class with one constant read from a static field
 * and nothing else: A0S on 386614099, sending the sheet to the height it stretches to, which the
 * sheet's search bar calls when it takes focus.
 */
private fun findExpand(sheet: ClassDef): Method {
    val found = sheet.methods.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && AccessFlags.PUBLIC.isSet(method.accessFlags) &&
            method.heightParameters() == listOf(SHARE_SHEET) && method.returnType == "V" && method.expandsSheet()
    }
    return found.singleOrNull()
        ?: refuseHeight("$SHARE_SHEET has ${found.size} static methods sending it to its full height, expected one")
}

/**
 * Reads [SheetSettle] off [expand] and the rest of the sheet: the one call [expand] makes before it
 * finds the container, which must ask the sheet itself for its activity and take nothing else; the
 * container's finder and the constant [expand] hands the container; and the one method of that
 * container the sheet calls with the constant's type and a boolean, answering nothing (05pv.A0s on
 * 386614099, which the sheet's static A0M calls when its top is tapped while it's stretched). Fails
 * otherwise.
 */
private fun findSettle(sheet: ClassDef, expand: Method): SheetSettle {
    val implementation = expand.implementation!!
    val code = implementation.instructions.toList()
    val find = code.indexOfFirst {
        it.opcode == Opcode.INVOKE_STATIC && it.heightCall()?.parameterTypes?.map(Any::toString) == listOf(HEIGHT_ACTIVITY)
    }
    val finder = code[find].heightCall()!!
    val activity = code.subList(0, find).filter { it.heightCall() != null }.singleOrNull()?.takeIf { it.opcode == Opcode.INVOKE_VIRTUAL }
    val asked = activity?.heightCall()
    val askedOf = (activity as? FiveRegisterInstruction)?.takeIf { it.registerCount == 1 }?.registerC
    if (asked == null || askedOf != implementation.registerCount - 1 || !asked.returnType.startsWith("L")) {
        refuseHeight("$SHARE_SHEET->${expand.name} doesn't ask the sheet alone for its activity")
    }
    val call = code.indexOfLast { it.heightCall()?.definingClass == finder.returnType }
    val reason = ((code[call - 1] as ReferenceInstruction).reference as FieldReference)
    val settles = sheet.methods.flatMap { method ->
        method.implementation?.instructions?.toList().orEmpty().mapNotNull { instruction ->
            instruction.heightCall()?.takeIf {
                instruction.opcode == Opcode.INVOKE_VIRTUAL && it.definingClass == finder.returnType && it.returnType == "V" &&
                    it.parameterTypes.map(Any::toString) == listOf(reason.type, "Z")
            }?.let(::heightMethod)
        }
    }.distinct()
    val settle = settles.singleOrNull()
        ?: refuseHeight("$SHARE_SHEET calls ${settles.size} methods of ${finder.returnType} sending it to its opening height, expected one")
    return SheetSettle(
        heightMethod(asked),
        heightMethod(finder),
        "${reason.definingClass}->${reason.name}:${reason.type}",
        settle,
    )
}

private fun heightMethod(reference: MethodReference) =
    "${reference.definingClass}->${reference.name}(${reference.parameterTypes.joinToString("")})${reference.returnType}"

/** Whether the method finds the sheet's container from an activity and calls it with one constant read from a static field. */
private fun Method.expandsSheet(): Boolean {
    val code = implementation?.instructions?.toList() ?: return false
    val finds = code.indices.filter { at ->
        code[at].opcode == Opcode.INVOKE_STATIC && code[at].heightCall()?.let {
            it.parameterTypes.map(Any::toString) == listOf(HEIGHT_ACTIVITY) && it.returnType.startsWith("L")
        } == true
    }
    val find = finds.singleOrNull() ?: return false
    val container = code[find].heightCall()!!.returnType
    val calls = code.indices.filter { at -> code[at].heightCall()?.definingClass == container && at > find }
    val call = calls.singleOrNull() ?: return false
    val reference = code[call].heightCall()!!
    if (code[call].opcode != Opcode.INVOKE_VIRTUAL || reference.returnType != "V" || reference.parameterTypes.size != 1) return false
    val constant = code.getOrNull(call - 1) ?: return false
    return constant.opcode == Opcode.SGET_OBJECT &&
        ((constant as ReferenceInstruction).reference as FieldReference).type == reference.parameterTypes.single().toString()
}

private fun Instruction.heightCall(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.writesHeightRegister(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val written = (this as? OneRegisterInstruction)?.registerA ?: return false
    return written == register || (opcode.setsWideRegister() && written + 1 == register)
}

private fun Method.heightParameters() = parameterTypes.map(CharSequence::toString)

private fun refuseHeight(detail: String): Nothing = throw PatchException("$HEIGHT_PATCH: $detail")
