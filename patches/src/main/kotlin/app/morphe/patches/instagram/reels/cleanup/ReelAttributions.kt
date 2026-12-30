/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.classesLoading
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.classesTouching
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.util.ControlFlow
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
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
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

internal const val HIDE_ATTRIBUTION = "$DECLUTTER->hideAttribution(Ljava/lang/Object;)Z"
internal const val LEAVE_OUT_PROMOTED_ATTRIBUTIONS = "$DECLUTTER->leaveOutPromotedAttributions(Ljava/lang/Object;)V"
internal const val SHOW_COMMENT_BAR_CTA = "$DECLUTTER->showCommentBarCta(I)Z"
internal const val HIDE_GLASSES_SUBTITLE = "$DECLUTTER->hideGlassesSubtitle()Z"

/**
 * The keys 460 reads a reel's wearables attribution by, and that attribution's label text, which the
 * glasses line under a reel's author is built from.
 */
internal const val WEARABLES_ATTRIBUTION = 0x9ca14694.toInt()
internal const val WEARABLES_LABEL = 0xd4837a98.toInt()

/** What the render of the row of attributions under a reel's caption names itself with, on 460. */
internal const val ORGANIC_ATTRIBUTION = "OrganicAttributionComponent"

/** Types the attributions' enum has to name, so the row is known to be handed them. */
internal val ATTRIBUTION_TYPES = listOf("RAY_BAN_STORIES", "STICKER_ANYTHING")

private const val ATTRIBUTIONS_PART = "Clean up Reels, the labels under a reel's caption"
private const val TYPES_PART = "Clean up Reels, the labels taking turns under a reel's author"
private const val CTA_PART = "Clean up Reels, the comment bar's Try it button"
private const val GLASSES_PART = "Clean up Reels, the glasses line under a reel's author"
private const val ITERATOR_HAS_NEXT = "Ljava/util/Iterator;->hasNext()Z"
private const val ITERATOR_NEXT = "Ljava/util/Iterator;->next()Ljava/lang/Object;"
private const val AS_LIST = "Ljava/util/Arrays;->asList([Ljava/lang/Object;)Ljava/util/List;"
private const val ADD_ALL = "addAll(Ljava/util/Collection;)Z"

/**
 * Where the attributions a reel can show are lined up, in [method]: at instruction [at], right after
 * it adds every type of the attributions' enum to the list in v[list], which it then goes over to
 * keep the ones the reel has.
 */
internal class AttributionTypes(val method: Method, val at: Int, val list: Int)

/**
 * Where the comment bar's controller sets its Try it button shown or gone, in [method]: at
 * instruction [at], whose `if-ne` takes Instagram's own gone branch unless v[shown], what it worked
 * out, is 1.
 */
internal class CommentBarCta(val method: Method, val at: Int, val shown: Int)

/**
 * The method that builds the glasses line under a reel's author, [method], whose instruction [none]
 * loads Instagram's own no line, the value it answers when the reel has no label to show.
 */
internal class GlassesSubtitle(val method: Method, val none: Int)

/**
 * Where the row's render goes over its attributions, in [method]: at instruction [at], right after it
 * casts the one in v[entry] to its attribution class, whose field [type] holds the attribution's enum.
 * The hook reads that into v[free], asks [HIDE_ATTRIBUTION], and on a yes goes back to the loop's
 * hasNext at instruction [next], so the attribution is never added.
 */
internal class AttributionSkip(val method: Method, val at: Int, val entry: Int, val type: String, val free: Int, val next: Int)

/**
 * Finds where the row of attributions under a reel's caption picks up each attribution, or null after
 * the patch log says why, so the patch goes in without it (#1046).
 *
 * The row, which also holds a reel's music, location and effect, shows the Ray-Ban Meta glasses and
 * Cutouts labels in a reel's opened caption. The labels under the author come from the list
 * [findAttributionTypesWhereItFits] finds and the method [findGlassesSubtitleWhereItFits] finds
 * instead. The render naming itself [ORGANIC_ATTRIBUTION]
 * (`LX/0Ywi;->A0p` on 386614099) walks a list with an iterator, and for each entry tests it against
 * the attribution class, casts it, and builds the attribution's component from it. That class keeps
 * the attribution's type in one field, an enum naming [ATTRIBUTION_TYPES] (`LX/0iba;->A09:LX/0B9M;`).
 */
