/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.speed

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.media.taptoplay.REEL_VIEWER_FRAGMENT
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.instagram.stories.time.STORY_ITEM
import app.morphe.patches.instagram.stories.zoom.findViewerPlayback
import app.morphe.util.ControlFlow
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
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal const val HOLD_SPEED = "$EXTENSION_PACKAGE/stories/StoryHoldSpeed;"
internal const val HOLD_SPEED_READER = "$EXTENSION_PACKAGE/stories/StoryHoldSpeedReader;"
internal const val HOLD_SPEED_STORY = "$HOLD_SPEED->story(Ljava/lang/Object;)V"
internal const val HOLD_SPEED_SPEEDS = "$HOLD_SPEED->speeds(Ljava/lang/Object;)Z"
internal const val HOLD_SPEED_SCRUBBER = "$HOLD_SPEED->scrubber(Ljava/lang/Object;)Ljava/lang/Object;"
internal const val HOLD_SPEED_RELEASED = "$HOLD_SPEED->released()V"
internal const val HOLD_SPEED_TOUCHED = "$HOLD_SPEED->touched(F)V"

/** The SettingsStatus method that says the hold hooks went in. */
internal const val HOLD_SPEED_STATUS = "storyHoldSpeed"

/** The reason the story viewer's hold handler pauses a story with. Redex keeps the text. */
internal const val HOLD_PAUSE_REASON = "long_pressed"

private const val HOLD_PATCH = "Speed button on stories"
private const val HOLD_STRING = "Ljava/lang/String;"
private const val HOLD_INTEGER = "Ljava/lang/Integer;"
private const val HOLD_OBJECT = "Ljava/lang/Object;"
private const val HOLD_VIEW = "Landroid/view/View;"
private val RELEASE_PARAMETERS = listOf("Landroid/view/View;", "F", "F", "Z")

/** How far past the hold's pause the handler may read the story's media type. */
private const val TYPE_READ_REACH = 24

private fun refuseHold(detail: String): Nothing = throw PatchException("$HOLD_PATCH: $detail")

/**
 * Hold for 2x on video stories (#967): the story viewer's hold handler [press] and its finger-up
 * method [release], both on the story's item delegate; the story's media type field [typeField],
 * and the static [videoType] it's compared with before the handler sets up its video scrubber.
 */
internal class HoldSpeedSites(
    val pressClass: String,
    val press: String,
    val pressParameters: List<String>,
    val release: String,
    val typeField: FieldReference,
    val videoType: FieldReference,
)

/**
 * Where in the hold handler the hooks go: [hold], the viewer's pause for [HOLD_PAUSE_REASON] with the
 * viewer in [viewer]; [typeRead], the read of the story's media type, with the story in [item] and
 * the type put in [type]; [skip], where the handler goes when the story isn't a video.
 */
private class HoldSpots(
    val hold: Int,
    val viewer: Int,
    val call: MethodReference,
    val typeRead: Int,
    val item: Int,
    val type: Int,
    val typeField: FieldReference,
    val videoType: FieldReference,
    val skip: Int,
)

/**
 * The hold handler's pause and its media type read: an invoke-virtual of one of the viewer's
 * (String)V methods, its reason loaded with [HOLD_PAUSE_REASON] right before, then within
 * [TYPE_READ_REACH] instructions the story's Integer read, compared with a static Integer by an
 * if-ne. Null when the method has no such pair.
 */
