/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.speed

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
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
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.instagram.stories.time.STORY_ITEM
import app.morphe.patches.instagram.stories.zoom.findViewerPlayback
import app.morphe.patches.instagram.stories.zoom.viewerInvoke
import app.morphe.util.ControlFlow
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal const val HOLD_SPEED = "$EXTENSION_PACKAGE/stories/StoryHoldSpeed;"
internal const val HOLD_SPEED_READER = "$EXTENSION_PACKAGE/stories/StoryHoldSpeedReader;"
internal const val HOLD_SPEED_STORY = "$HOLD_SPEED->story(Ljava/lang/Object;)V"
internal const val HOLD_SPEED_SPEEDS = "$HOLD_SPEED->speeds(Ljava/lang/Object;)Z"
internal const val HOLD_SPEED_SCRUBBER = "$HOLD_SPEED->scrubber(I)Z"
internal const val HOLD_SPEED_RELEASED = "$HOLD_SPEED->released()V"
internal const val HOLD_SPEED_TOUCHED = "$HOLD_SPEED->touched(F)V"

/** The SettingsStatus method that says the hold hooks went in. */
internal const val HOLD_SPEED_STATUS = "storyHoldSpeed"

/**
 * The reason the story viewer's hold handler pauses a story with. Redex keeps the text on most
 * builds, and 459's 386513489 asks a static string pool for it (LX/0005;->A00, number 0x8d).
 */
internal const val HOLD_PAUSE_REASON = "long_pressed"

private const val HOLD_PATCH = "Speed button on stories"
private const val HOLD_STRING = "Ljava/lang/String;"
private const val HOLD_OBJECT = "Ljava/lang/Object;"
private const val HOLD_VIEW = "Landroid/view/View;"
private const val HOLD_MEDIA_TYPE = "Lcom/instagram/model/mediatype/MediaType;"
private val RELEASE_PARAMETERS = listOf("Landroid/view/View;", "F", "F", "Z")

/** How far past the hold's pause the handler may read the story's media type. */
private const val TYPE_READ_REACH = 24

private fun refuseHold(detail: String): Nothing = throw PatchException("$HOLD_PATCH: $detail")

/**
 * Hold for 2x on video stories (#967): the story viewer's hold handler [press] and its finger-up
 * method [release], both on the story's item delegate; the story's item kind field [typeField],
 * which the check it asks before it sets up its scrubber compares with a constant (ReelItem.A1E on
 * 460's 386614099; 459's handler compared it in place), and [mediaType], the
 * story's own method that turns that kind into a MediaType (ReelItem.A0J on 457), which the reader
 * tells a video by: on 457 the kind the scrubber is set up for is a live one (MediaType LIVE), and
 * every posted story, a video or a reel shared to a story included, is kind 1, whose MediaType comes
 * from its media (#967). [guard] names the viewer's check the handler asks before its pause, null on
 * a build without one. [resume] is the viewer's own resume ([findViewerPlayback]), which a hold
 * played at 2x plays the story again with.
 */
internal class HoldSpeedSites(
    val pressClass: String,
    val press: String,
    val pressParameters: List<String>,
    val release: String,
    val typeField: FieldReference,
    val mediaType: Method,
    val guard: String?,
    val resume: Method,
)

/**
 * Where in the hold handler the hooks go: [hold], the viewer's pause for [HOLD_PAUSE_REASON] with the
 * viewer in [viewer]; [ask], where the hooks ask, with the viewer in [askViewer]: the call of the
 * viewer's check [guard] when the handler skips its pause on that check's answer, else the pause;
 * [typeRead], the answer of the story's check on its kind, with the story in [item] and the answer
 * put in [type]; [skip], where the handler goes when the story isn't of that kind.
 */
