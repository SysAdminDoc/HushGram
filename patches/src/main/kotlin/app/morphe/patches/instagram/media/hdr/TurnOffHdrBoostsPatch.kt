/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.media.hdr

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.media.surface.videoSurfacePatch
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.sendToStandIn
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.ArrayPayload
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Turn off HDR brightness boosts"
internal const val HDR_BOOST = "$EXTENSION_PACKAGE/media/HdrBoost;"

/**
 * One framework call the patch sends to HdrBoost: its class, name and shape, and its stand-in there.
 * A [screenCheck] asks whether the screen shows HDR, and the HDR recording helper's own checks of
 * that kind stay Instagram's (see [recordingHelpers]).
 */
internal data class HdrCall(
    val definingClass: String,
    val name: String,
    val shape: String,
    val standIn: String,
    val screenCheck: Boolean = false,
) {
    /** The HdrBoost method this call goes to: static, the receiver first, the same parameters. */
    val standInMethod get() = "$HDR_BOOST->$standIn($definingClass${shape.substringAfter('(')}"
}

/**
 * Loaded by the helper Instagram's camera and video creation ask about HDR recording: whether the
 * phone has an HEVC encoder for HDR, and whether the screen shows HLG. Its checks of the screen
 * decide what the camera offers to record, so they keep Instagram's answers.
 */
internal const val RECORDING_HDR_MARKER = "Exception in #getEncoderWithHdrCapabilitiesInternal(), hevc codec"

/**
 * The three ways Instagram asks Android for HDR headroom (Android 15's SurfaceView, SurfaceControl
 * transaction and Window calls), the call that puts a window in HDR color mode, Android 14's
 * extended range brightness, which the layer Instagram draws some videos on asks with, and the
 * screen's HDR/SDR ratio, which that layer draws its frames for and the AV1 decoder's synthetic HDR
 * backs off by (#85). Then the dataspace that layer gives its frames, extended range sRGB, and
 * Instagram's three checks of whether the screen shows HDR, which decide whether synthetic HDR may
 * run, whether Dolby Vision streams and decoders are picked and what video and image requests say
 * the screen can show (#85). Last, whether the screen reports an HDR/SDR ratio at all, which 452
 * and later ask before they give an ordinary reel a white brighter than the screen's (#85).
 */
internal val HDR_CALLS = listOf(
    HdrCall("Landroid/view/SurfaceView;", "setDesiredHdrHeadroom", "(F)V", "surfaceViewHeadroom"),
    HdrCall(
        "Landroid/view/SurfaceControl\$Transaction;", "setDesiredHdrHeadroom",
        "(Landroid/view/SurfaceControl;F)Landroid/view/SurfaceControl\$Transaction;", "transactionHeadroom",
    ),
    HdrCall("Landroid/view/Window;", "setDesiredHdrHeadroom", "(F)V", "windowHeadroom"),
    HdrCall("Landroid/view/Window;", "setColorMode", "(I)V", "colorMode"),
    HdrCall(
        "Landroid/view/SurfaceControl\$Transaction;", "setExtendedRangeBrightness",
        "(Landroid/view/SurfaceControl;FF)Landroid/view/SurfaceControl\$Transaction;", "extendedRangeBrightness",
    ),
    HdrCall("Landroid/view/Display;", "getHdrSdrRatio", "()F", "hdrSdrRatio"),
    HdrCall(
        "Landroid/view/SurfaceControl\$Transaction;", "setDataSpace",
        "(Landroid/view/SurfaceControl;I)Landroid/view/SurfaceControl\$Transaction;", "dataSpace",
    ),
    HdrCall("Landroid/view/Display;", "isHdr", "()Z", "isHdr", screenCheck = true),
    HdrCall("Landroid/view/Display\$HdrCapabilities;", "getSupportedHdrTypes", "()[I", "hdrTypes", screenCheck = true),
    HdrCall("Landroid/view/Display\$Mode;", "getSupportedHdrTypes", "()[I", "modeHdrTypes", screenCheck = true),
    HdrCall("Landroid/view/Display;", "isHdrSdrRatioAvailable", "()Z", "hdrSdrRatioAvailable", screenCheck = true),
)

@Suppress("unused")
val turnOffHdrBoostsPatch = bytecodePatch(
    name = "Turn off HDR brightness boosts",
    description = "Stops HDR photos and reels from making the screen brighter than everything else. Starts off. " +
        "Turn it on in HushGram settings > Playback.",
    default = true,
) {
    category("Fixes")
    dependsOn(settingsPatch, instagramExtensionPatch, videoSurfacePatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("hdrBoost")
        holdBackHdrBoosts()
        holdHdrOptionsOff()
        holdSyntheticHdrOff()
        enableStatus("hdrBoost")
    }
}

