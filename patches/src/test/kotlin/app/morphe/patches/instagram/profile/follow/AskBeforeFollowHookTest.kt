/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.follow

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Follow button's tap action, which a profile's Follow button and each Followers or Following
 * row's Follow or Follow back button run through, asks FollowConfirm.hold first and returns while it
 * holds the tap, on every build of the declared version. The extension's stubs reach the button's
 * view, the follow status, the username and the action itself.
 */
class AskBeforeFollowHookTest {
    @Test
    fun eachDeclaredBuildAsksBeforeAFollow() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /** The same checks on every other build of the version, each compiled on its own. */
    @Test
    fun eachOtherBuildAsksBeforeAFollowToo() {
        val others = Fixtures.otherBuilds()
        assertEquals(Fixtures.OTHER_BUILDS, others.size)
        for (base in others) builds(base, base.parentFile.name)
    }

    /**
     * Slices the build to what the patch reads: FollowButtonBase, its helper, the classes the tap
     * action takes, the helper's field types, the status enum and its string pools, and the user
     * model with the classes it extends. The patch then finds and changes the action on its own.
     */
    private fun builds(bundle: File, label: String) {
        val have = LinkedHashMap<String, ClassDef>()
        fun load(types: Set<String>) {
            val wanted = types.filter { it !in have && it.startsWith("L") && !it.startsWith("Ljava/") }.toSet()
            if (wanted.isNotEmpty()) have.putAll(FixtureDex.classes(bundle, wanted))
        }
        load(setOf(FOLLOW_BUTTON_BASE))
        val helperType = have.getValue(FOLLOW_BUTTON_BASE).methods.single { it.name == "getHelper" && it.parameterTypes.isEmpty() }.returnType
        load(setOf(helperType))
        val helper = have.getValue(helperType)
        // The action is private, (object, session, object, search context, object, user, object, Double, String, String)
        // (A05 on every 460 build), behind a public wrapper taking the post and no Double (A0B on 386614099).
        val stock = helper.methods.single { method ->
            val types = method.parameterTypes.map(Any::toString)
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && types.size == 10 &&
                types[1] == USER_SESSION && types[3] == SEARCH_CONTEXT && types[7] == "Ljava/lang/Double;" &&
                types[8] == "Ljava/lang/String;" && types[9] == "Ljava/lang/String;"
        }
        assertTrue("$label: the action is private", AccessFlags.PRIVATE.isSet(stock.accessFlags))
        val parameters = stock.parameterTypes.map(Any::toString)
        val user = parameters[5]
        val statuses = helper.methods.filter { it.parameterTypes.map(Any::toString) == listOf(USER_SESSION, user) }.map { it.returnType }
        load(parameters.toSet() + helper.fields.map { it.type } + statuses)
        var at: String? = user
        while (at != null && at != "Ljava/lang/Object;") {
            load(setOf(at))
            val classDef = have[at] ?: break
            load(classDef.fields.map { it.type }.toSet())
            at = classDef.superclass
        }
        // The Follow button's tap listener (#1069): the onClick calling the helper's static tap, which runs the action.
        val action = "$helperType->${stock.name}(${parameters.joinToString("")})V"
        val tapStock = helper.methods.single { method ->
            val types = method.parameterTypes.map(Any::toString)
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && types.size >= 4 && types[1] == USER_SESSION &&
                types[2] == helperType && types[3] == user && method.implementation!!.instructions.any { it.calls(action) }
        }
        val tapReference = "$helperType->${tapStock.name}(${tapStock.parameterTypes.joinToString("")})V"
        val listenerTypes = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it == helperType } }) { method ->
            method.name == "onClick" && method.implementation?.instructions?.any { it.calls(tapReference) } == true
        }.map { it.definingClass }.toSet()
        assertEquals("$label: one listener reaches the static tap", 1, listenerTypes.size)
        load(listenerTypes)
        val listenerStock = have.getValue(listenerTypes.single()).methods.single { it.name == "onClick" }
        val pooled = FixtureDex.withStringPools(bundle, statuses.mapNotNull { have[it] })
        val context = PatchContexts.of((have.values + pooled).distinctBy { it.type } + ExtensionDex.classDef(FOLLOW_CONFIRM))

        // scripts/injected-mutation-contracts.txt picks the action by its shape and this call.
        assertTrue("$label: the action checks the button is on screen", stock.implementation!!.instructions.any {
            it.referencedOrNull() == "Landroid/view/View;->isAttachedToWindow()Z"
        })
        val found = findFollowButton()
        assertEquals(label, stock.name, found.action.name)
        val tap = findFollowTap(found)
        assertEquals(label, listenerTypes.single(), tap.listener)
        askBeforeFollow(found)
        askBeforeFollowTap(tap)

        // The arguments go into an array in v3, then the helper, session and user into v0..v2, and hold takes the four.
        val code = found.action.implementation!!.instructions.toList()
        val count = parameters.size
        val first = stock.implementation!!.registerCount - count
        assertEquals(label, listOf(Opcode.CONST_16, Opcode.NEW_ARRAY), code.take(2).map { it.opcode })
        assertEquals("$label: one slot per argument", count, (code[0] as NarrowLiteralInstruction).narrowLiteral)
        for (at in 0 until count) {
            assertEquals("$label: index $at", at, (code[2 + 2 * at] as NarrowLiteralInstruction).narrowLiteral)
            val store = code[3 + 2 * at] as ThreeRegisterInstruction
            assertEquals(label, Opcode.APUT_OBJECT, store.opcode)
            assertEquals("$label: argument $at goes in", first + at, store.registerA)
            assertEquals(label, 3, store.registerB)
        }
        val holdAt = 2 + 2 * count + 3
        val moves = code.subList(holdAt - 3, holdAt).map { it as TwoRegisterInstruction }
        assertEquals("$label: the helper, the session and the user", listOf(first - 1, first + parameters.indexOf(USER_SESSION), first + 5),
            moves.map { it.registerB })
        assertTrue("$label: hold after them", code[holdAt].calls(HOLD_FOLLOW))
        val hold = code[holdAt] as RegisterRangeInstruction
        assertEquals("$label: hold takes the helper, session, user and the arguments", 4, hold.registerCount)
        assertEquals(label, 0, hold.startRegister)
        assertEquals(label, listOf(Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.RETURN_VOID), code.subList(holdAt + 1, holdAt + 4).map { it.opcode })
        assertEquals(label, 0, (code[holdAt + 1] as OneRegisterInstruction).registerA)
        assertEquals(label, 0, (code[holdAt + 2] as OneRegisterInstruction).registerA)
        assertEquals("$label: Instagram's own code follows", stock.implementation!!.instructions.first().opcode, code[holdAt + 4].opcode)
        assertEquals("$label: once", 1, code.count { it.calls(HOLD_FOLLOW) })
        assertEquals("$label: nothing before hold calls or jumps",
            setOf(Opcode.CONST_16, Opcode.NEW_ARRAY, Opcode.APUT_OBJECT, Opcode.MOVE_OBJECT_FROM16), code.take(holdAt).map { it.opcode }.toSet())

        val view = context.stub(VIEW_OF_STUB)
        assertEquals("$label: the stub reads the button", "$helperType->${found.button.name}:${found.button.type}", view[1].referenced())
        assertTrue("$label: and asks it for its view", view.any { it.referencedOrNull() == "${found.button.type}->getView()Landroid/view/View;" })
        val status = context.stub(STATUS_OF_STUB)
        assertEquals("$label: the stub reads the status", "$helperType->${found.status.name}($USER_SESSION$user)${found.status.returnType}",
            status[3].referenced())
        val username = context.stub(USERNAME_OF_STUB)
        assertEquals(label, "${found.tree.definingClass}->${found.tree.name}:${found.tree.type}", username[1].referenced())
        assertEquals(label, "${found.stringGetter.definingClass}->${found.stringGetter.name}(I)Ljava/lang/String;", username[3].referenced())
        // The stub reads each argument back out of the array and calls the bridge the patch adds, which runs the private action.
        val again = context.stub(FOLLOW_AGAIN_STUB)
        val shape = "(${parameters.joinToString("")})V"
        val call = again.single { it.opcode == Opcode.INVOKE_VIRTUAL_RANGE } as RegisterRangeInstruction
        assertEquals("$label: the stub calls the bridge", "$helperType->$FOLLOW_AGAIN_BRIDGE$shape", (call as ReferenceInstruction).reference.toString())
        assertEquals(label, count + 1, call.registerCount)
        assertEquals(label, 0, call.startRegister)
        assertEquals("$label: each argument read and cast", count, again.count { it.opcode == Opcode.AGET_OBJECT })
        assertEquals(label, parameters, again.filter { it.opcode == Opcode.CHECK_CAST }.drop(1).map { it.referenced() })
        assertEquals(label, Opcode.RETURN_VOID, again.last().opcode)
        val bridge = context.mutableClassDefBy(helperType).methods.single { it.name == FOLLOW_AGAIN_BRIDGE }
        assertTrue("$label: the bridge is public", AccessFlags.PUBLIC.isSet(bridge.accessFlags) && !AccessFlags.STATIC.isSet(bridge.accessFlags))
        val bridged = bridge.implementation!!.instructions.toList()
        assertEquals(label, listOf(Opcode.INVOKE_DIRECT_RANGE, Opcode.RETURN_VOID), bridged.map { it.opcode })
        assertEquals("$label: the bridge runs the action", action, bridged[0].referenced())
        assertEquals(label, count + 1, (bridged[0] as RegisterRangeInstruction).registerCount)

        // The listener asks first, with itself and the view, and returns while the tap is held.
        val click = tap.onClick.implementation!!.instructions.toList()
        assertTrue("$label: the listener asks first", click[0].calls(HOLD_FOLLOW_TAP))
        val holdTap = click[0] as RegisterRangeInstruction
        assertEquals("$label: with the listener and the view", 2, holdTap.registerCount)
        assertEquals("$label: its two parameters", listenerStock.implementation!!.registerCount - 2, holdTap.startRegister)
        assertEquals(label, listOf(Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.RETURN_VOID), click.subList(1, 4).map { it.opcode })
        assertEquals(label, 0, (click[1] as OneRegisterInstruction).registerA)
        assertEquals(label, 0, (click[2] as OneRegisterInstruction).registerA)
        assertEquals("$label: Instagram's own click follows", listenerStock.implementation!!.instructions.first().opcode, click[4].opcode)
        assertEquals("$label: once", 1, click.count { it.calls(HOLD_FOLLOW_TAP) })
        assertTrue("$label: the static tap is still called", click.any { it.calls(tapReference) })
        for ((name, field) in listOf(TAP_HELPER_STUB to tap.helper, TAP_SESSION_STUB to tap.session, TAP_USER_STUB to tap.user)) {
            assertEquals("$label: $name reads the listener", "${tap.listener}->${field.name}:${field.type}", context.stub(name)[1].referenced())
        }
        assertEquals("$label: the helper", helperType, tap.helper.type)
        assertEquals("$label: the user", user, tap.user.type)
        val tapAgain = context.stub(TAP_AGAIN_STUB)
        assertEquals("$label: the stub clicks again", "${tap.listener}->onClick(Landroid/view/View;)V", tapAgain[2].referenced())

        println("$label: $helperType->${stock.name} holds; status ${found.status.name}, button ${found.button.name}:${found.button.type}, " +
            "username ${found.tree.definingClass}->${found.tree.name} ${found.stringGetter.definingClass}->${found.stringGetter.name}")
    }

    private fun Instruction.calls(reference: String) = referencedOrNull() == reference

    private fun Instruction.referencedOrNull(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Instruction.referenced(): String = referencedOrNull()!!

    private fun app.morphe.patcher.patch.BytecodePatchContext.stub(name: String): List<Instruction> =
        mutableClassDefBy(FOLLOW_CONFIRM).methods.single { it.name == name }.implementation!!.instructions.toList()

    private companion object {
        const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
        const val SEARCH_CONTEXT = "Lcom/instagram/search/common/analytics/SearchContext;"
    }
}