private class HoldSpots(
    val hold: Int,
    val viewer: Int,
    val call: MethodReference,
    val ask: Int,
    val askViewer: Int,
    val guard: MethodReference?,
    val typeRead: Int,
    val item: Int,
    val type: Int,
    val typeField: FieldReference,
    val skip: Int,
)

/** How far before the hold's pause the viewer's check whose answer skips the pause may branch. */
private const val GUARD_REACH = 5

/**
 * The viewer's check the hold handler asks before its pause (#967): a conditional branch within
 * [GUARD_REACH] instructions before the pause at [hold] that jumps right past it, on the answer a
 * `move-result` right before took from a `()Z` method of the viewer or a static one taking the viewer
 * alone. On 457 it's ReelViewerFragment.A1Y, which compares the viewer's pager page with its
 * controller's, and it answered no on every hold the S22 made, so the pause and the hooks in front
 * of it never ran; the finger going down had paused the story already. 459's 386513489 asks A1T, its
 * branch five instructions before the pause since the reason comes from a string pool. The index of the call and
 * the register the viewer is in, or null when no branch jumps past the pause from there.
 */
private fun holdGuard(method: Method, code: List<Instruction>, hold: Int): Triple<Int, Int, MethodReference>? {
    val flow = ControlFlow.of(method)
    val branch = (hold - 1 downTo maxOf(2, hold - GUARD_REACH)).firstOrNull { at ->
        (code[at].opcode == Opcode.IF_EQZ || code[at].opcode == Opcode.IF_NEZ) && flow.normal[at].firstOrNull() == hold + 1
    } ?: return null
    val tested = (code[branch] as OneRegisterInstruction).registerA
    if (code[branch - 1].opcode != Opcode.MOVE_RESULT || (code[branch - 1] as OneRegisterInstruction).registerA != tested) return null
    val check = code[branch - 2].holdCall() ?: return null
    val static = code[branch - 2].opcode == Opcode.INVOKE_STATIC || code[branch - 2].opcode == Opcode.INVOKE_STATIC_RANGE
    val virtual = code[branch - 2].opcode == Opcode.INVOKE_VIRTUAL || code[branch - 2].opcode == Opcode.INVOKE_VIRTUAL_RANGE
    val takes = check.parameterTypes.map(Any::toString)
    val shaped = check.definingClass == REEL_VIEWER_FRAGMENT && check.returnType == "Z" &&
        (static && takes == listOf(REEL_VIEWER_FRAGMENT) || virtual && takes.isEmpty())
    if (!shaped) return null
    return Triple(branch - 2, code[branch - 2].holdFirstRegister(), check)
}

/**
 * The hold handler's pause and its media type read: an invoke-virtual of one of the viewer's
 * (String)V methods, its reason [HOLD_PAUSE_REASON] written right before, by a const-string or, as
 * on 459's 386513489, by the move-result of a string pool's call, then within [TYPE_READ_REACH]
 * instructions the story's own check on its kind ([holdKind]), whose no an if-eqz takes past the
 * scrubber. The viewer's check in front of the pause ([holdGuard]) when there is one. Null when the
 * method has no such pair.
 */