/**
 * "SDR super white on HDR content" (ig_android_clips_sdr_super_white_on_hdr_content), the option that
 * gives ordinary reels a white brighter than the screen's (#85).
 */
internal const val SUPER_WHITE_OPTION = 68885

/**
 * The option 452 and later read for that super white instead, in ClipsItemUseCase's
 * shouldRenderSdrInSuperWhite, beside whether the screen reports an HDR/SDR ratio (#85).
 */
internal const val REEL_SUPER_WHITE_OPTION = 120903

/** "Ultra HDR always on" (ig_android_uhdr_always_on) (#85). */
internal const val ULTRA_HDR_OPTION = 109125

/** The options the switch holds off, at most four, the slots [heldOptions] packs. */
internal val HDR_OPTIONS = listOf(SUPER_WHITE_OPTION, REEL_SUPER_WHITE_OPTION, ULTRA_HDR_OPTION)

/** An empty slot of [heldOptions]. Instagram's option table never runs this long. */
internal const val NO_OPTION = 0xffff

/**
 * Loaded by the String read of the class Instagram's Java code reads its server options through. That
 * read's first parameter type is the boolean read's first too.
 */
internal const val OPTION_READER_MARKER = "__fbt_null__"

/** The fewest option ids the table lists. Instagram's lists nearly 6000. */
private const val OPTION_TABLE_MIN = 1000

/**
 * The HdrBoost method the boolean option read asks first: the specifier and the held indexes,
 * packed by [heldOptions]. The read has two registers to spare, room for one long.
 */
internal const val OPTION_OFF = "$HDR_BOOST->optionOff(JJ)Z"

/**
 * [indexes], at most four, packed 16 bits each from the low end, with [NO_OPTION] in a slot whose
 * index wasn't found or that nothing fills.
 */
internal fun heldOptions(indexes: List<Int>): Long {
    require(indexes.size <= 4) { "${indexes.size} options don't fit one long" }
    return (0 until 4).fold(0L) { held, slot ->
        val index = indexes.getOrNull(slot)?.takeIf { it in 0 until NO_OPTION } ?: NO_OPTION
        held or (index.toLong() shl (16 * slot))
    }
}

/**
 * Where [ids] sit in Instagram's option table: the class initializer whose int arrays list every
 * option id the app knows, one after another, so that an option's place among them is the index its
 * specifiers carry in bits 32 to 47. The ARMv7 builds keep the first 5000 ids in a same-class `()[I`
 * helper the initializer calls before it fills the rest, so the ids are read in the order the
 * initializer builds them. Every index is -1 when no table lists them all.
 */
internal fun BytecodePatchContext.optionIndexes(vararg ids: Int): List<Int> {
    var table: List<Int>? = null
    classDefForEach { classDef ->
        if (table != null) return@classDefForEach
        val initializer = classDef.methods.firstOrNull { it.name == "<clinit>" } ?: return@classDefForEach
        if (initializer.readOnly().implementation?.instructions?.none { it is ArrayPayload && it.elementWidth == 4 } != false) return@classDefForEach
        val listed = classDef.listedIds(initializer, helpers = true)
        if (listed.size >= OPTION_TABLE_MIN && ids.all { it in listed }) table = listed
    }
    return ids.map { id -> table?.indexOf(id) ?: -1 }
}

/**
 * The int ids [method] builds, in order: a same-class `()[I` helper's ids where it calls one (when
 * [helpers]), each int array where it's filled, then the int arrays nothing fills.
 */
private fun ClassDef.listedIds(method: Method, helpers: Boolean): List<Int> {
    val instructions = method.implementation?.instructions?.toList() ?: return emptyList()
    var address = 0
    val addresses = instructions.map { instruction -> address.also { address += instruction.codeUnits } }
    val payloads = sortedMapOf<Int, ArrayPayload>()
    instructions.forEachIndexed { index, instruction ->
        if (instruction is ArrayPayload && instruction.elementWidth == 4) payloads[addresses[index]] = instruction
    }
    val listed = ArrayList<Int>()
    instructions.forEachIndexed { index, instruction ->
        when (instruction.opcode) {
            Opcode.FILL_ARRAY_DATA -> payloads.remove(addresses[index] + (instruction as OffsetInstruction).codeOffset)
                ?.let { payload -> payload.arrayElements.mapTo(listed) { it.toInt() } }
            Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE -> if (helpers) {
                val called = (instruction as ReferenceInstruction).reference as MethodReference
                if (called.definingClass == type && called.parameterTypes.isEmpty() && called.returnType == "[I") {
                    methods.firstOrNull { it.name == called.name && it.parameterTypes.isEmpty() && it.returnType == "[I" }
                        ?.let { helper -> listed += listedIds(helper, helpers = false) }
                }
            }
            else -> Unit
        }
    }
    payloads.values.forEach { payload -> payload.arrayElements.mapTo(listed) { it.toInt() } }
    return listed
}