internal fun findAttributionSkipWhereItFits(): AttributionSkip? {
    fun skip(why: String): AttributionSkip? {
        patchLog.info("$ATTRIBUTIONS_PART: $why. Hide promotion buttons on reels goes in without the glasses and Cutouts labels.")
        return null
    }
    val renders = classesLoadingString(ORGANIC_ATTRIBUTION).flatMap { owner ->
        owner.methods.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null && loadsString(it, ORGANIC_ATTRIBUTION) }
    }
    val sites = try {
        renders.flatMap { attributionSkips(it) }
    } catch (failure: PatchException) {
        return skip(failure.message ?: "the row's loop doesn't fit")
    }
    return sites.singleOrNull()
        ?: skip("expected one loop over attributions typed by an enum naming $ATTRIBUTION_TYPES in a method loading \"$ORGANIC_ATTRIBUTION\", found ${sites.size}")
}

/** Each place in [method] that tests, casts and then reads an attribution whose class keeps the enum. */
private fun attributionSkips(method: Method): List<AttributionSkip> {
    val code = method.implementation!!.instructions.toList()
    val what = "$ATTRIBUTIONS_PART: ${method.definingClass}->${method.name}"
    return (0 until code.size - 2).mapNotNull { test ->
        if (code[test].opcode != Opcode.INSTANCE_OF) return@mapNotNull null
        val tested = code[test] as TwoRegisterInstruction
        val attribution = ((code[test] as ReferenceInstruction).reference as TypeReference).type
        val branch = code[test + 1]
        val cast = code[test + 2]
        if (branch.opcode != Opcode.IF_EQZ || (branch as OneRegisterInstruction).registerA != tested.registerA) return@mapNotNull null
        if (cast.opcode != Opcode.CHECK_CAST || (cast as OneRegisterInstruction).registerA != tested.registerB) return@mapNotNull null
        if (((cast as ReferenceInstruction).reference as TypeReference).type != attribution) return@mapNotNull null
        val type = typeField(attribution) ?: return@mapNotNull null
        val entry = tested.registerB
        // The entry comes off an iterator's next, whose hasNext the loop goes back to.
        val taken = (test - 1 downTo 0).firstOrNull { code[it].calls(ITERATOR_NEXT) }
            ?: throw PatchException("$what tests an attribution it took off no iterator")
        if (code.getOrNull(taken + 1)?.let { it.opcode == Opcode.MOVE_RESULT_OBJECT && (it as OneRegisterInstruction).registerA == entry } != true) {
            throw PatchException("$what doesn't keep the iterator's next in v$entry")
        }
        val iterator = code[taken].firstRegister()
        val next = (taken - 1 downTo 0).firstOrNull { code[it].calls(ITERATOR_HAS_NEXT) && code[it].firstRegister() == iterator }
            ?: throw PatchException("$what asks its iterator's next without its hasNext")
        val jumps = method.jumpTargets()
        if (next !in jumps) throw PatchException("$what doesn't come back to its iterator's hasNext at instruction $next")
        val at = test + 3
        if (at in jumps) throw PatchException("$what jumps to just after it casts the attribution, so the hook would be skipped")
        val free = method.freeLocalsAt(what, at, 1, targets = listOf(next)).single()
        AttributionSkip(method, at, entry, type, free, next)
    }
}

/** The one instance field of [attribution] holding an enum that names [ATTRIBUTION_TYPES], or null. */
private fun typeField(attribution: String): String? {
    val fields = classDefByOrNull(attribution)?.fields?.toList().orEmpty()
        .filter { !AccessFlags.STATIC.isSet(it.accessFlags) && namesAttributionTypes(it.type) }
    return fields.singleOrNull()?.let { "$attribution->${it.name}:${it.type}" }
}

