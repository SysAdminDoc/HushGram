/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tab

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.util.readOnly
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

private const val PATCH = "Hide the Reels tab"

/** What a tab button's tab goes through first on a tap, and what decides whether the tap stops there, see ReelsTab. */
internal const val TAB_TAPPED = "$EXTENSION_PACKAGE/reels/ReelsTab;->tapped(Ljava/lang/Object;)Ljava/lang/Object;"
internal const val TAB_TAP_STOPS = "$EXTENSION_PACKAGE/reels/ReelsTab;->tapStops(Ljava/lang/Object;I)I"

/** The reason the tab button's click handler hands the tab host's state as it switches tabs. */
internal const val TAB_CLICK = "mainActivityTabClick"

private const val CLICK_LISTENER = "Landroid/view/View\$OnClickListener;"
private const val VIEW = "Landroid/view/View;"

/**
 * Favorites on the Reels tab (#643) works in the tab bar button's click handler, onClick of the one
 * click listener loading [TAB_CLICK] (01dC on 386614101), since a tap never runs the tab host's switch
 * that ReelsTab.tab hears: the handler hands its tab to the host's state and switches the pager itself.
 * The handler reads the button's tab ([read], into [tab], from the listener in [owner]) and asks the
 * main activity straight away whether that tab shows, keeping the answer in [showing]. When it shows,
 * the handler calls its own handler for a tap on the tab showing (the class's `(Fragment)V`, which
 * scrolls Home back to the top and reloads it) and goes on at [done], its end.
 */
internal class TabTapHooks(
    val click: Method,
    val field: FieldReference,
    val read: Int,
    val tab: Int,
    val owner: Int,
    val showing: Int,
    val done: Int,
    val scratch: Int,
)

/**
 * Finds the tab button's click handler and checks it before anything changes: one click listener
 * loading [TAB_CLICK] with one instance onClick(View) and one instance field of [tabType]; onClick
 * reads that field once, hands it on in the very next instruction to a check answering a boolean, and
 * keeps the answer right after; it calls the class's own `(Fragment)V` once; nothing jumps to where
 * either hook goes; and a local up to v15 is free where the second one goes.
 */
internal fun findTabTap(tabType: String): TabTapHooks {
    val buttons = classesLoadingString(TAB_CLICK).filter { CLICK_LISTENER in it.interfaces }
    val button = buttons.singleOrNull()
        ?: refuse("expected one click listener loading \"$TAB_CLICK\", found ${buttons.size}")
    val clicks = button.methods.filter {
        it.name == "onClick" && it.returnType == "V" && it.parameters() == listOf(VIEW) &&
            !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null
    }
    val click = clicks.singleOrNull() ?: refuse("expected one onClick(View) in ${button.type}, found ${clicks.size}")
    val fields = button.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == tabType }
    val field = fields.singleOrNull() ?: refuse("expected one $tabType field in ${button.type}, found ${fields.size}")

    val code = click.code()
    val reads = code.indices.filter { at ->
        code[at].opcode == Opcode.IGET_OBJECT && code[at].fieldReference()?.let {
            it.definingClass == button.type && it.name == field.name && it.type == tabType
        } == true
    }
    val read = reads.singleOrNull() ?: refuse("${click.describe()} reads its tab ${reads.size} times, expected once")
    val tab = (code[read] as TwoRegisterInstruction).registerA
    val owner = (code[read] as TwoRegisterInstruction).registerB
    val check = code.getOrNull(read + 1)
    val asks = check != null && (check.opcode == Opcode.INVOKE_VIRTUAL || check.opcode == Opcode.INVOKE_INTERFACE) &&
        check.methodReference()?.returnType == "Z" && (check as FiveRegisterInstruction).registers().contains(tab)
    if (!asks) refuse("${click.describe()} doesn't ask whether its tab shows right after reading it")
    val kept = code.getOrNull(read + 2)
    if (kept?.opcode != Opcode.MOVE_RESULT) refuse("${click.describe()} doesn't keep whether its tab shows")
    val showing = (kept as OneRegisterInstruction).registerA
    if (showing == owner || showing == tab) refuse("${click.describe()} keeps whether its tab shows over the tab or the button")

    val reselects = code.indices.filter { at ->
        val called = code[at].methodReference()
        (code[at].opcode == Opcode.INVOKE_DIRECT || code[at].opcode == Opcode.INVOKE_VIRTUAL) && called != null &&
            called.definingClass == button.type && called.returnType == "V" &&
            called.parameterTypes.map(CharSequence::toString) == listOf(FRAGMENT)
    }
    val reselect = reselects.singleOrNull()
        ?: refuse("${click.describe()} calls ${reselects.size} (Fragment)V methods of its own, expected one")
    val done = reselect + 1
    if (done >= code.size) refuse("${click.describe()} ends on its call for a tap on the tab showing")

    val targets = click.jumpTargets()
    if (read + 1 in targets) refuse("something jumps to ${click.describe()}'s check whether its tab shows")
    if (read + 3 in targets) refuse("something jumps past ${click.describe()}'s check whether its tab shows")
    // iget-object and a five-register invoke name their registers in four bits.
    if (owner > 15 || showing > 15) refuse("${click.describe()} keeps its button or its answer past v15")
    // move-result-object and check-cast name theirs in eight.
    if (tab > 255) refuse("${click.describe()} keeps its tab past v255")
    val scratch = click.freeLocalsAt(PATCH, read + 3, 1, targets = listOf(done), except = listOf(tab, owner, showing)).single()
    return TabTapHooks(click, field, read, tab, owner, showing, done, scratch)
}

/**
 * The handler hands its tab to [TAB_TAPPED] as soon as it's read and goes on with the answer, Home in
 * place of Reels for Favorites. Once it knows whether that tab shows, it reads the button's own tab
 * again and asks [TAB_TAP_STOPS], and on yes goes straight to its end, past its handling of a tap on
 * the tab showing.
 */
internal fun hookTabTap(found: TabTapHooks, tabType: String) {
    val click = mutableClassDefBy(found.click.definingClass).methods.single {
        it.name == found.click.name && it.returnType == found.click.returnType && it.parameters() == found.click.parameters()
    }
    val scratch = "v${found.scratch}"
    val field = "${found.field.definingClass}->${found.field.name}:${found.field.type}"
    // The later one first, so the first one's index still holds.
    click.addInstructions(
        found.read + 3,
        """
            iget-object $scratch, v${found.owner}, $field
            invoke-static { $scratch, v${found.showing} }, $TAB_TAP_STOPS
            move-result $scratch
            if-nez $scratch, :done
        """,
        ExternalLabel("done", click.getInstruction(found.done)),
    )
    click.addInstructions(
        found.read + 1,
        """
            invoke-static/range { v${found.tab} .. v${found.tab} }, $TAB_TAPPED
            move-result-object v${found.tab}
            check-cast v${found.tab}, $tabType
        """,
    )
}

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

private fun FiveRegisterInstruction.registers(): List<Int> =
    listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)

private fun Method.parameters(): List<String> = parameterTypes.map(CharSequence::toString)

private fun Method.describe(): String = "$definingClass->$name"

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Instruction.fieldReference(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