/**
 * Puts HdrBoost in front of Instagram's boolean option read, the one every Java read of a server
 * switch ends in, so the [HDR_OPTIONS] read as off while the switch is on (#85). A UserSession's
 * own reads (MobileConfigUnsafeContext's BbW) end there too. The read sits in the class holding
 * [OPTION_READER_MARKER] and takes that class's reader type, the specifier and the default. Where
 * two classes hold the marker (458), the read is the one that doesn't hand itself to another reader. Answers
 * the read it changed, or null when the table or the read can't be found, which leaves the rest of
 * the patch working and says so in the log.
 */
internal fun BytecodePatchContext.holdHdrOptionsOff(): MutableMethod? {
    val indexes = optionIndexes(*HDR_OPTIONS.toIntArray())
    if (indexes.all { it < 0 }) {
        patchLog.warning("$PATCH: found no option table listing ${HDR_OPTIONS.joinToString()}, so Instagram's HDR options keep their values.")
        return null
    }
    val reads = classesLoadingString(OPTION_READER_MARKER).flatMap { classDef ->
        val readerTypes = classDef.methods.filter { method ->
            method.returnType == "Ljava/lang/String;" && method.parameterTypes.isNotEmpty() && loadsString(method, OPTION_READER_MARKER)
        }.mapTo(HashSet()) { it.parameterTypes[0].toString() }
        classDef.methods.filter { method ->
            val parameters = method.parameterTypes.map { it.toString() }
            method.returnType == "Z" && method.implementation != null &&
                parameters.size == 3 && parameters[0] in readerTypes && parameters[1] == "J" && parameters[2] == "Z"
        }
    }
    // 458 holds the marker in a second reader too, one wrapped around the first: it looks the
    // specifier's slot up for an older stored table and hands the read on, so every read still ends
    // in the first.
    val read = (reads.singleOrNull() ?: reads.filterNot { it.handsItsReadOn() }.singleOrNull()) ?: run {
        patchLog.warning("$PATCH: found ${reads.size} boolean option reads by \"$OPTION_READER_MARKER\", so Instagram's HDR options keep their values.")
        return null
    }
    val shape = read.parameterTypes.map { it.toString() }
    val method = mutableClassDefBy(read.definingClass).methods.first { it.name == read.name && it.parameterTypes.map { type -> type.toString() } == shape }
    val specifier = method.parameterRegisterNumber(1)
    if (method.localRegisterCount() < 2 || 0 in method.jumpTargets() || specifier + 1 > 15) {
        patchLog.warning("$PATCH: ${method.definingClass}->${method.name} can't take the option hook, so Instagram's HDR options keep their values.")
        return null
    }
    method.addInstructionsWithLabels(
        0,
        """
            const-wide v0, ${heldOptions(indexes)}L
            invoke-static { v$specifier, v${specifier + 1}, v0, v1 }, $OPTION_OFF
            move-result v0
            if-eqz v0, :instagram
            const/4 v0, 0x0
            return v0
        """,
        ExternalLabel("instagram", method.getInstruction(0)),
    )
    return method
}

/**
 * Whether this read is a wrapping reader's: it calls a read of its own name and shape on another
 * type, the reader it wraps.
 */
private fun Method.handsItsReadOn(): Boolean {
    val shape = parameterTypes.map { it.toString() }
    return readOnly().implementation?.instructions?.any { instruction ->
        val called = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        called != null && called.definingClass != definingClass && called.name == name && called.returnType == returnType &&
            called.parameterTypes.map { it.toString() } == shape
    } == true
}

/**
 * Instagram's AV1 decoder settings, which keep their name for the decoder's native code. Their
 * enhancement mode can turn an ordinary reel into synthetic HDR (#85).
 */
internal const val DAV1D_SETTING = "Lexoplayer2/av1/src/Dav1dMediaCodecAdapterSetting;"

/** The HdrBoost method each write of that enhancement mode goes through first. */
internal const val ENHANCEMENT_MODE = "$HDR_BOOST->enhancementMode(I)I"

/** Whether this instruction writes [DAV1D_SETTING]'s enhancement mode. */
internal fun Instruction.writesEnhancementMode(): Boolean {
    if (opcode != Opcode.IPUT) return false
    val field = (this as? ReferenceInstruction)?.reference as? FieldReference ?: return false
    return field.definingClass == DAV1D_SETTING && field.name == "enhancementMode" && field.type == "I"
}