private fun namesAttributionTypes(type: String): Boolean {
    val enum = classDefByOrNull(type) ?: return false
    if (enum.superclass != "Ljava/lang/Enum;") return false
    val named = enum.methods.filter { it.name == "<clinit>" }.flatMap { initializer ->
        initializer.implementation?.instructions?.toList().orEmpty().mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }
    }.toSet()
    return ATTRIBUTION_TYPES.all { it in named }
}

/**
 * Finds where the attributions a reel can show are lined up, or null after the patch log says why,
 * so the patch goes in without it (#1046).
 *
 * On 460 the labels that take turns with a reel's music under its author come from the attributions
 * the reel has. One method (`LX/0B5M;->A02` on 386614099) lines up the attributions for those
 * labels, for the row under the caption and for the glasses label beside a reel's music: it adds
 * every type of the enum naming [ATTRIBUTION_TYPES] to a list it made (`filled-new-array`,
 * `Arrays.asList`, `addAll`), then goes over the list and keeps each type the reel has. A type taken
 * off the list there is shown in none of them, and the rest stays as it was. A reel whose line under
 * the author is the glasses line alone, its icon and its label, gets it from another method that
 * never reads this list, which [findGlassesSubtitleWhereItFits] finds (#1046, S22 2026-12-29).
 */
internal fun findAttributionTypesWhereItFits(): AttributionTypes? {
    fun skip(why: String): AttributionTypes? {
        patchLog.info("$TYPES_PART: $why. Hide promotion buttons on reels goes in without leaving the glasses and Cutouts labels out of the labels taking turns under a reel's author.")
        return null
    }
    val named = ATTRIBUTION_TYPES.first()
    val enums = classesLoadingString(named).map { it.type }.distinct().filter { namesAttributionTypes(it) }
    val enum = enums.singleOrNull() ?: return skip("expected one enum naming $ATTRIBUTION_TYPES, found ${enums.size}")
    val constant = enumConstant(enum, named) ?: return skip("$enum keeps $named in no field of its own")
    val sites = try {
        classesTouching(enum, constant).flatMap { owner ->
            owner.methods.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "Ljava/util/List;" && it.implementation != null }
                .flatMap { typesLinedUp(it, enum) }
        }
    } catch (failure: PatchException) {
        return skip(failure.message ?: "the list of types doesn't fit")
    }
    return sites.singleOrNull()
        ?: skip("expected one method answering a list that adds every $enum to a list of its own, found ${sites.size}")
}

/** The static field of [enum] that its initializer keeps the constant named [name] in, or null. */
private fun enumConstant(enum: String, name: String): String? {
    val code = classDefByOrNull(enum)?.methods?.firstOrNull { it.name == "<clinit>" }?.implementation?.instructions?.toList()
        ?: return null
    val loaded = code.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == name }
    if (loaded < 0) return null
    val kept = (loaded + 1 until code.size).firstOrNull { code[it].opcode == Opcode.SPUT_OBJECT } ?: return null
    val field = (code[kept] as ReferenceInstruction).reference as FieldReference
    return field.name.takeIf { field.definingClass == enum && field.type == enum }
}

/** Each place in [method] that adds an array of every [enum] type to a list the method made itself. */
private fun typesLinedUp(method: Method, enum: String): List<AttributionTypes> {
    val code = method.implementation!!.instructions.toList()
    val jumps by lazy { method.jumpTargets() }
    return (0 until code.size - 5).mapNotNull { made ->
        val array = code[made]
        if (array.opcode != Opcode.FILLED_NEW_ARRAY && array.opcode != Opcode.FILLED_NEW_ARRAY_RANGE) return@mapNotNull null
        if (((array as ReferenceInstruction).reference as TypeReference).type != "[$enum") return@mapNotNull null
        val kept = code[made + 1].resultRegister() ?: return@mapNotNull null
        if (!code[made + 2].invokesStatic(AS_LIST) || code[made + 2].firstRegister() != kept) return@mapNotNull null
        val listed = code[made + 3].resultRegister() ?: return@mapNotNull null
        val added = code[made + 4]
        if (!added.addsAll() || added.secondRegister() != listed) return@mapNotNull null
        val list = added.firstRegister()
        // Only a list the method made itself, so taking types off it changes nothing anyone else holds.
        val written = (made - 1 downTo 0).firstOrNull { code[it].writesRegister(list) } ?: return@mapNotNull null
        if (code[written].opcode != Opcode.NEW_INSTANCE ||
            ((code[written] as ReferenceInstruction).reference as TypeReference).type != "Ljava/util/ArrayList;"
        ) {
            return@mapNotNull null
        }
        val at = made + 5
        if (at in jumps) throw PatchException("$TYPES_PART: ${method.definingClass}->${method.name} jumps to just after it adds the types")
        AttributionTypes(method, at, list)
    }
}

