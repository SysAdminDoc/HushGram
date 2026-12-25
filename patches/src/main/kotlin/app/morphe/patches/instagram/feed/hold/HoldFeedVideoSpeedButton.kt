/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.hold

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.ads.adDetailsGetter
import app.morphe.patches.instagram.download.video.RESTING_SPEED
import app.morphe.patches.instagram.feed.seekbar.COVER_REPORT
import app.morphe.patches.instagram.feed.seekbar.FEED_PROGRESS
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.modelMedia
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

/*
 * Speed button on feed videos (#976). On 460.0.0.45.74's arm64 build 386614099 the feed's 2x reset (03kW.A01, the
 * static method loading FeedVideo2xSpeed that the lock finds) puts the speed back by asking the controller's lambda for
 * the feed's video player, IgFeedVideoPlayer (03kF), and calling A0Z(1.0f) on its player core (03kF.A00, 05Wb, then
 * 05Wb.A0G, 05Xc). That setter takes any speed, so the speed button's pick goes through the same reads. Download any
 * video, which the patcher runs first as it goes by name, asks what speed to go back to between the 1.0f and that
 * call, and the patch reads past its question to the 1.0f. The player's progress callback (G8V, the one holding the
 * cover report the seek bar finds it by) reads the current item, its video holder's view (the cover, which shares the
 * video's frame) and the post, as the seek bar's stubs read them. The patch hands each callback to the extension, right
 * after the seek bar's call when that patch went in first, so both patches' hooks run whichever order they go in.
 */

internal const val FEED_SPEED_BUTTON = "$EXTENSION_PACKAGE/feed/FeedSpeedButton;"
internal const val FEED_SPEED_READER = "$EXTENSION_PACKAGE/feed/FeedSpeedReader;"
internal const val SPEED_PROGRESS = "$FEED_SPEED_BUTTON->progress(Ljava/lang/Object;)V"
internal const val FEED_SPEED_STATUS = "feedSpeedButton"

private const val BUTTON_PATCH = "Hold for 2x on feed videos"
private const val OBJECT = "Ljava/lang/Object;"
private const val VIEW = "Landroid/view/View;"

/** 1.0f, the speed the reset puts back. */
private const val NORMAL_SPEED = 0x3f800000

/** The extension's stubs, by name and shape. */
internal val FEED_SPEED_STUBS = listOf(
    "view" to "($OBJECT)$VIEW",
    "media" to "($OBJECT)$OBJECT",
    "setSpeed" to "(${OBJECT}F)Z",
    "adDetailsOf" to "($OBJECT)$OBJECT",
)

/**
 * The player and its progress callback, and the reads the stubs make: the current [item], its [holder] and the
 * holder's [view], the post ([media]), the player's [controller] field and the controller's [core], the core's speed
 * [setter], and the post's ad details getter ([adDetails], as "type->name()return").
 */
internal class FeedSpeedSites(
    val player: String,
    val progress: String,
    val item: FieldReference,
    val holder: FieldReference,
    val view: MethodReference,
    val media: FieldReference,
    val controller: FieldReference,
    val core: FieldReference,
    val setter: MethodReference,
    val adDetails: String,
)

private fun refuseButton(detail: String): Nothing = throw PatchException("$BUTTON_PATCH: $detail")

/**
 * Finds everything the speed button needs before anything changes:
 *
 * - in the [lock]'s speed reset, its one (float) void call, the setter, whose float is a constant 1.0f (or what
 *   Download any video's question of what speed to go back to answers, asked with that 1.0f) and whose
 *   receiver the reset read from a field of the player core's ([core]), read from a field of the player's
 *   ([controller]), on the object it cast to the player's class;
 * - in that class, the one instance (int, int, boolean) method holding [COVER_REPORT], the progress callback, not
 *   calling the extension's button yet and with nothing jumping onto where the hook goes;
 * - in the callback, the one no-argument View getter it calls on an interface, the one field of that interface's type
 *   it reads (the holder), the one field of the player's own whose type holds it (the item), and the one Object
 *   field it reads and at once casts to a Media (the post);
 * - Media's ad details getter, all of it public so the stubs may reach it, and the stubs themselves.
 */
