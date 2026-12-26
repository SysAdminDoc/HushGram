/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.instants

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoading
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction

private const val PATCH = "Hide Instants"
internal const val HIDE_INSTANTS = "$EXTENSION_PACKAGE/direct/Instants;->hide()Z"

/**
 * The two rollout flags Instagram 450's Instants check reads. Either one gives the account Instants.
 * 452 renumbered both (451 had 0x8105b600001a75 and 0x810cce0000474e), 453 did again from 452's
 * 0x8105ae00001a0a and 0x810cbc0000466e, 454 from 453's 0x8105a0000019ce and 0x810ca900004675, 455
 * from 454's 0x81057c000019a6 and 0x810c740000467c, and 456 from 455's 0x81057100001960 and
 * 0x810c6400004654 (`LX/03hF;->A0U` on 386214574). The check reading them is the same method.
 */
// 460 moved it from 459's 0x810558000018c6.
internal const val INSTANTS_FLAG = 0x81054d00001878L
// 460 moved it from 459's 0x810bf900004470.
internal const val INSTANTS_SECOND_FLAG = 0x810bd600004406L

/** The check's shape: static, (UserSession, boolean that logs an exposure), answering a boolean. */
internal val GATE_PARAMETERS = listOf("Lcom/instagram/common/session/UserSession;", "Z")

@Suppress("unused")
val hideInstantsPatch = patch(
    name = "Hide Instants",
    description = "Takes the stack of Instants out of your messages. Instants is Instagram's no-edit camera for " +
        "sharing quick photos with friends. Two more switches keep Instants: one hides the add Instants card " +
        "while there are none, one closes Instants after the last one. All start off. Turn them on in " +
        "HushGram settings > Messages.",
    default = true,
) {
    category("Messages")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("instants")
        val gate = findInstantsGate()
        // Two finer switches keep Instants (#1269): one for the stack's "add Instants" card, one for
        // the viewer's switch to its camera after the last friend's Instant.
        val stack = findEmptyStack()
        val ends = findInstantsEnds()
        holdInstantsGate(gate)
        hideEmptyStack(stack)
        closeInstantsAtEnd(ends)
        enableStatus("instants")
    }
}

/** Where Instagram's Instants check lives: its class and method name. */
internal class InstantsGate(val type: String, val name: String)

/**
 * Instagram 450 asks one static method whether the account has Instants, and every entry point
 * (the stack in your messages, the camera's Instants mode, the archive, the Instants feed itself)
 * goes by its answer. It's the one `(UserSession, boolean)` method answering a boolean that loads
 * both [INSTANTS_FLAG] and [INSTANTS_SECOND_FLAG]; anything else fails the patch.
 */
internal fun findInstantsGate(): InstantsGate {
    val gates = classesLoading(INSTANTS_FLAG).flatMap { classDef ->
        classDef.methods.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "Z" &&
                method.parameterTypes.map(CharSequence::toString) == GATE_PARAMETERS &&
                method.wides().containsAll(listOf(INSTANTS_FLAG, INSTANTS_SECOND_FLAG))
        }.map { InstantsGate(classDef.type, it.name) }
    }
    return gates.singleOrNull() ?: throw PatchException("$PATCH: ${gates.size} Instants checks, not one")
}

/**
 * Makes the check answer no from its first instruction while Hide Instants is on, the answer an
 * account without Instants gets. The switch is read on every ask, so off and Pause take Instagram's
 * own path. The method has no live local at its start, so v0 is free.
 */
internal fun holdInstantsGate(gate: InstantsGate) {
    val method: MutableMethod = mutableClassDefBy(gate.type).methods.single {
        it.name == gate.name && it.returnType == "Z" && it.parameterTypes.map(CharSequence::toString) == GATE_PARAMETERS
    }
    method.requireLocals(PATCH, 1)
    method.addInstructions(
        0,
        """
            invoke-static { }, $HIDE_INSTANTS
            move-result v0
            if-eqz v0, :ask
            const/4 v0, 0x0
            return v0
        """,
        ExternalLabel("ask", method.getInstruction(0)),
    )
}

private fun Method.wides(): List<Long> =
    implementation?.instructions?.mapNotNull { (it as? WideLiteralInstruction)?.wideLiteral }.orEmpty()