/**
 * Finds where the comment bar's controller sets its Try it button shown or gone, or null after the
 * patch log says why, so the patch goes in without it (#1046).
 *
 * The controller of the comment bar under a reel opened outside the Reels tab, whose onViewCreated
 * is [created], keeps the holder of the button's view stub in a field it sets there from a static
 * call taking `(Landroid/view/View;ZZ)` (`LX/0Tf8;->A04:LX/0lkp;` on 386614099). One static method
 * of the controller (`A03`) works out whether to show the button and compares that with 1: when
 * it's anything else, it branches to `const/16 vX, 0x8` and goes back to the holder's setVisibility,
 * Instagram's own gone for a reel without the button.
 */
internal fun findCommentBarCtaWhereItFits(created: Method): CommentBarCta? {
    fun skip(why: String): CommentBarCta? {
        patchLog.info("$CTA_PART: $why. Hide promotion buttons on reels goes in without it.")
        return null
    }
    val holders = stubHolders(created)
    if (holders.isEmpty()) return skip("${created.definingClass}->${created.name} keeps no view stub holder from a (View, boolean, boolean) call")
    val controller = classDefByOrNull(created.definingClass) ?: return skip("there is no ${created.definingClass}")
    val sites = try {
        controller.methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.implementation != null }
            .flatMap { ctaShown(it, holders) }
    } catch (failure: PatchException) {
        return skip(failure.message ?: "the button's show doesn't fit")
    } catch (failure: IllegalArgumentException) {
        return skip(failure.message ?: "the button's show doesn't fit")
    }
    return sites.singleOrNull()
        ?: skip("expected one place in ${created.definingClass} that sets a view stub holder gone unless an answer is 1, found ${sites.size}")
}

/** The fields of its own class that [created] keeps a view stub holder in, each from a static (View, boolean, boolean) call. */
private fun stubHolders(created: Method): Set<String> {
    val code = created.implementation?.instructions?.toList() ?: return emptySet()
    val self = created.localRegisterCount()
    return (0 until code.size - 2).mapNotNull { at ->
        val call = code[at]
        if (call.opcode != Opcode.INVOKE_STATIC && call.opcode != Opcode.INVOKE_STATIC_RANGE) return@mapNotNull null
        val target = (call as ReferenceInstruction).reference as MethodReference
        if (target.parameterTypes.map(CharSequence::toString) != listOf("Landroid/view/View;", "Z", "Z")) return@mapNotNull null
        val result = code[at + 1].resultRegister() ?: return@mapNotNull null
        val store = code[at + 2]
        if (store.opcode != Opcode.IPUT_OBJECT) return@mapNotNull null
        if ((store as TwoRegisterInstruction).registerA != result || store.registerB != self) return@mapNotNull null
        val field = (store as ReferenceInstruction).reference as FieldReference
        if (field.definingClass != created.definingClass || field.type != target.returnType) return@mapNotNull null
        "${field.definingClass}->${field.name}:${field.type}"
    }.toSet()
}

