/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.emojirow

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val COMMENT_EMOJI_ROW_STATUS = "commentEmojiRow"

private const val PATCH = "Hide the comment emoji row"

internal const val HIDES_EMOJI_ROW = "$EXTENSION_PACKAGE/feed/CommentEmojiRow;->hidesRow(I)Z"

/**
 * Parts the comment sheet draws above its box, by the keys Instagram gives them. Only the
 * component that lays out that area (`LX/0Fas.A0o` on 451's 385713073) loads both.
 */
internal const val REPLYING_TO_BAR = "replying_to_bar"
internal const val GROUP_MENTION_BANNER = "group_mention_banner"

private const val IS_EMPTY = "Ljava/util/List;->isEmpty()Z"
private const val LIST = "Ljava/util/List;"

/** How far past the emoji check the strip may be made and handed its emoji. */
private const val STRIP_REACH = 24

/** The above-composer component's method, the check's answer register and the branch that skips the strip. */
internal class EmojiStripSite(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val returnType: String,
    val branch: Int,
    val answer: Int,
)

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * Finds where the comment sheet decides to draw its strip of quick emoji: the one method loading
 * both [REPLYING_TO_BAR] and [GROUP_MENTION_BANNER], and in it the one List.isEmpty whose answer an
 * if-nez reads to skip the strip, with that same list then handed to a new component's List field
 * or constructor (the strip, `LX/0Exx` on 385713073) within [STRIP_REACH] instructions. Nothing may jump to the
 * branch, since the hook goes right in front of it. Fails before anything changes when any of that
 * isn't so.
 */
internal fun BytecodePatchContext.findEmojiStrip(): EmojiStripSite {
    val methods = classesLoadingString(REPLYING_TO_BAR).flatMap { classDef ->
        classDef.methods.filter { method ->
            val code = method.implementation?.instructions?.toList().orEmpty()
            val loaded = code.indices.mapNotNull { stringLoadedAt(code, it) }.toSet()
            REPLYING_TO_BAR in loaded && GROUP_MENTION_BANNER in loaded
        }
    }
    val method = methods.singleOrNull()
        ?: refuse("expected one method loading \"$REPLYING_TO_BAR\" and \"$GROUP_MENTION_BANNER\", found ${methods.size}")
    val where = "${method.definingClass}->${method.name}"
    val code = method.implementation!!.instructions.toList()

    val checks = code.indices.filter { at ->
        val answer = code.getOrNull(at + 1)
        val branch = code.getOrNull(at + 2)
        code[at].methodText() == IS_EMPTY &&
            answer is OneRegisterInstruction && answer.opcode == Opcode.MOVE_RESULT &&
            branch is OneRegisterInstruction && branch.opcode == Opcode.IF_NEZ && branch.registerA == answer.registerA
    }.filter { at -> code.handsListToNewComponent(at + 3, code[at].listRegister()) }
    val check = checks.singleOrNull()
        ?: refuse("expected one emoji check in $where handing its list to the strip, found ${checks.size}")
    val branch = check + 2
    if (branch in method.jumpTargets()) refuse("$where jumps to its emoji check's branch")
    return EmojiStripSite(
        method.definingClass, method.name, method.parameterTypes.map(CharSequence::toString), method.returnType,
        branch, (code[check + 1] as OneRegisterInstruction).registerA,
    )
}

/** [findEmojiStrip], or null with a warning in the patch log when the build isn't one it can read. */
internal fun BytecodePatchContext.findEmojiStripOrWarn(): EmojiStripSite? = try {
    findEmojiStrip()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PATCH goes in without taking the strip out of the comment sheet.")
    null
}

/**
 * The List field the component's emoji check in [component] reads its emoji from: the last write to
 * the checked register before the check has to be that field's read.
 */
internal fun BytecodePatchContext.emojiListField(component: EmojiStripSite): FieldReference {
    val method = classDefBy(component.type).methods.single {
        it.name == component.name && it.returnType == component.returnType && it.parameterTypes.map(CharSequence::toString) == component.parameters
    }
    val code = method.implementation!!.instructions.toList()
    val check = component.branch - 2
    val list = code[check].listRegister() ?: refuse("${component.type}->${component.name} checks no one list for emoji")
    val source = (check - 1 downTo 0).map { code[it] }
        .firstOrNull { it.opcode.setsRegister() && (it as? OneRegisterInstruction)?.registerA == list }
    val field = (source?.takeIf { it.opcode == Opcode.IGET_OBJECT } as? ReferenceInstruction)?.reference as? FieldReference
    if (field == null || field.type != LIST) refuse("${component.type}->${component.name} doesn't read its emoji from a List field")
    return field
}

