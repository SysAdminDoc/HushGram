/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.seekbar

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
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
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val STORY_SCRUBBER = "$EXTENSION_PACKAGE/stories/StoryScrubber;"
internal const val STORY_SCRUBBER_HOOK = "$STORY_SCRUBBER->scrubber(I)Z"

/** The options the story viewer opens with, a class Redex keeps the name of. */
internal const val REEL_VIEWER_CONFIG = "Lcom/instagram/model/reels/ReelViewerConfig;"

/** The argument key the viewer's reader of its options loads, which picks that reader out. */
internal const val VIEWER_SOURCE_MODULE = "ReelViewerFragment.ARGUMENTS_KEY_EXTRA_SOURCE_MODULE"

private const val SCRUBBER_PATCH = "Seek bar on stories"
private const val SCRUBBER_BUNDLE = "Landroid/os/Bundle;"
private const val SCRUBBER_PARCEL = "Landroid/os/Parcel;"

/** The viewer options' scrubber flag, by name, and the parameters of each constructor that stores it. */
internal class StoryScrubberSite(val field: String, val constructors: List<List<String>>)

/**
 * Scrub through stories (#1000) rides on this patch. See StoryScrubber in the extension.
 *
 * Instagram's story viewer has a scrubber along the bottom of a story, the row highlights get for moving
 * between their items, and offers it when one boolean of its options, ReelViewerConfig, is set. The
 * highlight screens build their options with it set and the stories row without. The options' reader,
 * the one static (Bundle, ReelViewerConfig) method loading [VIEWER_SOURCE_MODULE] (07WP.A00 on 457's
 * 386314341), hands the flag to the viewer's state first of the booleans its one constructor call
 * takes, and the legacy binder (025p.A00) reads the same field before it binds the scrubber. That is
 * the field found here: the iget-boolean of a ReelViewerConfig field that last writes the register the
 * state's first boolean is passed in (A06 on 386314341).
 *
 * 460's reader (040s.A00 on 386614099) takes the Bundle alone and gets the options out of it itself, and
 * builds a bigger state, so it's told by its cast to ReelViewerConfig, and the flag is moved to the range
 * the state's constructor is called with. The options' booleans still go in the same order, the flag first.
 *
 * Every constructor of the options but the Parcel one stores the flag once, from a register nothing
 * else in it names (on 386314341 only the nine parameter one, from its last boolean). Right before
 * that store, the flag goes through StoryScrubber.scrubber, whose answer is stored instead. Rebuilt
 * from a Parcel, the options read back what was stored. Instagram's own checks on each story still
 * decide where the scrubber shows.
 */
internal fun BytecodePatchContext.findStoryScrubber(): StoryScrubberSite {
    val extension = classDefByOrNull(STORY_SCRUBBER) ?: refuseScrubber("the extension has no $STORY_SCRUBBER")
    extension.methods.singleOrNull {
        it.name == "scrubber" && AccessFlags.STATIC.isSet(it.accessFlags) && it.scrubberShape() == "(I)Z"
    } ?: refuseScrubber("$STORY_SCRUBBER has no static scrubber(I)Z")
    val config = classDefByOrNull(REEL_VIEWER_CONFIG) ?: refuseScrubber("this build has no $REEL_VIEWER_CONFIG")

    val readers = classesLoadingString(VIEWER_SOURCE_MODULE).flatMap { owner ->
        owner.methods.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType.startsWith("L") &&
                method.readsViewerOptions() && loadsString(method, VIEWER_SOURCE_MODULE)
        }
    }
    val reader = readers.singleOrNull()
        ?: refuseScrubber("expected one static (Bundle) reader of the ReelViewerConfig loading $VIEWER_SOURCE_MODULE, found ${readers.size}")
    val code = reader.scrubberCode()
    val builds = code.indices.filter { at ->
        val called = code[at].scrubberMethod()
        (code[at].opcode == Opcode.INVOKE_DIRECT || code[at].opcode == Opcode.INVOKE_DIRECT_RANGE) && called != null &&
            called.name == "<init>" && called.definingClass == reader.returnType &&
            called.parameterTypes.any { it.toString() == "Z" }
    }
    val build = builds.singleOrNull()
        ?: refuseScrubber("expected ${reader.definingClass}->${reader.name} to build its ${reader.returnType} once, found ${builds.size}")
    val called = code[build].scrubberMethod()!!
    val parameters = called.parameterTypes.map(Any::toString)
    val first = parameters.indexOf("Z")
    val register = code[build].scrubberRegisters()[1 + parameters.take(first).sumOf { if (it == "J" || it == "D") 2L else 1L }.toInt()]
    fun writerOf(register: Int, before: Int) = (before - 1 downTo 0).firstOrNull { at ->
        code[at].opcode.setsRegister() && (code[at] as? OneRegisterInstruction)?.registerA == register
    } ?: refuseScrubber("nothing in ${reader.definingClass}->${reader.name} writes v$register before its state is built")
    var writer = writerOf(register, build)
    if (code[writer].opcode == Opcode.MOVE || code[writer].opcode == Opcode.MOVE_FROM16 || code[writer].opcode == Opcode.MOVE_16) {
        writer = writerOf((code[writer] as TwoRegisterInstruction).registerB, writer)
    }
    val field = (code[writer] as? ReferenceInstruction)?.reference as? FieldReference
    if (code[writer].opcode != Opcode.IGET_BOOLEAN || field == null || field.definingClass != REEL_VIEWER_CONFIG) {
        refuseScrubber("the state's first boolean in ${reader.definingClass}->${reader.name} isn't read from a $REEL_VIEWER_CONFIG field")
    }

    val constructors = config.methods.filter { method ->
        method.name == "<init>" && method.implementation != null && SCRUBBER_PARCEL !in method.scrubberParameters() &&
            method.scrubberCode().any { it.storesScrubber(field.name) }
    }
    if (constructors.isEmpty()) refuseScrubber("no constructor of $REEL_VIEWER_CONFIG stores ${field.name}")
    constructors.forEach { it.scrubberStore(field.name) }
    return StoryScrubberSite(field.name, constructors.map { it.scrubberParameters() })
}