/** Each place in [method] that sets a holder in one of [holders] gone, with Instagram's own branch, unless an answer is 1. */
private fun ctaShown(method: Method, holders: Set<String>): List<CommentBarCta> {
    val code = method.implementation!!.instructions.toList()
    val flow by lazy { ControlFlow.of(method) }
    val jumps by lazy { method.jumpTargets() }
    return (1 until code.size - 1).mapNotNull { at ->
        val compare = code[at]
        if (compare.opcode != Opcode.IF_NE) return@mapNotNull null
        compare as TwoRegisterInstruction
        val shown = compare.registerA
        if (code[at - 1].opcode != Opcode.MOVE_RESULT || (code[at - 1] as OneRegisterInstruction).registerA != shown) return@mapNotNull null
        if (!code.lastWriteBefore(at, compare.registerB).isLiteral(Opcode.CONST_4, 1)) return@mapNotNull null
        val set = code[at + 1]
        if (set.opcode != Opcode.INVOKE_INTERFACE && set.opcode != Opcode.INVOKE_VIRTUAL) return@mapNotNull null
        val visibility = (set as ReferenceInstruction).reference as MethodReference
        if (visibility.name != "setVisibility" || visibility.parameterTypes.map(CharSequence::toString) != listOf("I") || visibility.returnType != "V") {
            return@mapNotNull null
        }
        val holder = (set as FiveRegisterInstruction).registerC
        val read = code.lastWriteBefore(at, holder)
        if (read?.opcode != Opcode.IGET_OBJECT || ((read as ReferenceInstruction).reference as FieldReference).toString() !in holders) return@mapNotNull null
        // Anything but 1 goes to Instagram's gone: 8 into the visibility, back to the setVisibility.
        val gone = flow.normal[at].first()
        if (!code[gone].isLiteral(Opcode.CONST_16, 8) || (code[gone] as OneRegisterInstruction).registerA != set.registerD) return@mapNotNull null
        val back = code.getOrNull(gone + 1)
        if (back == null || back.opcode !in GOTOS || flow.normal[gone + 1].singleOrNull() != at + 1) return@mapNotNull null
        if (at in jumps) throw PatchException("$CTA_PART: ${method.definingClass}->${method.name} jumps to where it compares the answer")
        CommentBarCta(method, at, shown)
    }
}

/**
 * Finds the method that builds the glasses line under a reel's author, or null after the patch log
 * says why, so the patch goes in without it (#1046).
 *
 * Where a reel's line under its author is the glasses line, 460's subtitle switch (`LX/0BDN;->A00`
 * on 386614099) hands it to one static method (`LX/0BDN;->A03(LX/0Fhx;)LX/0Ptd;`) that reads the
 * reel's wearables attribution ([WEARABLES_ATTRIBUTION]) and its label ([WEARABLES_LABEL]) and builds
 * the glasses icon and the label from them. When either is missing it answers a singleton instead
 * (`sget-object LX/0Ivi;->A00`, its last return), Instagram's own no line. The list
 * [findAttributionTypesWhereItFits] finds never reaches it. Only one other method loads both keys, and
 * it answers a String.
 */
internal fun findGlassesSubtitleWhereItFits(): GlassesSubtitle? {
    fun skip(why: String): GlassesSubtitle? {
        patchLog.info("$GLASSES_PART: $why. Hide promotion buttons on reels goes in without it.")
        return null
    }
    val sites = try {
        classesLoading(WEARABLES_LABEL.toLong()).flatMap { owner ->
            owner.methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.size == 1 && it.implementation != null }
                .mapNotNull { glassesSubtitle(it) }
        }
    } catch (failure: PatchException) {
        return skip(failure.message ?: "the line's builder doesn't fit")
    }
    return sites.singleOrNull()
        ?: skip("expected one static method loading the wearables keys that builds a line or answers Instagram's own none, found ${sites.size}")
}

/**
 * [method] when it builds the glasses line: it loads both wearables keys, answers an interface, never
 * switches or tests a type (a method Redex merged from several would), and its last return hands back
 * a singleton of a class that answers to that interface, reached only by a branch, while an earlier
 * one hands back a new instance of another such class. Otherwise null.
 */