internal fun BytecodePatchContext.findFeedSpeedButton(lock: FeedLock): FeedSpeedSites {
    requireStatusMethod(FEED_SPEED_STATUS)
    val resetType = lock.reset.substringBefore("->")
    val reset = classDefByOrNull(resetType)?.methods?.singleOrNull { it.reference() == lock.reset }
        ?: refuseButton("the speed reset ${lock.reset} is missing")
    val code = reset.instructions()
    val setters = code.indices.filter { at ->
        val call = code[at].method()
        code[at].opcode in VIRTUAL_CALLS && call != null && call.returnType == "V" &&
            call.parameterTypes.map(Any::toString) == listOf("F")
    }
    val at = setters.singleOrNull() ?: refuseButton("expected ${lock.reset} to make one (float) call, found ${setters.size}")
    val setter = code[at].method()!!
    val (receiver, speed) = code[at].registers().takeIf { it.size == 2 }?.let { it[0] to it[1] }
        ?: refuseButton("${lock.reset} calls $setter on more than its receiver and float")
    if (!code.holdsNormalSpeed(speed, at)) refuseButton("${lock.reset} doesn't call $setter with 1.0f")
    fun readInto(register: Int, before: Int, what: String): Int {
        val writer = code.writerBefore(register, before) ?: refuseButton("${lock.reset} doesn't read the $what it calls $setter on")
        if (code[writer].opcode != Opcode.IGET_OBJECT) refuseButton("${lock.reset} doesn't read the $what from a field")
        return writer
    }
    val coreAt = readInto(receiver, at, "player core")
    val core = code[coreAt].field()!!
    val controllerAt = readInto((code[coreAt] as TwoRegisterInstruction).registerB, coreAt, "player's controller")
    val controller = code[controllerAt].field()!!
    if (core.definingClass != controller.type) refuseButton("${lock.reset} reads $core off a ${controller.type}")
    val cast = code.writerBefore((code[controllerAt] as TwoRegisterInstruction).registerB, controllerAt)?.let { code[it] }
    val player = (cast as? ReferenceInstruction)?.reference?.toString()
        ?.takeIf { cast?.opcode == Opcode.CHECK_CAST && it == controller.definingClass }
        ?: refuseButton("${lock.reset} doesn't read $controller off the player it casts to")

    val playerClass = classDefByOrNull(player) ?: refuseButton("this build has no $player")
    playerClass.requirePublic()
    val callbacks = playerClass.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.shape() == "(IIZ)V" && it.holds(COVER_REPORT)
    }
    val callback = callbacks.singleOrNull()
        ?: refuseButton("expected $player to have one instance (int, int, boolean) method holding $COVER_REPORT, found ${callbacks.size}")
    val body = callback.instructions()
    val where = "$player->${callback.name}"
    if (body.any { it.method()?.definingClass == FEED_SPEED_BUTTON }) refuseButton("$where already calls $FEED_SPEED_BUTTON")
    val views = body.filter { it.opcode in INTERFACE_CALLS }.mapNotNull { it.method() }
        .filter { it.parameterTypes.isEmpty() && it.returnType == VIEW }.distinctBy(Any::toString)
    val view = views.singleOrNull() ?: refuseButton("expected $where to ask one interface for a view, found ${views.size}")
    val reads = body.filter { it.opcode == Opcode.IGET_OBJECT }.mapNotNull { it.field() }.distinctBy(Any::toString)
    val holder = reads.filter { it.type == view.definingClass }.singleOrNull()
        ?: refuseButton("expected $where to read one ${view.definingClass} field")
    val item = reads.filter { it.definingClass == player && it.type == holder.definingClass }.singleOrNull()
        ?: refuseButton("expected $where to read one ${holder.definingClass} field of the player's")
    val posts = body.indices.filter { index ->
        body[index].opcode == Opcode.IGET_OBJECT && body[index].field()?.type == OBJECT &&
            body.getOrNull(index + 1)?.let { it.opcode == Opcode.CHECK_CAST && (it as ReferenceInstruction).reference.toString() == modelMedia } == true
    }.mapNotNull { body[it].field() }.distinctBy(Any::toString)
    val media = posts.singleOrNull() ?: refuseButton("expected $where to read one Object field it casts to a Media, found ${posts.size}")

    playerClass.requirePublicField(item)
    playerClass.requirePublicField(controller)
    (classDefByOrNull(holder.definingClass) ?: refuseButton("this build has no ${holder.definingClass}")).apply {
        requirePublic()
        requirePublicField(holder)
    }
    (classDefByOrNull(view.definingClass) ?: refuseButton("this build has no ${view.definingClass}")).requirePublic()
    (classDefByOrNull(media.definingClass) ?: refuseButton("this build has no ${media.definingClass}")).apply {
        requirePublic()
        requirePublicField(media)
    }
    (classDefByOrNull(controller.type) ?: refuseButton("this build has no ${controller.type}")).apply {
        requirePublic()
        requirePublicField(core)
    }
    (classDefByOrNull(core.type) ?: refuseButton("this build has no ${core.type}")).apply {
        requirePublic()
        methods.singleOrNull { it.name == setter.name && it.shape() == "(F)V" && !AccessFlags.STATIC.isSet(it.accessFlags) }
            ?.takeIf { AccessFlags.PUBLIC.isSet(it.accessFlags) } ?: refuseButton("$setter isn't public")
    }
    val ads = adDetailsGetter(BUTTON_PATCH)

    val reader = classDefByOrNull(FEED_SPEED_READER) ?: refuseButton("the extension has no $FEED_SPEED_READER")
    FEED_SPEED_STUBS.forEach { (name, shape) ->
        reader.methods.singleOrNull { it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.shape() == shape }
            ?: refuseButton("$FEED_SPEED_READER has no static $name$shape")
    }
    val button = classDefByOrNull(FEED_SPEED_BUTTON) ?: refuseButton("the extension has no $FEED_SPEED_BUTTON")
    button.methods.singleOrNull { it.name == "progress" && it.shape() == "($OBJECT)V" && it.isPublicStatic() }
        ?: refuseButton("$FEED_SPEED_BUTTON has no public static progress($OBJECT)V")
    return FeedSpeedSites(
        player, callback.name, item, holder, view, media, controller, core, setter,
        "$modelMedia->${ads.name}()${ads.returnType}",
    )
}

