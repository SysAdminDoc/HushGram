/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.swipereply

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.stories.autoadvance.STORY_VIEWER
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/** What a skipped shared reel tap is labelled with in the patch log. */
private const val SHARED_REEL = "Tap a shared reel to pause"
internal const val STORY_REEL_SHARE = "$EXTENSION_PACKAGE/stories/StoryReelShare;"
internal const val STORY_REEL_SHARE_READER = "$EXTENSION_PACKAGE/stories/StoryReelShareReader;"

/** Asked with the story's sticker controller; true keeps the reel closed. */
internal const val REEL_SHARE_TAP = "$STORY_REEL_SHARE->pausesInstead(Ljava/lang/Object;)Z"

/** The extension's two stubs the patch fills: the fragment the controller keeps, and whether that's the story viewer. */
internal const val REEL_SHARE_VIEWER = "viewer"
internal const val REEL_SHARE_VIEWER_SHAPE = "(Ljava/lang/Object;)Ljava/lang/Object;"
internal const val REEL_SHARE_IS_VIEWER = "isStoryViewer"
internal const val REEL_SHARE_IS_VIEWER_SHAPE = "(Ljava/lang/Object;)Z"

/** What the sticker controller's tap loads on every 457 build, the app's own link scheme. */
internal const val REEL_SHARE_MARK = "ig4a-instagram-schema"

internal const val SHARED_REEL_INTERACTIVE = "Lcom/instagram/reels/interactive/Interactive;"
internal const val SHARED_REEL_ITEM = "Lcom/instagram/model/reels/ReelItem;"
private const val SHARED_REEL_FLOAT = "Ljava/lang/Float;"
private const val SHARED_REEL_STRING = "Ljava/lang/String;"
private const val SHARED_REEL_WEAK = "Ljava/lang/ref/WeakReference;"

/*
 * Tap a shared reel to pause (#1067), a switch of Stop swipe up to reply. A reel someone shares to
 * their story sits on it as a sticker. A tap on a sticker reaches the story's sticker controller
 * (08V9 on 386314341, 091t on 386314286, 0AH0 on 386314340), whose tap, the one instance
 * (View, x, Interactive, boolean)V method loading [REEL_SHARE_MARK], works out what the sticker is.
 * For a shared reel it reads its listener from a field (A0C, an interface) and hands it the reel, its
 * model, where the tap was and where it came from; the listener opens the reel and the story leaves
 * the screen. That call is the method's one interface call taking (ReelItem, x, Float, Float,
 * String), and a return-void follows it. The patch asks [REEL_SHARE_TAP] right before it with the
 * controller, and a yes jumps to that return. Instagram's Watch full reel button has a listener of
 * its own, so it still opens the reel.
 *
 * 459 moved that call out of the tap into a private helper of the controller's (0704.A02, taking
 * View, ReelItem, x, String, float, float, on 386513489), which loads [REEL_SHARE_MARK] too. The tap
 * hands the reel on to it in one direct call, and so does the controller's newer sticker tap (Exg),
 * with the same source. When the tap has no listener call of its own, the guard goes in front of the
 * helper's, so a tap down either path asks. 460 hands the tap one more object, right before its flag
 * (0504.A02 on 386614099, 0Ao3 on 386614098, 05MW on 386614100), and its helper is A04.
 *
 * The extension reaches the story viewer through StoryReelShareReader's stubs, which the patch fills:
 * the fragment the controller keeps in its one WeakReference field (A0D, ReelViewerFragment while a
 * story shows), and an instance-of check for [STORY_VIEWER].
 */

/**
 * Where the guard goes: in [type]'s tap, or the helper the tap hands the reel on to, [name] taking [parameters], right before the listener call
 * at [call], with the controller in [holder] and [free], a local nothing reads after the call, for the
 * answer. [viewer] is the controller's WeakReference field.
 */
internal class ReelShareSite(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val call: Int,
    val holder: Int,
    val free: Int,
    val viewer: String,
)

/**
 * Finds the sticker controller's shared reel call, or null after the patch log says why, so the rest
 * of Stop swipe up to reply still goes in. Throws when the extension lacks the hook or its stubs.
 */