private fun glassesSubtitle(method: Method): GlassesSubtitle? {
    val code = method.implementation!!.instructions.toList()
    if (code.none { it.isLiteral(Opcode.CONST, WEARABLES_ATTRIBUTION) } || code.none { it.isLiteral(Opcode.CONST, WEARABLES_LABEL) }) return null
    val line = method.returnType
    if (classDefByOrNull(line)?.let { AccessFlags.INTERFACE.isSet(it.accessFlags) } != true) return null
    if (code.any { it.opcode in DISPATCH }) return null
    val last = code.indexOfLast { it.opcode == Opcode.RETURN_OBJECT }
    if (last < 1) return null
    val none = last - 1
    val load = code[none]
    if (load.opcode != Opcode.SGET_OBJECT || (load as OneRegisterInstruction).registerA != (code[last] as OneRegisterInstruction).registerA) return null
    val singleton = (load as ReferenceInstruction).reference as FieldReference
    if (singleton.definingClass != singleton.type || !answersTo(singleton.type, line)) return null
    val built = (0 until none).any { at ->
        val made = if (code[at].opcode == Opcode.RETURN_OBJECT) code.lastWriteBefore(at, (code[at] as OneRegisterInstruction).registerA) else null
        made?.opcode == Opcode.NEW_INSTANCE && answersTo(((made as ReferenceInstruction).reference as TypeReference).type, line)
    }
    if (!built) return null
    val jumps = method.jumpTargets()
    if (none !in jumps || ControlFlow.of(method).normal[none - 1].contains(none)) return null
    if (0 in jumps) throw PatchException("$GLASSES_PART: ${method.definingClass}->${method.name} jumps to its first instruction")
    return GlassesSubtitle(method, none)
}

private val DISPATCH = setOf(Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH, Opcode.INSTANCE_OF)

/** Whether the class [type], or a class it extends, names [line] among its interfaces. */
private fun answersTo(type: String, line: String): Boolean {
    var owner = classDefByOrNull(type)
    repeat(4) {
        val found = owner ?: return false
        if (found.interfaces.any { it.toString() == line }) return true
        owner = found.superclass?.let { classDefByOrNull(it) }
    }
    return false
}

private val GOTOS = setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)

private fun Instruction.resultRegister(): Int? =
    if (opcode == Opcode.MOVE_RESULT_OBJECT) (this as OneRegisterInstruction).registerA else null

private fun Instruction.invokesStatic(method: String): Boolean =
    (opcode == Opcode.INVOKE_STATIC || opcode == Opcode.INVOKE_STATIC_RANGE) &&
        ((this as ReferenceInstruction).reference as MethodReference).toString() == method

private fun Instruction.addsAll(): Boolean {
    if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_INTERFACE &&
        opcode != Opcode.INVOKE_VIRTUAL_RANGE && opcode != Opcode.INVOKE_INTERFACE_RANGE
    ) {
        return false
    }
    val target = (this as ReferenceInstruction).reference as MethodReference
    return "${target.name}(${target.parameterTypes.joinToString("")})${target.returnType}" == ADD_ALL
}

private fun Instruction.secondRegister(): Int = when (this) {
    is RegisterRangeInstruction -> if (registerCount > 1) startRegister + 1 else -1
    is FiveRegisterInstruction -> if (registerCount > 1) registerD else -1
    else -> -1
}

private fun Instruction.writesRegister(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val destination = (this as? OneRegisterInstruction)?.registerA ?: return false
    return destination == register || (opcode.setsWideRegister() && destination + 1 == register)
}

private fun List<Instruction>.lastWriteBefore(at: Int, register: Int): Instruction? =
    (at - 1 downTo 0).firstOrNull { this[it].writesRegister(register) }?.let { this[it] }

private fun Instruction?.isLiteral(kind: Opcode, value: Int): Boolean =
    this != null && opcode == kind && (this as? NarrowLiteralInstruction)?.narrowLiteral == value

private fun Instruction.calls(method: String): Boolean =
    (opcode == Opcode.INVOKE_INTERFACE || opcode == Opcode.INVOKE_INTERFACE_RANGE) &&
        ((this as ReferenceInstruction).reference as MethodReference).toString() == method

private fun Instruction.firstRegister(): Int = when (this) {
    is RegisterRangeInstruction -> startRegister
    is FiveRegisterInstruction -> registerC
    else -> -1
}

/**
 * Only called with what [findAttributionSkipWhereItFits] found: right after the render casts an
 * attribution, it hands the attribution's type to [HIDE_ATTRIBUTION] and skips to the next one on a
 * yes. The type comes off the attribution the render has just cast, so the hook adds no failure of
 * its own.
 */
