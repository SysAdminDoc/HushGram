/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.media.background

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.feed.headerline.branchesOnto
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.methodsCalling
import app.morphe.patches.instagram.reels.partnership.fillStub
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

internal const val PIP_WINDOW_WIDTHS = "$EXTENSION_PACKAGE/media/PipWindowWidths;"

private const val WINDOW_SIZES = "Ljava/util/WeakHashMap;"

/**
 * Instagram's map of the screen's width as read from the window, keyed by the app's Configuration:
 * the one static WeakHashMap a static (Context)int method reads and fills from a static
 * (Context)Size method of the same class, which reads the window's current metrics. Fails naming
 * [patch] before anything changes when that isn't found exactly once.
 */
internal fun BytecodePatchContext.findWindowWidths(patch: String): FieldReference {
    val sizes = methodsCalling("Landroid/view/WindowManager;", "getCurrentWindowMetrics").filter { it.readsWindowSize() }
    val maps = sizes.flatMap { size ->
        val owner = classDefByOrNull(size.definingClass) ?: return@flatMap emptyList()
        owner.methods.filter { it.isWidthOf(size) }.flatMap { reader -> reader.mapsRead() }
    }.distinctBy { "$it" }
    return maps.singleOrNull()
        ?: throw PatchException("$patch: expected one map of the window's width, found ${maps.size}")
}

/** A static (Context)Size method that reads the window's current metrics. */
private fun Method.readsWindowSize(): Boolean =
    AccessFlags.STATIC.isSet(accessFlags) && returnType == "Landroid/util/Size;" &&
        parameterTypes.map(Any::toString) == listOf("Landroid/content/Context;")

/** A static (Context)int method of [size]'s class that calls [size]. */
private fun Method.isWidthOf(size: Method): Boolean {
    if (!AccessFlags.STATIC.isSet(accessFlags) || returnType != "I") return false
    if (parameterTypes.map(Any::toString) != listOf("Landroid/content/Context;")) return false
    return implementation?.instructions?.any { instruction ->
        val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        call != null && call.definingClass == size.definingClass && call.name == size.name &&
            call.returnType == size.returnType && call.parameterTypes.map(Any::toString) == listOf("Landroid/content/Context;")
    } == true
}

/** The static WeakHashMap fields of its own class the method reads. */
private fun Method.mapsRead(): List<FieldReference> =
    implementation?.instructions?.mapNotNull { instruction ->
        if (instruction.opcode != Opcode.SGET_OBJECT) return@mapNotNull null
        val field = (instruction as ReferenceInstruction).reference as FieldReference
        field.takeIf { it.type == WINDOW_SIZES && it.definingClass == definingClass }
    }?.toList() ?: emptyList()

/**
 * Fills the extension's forget stub, which empties Instagram's map of the window's width [map], so
 * the next read takes the width the window has after picture in picture (#909).
 */
internal fun BytecodePatchContext.forgetWindowWidths(map: FieldReference) {
    fillStub(
        PIP_WINDOW_WIDTHS, "forget", "V", 1,
        """
            sget-object v0, $map
            if-eqz v0, :none
            invoke-virtual { v0 }, $WINDOW_SIZES->clear()V
            :none
            return-void
        """,
        parameters = emptyList(),
    )
}

private const val CONTEXT = "Landroid/content/Context;"

/** The kind of caption builder only the maker of the feed's caption builders names. */
internal const val CAPTION_KIND = "feed_comment_with_like_and_indent"

/**
 * The feed's caption builders, which break a caption's text at the width they were made at, and
 * each account's holder of them. [builders] is their class, made at a width by its static
 * (Context, builders, int) method loading [CAPTION_KIND]. [holder] is the class whose constructor
 * [made] makes them and stores them in its field [field]; [remake] is its public (Context) method
 * that empties the text the holder laid out, through a private () method of its own, then makes
 * the builders again at the width it reads for the Context without comparing it with theirs
 * (`LX/02oK;->A0N` on 386314341, which on a phone only runs as the main screen is created).
 */
internal class CaptionBuilders(
    val builders: String,
    val holder: String,
    val made: Method,
    val field: FieldReference,
    val remake: MethodReference,
)

/**
 * Finds the feed's caption builders and their holder (#909). Fails naming [patch] before anything
 * changes when any part isn't found exactly once, isn't public where the extension calls it, or
 * when the constructor stores the builders where a branch lands or before the holder is made.
 */
