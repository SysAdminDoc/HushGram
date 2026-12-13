/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.share

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.download.reel.rewriteStub
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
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

private const val HEIGHT_VIEW = "Landroid/view/View;"
private const val HEIGHT_ACTIVITY = "Landroid/app/Activity;"

/**
 * What Hide people until you search needs to fit the share sheet to the search bar and the buttons
 * while it hides the people (#1074). Instagram's sheet container asks the sheet for its heights
 * through [face], an interface of the sheet's: [view], the sheet's view, whose height the container
 * takes as the whole, and three methods each answering a share of that height (on 458 the height it
 * opens at, the height it stretches to and one more), [shares], the sheet's own answers. [expand] is
 * the sheet's static method that sends it to the height it stretches to, which the sheet itself
 * calls when its search bar takes focus.
 */
internal class SheetHeights(val face: String, val view: String, val shares: List<SheetMethod>, val expand: String)

/**
 * Finds [SheetHeights] in [SHARE_SHEET]: exactly one interface it implements declaring one
 * `()View` method and three methods taking one object of a single type and answering a float; the
 * sheet's own body for each of the three, where the hook may read `this` at every return (nothing
 * writes it, no return sits in a try block, and `this` and each returned register sit where a plain
 * call reaches them); and exactly one public static method of the sheet's, taking the sheet and
 * returning nothing, that hands an activity to a static method answering the sheet container and
 * then calls that container with one constant. Fails otherwise.
 */
internal fun BytecodePatchContext.findSheetHeights(): SheetHeights {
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
    return SheetHeights(face.type, view.name, shares, findExpand(sheet))
}

/** Where the sheet's height is asked, or null with a warning, so the people still go and the rest still goes in. */
internal fun BytecodePatchContext.findSheetHeightsOrWarn(): SheetHeights? = try {
    findSheetHeights()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $HEIGHT_PATCH goes in without the share sheet fitting the buttons while the people are hidden.")
    null
}

/**
 * Hands each of the sheet's three answers to [SHEET_SHARE] right before it returns, with the sheet,
 * which answers it again; the extension keeps Instagram's answer unless it's hiding the people and
 * the sheet needs less. Then writes the bridges reading the sheet's view and sending it to the
 * height it stretches to.
 */
internal fun BytecodePatchContext.hookSheetHeights(heights: SheetHeights) {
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
 * and nothing else: on 458 A0S, sending the sheet to the height it stretches to, which the sheet's
 * search bar calls when it takes focus.
 */
private fun findExpand(sheet: ClassDef): String {
    val found = sheet.methods.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && AccessFlags.PUBLIC.isSet(method.accessFlags) &&
            method.heightParameters() == listOf(SHARE_SHEET) && method.returnType == "V" && method.expandsSheet()
    }
    return found.singleOrNull()?.name
        ?: refuseHeight("$SHARE_SHEET has ${found.size} static methods sending it to its full height, expected one")
}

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