internal fun skipPromotedAttributions(site: AttributionSkip) {
    val found = site.method
    val method = mutableTwin(found)
    if (method.getInstruction(site.at - 1).opcode != Opcode.CHECK_CAST || !method.getInstruction(site.next).calls(ITERATOR_HAS_NEXT)) {
        throw PatchException("$ATTRIBUTIONS_PART: ${found.definingClass}->${found.name} changed after its loop was found")
    }
    method.addInstructions(
        site.at,
        """
            move-object/from16 v${site.free}, v${site.entry}
            iget-object v${site.free}, v${site.free}, ${site.type}
            invoke-static/range { v${site.free} .. v${site.free} }, $HIDE_ATTRIBUTION
            move-result v${site.free}
            if-nez v${site.free}, :next
        """,
        ExternalLabel("next", method.getInstruction(site.next)),
    )
}

/**
 * Only called with what [findAttributionTypesWhereItFits] found: right after the method adds every
 * attribution type to its list, it hands the list to [LEAVE_OUT_PROMOTED_ATTRIBUTIONS], which takes
 * the promoted ones off before the method goes over it. The call answers nothing and keeps every
 * register as it was.
 */
internal fun leaveOutPromotedAttributions(site: AttributionTypes) {
    val found = site.method
    val method = mutableTwin(found)
    val added = method.getInstruction(site.at - 1)
    if (!added.addsAll() || added.firstRegister() != site.list) {
        throw PatchException("$TYPES_PART: ${found.definingClass}->${found.name} changed after its list was found")
    }
    method.addInstructions(site.at, "invoke-static/range { v${site.list} .. v${site.list} }, $LEAVE_OUT_PROMOTED_ATTRIBUTIONS")
}

/**
 * Only called with what [findCommentBarCtaWhereItFits] found: right before the controller compares
 * what it worked out with 1, it hands that to [SHOW_COMMENT_BAR_CTA] and compares the answer
 * instead, so a no takes Instagram's own branch that sets the Try it button gone.
 */
internal fun hideCommentBarCta(site: CommentBarCta) {
    val found = site.method
    val method = mutableTwin(found)
    if (method.getInstruction(site.at).opcode != Opcode.IF_NE || method.getInstruction(site.at - 1).opcode != Opcode.MOVE_RESULT) {
        throw PatchException("$CTA_PART: ${found.definingClass}->${found.name} changed after its compare was found")
    }
    method.addInstructions(
        site.at,
        """
            invoke-static/range { v${site.shown} .. v${site.shown} }, $SHOW_COMMENT_BAR_CTA
            move-result v${site.shown}
        """,
    )
}

/**
 * Only called with what [findGlassesSubtitleWhereItFits] found: first in the method that builds the
 * glasses line, it asks [HIDE_GLASSES_SUBTITLE], and on a yes goes to the method's own load of
 * Instagram's no line, so the method answers what it answers for a reel with no label. Nothing is
 * read before the ask, so v0, a local nothing holds yet, takes the answer.
 */
internal fun hideGlassesSubtitle(site: GlassesSubtitle) {
    val found = site.method
    val method = mutableTwin(found)
    val none = method.getInstruction(site.none)
    if (none.opcode != Opcode.SGET_OBJECT || method.getInstruction(site.none + 1).opcode != Opcode.RETURN_OBJECT) {
        throw PatchException("$GLASSES_PART: ${found.definingClass}->${found.name} changed after its none was found")
    }
    method.requireLocals(GLASSES_PART, 1)
    method.addInstructions(
        0,
        """
            invoke-static { }, $HIDE_GLASSES_SUBTITLE
            move-result v0
            if-nez v0, :none
        """,
        ExternalLabel("none", none),
    )
}

private fun mutableTwin(found: Method) = mutableClassDefBy(found.definingClass).methods.single {
    it.name == found.name && it.returnType == found.returnType &&
        it.parameterTypes.map(CharSequence::toString) == found.parameterTypes.map(CharSequence::toString)
}