/**
 * Fills the stubs and hands the progress callback to the extension: first thing, or right after the seek bar's call
 * when that's first there already. Refuses when something jumps onto that spot, before anything is written.
 */
internal fun BytecodePatchContext.hookFeedSpeedButton(found: FeedSpeedSites) {
    val callback = mutableClassDefBy(found.player).methods
        .single { it.name == found.progress && it.shape() == "(IIZ)V" && !AccessFlags.STATIC.isSet(it.accessFlags) }
    val first = callback.instructions().firstOrNull()
    val at = if (first?.method()?.toString() == FEED_PROGRESS) 1 else 0
    if (at in callback.jumpTargets()) refuseButton("something in ${found.player}->${found.progress} jumps onto where the hook goes")

    val reader = mutableClassDefBy(FEED_SPEED_READER)
    fun stub(name: String) = reader.methods.single { it.name == name && it.shape() == FEED_SPEED_STUBS.toMap().getValue(name) }
    // Each stub's own registers are its parameters, so the code below uses those.
    stub("view").addInstructionsWithLabels(
        0,
        """
            check-cast p0, ${found.player}
            iget-object p0, p0, ${found.item}
            if-eqz p0, :none
            iget-object p0, p0, ${found.holder}
            if-eqz p0, :none
            invoke-interface { p0 }, ${found.view}
            move-result-object p0
            return-object p0
            :none
            const/4 p0, 0x0
            return-object p0
        """,
    )
    stub("media").addInstructionsWithLabels(
        0,
        """
            check-cast p0, ${found.player}
            iget-object p0, p0, ${found.item}
            if-eqz p0, :none
            check-cast p0, ${found.media.definingClass}
            iget-object p0, p0, ${found.media}
            return-object p0
            :none
            const/4 p0, 0x0
            return-object p0
        """,
    )
    stub("setSpeed").addInstructionsWithLabels(
        0,
        """
            check-cast p0, ${found.player}
            iget-object p0, p0, ${found.controller}
            if-eqz p0, :none
            iget-object p0, p0, ${found.core}
            if-eqz p0, :none
            invoke-virtual { p0, p1 }, ${found.setter}
            const/4 p0, 0x1
            return p0
            :none
            const/4 p0, 0x0
            return p0
        """,
    )
    stub("adDetailsOf").addInstructions(
        0,
        """
            check-cast p0, $modelMedia
            invoke-virtual { p0 }, ${found.adDetails}
            move-result-object p0
            return-object p0
        """,
    )
    callback.addInstructions(at, "invoke-static/range { p0 .. p0 }, $SPEED_PROGRESS")
}