/**
 * Finds the composable strip (#850). 457 can draw the area above the box with Compose instead, from
 * the same emoji list, and a sheet drawn that way kept its strip. A static method reading the list
 * field the component's check reads ([emojiListField]) hands the list on to a composable that checks
 * it the same way: List.isEmpty, its answer, an if-nez past the strip, and the list then handed to
 * the strip's own static call within [STRIP_REACH]. The if-nez lands on that composable's own group
 * for no strip, so a yes from the hook leaves Compose's groups as Instagram builds them with no
 * emoji. Exactly one such check, in the readers or the static methods they call, and nothing may
 * jump to its branch. Fails before anything changes.
 */
internal fun BytecodePatchContext.findComposedEmojiStrip(component: EmojiStripSite): EmojiStripSite {
    val field = emojiListField(component)
    val readers = classesAccessing(field.definingClass, field.name, Opcode.IGET_OBJECT)
        .filter { it.type != component.type && it.type != field.definingClass }
        .flatMap { it.methods }
        .filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.implementation?.instructions?.any {
                it.opcode == Opcode.IGET_OBJECT && ((it as ReferenceInstruction).reference as FieldReference).let { read ->
                    read.definingClass == field.definingClass && read.name == field.name && read.type == field.type
                }
            } == true
        }
    val callees = readers.flatMap { reader ->
        reader.implementation!!.instructions.mapNotNull { step ->
            val call = step.takeIf { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE }
                ?.let { (it as ReferenceInstruction).reference as? MethodReference } ?: return@mapNotNull null
            classDefByOrNull(call.definingClass)?.methods?.singleOrNull {
                it.name == call.name && it.returnType == call.returnType &&
                    it.parameterTypes.map(CharSequence::toString) == call.parameterTypes.map(CharSequence::toString)
            }
        }
    }
    val sites = (readers + callees).distinctBy { "${it.definingClass}->${it.name}${it.parameterTypes}${it.returnType}" }.flatMap { method ->
        val code = method.implementation?.instructions?.toList().orEmpty()
        code.indices.filter { at ->
            val answer = code.getOrNull(at + 1)
            val branch = code.getOrNull(at + 2)
            code[at].methodText() == IS_EMPTY &&
                answer is OneRegisterInstruction && answer.opcode == Opcode.MOVE_RESULT &&
                branch is OneRegisterInstruction && branch.opcode == Opcode.IF_NEZ && branch.registerA == answer.registerA &&
                code.handsListToStaticCall(at + 3, code[at].listRegister())
        }.map { method to it }
    }
    val (method, check) = sites.singleOrNull()
        ?: refuse("expected one composable emoji check reading $field, found ${sites.size}")
    val branch = check + 2
    val where = "${method.definingClass}->${method.name}"
    if (branch in method.jumpTargets()) refuse("$where jumps to its emoji check's branch")
    val code = method.implementation!!.instructions.toList()
    return EmojiStripSite(
        method.definingClass, method.name, method.parameterTypes.map(CharSequence::toString), method.returnType,
        branch, (code[check + 1] as OneRegisterInstruction).registerA,
    )
}

/** [findComposedEmojiStrip], or null with a warning, so the component's strip still goes. */
internal fun BytecodePatchContext.findComposedEmojiStripOrWarn(component: EmojiStripSite): EmojiStripSite? = try {
    findComposedEmojiStrip(component)
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PATCH goes in leaving the strip a Compose comment sheet draws.")
    null
}

/**
 * Hands the emoji check's answer to [HIDES_EMOJI_ROW] right before its branch, so a yes takes
 * Instagram's own way past the strip, the one it takes when there are no emoji. The "Replying to"
 * bar, the group mention banner and the box are other parts and stay.
 */
internal fun BytecodePatchContext.hideEmojiStrip(site: EmojiStripSite) {
    val method = mutableClassDefBy(site.type).methods.single {
        it.name == site.name && it.returnType == site.returnType && it.parameterTypes.map(CharSequence::toString) == site.parameters
    }
    val code = method.implementation!!.instructions.toList()
    val branch = code.getOrNull(site.branch)
    if (branch?.opcode != Opcode.IF_NEZ || (branch as OneRegisterInstruction).registerA != site.answer ||
        code[site.branch - 2].methodText() != IS_EMPTY
    ) {
        refuse("${site.type}->${site.name} changed before its emoji check could be hooked")
    }
    method.addInstructions(
        site.branch,
        """
            invoke-static/range { v${site.answer} .. v${site.answer} }, $HIDES_EMOJI_ROW
            move-result v${site.answer}
        """,
    )
}

/**
 * Takes the row of quick emoji off above the comment box (#248). See CommentEmojiRow in the extension.
 *
 * On 451 the comment sheet draws the strip as part of the area above its box, and the hook answers
 * its emoji check as empty while the switch is on, so the strip isn't drawn at all and nothing is
 * left for a gap. 457 can draw that area with Compose instead, from the same list, and the same
 * check there is answered too (#850). The older picker some sheets inflate from a ViewStub is kept gone by the
 * extension's view hider, started by the application-start hook the settings patch already writes.
 * In the default selection with its switch off.
 */
