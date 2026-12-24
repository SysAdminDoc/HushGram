/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.seekbar

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCallingInto
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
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

internal const val STORY_SCRUBBER_COMPARED = "$STORY_SCRUBBER->reelCompared(I)V"
internal const val STORY_SCRUBBER_KEEP = "$STORY_SCRUBBER->keepShown()Z"

/** The pager the scrubber's thumbnails sit in, a class Redex keeps the name of. */
internal const val REBOUND_VIEW_PAGER = "Lcom/instagram/common/ui/widget/reboundviewpager/ReboundViewPager;"
private const val OBJECT_EQUALS = "Ljava/lang/Object;->equals(Ljava/lang/Object;)Z"
private const val REQUIRE_VIEW = "Landroid/view/View;->requireViewById(I)Landroid/view/View;"
private const val SCRUBBER_VIEW = "Landroid/view/View;"

/** The scrubber's binder, by class and name, with the index of its reel comparison's answer and of its hide. */
internal class StoryScrubberBinder(val type: String, val name: String, val compared: Int, val hide: Int)

/**
 * The story viewer scrubber's binder (#1000): the one instance (Object)V method of a class calling into
 * [REBOUND_VIEW_PAGER] that inflates the scrubber's stub (requireViewById, or the helper other builds
 * moved it into), compares the story's reel with
 * the one it last bound once (Object.equals), moves its pager to an item ((IF)V, and (I)V after building
 * its list) and, at the end of the path that builds the list again, snaps the scrubber's fade spring to 0
 * (a no-argument call on a field it reads right there) before returning. 0W3s.A0B on 460's 386614099.
 *
 * Instagram builds the list again when the reel isn't the one it last bound, or when its thumbnails don't
 * add up to the reel's items, which happens for a story opened from a profile before its items have all
 * loaded. Each bind on that path hides the scrubber, so it closed at every move through that reel.
 * Answers null, with a warning, when the binder can't be read: Scrub through stories then goes in
 * without it, and the scrubber closes there as Instagram has it.
 */
internal fun BytecodePatchContext.findStoryScrubberBinder(): StoryScrubberBinder? =
    try {
        val found = classesCallingInto(REBOUND_VIEW_PAGER).flatMap { owner ->
            owner.methods.mapNotNull { method -> method.scrubberBinder()?.let { (compared, hide) ->
                StoryScrubberBinder(owner.type, method.name, compared, hide)
            } }
        }
        found.singleOrNull() ?: refuseScrubber("expected one story scrubber binder, found ${found.size}")
    } catch (refusal: PatchException) {
        patchLog.warning("${refusal.message}. Scrub through stories goes in without keeping the scrubber open through a reel's items.")
        null
    }

/**
 * Whether this is the scrubber's binder, with the index right after its reel comparison's move-result
 * and the index of the field read its hide starts with. Null for any other method.
 */
private fun Method.scrubberBinder(): Pair<Int, Int>? {
    if (AccessFlags.STATIC.isSet(accessFlags) || returnType != "V" || scrubberParameters() != listOf("Ljava/lang/Object;")) return null
    val code = scrubberCode()
    val calls = code.map { it.scrubberMethod() }
    if (code.indices.none { code[it].looksUpView(calls[it]) }) return null
    fun pager(parameters: List<String>) = code.indices.filter { at ->
        val called = calls[at]
        code[at].opcode == Opcode.INVOKE_VIRTUAL && called != null && called.definingClass == REBOUND_VIEW_PAGER &&
            called.returnType == "V" && called.parameterTypes.map(Any::toString) == parameters
    }
    if (pager(listOf("I", "F")).isEmpty()) return null
    val moved = pager(listOf("I")).lastOrNull() ?: return null
    val equals = code.indices.filter { calls[it]?.toString() == OBJECT_EQUALS }
    val compare = equals.singleOrNull() ?: return null
    if (code.getOrNull(compare + 1)?.opcode != Opcode.MOVE_RESULT) return null
    val read = moved + 1
    val hide = code.getOrNull(read + 1)
    if (code.getOrNull(read)?.opcode != Opcode.IGET_OBJECT || hide?.opcode != Opcode.INVOKE_VIRTUAL ||
        code.getOrNull(read + 2)?.opcode != Opcode.RETURN_VOID) return null
    val spring = (code[read] as TwoRegisterInstruction).registerA
    val stop = calls[read + 1]!!
    if (stop.returnType != "V" || stop.parameterTypes.isNotEmpty() || (hide as? FiveRegisterInstruction)?.registerC != spring) return null
    val targets = jumpTargets()
    if (compare + 2 in targets || read in targets) return null
    return compare + 2 to read
}

/**
 * Whether this call looks a view up by id: requireViewById itself, as arm64 has it, or the static
 * (View, int) View helper Redex moved it into on armeabi-v7a (00Wp.A02) and x86 (00Ve.A02).
 */
private fun Instruction.looksUpView(called: MethodReference?): Boolean =
    called != null && (called.toString() == REQUIRE_VIEW || opcode == Opcode.INVOKE_STATIC && called.returnType == SCRUBBER_VIEW &&
        called.parameterTypes.map(Any::toString) == listOf(SCRUBBER_VIEW, "I"))

/**
 * Tells StoryScrubber whether the binder's reel is the one it last bound, right after the comparison,
 * and before the hide asks it whether the scrubber stays open: yes skips the hide to the return.
 */
internal fun BytecodePatchContext.hookStoryScrubberBinder(binder: StoryScrubberBinder) {
    val method = mutableClassDefBy(binder.type).methods.single { it.name == binder.name && it.scrubberBinder() != null }
    val (compared, read) = method.scrubberBinder()!!
    if (compared != binder.compared || read != binder.hide) refuseScrubber("the story scrubber binder moved since it was found")
    val code = method.scrubberCode()
    val answer = (code[compared - 1] as OneRegisterInstruction).registerA
    val spring = (code[read] as TwoRegisterInstruction).registerA
    // The later site first, so the earlier index still holds.
    method.addInstructionsWithLabels(
        read,
        """
            invoke-static {}, $STORY_SCRUBBER_KEEP
            move-result v$spring
            if-nez v$spring, :kept
        """,
        ExternalLabel("kept", method.getInstruction(read + 2)),
    )
    method.addInstructions(compared, "invoke-static/range { v$answer .. v$answer }, $STORY_SCRUBBER_COMPARED")
}

private fun refuseScrubber(detail: String): Nothing = throw PatchException("$SCRUBBER_PATCH: Scrub through stories: $detail")

private fun Method.scrubberParameters(): List<String> = parameterTypes.map(Any::toString)

private fun Method.scrubberShape(): String = "(${scrubberParameters().joinToString("")})$returnType"

private fun Method.scrubberCode(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Instruction.scrubberMethod(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