private fun holdSpots(method: Method): HoldSpots? {
    val code = method.holdCode()
    for (at in code.indices) {
        val call = code[at].holdCall() ?: continue
        if (code[at].opcode != Opcode.INVOKE_VIRTUAL || call.definingClass != REEL_VIEWER_FRAGMENT ||
            call.returnType != "V" || call.parameterTypes.map(Any::toString) != listOf(HOLD_STRING)
        ) continue
        val invoke = code[at] as FiveRegisterInstruction
        val reason = invoke.registerD
        val load = (at - 1 downTo maxOf(0, at - 3)).firstOrNull { code[it].holdWrites(reason) } ?: continue
        if (code[load].holdString() != HOLD_PAUSE_REASON) continue
        val read = (at + 1 until minOf(code.size - 2, at + TYPE_READ_REACH)).firstOrNull { index ->
            val field = code[index].holdField()
            code[index].opcode == Opcode.IGET_OBJECT && field?.definingClass == STORY_ITEM && field.type == HOLD_INTEGER
        } ?: continue
        val typeRead = code[read] as TwoRegisterInstruction
        val video = code[read + 1].holdField()
        if (code[read + 1].opcode != Opcode.SGET_OBJECT || video?.type != HOLD_INTEGER) continue
        val compare = code[read + 2]
        if (compare.opcode != Opcode.IF_NE) continue
        val compared = (compare as TwoRegisterInstruction).let { setOf(it.registerA, it.registerB) }
        if (compared != setOf(typeRead.registerA, (code[read + 1] as OneRegisterInstruction).registerA)) continue
        val skip = ControlFlow.of(method).normal[read + 2].first()
        return HoldSpots(at, invoke.registerC, call, read, typeRead.registerB, typeRead.registerA, code[read].holdField()!!, video, skip)
    }
    return null
}

/**
 * Finds the hold handler, the one instance method of a class loading [HOLD_PAUSE_REASON] with
 * [holdSpots], whose pause is a method of the viewer that calls the viewer's own pause
 * ([findViewerPlayback]); the scrubber flag it sets, its one boolean write between the media type
 * check and where a photo goes; and its class's finger-up method, the one instance
 * (View, float, float, boolean) method reading that flag. Checks nothing jumps into the hooks' code
 * or past the pause onto the type read, that the story's register holds from the pause to the read,
 * and that the extension and the fields it reads are reachable. The handler's first parameter is the
 * finger's place across the screen, a float, which Only at the sides reads. Changes nothing.
 */