/**
 * Finds and writes the speed button on feed videos, and turns its status on. A build whose speed reset or player has
 * moved goes in without it, after the patch log says why, and the switch isn't offered. Called after the rest of
 * Hold for 2x on feed videos is written.
 */
internal fun BytecodePatchContext.addFeedSpeedButtonWhereItFits(lock: FeedLock) {
    val sites = try {
        findFeedSpeedButton(lock)
    } catch (moved: PatchException) {
        patchLog.warning("${moved.message}. $BUTTON_PATCH goes in without the speed button on feed videos.")
        return
    }
    try {
        hookFeedSpeedButton(sites)
    } catch (moved: PatchException) {
        patchLog.warning("${moved.message}. $BUTTON_PATCH goes in without the speed button on feed videos.")
        return
    }
    enableStatus(FEED_SPEED_STATUS)
}

private val INTERFACE_CALLS = setOf(Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE)
private val VIRTUAL_CALLS = setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE)

/** The index of the last instruction before [before] that writes [register], in straight-line order. */
private fun List<Instruction>.writerBefore(register: Int, before: Int): Int? {
    for (at in before - 1 downTo 0) {
        val instruction = this[at]
        if (instruction !is OneRegisterInstruction) continue
        val writes = instruction.opcode.setsRegister() || instruction.opcode == Opcode.CHECK_CAST
        if (!writes) continue
        if (instruction.registerA == register || (instruction.opcode.setsWideRegister() && instruction.registerA + 1 == register)) return at
    }
    return null
}

/**
 * Whether [register] holds 1.0f at [before]: the literal wrote it, or it is the answer of Download any video's
 * question of what speed to go back to, asked with 1.0f.
 */
private fun List<Instruction>.holdsNormalSpeed(register: Int, before: Int): Boolean {
    val writer = writerBefore(register, before) ?: return false
    val written = this[writer]
    if (written is NarrowLiteralInstruction) return written.narrowLiteral == NORMAL_SPEED
    val asked = getOrNull(writer - 1)
    if (written.opcode != Opcode.MOVE_RESULT || asked?.opcode != Opcode.INVOKE_STATIC) return false
    if (asked.method()?.toString() != RESTING_SPEED) return false
    return holdsNormalSpeed(asked.registers().last(), writer - 1)
}

private fun Instruction.registers(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}

private fun ClassDef.requirePublic() {
    if (!AccessFlags.PUBLIC.isSet(accessFlags)) refuseButton("$type isn't public")
}

private fun ClassDef.requirePublicField(field: FieldReference) {
    val declared = fields.singleOrNull { it.name == field.name && it.type == field.type && !AccessFlags.STATIC.isSet(it.accessFlags) }
        ?: refuseButton("$type has no field ${field.name}")
    if (!AccessFlags.PUBLIC.isSet(declared.accessFlags)) refuseButton("$type->${field.name} isn't public")
}

private fun Method.reference(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun Method.shape(): String = "(${parameterTypes.joinToString("")})$returnType"

private fun Method.isPublicStatic(): Boolean = AccessFlags.PUBLIC.isSet(accessFlags) && AccessFlags.STATIC.isSet(accessFlags)

private fun Method.instructions(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Instruction.method(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.field(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun Method.holds(string: String): Boolean = implementation?.instructions?.any { instruction ->
    (instruction.opcode == Opcode.CONST_STRING || instruction.opcode == Opcode.CONST_STRING_JUMBO) &&
        ((instruction as ReferenceInstruction).reference as StringReference).string == string
} ?: false