internal fun BytecodePatchContext.findCaptionBuilders(patch: String): CaptionBuilders {
    val refills = classesLoadingString(CAPTION_KIND).flatMap { it.methods }.filter { it.makesBuilders() && loadsString(it, CAPTION_KIND) }
    val refill = refills.singleOrNull()
        ?: throw PatchException("$patch: expected one maker of the feed's caption builders, found ${refills.size}")
    val builders = refill.definingClass
    val callers = methodsCalling(builders, refill.name).filter { it.calls(refill) }
    val constructors = callers.filter { it.name == "<init>" }
    val made = constructors.singleOrNull()
        ?: throw PatchException("$patch: expected one holder making the caption builders as it's made, found ${constructors.size}")
    val holder = made.definingClass
    val remakes = callers.filter { it.definingClass == holder && it.remakes(builders) }
    val remake = remakes.singleOrNull()
        ?: throw PatchException("$patch: expected one way to make $holder's caption builders again, found ${remakes.size}")
    val holderClass = classDefBy(holder)
    if (!AccessFlags.PUBLIC.isSet(holderClass.accessFlags) || !AccessFlags.PUBLIC.isSet(remake.accessFlags)) {
        throw PatchException("$patch: $holder or its ${remake.name} isn't public")
    }
    val code = made.implementation!!.instructions.toList()
    val stores = code.indices.filter { code[it].storesBuilders(holder, builders) }
    val store = stores.singleOrNull()
        ?: throw PatchException("$patch: expected $holder's constructor to store the caption builders once, found ${stores.size}")
    val self = (code[store] as TwoRegisterInstruction).registerB
    val superMade = code.subList(0, store).any { instruction ->
        val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        call?.name == "<init>" && call.definingClass == holderClass.superclass && instruction.registersUsed().firstOrNull() == self
    }
    if (!superMade || store + 1 >= code.size || branchesOnto(code, store + 1).isNotEmpty()) {
        throw PatchException("$patch: $holder's constructor stores the caption builders where the hook can't follow")
    }
    return CaptionBuilders(builders, holder, made, (code[store] as ReferenceInstruction).reference as FieldReference, remake.reference())
}

/** A static (Context, its own class, int) void method. */
private fun Method.makesBuilders(): Boolean =
    AccessFlags.STATIC.isSet(accessFlags) && returnType == "V" &&
        parameterTypes.map(Any::toString) == listOf(CONTEXT, definingClass, "I")

/** Whether this method calls [method]. */
private fun Method.calls(method: Method): Boolean = implementation?.instructions?.any { instruction ->
    val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference
    call != null && call.definingClass == method.definingClass && call.name == method.name &&
        call.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
} == true

/**
 * A public instance (Context)V method calling a private ()V method of its own class and reading no
 * int field of [builders]: Instagram's other way to make them again keeps their old width when the
 * new one differs, and reads it from their field to compare.
 */
private fun Method.remakes(builders: String): Boolean {
    if (AccessFlags.STATIC.isSet(accessFlags) || !AccessFlags.PUBLIC.isSet(accessFlags)) return false
    if (returnType != "V" || parameterTypes.map(Any::toString) != listOf(CONTEXT)) return false
    val code = implementation?.instructions?.toList() ?: return false
    val empties = code.any { instruction ->
        val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        instruction.opcode == Opcode.INVOKE_DIRECT && call?.definingClass == definingClass && call.name != "<init>" &&
            call.parameterTypes.isEmpty() && call.returnType == "V"
    }
    val compares = code.any { instruction ->
        val field = (instruction as? ReferenceInstruction)?.reference as? FieldReference
        instruction.opcode == Opcode.IGET && field?.definingClass == builders && field.type == "I"
    }
    return empties && !compares
}

/** An iput-object of a [builders] field of [holder]. */
private fun Instruction.storesBuilders(holder: String, builders: String): Boolean {
    if (opcode != Opcode.IPUT_OBJECT) return false
    val field = (this as ReferenceInstruction).reference as FieldReference
    return field.definingClass == holder && field.type == builders
}

/** The registers an invoke names, in order. */
private fun Instruction.registersUsed(): List<Int> = when (this) {
    is Instruction35c -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is Instruction3rc -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}

private fun Method.reference(): MethodReference = ImmutableMethodReference(definingClass, name, parameterTypes, returnType)

/**
 * Has [captions]'s holder hand itself to the extension right after its constructor stores the
 * caption builders, and fills the extension's remakeCaptions stub, which calls the holder's way to
 * empty its laid-out text and make the builders again at a Context's width (#909).
 */
internal fun BytecodePatchContext.keepCaptionBuilders(captions: CaptionBuilders) {
    val made = mutableClassDefBy(captions.holder).methods.single {
        it.name == "<init>" && it.parameterTypes.map(Any::toString) == captions.made.parameterTypes.map(Any::toString)
    }
    val code = made.implementation!!.instructions.toList()
    val store = code.indices.single { at ->
        code[at].opcode == Opcode.IPUT_OBJECT && "${(code[at] as ReferenceInstruction).reference}" == "${captions.field}"
    }
    val self = (code[store] as TwoRegisterInstruction).registerB
    made.addInstructions(store + 1, "invoke-static/range { v$self .. v$self }, $CAPTIONS_MADE")
    fillStub(
        PIP_WINDOW_WIDTHS, "remakeCaptions", "V", 2,
        """
            check-cast p0, ${captions.holder}
            invoke-virtual { p0, p1 }, ${captions.remake}
            return-void
        """,
        parameters = listOf("Ljava/lang/Object;", CONTEXT),
    )
}

internal const val CAPTIONS_MADE = "${PIP_WINDOW_WIDTHS}->captionsMade(Ljava/lang/Object;)V"