internal fun BytecodePatchContext.findHoldSpeed(): HoldSpeedSites {
    val pause = findViewerPlayback(HOLD_PATCH).pause
    // Each class as it is now, so a second run sees the calls the first one put in.
    val candidates = classesLoadingString(HOLD_PAUSE_REASON).mapNotNull { classDefByOrNull(it.type) }
    candidates.flatMap { it.methods }.firstOrNull { method -> method.holdCode().any { it.holdCall()?.definingClass == HOLD_SPEED } }
        ?.let { refuseHold("${it.definingClass}->${it.name} already calls $HOLD_SPEED") }
    val presses = candidates.flatMap { classDef ->
        classDef.methods.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                loadsString(method, HOLD_PAUSE_REASON) && holdSpots(method.readOnly()) != null
        }
    }
    val press = presses.singleOrNull()?.readOnly()
        ?: refuseHold("expected one method that pauses a held story for \"$HOLD_PAUSE_REASON\" and then reads its media type, found ${presses.size}")
    val where = "${press.definingClass}->${press.name}"
    val spots = holdSpots(press)!!
    val code = press.holdCode()
    if (press.parameterTypes.firstOrNull()?.toString() != "F") {
        refuseHold("$where takes (${press.parameterTypes.joinToString("")}), not the finger's place as a float first")
    }

    val viewer = classDefByOrNull(REEL_VIEWER_FRAGMENT) ?: refuseHold("this build has no $REEL_VIEWER_FRAGMENT")
    val held = viewer.methods.singleOrNull { method ->
        method.name == spots.call.name && method.returnType == "V" && method.parameterTypes.map(Any::toString) == listOf(HOLD_STRING)
    } ?: refuseHold("$REEL_VIEWER_FRAGMENT has no ${spots.call.name}(String), the pause $where calls")
    if (held.holdCode().none { it.holdCall()?.let { call -> call.definingClass == pause.definingClass && call.name == pause.name } == true }) {
        refuseHold("$REEL_VIEWER_FRAGMENT->${held.name} doesn't call the viewer's pause ${pause.name}")
    }

    val targets = press.jumpTargets()
    // The handler may branch past its pause onto the instruction after it (457 does, when the viewer
    // isn't to pause), where a yes goes too; anywhere else would skip a hook or bring another story.
    val landed = (spots.hold..spots.typeRead + 1).filter { it in targets && it != spots.hold + 1 }
    if (landed.isNotEmpty()) refuseHold("$where jumps to instruction(s) ${landed.joinToString()} between its pause and its media type check")
    val written = (spots.hold until spots.typeRead).filter { code[it].holdWrites(spots.item) }
    if (written.isNotEmpty()) refuseHold("$where writes the story's v${spots.item} at ${written.joinToString()} between its pause and its media type read")
    press.freeLocalsAt(HOLD_PATCH, spots.hold, 1, listOf(spots.hold + 1), highest = 255)

    val flags = (spots.typeRead + 3 until spots.skip).filter { code[it].opcode == Opcode.IPUT_BOOLEAN }
        .mapNotNull { code[it].holdField()?.holdDescriptor() }.distinct()
    val flag = flags.singleOrNull()
        ?: refuseHold("expected $where to set one flag on its video scrubber, found ${flags.size}")
    val pressClass = classDefBy(press.definingClass)
    val releases = pressClass.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
            method.parameterTypes.map(Any::toString) == RELEASE_PARAMETERS &&
            method.readOnly().holdCode().any { it.opcode == Opcode.IGET_BOOLEAN && it.holdField()?.holdDescriptor() == flag }
    }
    val release = releases.singleOrNull()
        ?: refuseHold("expected one finger-up method on ${press.definingClass} reading its scrubber flag, found ${releases.size}")

    val item = classDefByOrNull(STORY_ITEM) ?: refuseHold("this build has no $STORY_ITEM")
    val typeField = item.fields.singleOrNull { it.name == spots.typeField.name && it.type == HOLD_INTEGER }
    if (typeField == null || !AccessFlags.PUBLIC.isSet(item.accessFlags) || !AccessFlags.PUBLIC.isSet(typeField.accessFlags)) {
        refuseHold("$STORY_ITEM->${spots.typeField.name} isn't public, so the extension can't read it")
    }
    val videoClass = classDefByOrNull(spots.videoType.definingClass)
    val videoField = videoClass?.fields?.singleOrNull { it.name == spots.videoType.name && it.type == HOLD_INTEGER }
    if (videoField == null || !AccessFlags.PUBLIC.isSet(videoClass.accessFlags) || !AccessFlags.PUBLIC.isSet(videoField.accessFlags) ||
        !AccessFlags.STATIC.isSet(videoField.accessFlags)
    ) {
        refuseHold("${spots.videoType.definingClass}->${spots.videoType.name} isn't a public static field, so the extension can't read it")
    }

    val hooks = classDefByOrNull(HOLD_SPEED) ?: refuseHold("the extension has no $HOLD_SPEED")
    for (hook in listOf(HOLD_SPEED_TOUCHED, HOLD_SPEED_STORY, HOLD_SPEED_SPEEDS, HOLD_SPEED_SCRUBBER, HOLD_SPEED_RELEASED)) {
        val shape = hook.substringAfter("->")
        hooks.methods.singleOrNull { method ->
            AccessFlags.PUBLIC.isSet(method.accessFlags) && AccessFlags.STATIC.isSet(method.accessFlags) &&
                "${method.name}(${method.parameterTypes.joinToString("")})${method.returnType}" == shape
        } ?: refuseHold("$HOLD_SPEED has no public static $shape")
    }
    val reader = classDefByOrNull(HOLD_SPEED_READER) ?: refuseHold("the extension has no $HOLD_SPEED_READER")
    reader.methods.singleOrNull { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.name == "video" && method.returnType == "Z" &&
            method.parameterTypes.map(Any::toString) == listOf(HOLD_OBJECT)
    } ?: refuseHold("$HOLD_SPEED_READER has no static video(Object)Z")
    reader.methods.singleOrNull { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.name == "view" && method.returnType == HOLD_VIEW &&
            method.parameterTypes.map(Any::toString) == listOf(HOLD_OBJECT)
    } ?: refuseHold("$HOLD_SPEED_READER has no static view(Object)View")

    return HoldSpeedSites(
        press.definingClass, press.name, press.parameterTypes.map(Any::toString), release.name, spots.typeField, spots.videoType,
    )
}