private fun BytecodePatchContext.holdSpots(method: Method): HoldSpots? {
    val code = method.holdCode()
    for (at in code.indices) {
        val call = code[at].holdCall() ?: continue
        if (code[at].opcode != Opcode.INVOKE_VIRTUAL || call.definingClass != REEL_VIEWER_FRAGMENT ||
            call.returnType != "V" || call.parameterTypes.map(Any::toString) != listOf(HOLD_STRING)
        ) continue
        val invoke = code[at] as FiveRegisterInstruction
        val reason = invoke.registerD
        val load = (at - 1 downTo maxOf(0, at - 3)).firstOrNull { code[it].holdWrites(reason) } ?: continue
        val loaded = if (code[load].opcode == Opcode.MOVE_RESULT_OBJECT && load > 0) stringLoadedAt(code, load - 1) else code[load].holdString()
        if (loaded != HOLD_PAUSE_REASON) continue
        val asked = (at + 1 until minOf(code.size - 2, at + TYPE_READ_REACH)).firstNotNullOfOrNull { index ->
            holdKind(code[index])?.let { index to it }
        } ?: continue
        val (check, kind) = asked
        val read = check + 1
        if (code[read].opcode != Opcode.MOVE_RESULT || code[read + 1].opcode != Opcode.IF_EQZ) continue
        val answer = (code[read] as OneRegisterInstruction).registerA
        if ((code[read + 1] as OneRegisterInstruction).registerA != answer) continue
        val skip = ControlFlow.of(method).normal[read + 1].first()
        val guard = holdGuard(method, code, at)
        return HoldSpots(
            at, invoke.registerC, call, guard?.first ?: at, guard?.second ?: invoke.registerC, guard?.third,
            read, code[check].holdFirstRegister(), answer, kind, skip,
        )
    }
    return null
}

/**
 * The kind field [instruction] asks the story about: it calls a check of the story's own that does
 * nothing but compare that field, one of an enum's values, with one of them (ReelItem.A1E on 460's
 * 386614099, A1F against 0CgW.A07). Null for any other call.
 */
private fun BytecodePatchContext.holdKind(instruction: Instruction): FieldReference? {
    val call = instruction.holdCall() ?: return null
    if (instruction.opcode != Opcode.INVOKE_VIRTUAL || call.definingClass != STORY_ITEM || call.returnType != "Z" || call.parameterTypes.isNotEmpty()) return null
    val body = classDefByOrNull(STORY_ITEM)?.methods?.firstOrNull {
        it.name == call.name && it.parameterTypes.isEmpty() && it.returnType == "Z"
    }?.holdCode() ?: return null
    if (body.map { it.opcode }.take(3) != listOf(Opcode.IGET_OBJECT, Opcode.SGET_OBJECT, Opcode.IF_NE) || body.any { it.holdCall() != null }) return null
    val kind = body[0].holdField()!!
    val value = body[1].holdField()!!
    val alone = body.count { it.holdField() != null } == 2
    return kind.takeIf { alone && it.definingClass == STORY_ITEM && it.type == value.type && value.definingClass == value.type }
}

/**
 * Finds the hold handler, the one instance method of a class loading [HOLD_PAUSE_REASON] with
 * [holdSpots], whose pause is a method of the viewer that calls the viewer's own pause
 * ([findViewerPlayback]); the scrubber flag it sets, its one boolean write between the media type
 * check and where a photo goes; and its class's finger-up method, the one instance
 * (View, float, float, boolean) method reading that flag. Checks nothing jumps into the hooks' code
 * or past the pause onto the type read, that the story's register holds from the pause to the read,
 * and that the extension and the story's media type method are reachable. The handler's first parameter is the
 * finger's place across the screen, a float, which Only at the sides reads. Changes nothing.
 */