internal fun BytecodePatchContext.findReelShareTap(): ReelShareSite? {
    fun skip(why: String): ReelShareSite? {
        patchLog.warning("$SHARED_REEL: $why. A tap on a reel shared in a story still opens the reel.")
        return null
    }
    val hook = classDefByOrNull(STORY_REEL_SHARE) ?: throw PatchException("$SHARED_REEL: the extension has no $STORY_REEL_SHARE")
    if (hook.methods.none { "$STORY_REEL_SHARE->${it.name}${it.sharedReelShape()}" == REEL_SHARE_TAP && AccessFlags.STATIC.isSet(it.accessFlags) }) {
        throw PatchException("$SHARED_REEL: the extension has no static $REEL_SHARE_TAP")
    }
    val reader = classDefByOrNull(STORY_REEL_SHARE_READER) ?: throw PatchException("$SHARED_REEL: the extension has no $STORY_REEL_SHARE_READER")
    for ((name, shape) in listOf(REEL_SHARE_VIEWER to REEL_SHARE_VIEWER_SHAPE, REEL_SHARE_IS_VIEWER to REEL_SHARE_IS_VIEWER_SHAPE)) {
        reader.methods.singleOrNull { it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.sharedReelShape() == shape }
            ?: throw PatchException("$SHARED_REEL: $STORY_REEL_SHARE_READER has no static $name$shape")
    }

    val taps = classesLoadingString(REEL_SHARE_MARK).flatMap { classDef ->
        classDef.methods.filter { it.isStickerTap() && loadsString(it, REEL_SHARE_MARK) }
    }
    val tap = taps.singleOrNull()
        ?: return skip("expected one sticker tap, an instance (View, object, Interactive, boolean)V method, or 460's with an object before the boolean, loading \"$REEL_SHARE_MARK\", found ${taps.size}")
    val opener = if (tap.sharedReelCode().any { it.opensSharedReel() }) tap else {
        val helpers = helpersOpeningSharedReels(tap)
        helpers.singleOrNull() ?: return skip(
            "expected ${tap.definingClass}->${tap.name} to hand a shared reel to its listener, or on to one helper of its class that does, found ${helpers.size} such helpers",
        )
    }
    val where = "${opener.definingClass}->${opener.name}"
    val code = opener.sharedReelCode()
    val opens = code.indices.filter { code[it].opensSharedReel() }
    val call = opens.singleOrNull() ?: return skip("expected $where to hand a shared reel to its listener once, found ${opens.size}")
    val receiver = code[call].firstRegister()
    val read = (call - 1 downTo 0).firstOrNull { code[it].writesSharedReelRegister(receiver) }
        ?: return skip("$where never sets the listener it asks")
    val field = (code[read] as? ReferenceInstruction)?.reference as? FieldReference
    val listener = (code[call] as ReferenceInstruction).reference as MethodReference
    if (code[read].opcode != Opcode.IGET_OBJECT || field?.definingClass != opener.definingClass || field.type != listener.definingClass) {
        return skip("$where doesn't read its listener from a field of its own right before the call")
    }
    val holder = (code[read] as TwoRegisterInstruction).registerB
    if ((read + 1 until call).any { code[it].writesSharedReelRegister(holder) }) return skip("$where changes the controller's register before the call")
    if (code.getOrNull(call + 1)?.opcode != Opcode.RETURN_VOID) return skip("$where doesn't return right after the call")
    if (call in opener.jumpTargets()) return skip("a branch in $where lands on the call, where the guard goes")
    val weak = classDefByOrNull(opener.definingClass)?.fields?.toList().orEmpty().filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == SHARED_REEL_WEAK }
    val viewer = weak.singleOrNull() ?: return skip("expected ${opener.definingClass} to keep one WeakReference, found ${weak.size}")
    val free = try {
        opener.freeLocalsAt(SHARED_REEL, call, 1, targets = listOf(call + 1), highest = 255, except = listOf(holder)).single()
    } catch (crowded: PatchException) {
        return skip(crowded.message ?: "no free register in $where")
    }
    return ReelShareSite(
        opener.definingClass, opener.name, opener.parameterTypes.map(CharSequence::toString), call, holder, free,
        "${viewer.definingClass}->${viewer.name}:${viewer.type}",
    )
}

/**
 * The controller's own instance methods [tap] hands on to in a direct call that hand a shared reel to a
 * listener themselves (0704.A02(View, ReelItem, x, String, float, float) on 386513489).
 */
