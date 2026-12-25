/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.viewonce

import app.morphe.ExtensionDex
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.direct.lock.HIDDEN_CHATS_TAP
import app.morphe.patches.instagram.direct.lock.findHiddenChatsTouch
import app.morphe.patches.instagram.direct.lock.hookHiddenChatsTouch
import app.morphe.patches.instagram.media.taptoplay.FRAGMENT_ACTIVITY
import app.morphe.patches.instagram.media.taptoplay.TOUCH as TAP_CLOCK
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction3rc
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Zoom view once photos (#1132): the touch hook in IgFragmentActivity.dispatchTouchEvent, which goes
 * first or right after Tap to play's call and chains with the other touch hooks there. The zoom only
 * draws, so these tests also hold its extension class to nothing that saves, replays or calls out.
 */
class ViewOnceZoomHookTest {
    /** IgFragmentActivity with its own dispatchTouchEvent, as HiddenChatTapHookTest builds it. */
    private fun activity(locals: Int = 7, tapClock: Boolean = false): ClassDef {
        val self = locals
        val answer = if (locals > 0) 0 else self
        val code = listOfNotNull(
            ImmutableInstruction3rc(
                Opcode.INVOKE_STATIC_RANGE, self, 2,
                ImmutableMethodReference(TAP_CLOCK.substringBefore("->"), "touch", listOf("Landroid/app/Activity;", "Landroid/view/MotionEvent;"), "V"),
            ).takeIf { tapClock },
            ImmutableInstruction21c(Opcode.CONST_STRING, answer, ImmutableStringReference("dispatchTouchEvent")),
            ImmutableInstruction11n(Opcode.CONST_4, answer, 0),
            ImmutableInstruction11x(Opcode.RETURN, answer),
        )
        val touch = ImmutableMethod(
            FRAGMENT_ACTIVITY, "dispatchTouchEvent", listOf(ImmutableMethodParameter("Landroid/view/MotionEvent;", null, null)), "Z",
            AccessFlags.PUBLIC.value, null, null, ImmutableMethodImplementation(locals + 2, code, null, null),
        )
        return ImmutableClassDef(
            FRAGMENT_ACTIVITY, AccessFlags.PUBLIC.value, "Landroidx/appcompat/app/AppCompatActivity;", null, null, null, null, listOf(touch),
        )
    }

    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(VIEW_ONCE_ZOOM.substringBefore("->")).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("touch is not in the extension: $declared", VIEW_ONCE_ZOOM.substringAfter("->") in declared)
        assertFalse("the hook takes no boolean", "Z" in VIEW_ONCE_ZOOM.substringAfter("(").substringBefore(")"))
    }

    /** Every touch reaches the zoom first thing, a yes answers it as handled, and a no runs Instagram's code. */
    @Test
    fun everyTouchReachesTheZoomFirstThingInTheActivity() {
        val touch = PatchContexts.of(listOf(activity())).findViewOnceZoomTouch()
        hookViewOnceZoom(touch)

        val code = touch.implementation!!.instructions.toList()
        assertEquals(Opcode.INVOKE_STATIC_RANGE, code[0].opcode)
        assertEquals(VIEW_ONCE_ZOOM, code[0].referenceText())
        assertEquals("this and the event", listOf(7, 2), (code[0] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })
        assertEquals(Opcode.MOVE_RESULT, code[1].opcode)
        assertEquals(0, (code[1] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.IF_EQZ, code[2].opcode)
        assertEquals("the branch goes to Instagram's own first instruction", 4, (code[2] as BuilderOffsetInstruction).target.location.index)
        assertEquals(Opcode.RETURN, code[3].opcode)
        assertEquals(Opcode.CONST_STRING, code[4].opcode)
    }

    /** Tap to play stays first, and with Double-tap Messages in too, each hook falls through to the next. */
    @Test
    fun withTapToPlayAndTheOtherTouchHooksTheyChain() {
        val context = PatchContexts.of(listOf(activity(tapClock = true)))
        hookHiddenChatsTouch(context.findHiddenChatsTouch())
        val touch = context.findViewOnceZoomTouch()
        hookViewOnceZoom(touch)

        val code = touch.implementation!!.instructions.toList()
        assertEquals(TAP_CLOCK, code[0].referenceText())
        assertEquals(VIEW_ONCE_ZOOM, code[1].referenceText())
        assertEquals("the zoom falls through to the double tap", 5, (code[3] as BuilderOffsetInstruction).target.location.index)
        assertEquals(HIDDEN_CHATS_TAP, code[5].referenceText())
        assertEquals(Opcode.CONST_STRING, code[9].opcode)
    }

    @Test
    fun aSecondHookFailsAndTheMarkGoesInWithoutIt() {
        val context = PatchContexts.of(listOf(activity()))
        hookViewOnceZoom(context.findViewOnceZoomTouch())
        refuses("already calls the zoom") { context.findViewOnceZoomTouch() }
        assertFalse("the optional part answers no rather than failing the patch", context.addViewOnceZoom())
    }

    @Test
    fun anActivityWithNoLocalFailsTheZoom() = refuses("no local register") {
        PatchContexts.of(listOf(activity(locals = 0))).findViewOnceZoomTouch()
    }

    @Test
    fun noActivityFailsTheZoom() = refuses("this build has no") {
        PatchContexts.of(emptyList()).findViewOnceZoomTouch()
    }

    /** The zoom adds no call to a save, a download, a file or the network, and writes no field of Instagram. */
    @Test
    fun theZoomOnlyDraws() {
        val type = VIEW_ONCE_ZOOM.substringBefore("->")
        val classes = listOf(type, type.removeSuffix(";") + "\$Zoom;").map { ExtensionDex.classDef(it) }
        val references = classes.flatMap { it.methods }.flatMap { it.implementation?.instructions?.toList().orEmpty() }
            .mapNotNull { (it as? ReferenceInstruction)?.reference }
        val calls = references.filterIsInstance<MethodReference>().map { it.definingClass }.toSet()
        for (forbidden in listOf("Ljava/net/", "Landroid/net/", "Ljava/io/File", "Landroid/content/ContentResolver;",
            "Landroid/provider/MediaStore", "Landroid/graphics/Bitmap;", "Lapp/hushgram/extension/instagram/download/")) {
            assertTrue("calls $forbidden", calls.none { it.startsWith(forbidden) })
        }
        val fields = references.filterIsInstance<FieldReference>()
        assertTrue("touches no field of Instagram", fields.none { it.definingClass.startsWith("LX/") })
    }

    /** The DexDiff rule holding the hook to IgFragmentActivity.dispatchTouchEvent is in the contracts. */
    @Test
    fun theContractHoldsTheHook() {
        val contracts = File("../scripts/injected-mutation-contracts.txt").takeIf { it.isFile } ?: File("scripts/injected-mutation-contracts.txt")
        val rule = "once-call $VIEW_ONCE_ZOOM in instance (Landroid/view/MotionEvent;)Z holding dispatchTouchEvent"
        assertTrue("no rule: $rule", contracts.readLines().any { it.trim() == rule })
    }

    private fun refuses(detail: String, run: () -> Unit) {
        val failure = assertThrows(PatchException::class.java) { run() }
        assertTrue(failure.message, failure.message!!.startsWith("Zoom view once photos: "))
        assertTrue(failure.message, failure.message!!.contains(detail))
    }

    private fun Instruction.referenceText(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.let {
        "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}"
    }
}