/** Whether this takes the viewer's Bundle and its options, or the Bundle alone and casts something to the options. */
private fun Method.readsViewerOptions(): Boolean = when (scrubberParameters()) {
    listOf(SCRUBBER_BUNDLE, REEL_VIEWER_CONFIG) -> true
    listOf(SCRUBBER_BUNDLE) -> scrubberCode().any {
        it.opcode == Opcode.CHECK_CAST && (it as ReferenceInstruction).reference.toString() == REEL_VIEWER_CONFIG
    }
    else -> false
}

/** Passes the flag through StoryScrubber.scrubber right before each constructor [findStoryScrubber] found stores it. */
internal fun BytecodePatchContext.hookStoryScrubber(site: StoryScrubberSite) {
    val config = mutableClassDefBy(REEL_VIEWER_CONFIG)
    for (parameters in site.constructors) {
        val constructor = config.methods.single { it.name == "<init>" && it.scrubberParameters() == parameters }
        val (at, value) = constructor.scrubberStore(site.field)
        constructor.addInstructionsAtControlFlowLabel(
            at,
            """
                invoke-static/range { v$value .. v$value }, $STORY_SCRUBBER_HOOK
                move-result v$value
            """,
        )
    }
}

/**
 * The index of this constructor's one store of [field] on `this` and the register it stores, refused
 * when it stores it more than once, when it already asks the extension, or when anything else in it
 * names that register, since the hook's answer replaces what the register holds.
 */
private fun Method.scrubberStore(field: String): Pair<Int, Int> {
    val code = scrubberCode()
    val where = "$definingClass-><init>${scrubberShape()}"
    if (code.any { it.scrubberMethod()?.definingClass == STORY_SCRUBBER }) refuseScrubber("$where already calls $STORY_SCRUBBER")
    val stores = code.indices.filter { code[it].storesScrubber(field) }
    val at = stores.singleOrNull() ?: refuseScrubber("expected $where to store $field once, found ${stores.size}")
    val store = code[at] as TwoRegisterInstruction
    if (store.registerB != localRegisterCount()) refuseScrubber("$where stores $field on something other than this")
    val value = store.registerA
    val others = code.indices.filter { it != at && value in code[it].scrubberRegisters() }
    if (others.isNotEmpty()) refuseScrubber("$where names v$value, the flag it stores, at ${others.joinToString()} too")
    return at to value
}

private fun Instruction.storesScrubber(field: String): Boolean {
    val reference = (this as? ReferenceInstruction)?.reference as? FieldReference ?: return false
    return opcode == Opcode.IPUT_BOOLEAN && reference.definingClass == REEL_VIEWER_CONFIG && reference.name == field &&
        reference.type == "Z"
}

/** Every register an instruction names, in order. */
private fun Instruction.scrubberRegisters(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is ThreeRegisterInstruction -> listOf(registerA, registerB, registerC)
    is TwoRegisterInstruction -> listOf(registerA, registerB)
    is OneRegisterInstruction -> listOf(registerA)
    else -> emptyList()
}

private fun refuseScrubber(detail: String): Nothing = throw PatchException("$SCRUBBER_PATCH: Scrub through stories: $detail")

private fun Method.scrubberParameters(): List<String> = parameterTypes.map(Any::toString)

private fun Method.scrubberShape(): String = "(${scrubberParameters().joinToString("")})$returnType"

private fun Method.scrubberCode(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Instruction.scrubberMethod(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