@Suppress("unused")
val hideCommentEmojiRowPatch = bytecodePatch(
    name = "Hide the comment emoji row",
    description = "Takes the row of quick emoji off above the comment box. The box itself stays. Starts off. " +
        "Turn it on in HushGram settings > Comments.",
) {
    category("Comments")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(COMMENT_EMOJI_ROW_STATUS)
        // Both are found before either changes, since the composable's find reads the component's check.
        val component = findEmojiStripOrWarn()
        val composed = component?.let { findComposedEmojiStripOrWarn(it) }
        component?.let { hideEmojiStrip(it) }
        composed?.let { hideEmojiStrip(it) }
        enableStatus(COMMENT_EMOJI_ROW_STATUS)
    }
}

/**
 * Whether the list in [register] goes, as is or through a move, to a static void call within
 * [STRIP_REACH] of [from] before anything else overwrites it: the composable strip taking its emoji.
 */
private fun List<Instruction>.handsListToStaticCall(from: Int, register: Int?): Boolean {
    if (register == null) return false
    val lists = mutableSetOf(register)
    for (at in from until minOf(size, from + STRIP_REACH)) {
        val step = this[at]
        if (step.opcode == Opcode.INVOKE_STATIC || step.opcode == Opcode.INVOKE_STATIC_RANGE) {
            val called = (step as ReferenceInstruction).reference as? MethodReference
            if (called?.returnType == "V" && step.registers().any { it in lists }) return true
        }
        if (step.opcode == Opcode.MOVE_OBJECT || step.opcode == Opcode.MOVE_OBJECT_FROM16 || step.opcode == Opcode.MOVE_OBJECT_16) {
            val (to, source) = (step as TwoRegisterInstruction).registerA to step.registerB
            if (source in lists) lists += to else lists -= to
        } else if (step.opcode.setsRegister()) {
            (step as? OneRegisterInstruction)?.registerA?.let { lists -= it }
        }
        if (lists.isEmpty()) return false
    }
    return false
}

/** The registers an invoke hands its callee. */
private fun Instruction.registers(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}

/** Whether, from [from], a new instance is made and [register] written into one of its List fields within [STRIP_REACH]. */
/**
 * Whether a component made within [STRIP_REACH] of [from] gets the list in [register]: written to
 * one of its List fields (the constructor inlined, as on 451), or passed to its constructor as a
 * List argument (454's 386014704 copies both into a range first).
 */
private fun List<Instruction>.handsListToNewComponent(from: Int, register: Int?): Boolean {
    if (register == null) return false
    val end = minOf(size, from + STRIP_REACH)
    val made = (from until end).filter { this[it].opcode == Opcode.NEW_INSTANCE }
    return made.any { at ->
        val components = mutableSetOf((this[at] as OneRegisterInstruction).registerA)
        val lists = mutableSetOf(register)
        (at + 1 until end).any {
            val step = this[it]
            val field = (step as? ReferenceInstruction)?.reference as? FieldReference
            if (step.opcode == Opcode.MOVE_OBJECT || step.opcode == Opcode.MOVE_OBJECT_FROM16 || step.opcode == Opcode.MOVE_OBJECT_16) {
                val (to, source) = (step as TwoRegisterInstruction).registerA to step.registerB
                components.remove(to)
                lists.remove(to)
                if (source in components) components += to
                if (source in lists) lists += to
                false
            } else if (step.opcode == Opcode.IPUT_OBJECT) {
                field?.type == LIST && (step as TwoRegisterInstruction).registerA in lists && step.registerB in components
            } else {
                step.constructsWith(components, lists)
            }
        }
    }
}

/** Whether this is a constructor call on one of [components] taking one of [lists] for a List parameter. */
private fun Instruction.constructsWith(components: Set<Int>, lists: Set<Int>): Boolean {
    if (opcode != Opcode.INVOKE_DIRECT && opcode != Opcode.INVOKE_DIRECT_RANGE) return false
    val called = (this as ReferenceInstruction).reference as? MethodReference ?: return false
    if (called.name != "<init>") return false
    val registers = when (this) {
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        else -> return false
    }
    if (registers.firstOrNull() !in components) return false
    var slot = 1
    for (type in called.parameterTypes.map(CharSequence::toString)) {
        if (type == LIST && registers.getOrNull(slot) in lists) return true
        slot += if (type == "J" || type == "D") 2 else 1
    }
    return false
}

/** The one register an invoke-interface or invoke-virtual on a list reads, or null. */
private fun Instruction.listRegister(): Int? = when (this) {
    is FiveRegisterInstruction -> registerC.takeIf { registerCount == 1 }
    is RegisterRangeInstruction -> startRegister.takeIf { registerCount == 1 }
    else -> null
}

private fun Instruction?.methodText(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.toString()