internal fun BytecodePatchContext.findHoldSpeed(): HoldSpeedSites {
    val playback = findViewerPlayback(HOLD_PATCH)
    val pause = playback.pause
    val item = classDefByOrNull(STORY_ITEM) ?: refuseHold("this build has no $STORY_ITEM")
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
    // The handler may branch past its pause onto the instruction after it (457 does on its viewer's
    // pager check), where a yes goes too. The hooks ask in
    // front of that branch's check, and anything jumping there from anywhere else would skip them
    // (#967). A jump onto where they ask lands on them; one between there and the media type check
    // would skip a hook or bring another story.
    val flow = ControlFlow.of(press)
    val guardBranch = if (spots.guard != null) spots.ask + 2 else -1
    val past = code.indices.filter { it != spots.hold && it != guardBranch && spots.hold + 1 in flow.normal[it] }
    if (past.isNotEmpty()) refuseHold("$where jumps past its pause from instruction(s) ${past.joinToString()}, ahead of where the hold is asked")
    val landed = (spots.ask + 1..spots.typeRead + 1).filter { it in targets && it != spots.hold + 1 }
    if (landed.isNotEmpty()) refuseHold("$where jumps to instruction(s) ${landed.joinToString()} between where the hold is asked and its media type check")
    val written = (spots.ask until spots.typeRead).filter { code[it].holdWrites(spots.item) }
    if (written.isNotEmpty()) refuseHold("$where writes the story's v${spots.item} at ${written.joinToString()} between where the hold is asked and its media type read")
    press.freeLocalsAt(HOLD_PATCH, spots.ask, 1, listOf(spots.hold + 1), highest = 255)

    val flags = (spots.typeRead + 2 until spots.skip).filter { code[it].opcode == Opcode.IPUT_BOOLEAN }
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

    // The story's MediaType: its one public no-argument method answering one, by a switch on the
    // kind field the handler reads (#967).
    val mediaTypes = item.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && AccessFlags.PUBLIC.isSet(method.accessFlags) &&
            method.parameterTypes.isEmpty() && method.returnType == HOLD_MEDIA_TYPE &&
            method.holdCode().let { body ->
                body.any { it.opcode == Opcode.PACKED_SWITCH || it.opcode == Opcode.SPARSE_SWITCH } &&
                    body.any { it.opcode == Opcode.IGET_OBJECT && it.holdField()?.holdDescriptor() == spots.typeField.holdDescriptor() }
            }
    }
    val mediaType = mediaTypes.singleOrNull()
        ?: refuseHold("expected one $STORY_ITEM method turning ${spots.typeField.name} into a media type, found ${mediaTypes.size}")
    if (!AccessFlags.PUBLIC.isSet(item.accessFlags)) refuseHold("$STORY_ITEM isn't public, so the extension can't ask its media type")

    val hooks = classDefByOrNull(HOLD_SPEED) ?: refuseHold("the extension has no $HOLD_SPEED")
    for (hook in listOf(HOLD_SPEED_TOUCHED, HOLD_SPEED_STORY, HOLD_SPEED_SPEEDS, HOLD_SPEED_SCRUBBER, HOLD_SPEED_RELEASED)) {
        val shape = hook.substringAfter("->")
        hooks.methods.singleOrNull { method ->
            AccessFlags.PUBLIC.isSet(method.accessFlags) && AccessFlags.STATIC.isSet(method.accessFlags) &&
                "${method.name}(${method.parameterTypes.joinToString("")})${method.returnType}" == shape
        } ?: refuseHold("$HOLD_SPEED has no public static $shape")
    }
    val reader = classDefByOrNull(HOLD_SPEED_READER) ?: refuseHold("the extension has no $HOLD_SPEED_READER")
    for ((name, returns) in READER_STUBS) {
        reader.methods.singleOrNull { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.name == name && method.returnType == returns &&
                method.parameterTypes.map(Any::toString) == listOf(HOLD_OBJECT)
        } ?: refuseHold("$HOLD_SPEED_READER has no static $name(Object)$returns")
    }

    // The reader plays the story again through the viewer's own resume, from the extension's package.
    val resume = playback.resume
    val closed = listOfNotNull(
        REEL_VIEWER_FRAGMENT.takeUnless { AccessFlags.PUBLIC.isSet(viewer.accessFlags) },
        "$REEL_VIEWER_FRAGMENT->${resume.name}".takeUnless { AccessFlags.PUBLIC.isSet(resume.accessFlags) },
    )
    if (closed.isNotEmpty()) refuseHold("${closed.joinToString()} isn't public, so the extension can't play the story again")

    return HoldSpeedSites(
        press.definingClass, press.name, press.parameterTypes.map(Any::toString), release.name, spots.typeField, mediaType,
        spots.guard?.name, resume,
    )
}

