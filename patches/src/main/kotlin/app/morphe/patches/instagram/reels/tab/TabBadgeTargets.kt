/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tab

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Hide the Reels tab"

/** Whether the badge on a tab stays off, asked with the tab button's own tab: see TabBadges.hidden. */
internal const val TAB_BADGE_HIDDEN = "$EXTENSION_PACKAGE/reels/TabBadges;->hidden(Ljava/lang/Object;)I"

/**
 * Where Hide badges on tabs asks, both with the tab button's own tab, read from [tab]:
 *
 *  - [update], the tab button's count update, which puts the count on Messages and the dot on the
 *    other tabs it badges. Asked at its start, a picked tab returns before anything changes, so the
 *    badge stays hidden as the button was built;
 *  - [show], the toasting badge's method taking whether its badge shows. Home, Profile and Activity's
 *    buttons are toasting badges, each tagged with its tab button, and a picked tab is told to hide
 *    its badge instead.
 */
internal class TabBadgeHooks(val update: Method, val tab: FieldReference, val show: Method)

/**
 * Finds both, failing before anything changes when any isn't there exactly once:
 *
 *  - the count update is [findBadgeUpdate]'s, and the tab button keeps its tab in one instance field
 *    of [tabType], the tab enum (on 460 `00bQ.A03`, set by its constructor);
 *  - nothing jumps to the update's start, and it dispatches on no switch, since a return there skips
 *    all of it for every class it serves;
 *  - [TOASTING_BADGE]'s own class has one instance `(boolean)V` method setting its badge's visibility
 *    through the badge holder's `setVisibility(int)` (on 460 `01Ak.A0H`). Home, Profile and Activity's
 *    buttons are toasting badges, each carrying its tab button as its tag.
 */
internal fun findTabBadges(tabType: String): TabBadgeHooks {
    val update = findBadgeUpdate()
    val button = classDefByOrNull(update.definingClass) ?: refuse("the tab button ${update.definingClass} isn't in the app")
    val tabs = button.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == tabType }
    val tab = tabs.singleOrNull()
        ?: refuse("expected one field of the tab enum $tabType in the tab button ${button.type}, found ${tabs.size}")
    if (0 in update.jumpTargets()) refuse("something jumps to the start of the tab button's count update ${update.describe()}")
    if (update.code().any { it.opcode == Opcode.PACKED_SWITCH || it.opcode == Opcode.SPARSE_SWITCH }) {
        refuse("the tab button's count update ${update.describe()} switches, so a return at its start may skip other classes' code")
    }
    if (update.localRegisterCount() < 1) refuse("the tab button's count update ${update.describe()} has no local register to ask with")

    val badge = classDefByOrNull(TOASTING_BADGE) ?: refuse("$TOASTING_BADGE isn't in the app")
    val base = badge.superclass?.let { classDefByOrNull(it) } ?: refuse("the toasting badge's own class ${badge.superclass} isn't in the app")
    val shows = base.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
            method.parameterTypes.map(CharSequence::toString) == listOf("Z") && method.code().any { it.setsVisibility() }
    }
    val show = shows.singleOrNull()
        ?: refuse("expected one method of ${base.type} taking whether its badge shows, found ${shows.size}")
    if (0 in show.jumpTargets()) refuse("something jumps to the start of ${show.describe()}")
    val locals = show.localRegisterCount()
    if (locals < 2) refuse("${show.describe()} has $locals local register(s), the ask needs 2")
    // const/16 names the boolean's register in eight bits.
    if (locals + 1 > 255) refuse("${show.describe()} takes whether its badge shows in v${locals + 1}, past v255")
    return TabBadgeHooks(update, tab, show)
}

/**
 * Asks [TAB_BADGE_HIDDEN] at the start of both methods. At the top no local holds anything yet, so
 * v0 and v1 are free. The count update returns before it keeps the count or touches the badge; the
 * toasting badge's method goes on as if told to hide it. Either way Instagram's own code runs as
 * before for a tab that isn't picked.
 */
internal fun hideTabBadges(hooks: TabBadgeHooks) {
    val tab = "${hooks.tab.definingClass}->${hooks.tab.name}:${hooks.tab.type}"
    val update = mutable(hooks.update)
    update.addInstructions(
        0,
        """
            move-object/from16 v0, v${update.localRegisterCount()}
            iget-object v0, v0, $tab
            invoke-static { v0 }, $TAB_BADGE_HIDDEN
            move-result v0
            if-eqz v0, :badge
            return-void
        """,
        ExternalLabel("badge", update.getInstruction(0)),
    )
    val show = mutable(hooks.show)
    val view = show.localRegisterCount()
    show.addInstructions(
        0,
        """
            invoke-virtual/range { v$view .. v$view }, Landroid/view/View;->getTag()Ljava/lang/Object;
            move-result-object v0
            instance-of v1, v0, ${hooks.tab.definingClass}
            if-eqz v1, :shows
            check-cast v0, ${hooks.tab.definingClass}
            iget-object v0, v0, $tab
            invoke-static { v0 }, $TAB_BADGE_HIDDEN
            move-result v0
            if-eqz v0, :shows
            const/16 v${view + 1}, 0x0
        """,
        ExternalLabel("shows", show.getInstruction(0)),
    )
}

/** An interface call to a `setVisibility(int)`, as the toasting badge makes on its badge's holder. */
private fun Instruction.setsVisibility(): Boolean {
    val called = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    return (opcode == Opcode.INVOKE_INTERFACE || opcode == Opcode.INVOKE_INTERFACE_RANGE) &&
        called.name == "setVisibility" && called.returnType == "V" && called.parameterTypes.map(CharSequence::toString) == listOf("I")
}

private fun mutable(method: Method): MutableMethod = mutableClassDefBy(method.definingClass).methods.single {
    it.name == method.name && it.returnType == method.returnType &&
        it.parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString)
}

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

private fun Method.describe(): String = "$definingClass->$name"

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()