/**
 * Hands every write of the AV1 decoder settings' enhancement mode to HdrBoost first, on the register
 * written, so a synthetic HDR mode (inverse tone mapping on the GPU or the CPU) reads as none while
 * the switch is on (#85). Phones that decode AV1 in software light ordinary reels that way whatever
 * the screen reports. The field is final and the constructor writes it once, so the decoder, its
 * headroom controller and the native side all see the held mode. An iput's value register is always
 * one of v0 to v15, so the call and its move-result fit it. Answers how many writes it sent, and 0
 * when the class or the write is missing, which leaves the rest of the patch working and says so in
 * the log.
 */
internal fun BytecodePatchContext.holdSyntheticHdrOff(): Int {
    if (classDefByOrNull(DAV1D_SETTING) == null) {
        patchLog.warning("$PATCH: found no $DAV1D_SETTING, so the AV1 decoder keeps its synthetic HDR.")
        return 0
    }
    var sent = 0
    for (method in mutableClassDefBy(DAV1D_SETTING).methods) {
        val sites = method.implementation?.instructions?.withIndex()?.filter { it.value.writesEnhancementMode() }?.map { it.index }.orEmpty()
        for (index in sites.asReversed()) {
            val register = method.getInstruction<TwoRegisterInstruction>(index).registerA
            method.addInstructionsAtControlFlowLabel(
                index,
                """
                    invoke-static { v$register }, $ENHANCEMENT_MODE
                    move-result v$register
                """,
            )
            sent++
        }
    }
    if (sent == 0) patchLog.warning("$PATCH: nothing writes $DAV1D_SETTING's enhancement mode, so the AV1 decoder keeps its synthetic HDR.")
    return sent
}

/** The HDR call this instruction makes, or null. */
internal fun Instruction.hdrCall(): HdrCall? {
    if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_VIRTUAL_RANGE) return null
    val call = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return null
    val shape = call.parameterTypes.joinToString("", "(", ")") + call.returnType
    return HDR_CALLS.firstOrNull { it.definingClass == call.definingClass && it.name == call.name && it.shape == shape }
}

/**
 * The types of the classes holding [RECORDING_HDR_MARKER] that check the screen's HDR support. Their
 * screen checks decide what the camera offers to record, so they stay Instagram's.
 */
internal fun BytecodePatchContext.recordingHelpers(): Set<String> =
    classesLoadingString(RECORDING_HDR_MARKER).filter { classDef -> classDef.makes { it.screenCheck } }.mapTo(HashSet()) { it.type }

/**
 * Sends every HDR call in Instagram's code to HdrBoost, on the same registers in the same order, the
 * receiver first, so nothing after a call moves. Answers how many of each it sent. Fails before
 * changing anything when Instagram asks for headroom nowhere, since then the switch couldn't hold a
 * boost back. The extension's own calls are the real ones the stand-ins make, so they stay. So do
 * the HDR recording helper's screen checks, and when that helper can't be found every screen check
 * stays, so the camera never loses its HDR recording to a guess.
 */
internal fun BytecodePatchContext.holdBackHdrBoosts(): Map<HdrCall, Int> {
    val found = HDR_CALLS.flatMap { classesCalling(it.definingClass, it.name) }.distinctBy { it.type }
    val recording = recordingHelpers()
    if (recording.isEmpty() && found.any { classDef -> classDef.makes { it.screenCheck } }) {
        patchLog.warning(
            "$PATCH: found no HDR recording helper (\"$RECORDING_HDR_MARKER\"), so Instagram's checks of the screen's HDR " +
                "support keep their answers.",
        )
    }
    fun sends(type: String, call: HdrCall) = !call.screenCheck || (recording.isNotEmpty() && type !in recording)
    val counts = HDR_CALLS.associateWith { call ->
        found.filter { sends(it.type, call) }.sumOf { classDef ->
            classDef.methods.sumOf { method -> method.implementation?.instructions?.count { it.hdrCall() == call } ?: 0 }
        }
    }
    if (counts.filterKeys { it.name == "setDesiredHdrHeadroom" }.values.sum() == 0) {
        throw PatchException("$PATCH: Instagram never asks Android for HDR headroom")
    }
    for (classDef in found) {
        for (method in mutableClassDefBy(classDef.type).methods) {
            val sites = method.implementation?.instructions?.withIndex()?.mapNotNull { (index, instruction) ->
                instruction.hdrCall()?.takeIf { sends(classDef.type, it) }?.let { index to it }
            }.orEmpty()
            sites.asReversed().forEach { (index, call) -> method.sendToStandIn(index, call.standInMethod) }
        }
    }
    return counts
}

private fun ClassDef.makes(kind: (HdrCall) -> Boolean) =
    methods.any { method -> method.implementation?.instructions?.any { instruction -> instruction.hdrCall()?.let(kind) == true } == true }