/** The reader's stubs the patch fills, each static and taking an Object, by name and what it answers. */
private val READER_STUBS = listOf("mediaType" to HOLD_OBJECT, "resume" to "Z", "view" to HOLD_VIEW)

/** [findHoldSpeed], or null with a warning: the patch goes in, and Hold for 2x on video stories isn't offered. */
internal fun BytecodePatchContext.findHoldSpeedOrWarn(): HoldSpeedSites? = try {
    findHoldSpeed()
} catch (moved: PatchException) {
    patchLog.warning("${moved.message}. Speed button on stories goes in without Hold for 2x on video stories.")
    null
}

/**
 * Fills the reader's stubs, then hands the story and the viewer to the extension right before the
 * hold handler's viewer check that can skip its pause, or before the pause on a build without one;
 * a yes skips both. Hands the answer on the story's kind to the extension right after the handler asks for it,
 * so a hold playing fast sets up no scrubber, hands the finger's place to the extension first thing
 * in the handler, before anything can reuse its parameter's register, and tells the extension first
 * thing in the finger-up method. The ask goes in at the check's own place, so the handler's jumps
 * onto the check land on it. Every place is counted again on the method as it is now, from the last
 * to the first, so each insert leaves the places before it where they were.
 */
internal fun BytecodePatchContext.hookHoldSpeed(found: HoldSpeedSites) {
    // The story's MediaType, which the extension reads by its name (VIDEO, PHOTO, LIVE and the rest).
    val mediaType = found.mediaType
    fillStub(
        HOLD_SPEED_READER, "mediaType", HOLD_OBJECT, 2,
        """
            instance-of v0, p0, $STORY_ITEM
            if-eqz v0, :not
            check-cast p0, $STORY_ITEM
            invoke-virtual { p0 }, ${mediaType.definingClass}->${mediaType.name}()${mediaType.returnType}
            move-result-object v0
            return-object v0
            :not
            const/4 v0, 0x0
            return-object v0
        """,
    )
    // The viewer's own resume, called the way lifting a finger calls it ("resume", true).
    fillStub(
        HOLD_SPEED_READER, "resume", "Z", 3,
        """
            check-cast p0, $REEL_VIEWER_FRAGMENT
            const-string v0, "resume"
            const/4 v1, 0x1
            ${found.resume.viewerInvoke()} { p0, v0, v1 }, ${found.resume.holdSmali()}
            const/4 v0, 0x1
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
    val free = view.freeLocalsAt(HOLD_PATCH, spots.ask, 1, listOf(spots.hold + 1), highest = 255).single()

    press.addInstructions(
        spots.typeRead + 1,
        """
            invoke-static/range { v${spots.type} .. v${spots.type} }, $HOLD_SPEED_SCRUBBER
            move-result v${spots.type}
        """,
    )
    // In front of the viewer's check (#967), taking its label: 457 jumps onto that check from two
    // places, and a hook after them would be skipped as the old one in front of the pause was.
    press.addInstructionsAtControlFlowLabel(
        spots.ask,
        """
            invoke-static/range { v${spots.item} .. v${spots.item} }, $HOLD_SPEED_STORY
            invoke-static/range { v${spots.askViewer} .. v${spots.askViewer} }, $HOLD_SPEED_SPEEDS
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

private fun Method.holdSmali(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

/** A call's first register: `this` for an instance call, the first argument for a static one. */
private fun Instruction.holdFirstRegister(): Int = when (this) {
    is RegisterRangeInstruction -> startRegister
    is FiveRegisterInstruction -> registerC
    else -> throw PatchException("$HOLD_PATCH: not a call: $opcode")
}

private fun Instruction.holdString(): String? =
    if (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) ((this as ReferenceInstruction).reference as StringReference).string else null

private fun Instruction.holdWrites(register: Int): Boolean = opcode.setsRegister() &&
    (this as? OneRegisterInstruction)?.let { it.registerA == register || opcode.setsWideRegister() && it.registerA + 1 == register } == true