private fun BytecodePatchContext.helpersOpeningSharedReels(tap: Method): List<Method> {
    val called = tap.sharedReelCode()
        .filter { it.opcode == Opcode.INVOKE_DIRECT || it.opcode == Opcode.INVOKE_DIRECT_RANGE }
        .mapNotNull { (it as ReferenceInstruction).reference as? MethodReference }
        .filter { it.definingClass == tap.definingClass && it.name != "<init>" }
        .map { "${it.name}(${it.parameterTypes.joinToString("") { type -> type.toString() }})${it.returnType}" }
        .toSet()
    val methods = classDefByOrNull(tap.definingClass)?.methods?.toList() ?: emptyList()
    return methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && "${method.name}${method.sharedReelShape()}" in called &&
            method.sharedReelCode().any { it.opensSharedReel() }
    }
}

/**
 * Puts the guard in front of the listener call: the controller goes to the extension in a one
 * register range, its answer into the free local, and a yes jumps to the return after the call. Then
 * fills the extension's stubs to read the controller's fragment and to tell the story viewer apart.
 */
internal fun BytecodePatchContext.pauseOnSharedReelTap(site: ReelShareSite) {
    val tap = mutableClassDefBy(site.type).methods.single { it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters }
    tap.addInstructionsWithLabels(
        site.call,
        """
            invoke-static/range { v${site.holder} .. v${site.holder} }, $REEL_SHARE_TAP
            move-result v${site.free}
            if-nez v${site.free}, :kept
        """,
        ExternalLabel("kept", tap.getInstruction(site.call + 1)),
    )
    val reader = mutableClassDefBy(STORY_REEL_SHARE_READER)
    // Each stub's only register the code uses is its parameter.
    reader.methods.single { it.name == REEL_SHARE_VIEWER && it.sharedReelShape() == REEL_SHARE_VIEWER_SHAPE }.addInstructions(
        0,
        """
            check-cast p0, ${site.type}
            iget-object p0, p0, ${site.viewer}
            invoke-virtual { p0 }, Ljava/lang/ref/Reference;->get()Ljava/lang/Object;
            move-result-object p0
            return-object p0
        """,
    )
    reader.methods.single { it.name == REEL_SHARE_IS_VIEWER && it.sharedReelShape() == REEL_SHARE_IS_VIEWER_SHAPE }.addInstructions(
        0,
        """
            instance-of p0, p0, $STORY_VIEWER
            return p0
        """,
    )
}

/** The sticker controller's tap: an instance (View, object, Interactive, boolean)V method, or 460's with one more object before the boolean. */
private fun Method.isStickerTap(): Boolean {
    val parameters = parameterTypes.map(CharSequence::toString)
    return !AccessFlags.STATIC.isSet(accessFlags) && implementation != null && returnType == "V" && parameters.size in 4..5 &&
        parameters[0] == "Landroid/view/View;" && parameters[1].startsWith("L") && parameters[2] == SHARED_REEL_INTERACTIVE &&
        (parameters.size == 4 || parameters[3].startsWith("L")) && parameters.last() == "Z"
}

/** An interface call handing a listener the reel, its model, where the tap was and where it came from. */
private fun Instruction.opensSharedReel(): Boolean {
    if (opcode != Opcode.INVOKE_INTERFACE && opcode != Opcode.INVOKE_INTERFACE_RANGE) return false
    val called = (this as ReferenceInstruction).reference as? MethodReference ?: return false
    val parameters = called.parameterTypes.map(CharSequence::toString)
    return called.returnType == "V" && parameters.size == 5 && parameters[0] == SHARED_REEL_ITEM && parameters[1].startsWith("L") &&
        parameters[2] == SHARED_REEL_FLOAT && parameters[3] == SHARED_REEL_FLOAT && parameters[4] == SHARED_REEL_STRING
}

/** The receiver of a call, range or not. */
private fun Instruction.firstRegister(): Int = (this as? RegisterRangeInstruction)?.startRegister ?: (this as FiveRegisterInstruction).registerC

/** Whether this instruction writes [register], as its first register, a wide value's second half included. */
private fun Instruction.writesSharedReelRegister(register: Int): Boolean {
    if (!opcode.setsRegister() && !opcode.setsWideRegister()) return false
    val written = (this as? OneRegisterInstruction)?.registerA ?: return false
    return written == register || (opcode.setsWideRegister() && written + 1 == register)
}

private fun Method.sharedReelShape(): String = "(${parameterTypes.joinToString("") { it.toString() }})$returnType"

private fun Method.sharedReelCode(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()