/** [findHoldSpeed], or null with a warning: the patch goes in, and Hold for 2x on video stories isn't offered. */
internal fun BytecodePatchContext.findHoldSpeedOrWarn(): HoldSpeedSites? = try {
    findHoldSpeed()
} catch (moved: PatchException) {
    patchLog.warning("${moved.message}. Speed button on stories goes in without Hold for 2x on video stories.")
    null
}

/**
 * Fills the reader's video and view stubs, then hands the story and the viewer to the extension right
 * before the hold handler's pause, which a yes skips, hands the story's media type to the extension
 * right after the handler reads it, so a hold playing fast sets up no scrubber, hands the finger's
 * place to the extension first thing in the handler, before anything can reuse its parameter's
 * register, and tells the extension first thing in the finger-up method. Every place is counted again
 * on the method as it is now, from the last to the first, so each insert leaves the places before it
 * where they were.
 */
internal fun BytecodePatchContext.hookHoldSpeed(found: HoldSpeedSites) {
    fillStub(
        HOLD_SPEED_READER, "video", "Z", 3,
        """
            instance-of v0, p0, $STORY_ITEM
            if-eqz v0, :not
            check-cast p0, $STORY_ITEM
            iget-object v0, p0, ${found.typeField.holdDescriptor()}
            sget-object v1, ${found.videoType.holdDescriptor()}
            if-ne v0, v1, :not
            const/4 v0, 0x1
            return v0
            :not
            const/4 v0, 0x0
            return v0
        """,
    )
    fillStub(
        HOLD_SPEED_READER, "view", HOLD_VIEW, 2,
        """
            check-cast p0, $REEL_VIEWER_FRAGMENT
            invoke-virtual { p0 }, $REEL_VIEWER_FRAGMENT->getView()$HOLD_VIEW
            move-result-object v0
            return-object v0
        """,
    )

    val pressClass = mutableClassDefBy(found.pressClass)
    val press = pressClass.methods.single { it.name == found.press && it.parameterTypes.map(Any::toString) == found.pressParameters }
    val view = press.readOnly()
    val spots = holdSpots(view) ?: refuseHold("${found.pressClass}->${found.press} lost its hold before the hooks went in")
    val free = view.freeLocalsAt(HOLD_PATCH, spots.hold, 1, listOf(spots.hold + 1), highest = 255).single()

    press.addInstructions(
        spots.typeRead + 1,
        """
            invoke-static/range { v${spots.type} .. v${spots.type} }, $HOLD_SPEED_SCRUBBER
            move-result-object v${spots.type}
            check-cast v${spots.type}, $HOLD_INTEGER
        """,
    )
    press.addInstructionsWithLabels(
        spots.hold,
        """
            invoke-static/range { v${spots.item} .. v${spots.item} }, $HOLD_SPEED_STORY
            invoke-static/range { v${spots.viewer} .. v${spots.viewer} }, $HOLD_SPEED_SPEEDS
            move-result v$free
            if-nez v$free, :fast
        """,
        ExternalLabel("fast", press.getInstruction(spots.hold + 1)),
    )
    // The finger's place, the handler's first parameter, read on the way in: a build can reuse the
    // parameter's register before the pause. The range form, since a parameter can sit above v15.
    press.addInstructions(0, "invoke-static/range { p1 .. p1 }, $HOLD_SPEED_TOUCHED")

    val release = pressClass.methods.single { it.name == found.release && it.parameterTypes.map(Any::toString) == RELEASE_PARAMETERS }
    release.addInstructions(0, "invoke-static { }, $HOLD_SPEED_RELEASED")
}

private fun Method.holdCode(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

private fun Instruction.holdCall(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.holdField(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun FieldReference.holdDescriptor(): String = "$definingClass->$name:$type"

private fun Instruction.holdString(): String? =
    if (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) ((this as ReferenceInstruction).reference as StringReference).string else null

private fun Instruction.holdWrites(register: Int): Boolean = opcode.setsRegister() &&
    (this as? OneRegisterInstruction)?.let { it.registerA == register || opcode.setsWideRegister() && it.registerA + 1 == register } == true
