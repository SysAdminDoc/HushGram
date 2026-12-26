/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.commenttranslate

import app.morphe.patches.instagram.misc.extension.heldField
import app.morphe.patches.instagram.misc.extension.heldGetter
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.feed.commenttap.ACTIVITY
import app.morphe.patches.instagram.feed.commenttap.call
import app.morphe.patches.instagram.feed.commenttap.code
import app.morphe.patches.instagram.feed.commenttap.field
import app.morphe.patches.instagram.feed.commenttap.sameAs
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesCreating
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.classesReadingType
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.methodsCalling
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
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
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import app.morphe.patches.instagram.misc.extension.modelMedia
import app.morphe.patches.instagram.download.mediaIdGetter

internal const val AUTO_TRANSLATE_STATUS = "autoTranslateComments"

private const val PATCH = "Translate comments automatically"

internal const val AUTO_TRANSLATE = "$EXTENSION_PACKAGE/comment/AutoTranslate;"
internal const val AUTO_TRANSLATE_NATIVE = "$EXTENSION_PACKAGE/comment/AutoTranslateNative;"
internal const val SHOWN = "$AUTO_TRANSLATE->shown(Ljava/lang/Object;)V"

/** The names of the four constants of Instagram's comment translation state, in their order. */
internal const val SHOW_ORIGINAL = "SHOW_ORIGINAL"
internal const val SHOW_TRANSLATION = "SHOW_TRANSLATION"
private val STATE_NAMES = listOf(SHOW_ORIGINAL, "LOADING", SHOW_TRANSLATION, "RETRY_TRANSLATION")

private const val ENUM = "Ljava/lang/Enum;"
private const val INTEGER = "Ljava/lang/Integer;"
private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"

/** How far past the name the constant may be stored. */
private const val CONSTANT_REACH = 6

/**
 * One comment row that shows See translation and hands a tap on it to the screen's translate call.
 * [row] is the row's class; [render] is its method that builds what the row shows, the one reading
 * [flag], whether Instagram offers a translation of the comment. Its own fields hold the comment
 * ([comment]), the screen ([activity]) and the screen's comment actions ([delegate]), whose
 * [translate] takes the screen, the state asked for and the comment's two IDs, [first] and
 * [second], the way the row's own tap hands them over. [state] is the comment's translation state
 * and [text] its text as written. [original] and [translated] are the state's SHOW_ORIGINAL and
 * SHOW_TRANSLATION constants. Only references, so a row stays good after the patch has changed it.
 */
internal class TranslateRow(
    val row: String,
    val render: Method,
    val comment: FieldReference,
    val activity: FieldReference,
    val delegate: FieldReference,
    val translate: MethodReference,
    val first: FieldReference,
    val second: FieldReference,
    val flag: FieldReference,
    val state: FieldReference,
    val text: FieldReference,
    val original: FieldReference,
    val translated: FieldReference,
)

/**
 * The static fields holding the comment translation state's [SHOW_ORIGINAL] and [SHOW_TRANSLATION].
 * [readers] is null where the state is an enum; where it's a number, it's the classes reading a
 * comment's state, the only ones a tap or a row comparing it can be in.
 */
internal class TranslationStates(val original: FieldReference, val translated: FieldReference, val readers: List<ClassDef>?)

/**
 * The comment translation state's [SHOW_ORIGINAL] and [SHOW_TRANSLATION]: the constants of the enum
 * whose static initializer names all four states, or on a build without that enum the boxed numbers
 * [numberedStates] finds.
 */
internal fun BytecodePatchContext.translationStates(patch: String): TranslationStates {
    val found = enumConstants(SHOW_TRANSLATION, STATE_NAMES, listOf(SHOW_ORIGINAL, SHOW_TRANSLATION))
    if (found.size > 1) throw PatchException("$patch: expected one enum naming the four comment translation states, found ${found.size}")
    found.singleOrNull()?.let { (original, translated) -> return TranslationStates(original, translated, null) }
    return numberedStates(patch)
}

/**
 * 459's Redex keeps the comment translation state as a boxed number, 0 to 3 in [STATE_NAMES]' order,
 * and names it only in a static `(Integer)int` hash the comment's hashCode calls: an if-eq chain
 * loading each name once, the last one where nothing matched (`LX/0OxD;->A00` on 386513489). The
 * comment's state is the Integer field read right before that call (`LX/0Dnr;->A0M`). Every int-enum
 * shares one static pool of boxed numbers, each field the one `Integer.valueOf` of its number the
 * pool's static initializer stores (`LX/0008;->A00` and `->A0C` on 386513489), so the states are the
 * pool fields for [SHOW_ORIGINAL]'s and [SHOW_TRANSLATION]'s numbers that the classes reading the
 * comment's state read. Fails naming [patch] unless one hash and one pool are that shape.
 */
private fun BytecodePatchContext.numberedStates(patch: String): TranslationStates {
    val namers = classesLoadingString(SHOW_TRANSLATION).flatMap { it.methods }.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "I" &&
            method.parameterTypes.map(Any::toString) == listOf(INTEGER)
    }.mapNotNull { method -> stateNumbers(method)?.let { method to it } }
    val (namer, numbers) = namers.singleOrNull()
        ?: throw PatchException("$patch: expected one enum or one numbered hash naming the four comment translation states, found ${namers.size}")
    if (STATE_NAMES.withIndex().any { (number, name) -> numbers[name] != number }) {
        throw PatchException("$patch: ${namer.definingClass}->${namer.name} numbers the comment translation states $numbers, not in their order")
    }
    val states = classesCalling(namer.definingClass, namer.name, listOf(INTEGER), "I").flatMap { it.methods }.flatMap { method ->
        val code = method.code()
        code.indices.mapNotNull { at -> stateHashedAt(code, at, namer) }
    }.distinctBy { it.toString() }
    if (states.isEmpty()) throw PatchException("$patch: nothing hands a comment's translation state to ${namer.definingClass}->${namer.name}")
    val readers = states.flatMap { classesAccessing(it.definingClass, it.name, Opcode.IGET_OBJECT) }.distinctBy { it.type }
    val wanted = listOf(numbers.getValue(SHOW_ORIGINAL), numbers.getValue(SHOW_TRANSLATION))
    val read = readers.flatMap { it.methods }.flatMap { method ->
        method.code().filter { it.opcode == Opcode.SGET_OBJECT }.mapNotNull { it.field()?.takeIf { field -> field.type == INTEGER } }
    }.distinctBy { it.toString() }
    val pools = read.groupBy { it.definingClass }.mapNotNull { (owner, fields) ->
        val boxed = boxedNumbers(owner)
        wanted.map { number -> fields.singleOrNull { boxed[it.name] == number } ?: return@mapNotNull null }
    }
    val (original, translated) = pools.singleOrNull()
        ?: throw PatchException("$patch: expected one pool boxing the comment translation states $wanted, found ${pools.size}")
    return TranslationStates(original, translated, readers)
}

/**
 * The number [method] gives each of [STATE_NAMES] when it's the state's hash: it loads each name
 * once, each if-eq against a constant lands on one name's load, and the name loaded where none
 * matched takes the one number of 0 to 3 left. Null for any other method.
 */
private fun BytecodePatchContext.stateNumbers(method: Method): Map<String, Int>? {
    val code = method.code()
    if (code.isEmpty()) return null
    fun nameAt(at: Int): String? = (at..minOf(at + 1, code.size - 1)).firstNotNullOfOrNull { stringLoadedAt(code, it) }
    if (STATE_NAMES.any { name -> code.indices.count { stringLoadedAt(code, it) == name } != 1 }) return null
    val flow = ControlFlow.of(method)
    val numbers = LinkedHashMap<String, Int>()
    var last = -1
    for (at in code.indices) {
        if (code[at].opcode != Opcode.IF_EQ) continue
        val branch = code[at] as TwoRegisterInstruction
        val constant = code.getOrNull(at - 1) as? NarrowLiteralInstruction ?: return null
        val held = (constant as OneRegisterInstruction).registerA
        if (held != branch.registerA && held != branch.registerB) return null
        val target = flow.normal[at].singleOrNull { it != at + 1 } ?: return null
        val name = nameAt(target)?.takeIf { it in STATE_NAMES } ?: return null
        if (numbers.put(name, constant.narrowLiteral) != null) return null
        last = at
    }
    if (last < 0) return null
    val unmatched = nameAt(last + 1)?.takeIf { it in STATE_NAMES && it !in numbers } ?: return null
    numbers[unmatched] = STATE_NAMES.indices.singleOrNull { it !in numbers.values } ?: return null
    return numbers.takeIf { it.keys == STATE_NAMES.toSet() && it.values.toSet() == STATE_NAMES.indices.toSet() }
}

/** The Integer field [code] reads right before handing it to [namer] at [at], or null. */
private fun stateHashedAt(code: List<Instruction>, at: Int, namer: Method): FieldReference? {
    val call = code[at].call() ?: return null
    if (code[at].opcode != Opcode.INVOKE_STATIC || call.definingClass != namer.definingClass || call.name != namer.name ||
        call.parameterTypes.map(Any::toString) != listOf(INTEGER)) return null
    val read = code.getOrNull(at - 1)?.takeIf { it.opcode == Opcode.IGET_OBJECT } ?: return null
    if ((read as TwoRegisterInstruction).registerA != (code[at] as FiveRegisterInstruction).registerC) return null
    return read.field()?.takeIf { it.type == INTEGER }
}

/**
 * The number each static Integer field of [owner] boxes: its static initializer's
 * `const n; invoke-static Integer.valueOf(I); move-result-object; sput-object` for the field. A field
 * stored more than once, or some other way, isn't in it.
 */
private fun BytecodePatchContext.boxedNumbers(owner: String): Map<String, Int> {
    val code = classDefByOrNull(owner)?.methods?.singleOrNull { it.name == "<clinit>" }?.code() ?: return emptyMap()
    val boxed = HashMap<String, Int>()
    val stored = HashMap<String, Int>()
    for (at in code.indices) {
        val store = code[at]
        if (store.opcode != Opcode.SPUT_OBJECT) continue
        val field = store.field()?.takeIf { it.definingClass == owner && it.type == INTEGER } ?: continue
        stored.merge(field.name, 1, Int::plus)
        val result = code.getOrNull(at - 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction ?: continue
        if (result.registerA != (store as OneRegisterInstruction).registerA) continue
        val box = code.getOrNull(at - 2)?.takeIf { it.opcode == Opcode.INVOKE_STATIC } ?: continue
        val valueOf = box.call() ?: continue
        if (valueOf.definingClass != INTEGER || valueOf.name != "valueOf" || valueOf.parameterTypes.map(Any::toString) != listOf("I")) continue
        val number = code.getOrNull(at - 3) as? NarrowLiteralInstruction ?: continue
        if ((number as OneRegisterInstruction).registerA != (box as FiveRegisterInstruction).registerC) continue
        boxed[field.name] = number.narrowLiteral
    }
    return boxed.filterKeys { stored[it] == 1 }
}

/**
 * For each enum loading [anchor] whose static initializer names every one of [names] once, the
 * static fields it stores its constants named [wanted] in, each the first store of its own type
 * right after the name.
 */
private fun BytecodePatchContext.enumConstants(anchor: String, names: List<String>, wanted: List<String>): List<List<FieldReference>> =
    classesLoadingString(anchor).filter { it.superclass == ENUM }.mapNotNull { enum ->
        val clinit = enum.methods.singleOrNull { it.name == "<clinit>" } ?: return@mapNotNull null
        val code = clinit.code()
        val loads = code.indices.mapNotNull { at -> stringLoadedAt(code, at)?.let { it to at } }
        if (names.any { name -> loads.count { it.first == name } != 1 }) return@mapNotNull null
        wanted.map { name ->
            val at = loads.single { it.first == name }.second
            val store = (at + 1 until minOf(code.size, at + 1 + CONSTANT_REACH)).firstOrNull { code[it].opcode == Opcode.SPUT_OBJECT }
                ?: return@mapNotNull null
            code[store].field()?.takeIf { it.definingClass == enum.type && it.type == enum.type } ?: return@mapNotNull null
        }
    }

/**
 * Finds every comment row whose See translation can be asked for the way its tap asks. A tap on See
 * translation reads [SHOW_TRANSLATION] and hands it, with the screen and the comment's two IDs, to
 * the screen's comment actions: one interface call taking (Activity, the state, String, String) and
 * answering nothing (`LX/0eyo;->I2j` on 386314341), right after the read or through one goto. The
 * IDs, the screen and the actions are read in the few instructions before it, from the comment and
 * the row. On each 457 build that's one row, `LX/0EC9` on 386314341, `LX/0EGz` on 385714286 and
 * `LX/0EhK` on 386314340. Where the state is a number (459) the taps are looked for only in the
 * classes reading a comment's state, since the pool's boxed number is read all over the app; on
 * 386513489 the row is `LX/0EbH`, and the Compose row's own actions holder (`LX/0Dqy`), which
 * keeps the comment as its supertype, is left out here: [findComposeActions] reads it.
 *
 * A row counts only when it keeps exactly one comment and one of its own methods reads the
 * comment's translation flag, then its state, the way the row asks whether to show See translation;
 * the same method picks the text it shows by that state. Places that hand over a state some other way
 * (a caption's See translation, Compose rows keeping something other than the comment) are left out.
 * Fails naming [patch] before anything changes when no row is left.
 */
internal fun BytecodePatchContext.findTranslateRows(patch: String): List<TranslateRow> {
    val states = translationStates(patch)
    val (original, translated) = states.original to states.translated
    val rows = LinkedHashMap<String, TranslateRow>()
    for (tapClass in states.readers ?: classesAccessing(translated.definingClass, translated.name, Opcode.SGET_OBJECT)) {
        for (tap in tapClass.methods) {
            if (tap.implementation == null) continue
            val code = tap.code()
            val reads = code.indices.filter { code[it].opcode == Opcode.SGET_OBJECT && code[it].field().sameAs(translated) }
            if (reads.isEmpty()) continue
            val flow = ControlFlow.of(tap)
            val targets = tap.jumpTargets()
            for (read in reads) {
                val site = tapSite(code, flow, targets, read, translated) ?: continue
                if (site.activity.definingClass in rows) continue
                val holder = classDefByOrNull(site.activity.definingClass) ?: continue
                val comment = holder.fields.filter { it.type == site.first.definingClass && !AccessFlags.STATIC.isSet(it.accessFlags) }
                    .singleOrNull() ?: continue
                val commentField = comment.asReference(holder.type)
                val render = renderOf(holder, commentField, translated) ?: continue
                rows[holder.type] = TranslateRow(
                    holder.type, render.method, commentField, site.activity, site.delegate, site.translate,
                    site.first, site.second, render.flag, render.state, render.text, original, translated,
                )
            }
        }
    }
    if (rows.isEmpty()) {
        throw PatchException("$patch: no comment row hands ${translated.definingClass}->${translated.name} to a translate call and shows See translation")
    }
    return rows.values.toList()
}

private class TapSite(
    val activity: FieldReference,
    val delegate: FieldReference,
    val translate: MethodReference,
    val first: FieldReference,
    val second: FieldReference,
)

/**
 * The translate call [read] of [translated] feeds in [code], with the fields its screen, actions and
 * IDs come from, each the last write of its register before the read and after the nearest place
 * something jumps to. Null when it isn't that shape.
 */
private fun tapSite(code: List<Instruction>, flow: ControlFlow, targets: Set<Int>, read: Int, translated: FieldReference): TapSite? {
    val next = code.getOrNull(read + 1) ?: return null
    val at = when (next.opcode) {
        Opcode.INVOKE_INTERFACE -> read + 1
        Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32 -> flow.normal[read + 1].singleOrNull() ?: return null
        else -> return null
    }
    val call = code[at]
    val translate = call.call() ?: return null
    if (call.opcode != Opcode.INVOKE_INTERFACE || translate.returnType != "V" ||
        translate.parameterTypes.map(Any::toString) != listOf(ACTIVITY, translated.type, STRING, STRING)
    ) {
        return null
    }
    val handed = call as FiveRegisterInstruction
    if (handed.registerCount != 5 || handed.registerE != (code[read] as OneRegisterInstruction).registerA) return null
    val start = targets.filter { it <= read }.maxOrNull() ?: 0
    fun readInto(register: Int): FieldReference? = (read - 1 downTo start).firstOrNull { code[it].writes(register) }
        ?.let { code[it] }?.takeIf { it.opcode == Opcode.IGET_OBJECT }?.field()
    val delegate = readInto(handed.registerC) ?: return null
    val activity = readInto(handed.registerD)?.takeIf { it.type == ACTIVITY } ?: return null
    val first = readInto(handed.registerF)?.takeIf { it.type == STRING } ?: return null
    val second = readInto(handed.registerG)?.takeIf { it.type == STRING } ?: return null
    if (delegate.definingClass != activity.definingClass || first.definingClass != second.definingClass) return null
    return TapSite(activity, delegate, translate, first, second)
}

private class Render(val method: Method, val flag: FieldReference, val state: FieldReference, val text: FieldReference)

/**
 * [holder]'s one instance method that asks whether to show See translation: it reads a flag of the
 * comment, and when it's set reads the comment from [comment] and its translation state, and asks
 * the state's ordinal, or its number where the state is a boxed number (`LX/0EbH;->A0o` on
 * 386513489). The same method shows the comment's translated text when the state is [translated],
 * and else the text as written, which is [Render.text]. Null when no method, or more than one, is
 * that shape.
 */
private fun renderOf(holder: ClassDef, comment: FieldReference, translated: FieldReference): Render? {
    val found = holder.methods.filter { it.implementation != null && !AccessFlags.STATIC.isSet(it.accessFlags) }.mapNotNull { method ->
        val code = method.code()
        val gates = (0 until code.size - 4).filter { at ->
            val flag = code[at]
            val skip = code[at + 1]
            val load = code[at + 2]
            val state = code[at + 3]
            flag.opcode == Opcode.IGET_BOOLEAN && flag.field()?.definingClass == comment.type &&
                skip.opcode == Opcode.IF_EQZ && (skip as OneRegisterInstruction).registerA == (flag as TwoRegisterInstruction).registerA &&
                load.opcode == Opcode.IGET_OBJECT && load.field().sameAs(comment) &&
                state.opcode == Opcode.IGET_OBJECT && state.field()?.let { it.definingClass == comment.type && it.type == translated.type } == true &&
                (state as TwoRegisterInstruction).registerB == (load as TwoRegisterInstruction).registerA &&
                code[at + 4].call()?.let { asksState(it, translated.type) } == true
        }
        val gate = gates.singleOrNull() ?: return@mapNotNull null
        val state = code[gate + 3].field()!!
        val flow = ControlFlow.of(method)
        val texts = (0 until code.size - 3).mapNotNull { at ->
            if (code[at].opcode != Opcode.IGET_OBJECT || !code[at].field().sameAs(state) ||
                code[at + 1].opcode != Opcode.SGET_OBJECT || !code[at + 1].field().sameAs(translated) ||
                code[at + 2].opcode != Opcode.IF_NE
            ) {
                return@mapNotNull null
            }
            val shown = code[at + 3].takeIf { it.opcode == Opcode.IGET_OBJECT }?.field()
                ?.takeIf { it.definingClass == comment.type && it.type == STRING } ?: return@mapNotNull null
            val written = flow.normal[at + 2].firstOrNull()?.let { code[it] }?.takeIf { it.opcode == Opcode.IGET_OBJECT }?.field()
                ?.takeIf { it.definingClass == comment.type && it.type == STRING } ?: return@mapNotNull null
            written.takeIf { !it.sameAs(shown) }
        }.distinctBy { it.toString() }
        val text = texts.singleOrNull() ?: return@mapNotNull null
        Render(method, code[gate].field()!!, state, text)
    }
    return found.singleOrNull()
}

/** Whether [call] asks a state of [stateType] which one it is: an enum's ordinal, or a boxed number's int. */
private fun asksState(call: MethodReference, stateType: String): Boolean = when (stateType) {
    INTEGER -> call.name == "intValue" && call.definingClass in setOf(INTEGER, "Ljava/lang/Number;") && call.returnType == "I"
    else -> call.definingClass == ENUM && call.name == "ordinal"
}

/**
 * The header at the top of a post's comments that shows the post's caption with See translation and
 * hands a tap on it to the screen's caption translate call. [row] is the header's class and [render]
 * its method that asks whether to show See translation: it reads [offered], whether Instagram offers
 * a translation of the caption, and when it's set the caption's translation [state]. The row's own
 * fields hold the caption ([caption]) and the screen's comment actions ([delegate]), whose
 * [translate] takes the state asked for, the caption's [first] and [second] strings and its [handed]
 * flag, the way the header's tap hands them over. [first] is the caption as written. [original] and
 * [translated] are the state's SHOW_ORIGINAL and SHOW_TRANSLATION constants. On 460 [translate] takes
 * the caption alone and reads the rest off it, and a header may ask whether to show See translation
 * in a method of its own ([offers]), which the bridge then asks too.
 */
internal class CaptionRow(
    val row: String,
    val render: Method,
    val caption: FieldReference,
    val delegate: FieldReference,
    val translate: MethodReference,
    val first: FieldReference,
    val second: FieldReference,
    val handed: FieldReference,
    val offered: FieldReference,
    val state: FieldReference,
    val original: FieldReference,
    val translated: FieldReference,
    val offers: MethodReference? = null,
) {
    /** Whether [translate] takes the caption alone. */
    val whole: Boolean get() = translate.parameterTypes.size == 1
}

/** The method [fillTranslateBridges] gives a header whose own question ([CaptionRow.offers]) its bridges can't call. */
internal const val OFFERS_TRANSLATION = "hushgramOffersTranslation"

/** The event Instagram logs when See translation on the caption at the top of a post's comments is tapped. */
internal const val CAPTION_TAP = "instagram_comment_tap_on_caption_translation_button"

/**
 * Finds every header that shows a post's caption at the top of its comments and whose See
 * translation can be asked for the way its tap asks. A tap there reads [SHOW_TRANSLATION] and hands
 * it, with two strings and a flag of the caption, to the screen's comment actions: one interface
 * call taking (the state, String, String, boolean) and answering nothing (`LX/0eyo;->Hz2` on
 * 386314341), right after the read or through one goto. The actions are read from the header and
 * the rest from its caption in the few instructions before it. On 386314341 that's `LX/0EBw` and
 * `LX/0Mu2`.
 *
 * A header counts only when it keeps exactly one caption and exactly one of its own methods reads a
 * flag of the caption and, when that's set, the caption's state, the way it asks whether to show See
 * translation. Fails naming [patch] before anything changes when no header is left, or when a
 * caption or header is also one of [comments]' comments or rows, which the bridges couldn't tell
 * apart.
 *
 * On 460 the tap hands over the caption itself, and the screen's call reads the state, the strings
 * and the flag off it (`LX/1Kea;->FEP(LX/0Ck5;)` on 386614099, [wholeCaptionCall]). 459 already did
 * (`CommentListViewModel;->F7K(LX/0Dqr;)` on 386513489), with a numbered state.
 */
internal fun BytecodePatchContext.findCaptionRows(patch: String, comments: List<TranslateRow>): List<CaptionRow> {
    val states = translationStates(patch)
    val (original, translated) = states.original to states.translated
    val rows = LinkedHashMap<String, CaptionRow>()
    wholeCaptionCall(translated)?.let { headersHandingTheCaption(it, original, translated) }?.forEach { rows[it.row] = it }
    if (rows.isEmpty() && states.readers != null) return emptyList()
    for (tapClass in classesAccessing(translated.definingClass, translated.name, Opcode.SGET_OBJECT)) {
        for (tap in tapClass.methods) {
            if (tap.implementation == null) continue
            val code = tap.code()
            val reads = code.indices.filter { code[it].opcode == Opcode.SGET_OBJECT && code[it].field().sameAs(translated) }
            if (reads.isEmpty()) continue
            val flow = ControlFlow.of(tap)
            val targets = tap.jumpTargets()
            for (read in reads) {
                val site = captionSite(code, flow, targets, read, translated) ?: continue
                if (site.delegate.definingClass in rows) continue
                val holder = classDefByOrNull(site.delegate.definingClass) ?: continue
                val caption = holder.fields.filter { it.type == site.first.definingClass && !AccessFlags.STATIC.isSet(it.accessFlags) }
                    .singleOrNull() ?: continue
                val captionField = caption.asReference(holder.type)
                val gate = captionGateOf(holder, captionField, translated) ?: continue
                rows[holder.type] = CaptionRow(
                    holder.type, gate.method, captionField, site.delegate, site.translate, site.first, site.second,
                    site.flag, gate.flag, gate.state, original, translated,
                )
            }
        }
    }
    if (rows.isEmpty()) {
        throw PatchException("$patch: no caption header hands ${translated.definingClass}->${translated.name} to a translate call and shows See translation")
    }
    val commentTypes = comments.flatMap { listOf(it.row, it.comment.type) }.toSet()
    rows.values.firstOrNull { it.row in commentTypes || it.caption.type in commentTypes }?.let {
        throw PatchException("$patch: ${it.row} keeps its caption as ${it.caption.type}, which a comment row also is or keeps")
    }
    return rows.values.toList()
}

/**
 * The screen's translate call on 460, [translate], taking the caption alone, with what it reads off it:
 * the caption as written ([first]), its other string ([second]), its flag ([handed]) and its [state].
 */
private class WholeCaptionCall(
    val translate: MethodReference,
    val caption: String,
    val first: FieldReference,
    val second: FieldReference,
    val handed: FieldReference,
    val state: FieldReference,
)

/**
 * The call a tap on See translation in a caption header makes when it hands over the caption itself:
 * the one instance method logging [CAPTION_TAP] that takes one object, answers nothing and compares
 * with [translated]. It reads one flag, the caption as written and one more string, in that order, and
 * one state of the object, and one interface of its class declares it. It asks for the translation when
 * the state is SHOW_ORIGINAL and goes back to the original when it's SHOW_TRANSLATION, so the bridge's
 * own check of the state makes the ask the same as a tap's. Null on a build whose tap hands those over
 * one by one.
 */
private fun BytecodePatchContext.wholeCaptionCall(translated: FieldReference): WholeCaptionCall? {
    val taps = classesLoadingString(CAPTION_TAP).flatMap { it.methods }.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && method.implementation != null &&
            method.parameterTypes.singleOrNull()?.toString()?.startsWith("L") == true &&
            method.code().let { code ->
                code.indices.any { stringLoadedAt(code, it) == CAPTION_TAP } && code.any { it.opcode == Opcode.SGET_OBJECT && it.field().sameAs(translated) }
            }
    }
    val tap = taps.singleOrNull() ?: return null
    val caption = "${tap.parameterTypes[0]}"
    val code = tap.code()
    fun reads(opcode: Opcode, type: String) = code.filter { it.opcode == opcode }.mapNotNull { it.field() }
        .filter { it.definingClass == caption && it.type == type }.distinctBy { "$it" }
    val strings = reads(Opcode.IGET_OBJECT, STRING)
    if (strings.size != 2) return null
    val handed = reads(Opcode.IGET_BOOLEAN, "Z").singleOrNull() ?: return null
    val state = reads(Opcode.IGET_OBJECT, translated.type).singleOrNull() ?: return null
    val screen = classDefByOrNull(tap.definingClass)?.interfaces.orEmpty().filter { type ->
        classDefByOrNull(type)?.methods?.any { it.name == tap.name && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(caption) } == true
    }.singleOrNull() ?: return null
    return WholeCaptionCall(ImmutableMethodReference(screen, tap.name, listOf(caption), "V"), caption, strings[0], strings[1], handed, state)
}

/**
 * The headers whose tap hands their caption to [call]: the screen's actions and the caption are both
 * read from the header, each the last write of its register before the call and after the nearest
 * place something jumps to. The header keeps that one caption, and asks whether to show See
 * translation in its render ([captionGateOf]) or in a method of its own ([captionQuestionOf]).
 */
private fun BytecodePatchContext.headersHandingTheCaption(
    call: WholeCaptionCall,
    original: FieldReference,
    translated: FieldReference,
): List<CaptionRow> {
    val rows = LinkedHashMap<String, CaptionRow>()
    for (tap in methodsCalling(call.translate.definingClass, call.translate.name)) {
        val code = tap.code()
        val targets = tap.jumpTargets()
        for (at in code.indices) {
            if (code[at].opcode != Opcode.INVOKE_INTERFACE || code[at].call()?.toString() != "${call.translate}") continue
            val handed = code[at] as FiveRegisterInstruction
            val start = targets.filter { it <= at }.maxOrNull() ?: 0
            fun readInto(register: Int): FieldReference? = (at - 1 downTo start).firstOrNull { code[it].writes(register) }
                ?.let { code[it] }?.takeIf { it.opcode == Opcode.IGET_OBJECT }?.field()
            val delegate = readInto(handed.registerC)?.takeIf { it.type == call.translate.definingClass } ?: continue
            val caption = readInto(handed.registerD)?.takeIf { it.type == call.caption } ?: continue
            if (delegate.definingClass != caption.definingClass || caption.definingClass in rows) continue
            val holder = classDefByOrNull(caption.definingClass) ?: continue
            if (holder.fields.count { it.type == call.caption && !AccessFlags.STATIC.isSet(it.accessFlags) } != 1) continue
            val gate = captionGateOf(holder, caption, translated)?.takeIf { it.state.sameAs(call.state) }
            val question = if (gate == null) captionQuestionOf(holder, caption) ?: continue else null
            rows[holder.type] = CaptionRow(
                holder.type, gate?.method ?: question!!.render, caption, delegate, call.translate, call.first, call.second,
                call.handed, gate?.flag ?: question!!.flag, call.state, original, translated, question?.question,
            )
        }
    }
    return rows.values.toList()
}

private class CaptionQuestion(val render: Method, val question: MethodReference, val flag: FieldReference)

/**
 * [holder]'s own question of whether to show See translation on its [caption]: its one instance method
 * taking nothing and answering a boolean that reads the caption and one flag of it, and its one method
 * building what it shows, taking one object and answering one, that asks it (`LX/0DH1;->A0B` and
 * `->A0p` on 386614099, where the question is also no while the caption's translation shows some other
 * way). Null when [holder] isn't that shape.
 */
private fun captionQuestionOf(holder: ClassDef, caption: FieldReference): CaptionQuestion? {
    val own = holder.methods.filter { it.implementation != null && !AccessFlags.STATIC.isSet(it.accessFlags) }
    val (question, flag) = own.mapNotNull { method ->
        if (method.returnType != "Z" || method.parameterTypes.isNotEmpty()) return@mapNotNull null
        val code = method.code()
        if (code.none { it.opcode == Opcode.IGET_OBJECT && it.field().sameAs(caption) }) return@mapNotNull null
        val flags = code.filter { it.opcode == Opcode.IGET_BOOLEAN }.mapNotNull { it.field() }.filter { it.definingClass == caption.type }
        flags.distinctBy { "$it" }.singleOrNull()?.let { method to it }
    }.singleOrNull() ?: return null
    val render = own.singleOrNull { method ->
        method.returnType.startsWith("L") && method.parameterTypes.singleOrNull()?.toString()?.startsWith("L") == true && method.code().any { instruction ->
            instruction.call()?.let { it.definingClass == holder.type && it.name == question.name && it.parameterTypes.isEmpty() && it.returnType == "Z" } == true
        }
    } ?: return null
    return CaptionQuestion(render, ImmutableMethodReference(holder.type, question.name, emptyList(), "Z"), flag)
}

private class CaptionSite(
    val delegate: FieldReference,
    val translate: MethodReference,
    val first: FieldReference,
    val second: FieldReference,
    val flag: FieldReference,
)

/**
 * The caption translate call [read] of [translated] feeds in [code], with the fields its actions,
 * strings and flag come from, each the last write of its register before the read and after the
 * nearest place something jumps to. Null when it isn't that shape.
 */
private fun captionSite(code: List<Instruction>, flow: ControlFlow, targets: Set<Int>, read: Int, translated: FieldReference): CaptionSite? {
    val next = code.getOrNull(read + 1) ?: return null
    val at = when (next.opcode) {
        Opcode.INVOKE_INTERFACE -> read + 1
        Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32 -> flow.normal[read + 1].singleOrNull() ?: return null
        else -> return null
    }
    val call = code[at]
    val translate = call.call() ?: return null
    if (call.opcode != Opcode.INVOKE_INTERFACE || translate.returnType != "V" ||
        translate.parameterTypes.map(Any::toString) != listOf(translated.type, STRING, STRING, "Z")
    ) {
        return null
    }
    val handed = call as FiveRegisterInstruction
    if (handed.registerCount != 5 || handed.registerD != (code[read] as OneRegisterInstruction).registerA) return null
    val start = targets.filter { it <= read }.maxOrNull() ?: 0
    fun readInto(register: Int, opcode: Opcode): FieldReference? = (read - 1 downTo start).firstOrNull { code[it].writes(register) }
        ?.let { code[it] }?.takeIf { it.opcode == opcode }?.field()
    val delegate = readInto(handed.registerC, Opcode.IGET_OBJECT) ?: return null
    val first = readInto(handed.registerE, Opcode.IGET_OBJECT)?.takeIf { it.type == STRING } ?: return null
    val second = readInto(handed.registerF, Opcode.IGET_OBJECT)?.takeIf { it.type == STRING } ?: return null
    val flag = readInto(handed.registerG, Opcode.IGET_BOOLEAN)?.takeIf { it.type == "Z" } ?: return null
    if (first.definingClass != second.definingClass || first.definingClass != flag.definingClass ||
        delegate.definingClass == first.definingClass
    ) {
        return null
    }
    return CaptionSite(delegate, translate, first, second, flag)
}

private class CaptionGate(val method: Method, val flag: FieldReference, val state: FieldReference)

/** How many plain instructions may sit between the read of the caption's flag and the skip on it. */
private const val GATE_REACH = 3

private val PLAIN = setOf(
    Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST, Opcode.CONST_HIGH16,
    Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16, Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16,
)

/**
 * [holder]'s one instance method that asks whether to show See translation on its caption: it reads
 * a flag of the caption, skips when the flag is clear, and else reads the caption's translation state
 * off the same register. Null when no method, or more than one, does, or one does it with two flags.
 */
private fun captionGateOf(holder: ClassDef, caption: FieldReference, translated: FieldReference): CaptionGate? {
    val found = holder.methods.filter { it.implementation != null && !AccessFlags.STATIC.isSet(it.accessFlags) }.mapNotNull { method ->
        val code = method.code()
        val gates = code.indices.mapNotNull { at -> captionGateAt(code, at, caption.type, translated.type) }
            .distinctBy { (flag, state) -> "$flag $state" }
        val (flag, state) = gates.singleOrNull() ?: return@mapNotNull null
        CaptionGate(method, flag, state)
    }
    return found.singleOrNull()
}

/**
 * At [at], a boolean of a [captionType] read, a skip when it's clear no more than [GATE_REACH] plain
 * instructions on, and right after the skip a read of the caption's [stateType] state off the same
 * register: the flag and the state, or null.
 */
private fun captionGateAt(code: List<Instruction>, at: Int, captionType: String, stateType: String): Pair<FieldReference, FieldReference>? {
    val read = code[at]
    if (read.opcode != Opcode.IGET_BOOLEAN) return null
    val flag = read.field()?.takeIf { it.definingClass == captionType } ?: return null
    val value = (read as TwoRegisterInstruction).registerA
    val holder = read.registerB
    var skip = at + 1
    while (skip < code.size && code[skip].opcode != Opcode.IF_EQZ) {
        if (skip - at > GATE_REACH || code[skip].opcode !in PLAIN || code[skip].writes(value) || code[skip].writes(holder)) return null
        skip++
    }
    if ((code.getOrNull(skip) as? OneRegisterInstruction)?.registerA != value) return null
    val load = code.getOrNull(skip + 1)?.takeIf { it.opcode == Opcode.IGET_OBJECT } ?: return null
    if ((load as TwoRegisterInstruction).registerB != holder) return null
    val state = load.field()?.takeIf { it.definingClass == captionType && it.type == stateType } ?: return null
    return flag to state
}

/**
 * The actions a Compose comment list hands each comment and caption it shows, in place of a row object
 * of their own (`LX/0CkZ` on 386614099). Instagram makes one per list item, keeping the item as the
 * comment's and caption's supertype ([item]), the screen ([activity]) and the screen's comment actions
 * ([delegate]). A tap on a comment's See translation reads the comment off [item] and hands its IDs to
 * [comments]' translate call the way that row's own tap does, and a tap on the caption's hands the
 * caption to [caption]'s. [hooks] are the composables showing a comment or a caption with the actions.
 */
internal class ComposeActions(
    val holder: String,
    val item: FieldReference,
    val activity: FieldReference,
    val delegate: FieldReference,
    val comments: TranslateRow,
    val caption: CaptionRow?,
    val hooks: List<ComposeHook>,
) {
    /** The types [item] holds that the bridges read: a comment and, with [caption], a caption. */
    val shown: List<String> get() = listOfNotNull(comments.comment.type, caption?.caption?.type)
}

/** A static composable, [method], showing a list item, handed the item's actions as its parameter [index]. */
internal class ComposeHook(val method: MethodReference, val index: Int)

/**
 * Finds the actions of the Compose comment list (#920). On 460 a comments sheet may be drawn by Compose
 * (`CommentListBottomsheetComposeFragment`, picked per surface and account), a reel's among them, and
 * there no comment row object is made: a comment's See translation is a lambda reading the comment off
 * the list item's actions and handing the same screen, state and IDs to [TranslateRow.translate] as a
 * row's tap (`LX/0MG0;->A0B` on 386614099). The actions keep no comment of their own, only the item as
 * its supertype, so [findTranslateRows] leaves them out. Here they count when the tap reads that one
 * field and checks it's one of [rows]' comments, and the one method making them hands them to static
 * composables taking that comment or the caption of a [captions] header whose call takes the caption
 * alone (`LX/0Bk7;->A00` and `LX/0NLk;->A00`, called from `LX/0OFk;->invoke`). Empty on a build
 * without them.
 */
internal fun BytecodePatchContext.findComposeActions(patch: String, rows: List<TranslateRow>, captions: List<CaptionRow>): List<ComposeActions> {
    val states = translationStates(patch)
    val translated = states.translated
    val found = LinkedHashMap<String, ComposeActions>()
    for (tapClass in states.readers ?: classesAccessing(translated.definingClass, translated.name, Opcode.SGET_OBJECT)) {
        for (tap in tapClass.methods) {
            if (tap.implementation == null) continue
            val code = tap.code()
            val reads = code.indices.filter { code[it].opcode == Opcode.SGET_OBJECT && code[it].field().sameAs(translated) }
            if (reads.isEmpty()) continue
            val flow = ControlFlow.of(tap)
            val targets = tap.jumpTargets()
            for (read in reads) {
                val site = tapSite(code, flow, targets, read, translated) ?: continue
                val type = site.activity.definingClass
                if (type in found || rows.any { it.row == type }) continue
                val comments = rows.firstOrNull {
                    it.comment.type == site.first.definingClass && it.first.sameAs(site.first) && it.second.sameAs(site.second) &&
                        "${it.translate}" == "${site.translate}"
                } ?: continue
                val holder = classDefByOrNull(type) ?: continue
                val own = holder.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }
                if (own.any { it.type == comments.comment.type }) continue
                val above = superclassesOf(comments.comment.type)
                val item = own.singleOrNull { it.type in above }?.asReference(type) ?: continue
                if (code.none { it.opcode == Opcode.IGET_OBJECT && it.field().sameAs(item) } ||
                    code.none { it.opcode == Opcode.INSTANCE_OF && "${(it as ReferenceInstruction).reference}" == comments.comment.type }
                ) {
                    continue
                }
                val caption = captions.firstOrNull {
                    it.whole && it.offers == null && "${it.translate.definingClass}" == site.delegate.type &&
                        item.type in superclassesOf(it.caption.type)
                }
                val hooks = composablesHanded(holder, item, setOfNotNull(comments.comment.type, caption?.caption?.type))
                if (hooks.none { hook -> hook.method.parameterTypes.any { "$it" == comments.comment.type } }) continue
                found[type] = ComposeActions(type, item, site.activity, site.delegate, comments, caption, hooks)
            }
        }
    }
    return found.values.toList()
}

/** The superclasses of [type] the app has, nearest first. */
private fun BytecodePatchContext.superclassesOf(type: String): Set<String> {
    val found = LinkedHashSet<String>()
    var at = classDefByOrNull(type)?.superclass
    while (at != null && found.add(at)) at = classDefByOrNull(at)?.superclass
    return found
}

/**
 * The static composables the one method making [holder] and storing the list item in its [item] hands
 * them to: each takes one of [holder]'s interfaces once and one of [shown] once, answers nothing and has
 * code. Empty unless exactly one method makes [holder] that way.
 */
private fun BytecodePatchContext.composablesHanded(holder: ClassDef, item: FieldReference, shown: Set<String>): List<ComposeHook> {
    val makers = classesCreating(holder.type).flatMap { it.methods }.filter { method ->
        method.implementation != null && method.code().let { code ->
            code.any { it.opcode == Opcode.NEW_INSTANCE && "${(it as ReferenceInstruction).reference}" == holder.type } &&
                code.any { it.opcode == Opcode.IPUT_OBJECT && it.field().sameAs(item) }
        }
    }
    val maker = makers.singleOrNull() ?: return emptyList()
    val faces = holder.interfaces.toSet()
    return maker.code().filter { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE }.mapNotNull { it.call() }
        .mapNotNull { call ->
            val types = call.parameterTypes.map(Any::toString)
            if (call.returnType != "V" || types.count { it in shown } != 1) return@mapNotNull null
            val face = types.indices.singleOrNull { types[it] in faces } ?: return@mapNotNull null
            val method = classDefByOrNull(call.definingClass)?.methods?.singleOrNull {
                it.name == call.name && it.returnType == "V" && it.parameterTypes.map(Any::toString) == types
            } ?: return@mapNotNull null
            if (!AccessFlags.STATIC.isSet(method.accessFlags) || method.implementation == null) return@mapNotNull null
            ComposeHook(ImmutableMethodReference(call.definingClass, call.name, types, "V"), face)
        }.distinctBy { "${it.method}" }
}

/**
 * First in each composable showing a Compose list's comment or caption, hands the item's actions to
 * [SHOWN], read off its parameter at the start. Nothing jumps to a composable's start.
 */
internal fun BytecodePatchContext.noteShownComposeRows(compose: List<ComposeActions>) {
    for (hook in compose.flatMap { it.hooks }.distinctBy { "${it.method}" }) {
        val types = hook.method.parameterTypes.map(Any::toString)
        val method = mutableClassDefBy(hook.method.definingClass).methods.single {
            it.name == hook.method.name && it.returnType == "V" && it.parameterTypes.map(Any::toString) == types
        }
        if (0 in method.jumpTargets()) throw PatchException("$PATCH: ${hook.method} jumps back to its start")
        val register = types.take(hook.index).fold(0) { sum, type -> sum + if (type == "J" || type == "D") 2 else 1 }
        method.addInstructions(0, "invoke-static/range { p$register .. p$register }, $SHOWN")
    }
}

/**
 * The See translation link under a post's caption in the feed and in a profile's posts, the end of
 * the caption's footer ("2 days ago • See translation"). [span] is the link's class, one Instagram
 * makes only where it offers to translate the caption, holding the post ([media]) and the caption's
 * translation state at the time the link was made ([state]). Its [click] is its onClick, which
 * never reads the view it's handed and hands [state] and the post (458) or a model of it (459) to
 * the feed's event bus, which asks for the translation when [state] is [original]. [id] is the
 * post's id getter, the key the extension notes the caption under. [draw] is the class the span's
 * updateDrawState comes from. [caption] is the post's caption getter and [text] the caption's text
 * as written.
 */
internal class CaptionFooter(
    val span: String,
    val draw: String,
    val click: MethodReference,
    val state: FieldReference,
    val media: FieldReference,
    val id: MethodReference,
    val caption: MethodReference,
    val text: MethodReference,
    val original: FieldReference,
)

/** The names of the four constants of the feed caption's translation state. */
internal const val CAPTION_ORIGINAL = "Original"
private val CAPTION_STATE_NAMES = listOf(CAPTION_ORIGINAL, "Translated", "Loading", "PartiallyTranslated")

private val BytecodePatchContext.MEDIA: String get() = modelMedia
private const val VIEW = "Landroid/view/View;"
private const val TEXT_PAINT = "Landroid/text/TextPaint;"
private const val DRAW = "updateDrawState"
private const val PANDO_TREE = "Lcom/facebook/pando/TreeJNI;"
private const val PANDO_STRING = "getStringValueByHashCode"

/**
 * Finds the link that shows See translation under a feed post's caption: `LX/04QS` on 386513489,
 * `LX/07Mt` on 386513438 and `LX/04VV` on 386513440. Its state is the enum naming the four caption
 * translation states (`LX/05vJ` on 386513489), and its class is the one keeping exactly one of them
 * and one post, whose onClick never reads its view and builds one event from the state and the post,
 * each read off the link right there (459 hands a model of the post a static call makes from it,
 * `LX/0Pdb.A00` on 386513489), and hands the event to one of its own fields. 459's event no longer
 * carries the post's ID, so the key is the post's own id getter ([mediaIdGetter]). The caption's text
 * is read the way Instagram's own caption reads do, through the post's getter loading "caption"
 * ([captionText]). Fails naming [patch] before anything changes when no link, or more than one, is
 * that shape.
 */
internal fun BytecodePatchContext.findCaptionFooters(patch: String): List<CaptionFooter> {
    val states = enumConstants(CAPTION_STATE_NAMES.last(), CAPTION_STATE_NAMES, listOf(CAPTION_ORIGINAL))
    val original = states.singleOrNull()?.single()
        ?: throw PatchException("$patch: expected one enum naming the four caption translation states, found ${states.size}")
    val (caption, text) = captionText(patch)
    val footers = classesReadingType(original.definingClass).mapNotNull { span -> footerOf(span, original, caption, text) }
    return footers.takeIf { it.size == 1 }
        ?: throw PatchException("$patch: expected one link showing See translation under a feed caption, found ${footers.map { it.span }}")
}

/** [span] as a [CaptionFooter], or null when it isn't that shape. */
private fun BytecodePatchContext.footerOf(span: ClassDef, original: FieldReference, caption: MethodReference, text: MethodReference): CaptionFooter? {
    if (AccessFlags.ABSTRACT.isSet(span.accessFlags) || AccessFlags.INTERFACE.isSet(span.accessFlags)) return null
    val fields = span.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }
    val state = fields.singleOrNull { it.type == original.definingClass }?.asReference(span.type) ?: return null
    val media = fields.singleOrNull { it.type == MEDIA }?.asReference(span.type) ?: return null
    val click = span.methods.singleOrNull {
        it.name == "onClick" && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(VIEW) &&
            it.implementation != null && !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: return null
    val code = click.code()
    val self = click.implementation!!.registerCount - 2
    if (code.any { it.mentions(self + 1) }) return null
    fun writeAt(register: Int, before: Int): Int? = (before - 1 downTo 0).firstOrNull { code[it].writes(register) }
    fun readOff(register: Int, before: Int, from: Int): FieldReference? = writeAt(register, before)?.let { code[it] }
        ?.takeIf { it.opcode == Opcode.IGET_OBJECT && (it as TwoRegisterInstruction).registerB == from }?.field()
    // The post goes in as it is (458) or as what one static call answers for it alone (459's model of it).
    fun handsPost(register: Int, before: Int): Boolean {
        if (readOff(register, before, self).sameAs(media)) return true
        val made = writeAt(register, before)?.takeIf { it > 0 && code[it].opcode == Opcode.MOVE_RESULT_OBJECT } ?: return false
        val call = code[made - 1].takeIf { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE } ?: return false
        val post = call.registers().singleOrNull() ?: return false
        return readOff(post, made - 1, self).sameAs(media)
    }
    val built = code.indices.filter { at ->
        val made = code[at].call() ?: return@filter false
        if (code[at].opcode != Opcode.INVOKE_DIRECT && code[at].opcode != Opcode.INVOKE_DIRECT_RANGE || made.name != "<init>") return@filter false
        val types = made.parameterTypes.map(Any::toString)
        val handed = code[at].registers().takeIf { it.size == types.size + 1 } ?: return@filter false
        val slot = types.indexOf(state.type).takeIf { it >= 0 && it == types.lastIndexOf(state.type) } ?: return@filter false
        readOff(handed[slot + 1], at, self).sameAs(state) &&
            types.indices.any { it != slot && handsPost(handed[it + 1], at) }
    }
    val at = built.singleOrNull() ?: return null
    val event = code[at].registers()[0]
    val posted = (at + 1 until code.size).any { send ->
        val target = code[send].registers()
        code[send].opcode == Opcode.INVOKE_VIRTUAL && target.size == 2 && target[1] == event &&
            readOff(target[0], send, self)?.definingClass == span.type
    }
    if (!posted) return null
    val id = mediaIdGetter() ?: return null
    val draw = span.superclass ?: return null
    if (span.methods.none { it.isDraw() } && drawnBy(draw) == null) return null
    return CaptionFooter(span.type, draw, ImmutableMethodReference(span.type, click.name, click.parameterTypes, "V"),
        state, media, ImmutableMethodReference(MEDIA, id.name, emptyList(), STRING), caption, text, original)
}

/** Whether this is an instance updateDrawState(TextPaint) with code that a subclass may override. */
private fun Method.isDraw() = name == DRAW && returnType == "V" && parameterTypes.map(Any::toString) == listOf(TEXT_PAINT) &&
    implementation != null && !AccessFlags.STATIC.isSet(accessFlags) && !AccessFlags.FINAL.isSet(accessFlags) &&
    !AccessFlags.PRIVATE.isSet(accessFlags)

/** The first of [type] and its app superclasses declaring [isDraw], or null when none does. */
private fun BytecodePatchContext.drawnBy(type: String): String? {
    var at: String? = type
    while (at != null) {
        val classDef = classDefByOrNull(at) ?: return null
        if (classDef.methods.any { it.isDraw() }) return at
        at = classDef.superclass
    }
    return null
}

/**
 * The post's caption getter, its one method taking nothing that loads "caption" and answers an
 * interface a Pando tree class it names implements, and that interface's read of the caption's
 * text, the one the tree class answers by reading its "text" string. `Media.A32` and `LX/08PR.DnR`
 * on 386314341.
 */
private fun BytecodePatchContext.captionText(patch: String): Pair<MethodReference, MethodReference> {
    val media = classDefByOrNull(MEDIA) ?: throw PatchException("$patch: no $MEDIA")
    val found = media.methods.filter {
        it.parameterTypes.isEmpty() && it.implementation != null && !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType.startsWith("L")
    }.mapNotNull { getter ->
        val code = getter.code()
        if (code.indices.none { stringLoadedAt(code, it) == "caption" }) return@mapNotNull null
        val caption = classDefByOrNull(getter.returnType)?.takeIf { AccessFlags.INTERFACE.isSet(it.accessFlags) } ?: return@mapNotNull null
        val tree = code.mapNotNull { (it as? ReferenceInstruction)?.reference as? TypeReference }
            .filter { it.type != caption.type }.mapNotNull { classDefByOrNull(it.type) }
            .filter { caption.type in it.interfaces }.distinctBy { it.type }.singleOrNull() ?: return@mapNotNull null
        val read = tree.methods.singleOrNull { it.readsText() } ?: return@mapNotNull null
        caption.methods.singleOrNull { it.name == read.name && it.parameterTypes.isEmpty() && it.returnType == STRING } ?: return@mapNotNull null
        ImmutableMethodReference(MEDIA, getter.name, emptyList(), getter.returnType) to
            ImmutableMethodReference(caption.type, read.name, emptyList(), STRING)
    }
    if (found.isEmpty()) heldCaptionText()?.let { return it }
    return found.singleOrNull() ?: throw PatchException("$patch: expected one caption getter on $MEDIA, found ${found.size}")
}

/**
 * [captionText] on 458, where Media holds its caption: the getter [heldGetter] writes for it, when the
 * held caption is an interface that the tree class its refresh case asks for implements, and that
 * interface's read of the text the tree class answers by reading its "text" string.
 */
private fun BytecodePatchContext.heldCaptionText(): Pair<MethodReference, MethodReference>? {
    val held = heldField(MEDIA, "caption") ?: return null
    val caption = classDefByOrNull(held.value.type)?.takeIf { AccessFlags.INTERFACE.isSet(it.accessFlags) } ?: return null
    val tree = held.caseTypes.filter { it != caption.type }.mapNotNull { classDefByOrNull(it) }
        .filter { caption.type in it.interfaces }.distinctBy { it.type }.singleOrNull() ?: return null
    val read = tree.methods.singleOrNull { it.readsText() } ?: return null
    caption.methods.singleOrNull { it.name == read.name && it.parameterTypes.isEmpty() && it.returnType == STRING } ?: return null
    val getter = heldGetter(MEDIA, "caption") ?: return null
    return ImmutableMethodReference(MEDIA, getter.name, emptyList(), getter.returnType) to
        ImmutableMethodReference(caption.type, read.name, emptyList(), STRING)
}

/** Whether this takes nothing and answers its Pando tree's "text" string. */
private fun Method.readsText(): Boolean {
    if (parameterTypes.isNotEmpty() || returnType != STRING || AccessFlags.STATIC.isSet(accessFlags)) return false
    val code = code()
    return code.any { (it as? NarrowLiteralInstruction)?.narrowLiteral == "text".hashCode() } &&
        code.any { call -> call.call()?.let { it.definingClass == PANDO_TREE && it.name == PANDO_STRING } == true }
}

/**
 * Gives each footer link an updateDrawState that hands the link to [SHOWN] first and then draws it
 * as before, so the link is noted each time Instagram draws the caption's footer. A link declaring
 * its own gets the hook first in it instead.
 */
internal fun BytecodePatchContext.noteShownFooters(footers: List<CaptionFooter>) {
    for (footer in footers) {
        val span = mutableClassDefBy(footer.span)
        val own = span.methods.singleOrNull { it.isDraw() }
        if (own != null) {
            if (0 in own.jumpTargets()) throw PatchException("$PATCH: ${footer.span}->$DRAW jumps back to its start")
            own.addInstructions(0, "invoke-static/range { p0 .. p0 }, $SHOWN")
            continue
        }
        span.methods.add(
            ImmutableMethod(
                footer.span, DRAW, listOf(ImmutableMethodParameter(TEXT_PAINT, null, null)), "V",
                AccessFlags.PUBLIC.value, null, emptySet(),
                ImmutableMethodImplementation(2, emptyList(), null, null),
            ).toMutable().apply {
                addInstructions(
                    0,
                    """
                        invoke-static/range { p0 .. p0 }, $SHOWN
                        invoke-super { p0, p1 }, ${footer.draw}->$DRAW($TEXT_PAINT)V
                        return-void
                    """,
                )
            },
        )
    }
}

private val rowsFound = java.util.WeakHashMap<BytecodePatchContext, List<TranslateRow>>()
private val captionsFound = java.util.WeakHashMap<BytecodePatchContext, List<CaptionRow>>()
private val footersFound = java.util.WeakHashMap<BytecodePatchContext, List<CaptionFooter>>()

/** [findTranslateRows], read once per patching from the stock code. A refusal isn't kept. */
internal fun BytecodePatchContext.translateRows(patch: String): List<TranslateRow> =
    synchronized(rowsFound) { rowsFound.getOrPut(this) { findTranslateRows(patch) } }

/** [findCaptionRows] beside [translateRows], read once per patching from the stock code. A refusal isn't kept. */
internal fun BytecodePatchContext.captionRows(patch: String): List<CaptionRow> {
    val comments = translateRows(patch)
    return synchronized(captionsFound) { captionsFound.getOrPut(this) { findCaptionRows(patch, comments) } }
}

/** [findCaptionFooters], read once per patching from the stock code. A refusal isn't kept. */
internal fun BytecodePatchContext.captionFooters(patch: String): List<CaptionFooter> =
    synchronized(footersFound) { footersFound.getOrPut(this) { findCaptionFooters(patch) } }

private val composeFound = java.util.WeakHashMap<BytecodePatchContext, List<ComposeActions>>()

/** [findComposeActions] beside [translateRows] and [captionRows], read once per patching from the stock code. */
internal fun BytecodePatchContext.composeActions(patch: String): List<ComposeActions> {
    val rows = translateRows(patch)
    val captions = captionRows(patch)
    return synchronized(composeFound) { composeFound.getOrPut(this) { findComposeActions(patch, rows, captions) } }
}

/**
 * First in each comment row's and caption header's render, hands the row to [SHOWN], which notes
 * the comment or caption and, when it's due, asks for its translation through the bridges
 * [fillTranslateBridges] writes. Nothing jumps to a render's start, and the hook reads only the row
 * itself, so no register is borrowed.
 */
internal fun BytecodePatchContext.noteShownComments(rows: List<TranslateRow>, captions: List<CaptionRow>) {
    for ((type, stock) in rows.map { it.row to it.render } + captions.map { it.row to it.render }) {
        val render = mutableClassDefBy(type).methods.single {
            it.name == stock.name && it.returnType == stock.returnType &&
                it.parameterTypes.map(Any::toString) == stock.parameterTypes.map(Any::toString)
        }
        if (0 in render.jumpTargets()) throw PatchException("$PATCH: $type->${render.name} jumps back to its start")
        render.addInstructions(0, "invoke-static/range { p0 .. p0 }, $SHOWN")
    }
}

/**
 * Fills [AUTO_TRANSLATE_NATIVE]'s reads of [rows], [captions], [footers] and what they show, each
 * a run of instance-of checks answering null, or 0, for anything else:
 * - comment(row), a comment row's comment, a caption header's caption, or a footer link itself;
 * - state(comment), its translation state, or null unless Instagram offers a translation (a footer
 *   link is only made where it does, so its state is the one it was made with);
 * - first(comment) and second(comment), the two strings the row's tap hands over, a comment's IDs,
 *   a caption's text and its other string, and a footer's post ID and nothing, and text(comment),
 *   what it says as written;
 * - translate(row), which asks for the translation the way a tap on See translation does, only
 *   while the row has its actions (and a comment row its screen) and what it shows offers a
 *   translation still showing as written, and answers 1 when it asked. A footer link asks through
 *   its own onClick, with no view, which it never reads.
 *
 * A Compose list's item actions ([compose]) go as a row: comment(row) is the item when it's a comment
 * or a caption the bridges read, and translate(row) asks for it the way its own tap does.
 */
internal fun BytecodePatchContext.fillTranslateBridges(
    rows: List<TranslateRow>,
    captions: List<CaptionRow>,
    footers: List<CaptionFooter>,
    compose: List<ComposeActions> = emptyList(),
) {
    // A header's own question is private, so the bridge asks it through a method of the header's.
    for (caption in captions) {
        val question = caption.offers ?: continue
        val header = mutableClassDefBy(caption.row)
        val asked = header.methods.single { it.name == question.name && it.parameterTypes.isEmpty() && it.returnType == "Z" }
        val asks = if (AccessFlags.PRIVATE.isSet(asked.accessFlags)) "invoke-direct" else "invoke-virtual"
        header.methods.add(
            ImmutableMethod(
                caption.row, OFFERS_TRANSLATION, emptyList(), "Z", AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, emptySet(),
                ImmutableMethodImplementation(2, emptyList(), null, null),
            ).toMutable().apply { addInstructions(0, "$asks { p0 }, $question\nmove-result v0\nreturn v0") },
        )
    }

    val comments = rows.distinctBy { it.comment.type }
    val models = captions.distinctBy { it.caption.type }
    val links = footers.distinctBy { it.span }

    fillStub(AUTO_TRANSLATE_NATIVE, "comment", OBJECT, 2, buildString {
        for ((index, held) in (rows.map { it.comment } + captions.map { it.caption }).withIndex()) {
            appendLine("instance-of v0, p0, ${held.definingClass}")
            appendLine("if-eqz v0, :next_$index")
            appendLine("check-cast p0, ${held.definingClass}")
            appendLine("iget-object v0, p0, $held")
            appendLine("return-object v0")
            appendLine(":next_$index")
        }
        compose.forEachIndexed { index, actions ->
            appendLine("instance-of v0, p0, ${actions.holder}")
            appendLine("if-eqz v0, :compose_$index")
            appendLine("check-cast p0, ${actions.holder}")
            appendLine("iget-object p0, p0, ${actions.item}")
            for (shown in actions.shown) {
                appendLine("instance-of v0, p0, $shown")
                appendLine("if-nez v0, :compose_item_$index")
            }
            appendLine("const/4 v0, 0x0")
            appendLine("return-object v0")
            appendLine(":compose_item_$index")
            appendLine("return-object p0")
            appendLine(":compose_$index")
        }
        links.forEachIndexed { index, link ->
            appendLine("instance-of v0, p0, ${link.span}")
            appendLine("if-eqz v0, :link_$index")
            appendLine("return-object p0")
            appendLine(":link_$index")
        }
        appendLine("const/4 v0, 0x0")
        appendLine("return-object v0")
    })

    fillStub(AUTO_TRANSLATE_NATIVE, "state", OBJECT, 2, buildString {
        for ((index, gate) in (comments.map { it.flag to it.state } + models.map { it.offered to it.state }).withIndex()) {
            val (flag, state) = gate
            appendLine("instance-of v0, p0, ${state.definingClass}")
            appendLine("if-eqz v0, :next_$index")
            appendLine("check-cast p0, ${state.definingClass}")
            appendLine("iget-boolean v0, p0, $flag")
            appendLine("if-eqz v0, :none")
            appendLine("iget-object v0, p0, $state")
            appendLine("return-object v0")
            appendLine(":next_$index")
        }
        links.forEachIndexed { index, link ->
            appendLine("instance-of v0, p0, ${link.span}")
            appendLine("if-eqz v0, :link_$index")
            appendLine("check-cast p0, ${link.span}")
            appendLine("iget-object v0, p0, ${link.state}")
            appendLine("return-object v0")
            appendLine(":link_$index")
        }
        appendLine(":none")
        appendLine("const/4 v0, 0x0")
        appendLine("return-object v0")
    })

    val reads = listOf<Triple<String, (TranslateRow) -> FieldReference, (CaptionRow) -> FieldReference>>(
        Triple("first", { it.first }, { it.first }),
        Triple("second", { it.second }, { it.second }),
        Triple("text", { it.text }, { it.first }),
    )
    for ((name, comment, caption) in reads) {
        fillStub(AUTO_TRANSLATE_NATIVE, name, STRING, 2, buildString {
            for ((index, field) in (comments.map(comment) + models.map(caption)).withIndex()) {
                appendLine("instance-of v0, p0, ${field.definingClass}")
                appendLine("if-eqz v0, :next_$index")
                appendLine("check-cast p0, ${field.definingClass}")
                appendLine("iget-object v0, p0, $field")
                appendLine("return-object v0")
                appendLine(":next_$index")
            }
            links.forEachIndexed { index, link ->
                if (name == "second") return@forEachIndexed
                appendLine("instance-of v0, p0, ${link.span}")
                appendLine("if-eqz v0, :link_$index")
                appendLine("check-cast p0, ${link.span}")
                appendLine("iget-object v0, p0, ${link.media}")
                appendLine("if-eqz v0, :none")
                if (name == "first") {
                    appendLine("invoke-virtual { v0 }, ${link.id}")
                    appendLine("move-result-object v0")
                } else {
                    appendLine("invoke-virtual { v0 }, ${link.caption}")
                    appendLine("move-result-object v0")
                    appendLine("if-eqz v0, :none")
                    appendLine("invoke-interface { v0 }, ${link.text}")
                    appendLine("move-result-object v0")
                }
                appendLine("return-object v0")
                appendLine(":link_$index")
            }
            appendLine(":none")
            appendLine("const/4 v0, 0x0")
            appendLine("return-object v0")
        })
    }

    fillStub(AUTO_TRANSLATE_NATIVE, "translate", "I", 7, buildString {
        rows.forEachIndexed { index, row ->
            appendLine("instance-of v0, p0, ${row.row}")
            appendLine("if-eqz v0, :next_$index")
            appendLine("check-cast p0, ${row.row}")
            appendLine("iget-object v0, p0, ${row.comment}")
            appendLine("if-eqz v0, :none")
            appendLine("iget-boolean v1, v0, ${row.flag}")
            appendLine("if-eqz v1, :none")
            appendLine("iget-object v1, v0, ${row.state}")
            appendLine("sget-object v2, ${row.original}")
            appendLine("if-ne v1, v2, :none")
            appendLine("iget-object v1, p0, ${row.activity}")
            appendLine("if-eqz v1, :none")
            appendLine("iget-object v2, p0, ${row.delegate}")
            appendLine("if-eqz v2, :none")
            appendLine("iget-object v3, v0, ${row.first}")
            appendLine("iget-object v4, v0, ${row.second}")
            appendLine("sget-object v0, ${row.translated}")
            appendLine("invoke-interface { v2, v1, v0, v3, v4 }, ${row.translate}")
            appendLine("const/4 v0, 0x1")
            appendLine("return v0")
            appendLine(":next_$index")
        }
        captions.forEachIndexed { index, row ->
            appendLine("instance-of v0, p0, ${row.row}")
            appendLine("if-eqz v0, :caption_$index")
            appendLine("check-cast p0, ${row.row}")
            appendLine("iget-object v0, p0, ${row.caption}")
            appendLine("if-eqz v0, :none")
            appendLine("iget-boolean v1, v0, ${row.offered}")
            appendLine("if-eqz v1, :none")
            appendLine("iget-object v1, v0, ${row.state}")
            appendLine("sget-object v2, ${row.original}")
            appendLine("if-ne v1, v2, :none")
            if (row.offers != null) {
                appendLine("invoke-virtual { p0 }, ${row.row}->$OFFERS_TRANSLATION()Z")
                appendLine("move-result v1")
                appendLine("if-eqz v1, :none")
            }
            appendLine("iget-object v2, p0, ${row.delegate}")
            appendLine("if-eqz v2, :none")
            if (row.whole) {
                appendLine("invoke-interface { v2, v0 }, ${row.translate}")
            } else {
                appendLine("iget-object v3, v0, ${row.first}")
                appendLine("iget-object v4, v0, ${row.second}")
                appendLine("iget-boolean v5, v0, ${row.handed}")
                appendLine("sget-object v1, ${row.translated}")
                appendLine("invoke-interface { v2, v1, v3, v4, v5 }, ${row.translate}")
            }
            appendLine("const/4 v0, 0x1")
            appendLine("return v0")
            appendLine(":caption_$index")
        }
        compose.forEachIndexed { index, actions ->
            val row = actions.comments
            appendLine("instance-of v0, p0, ${actions.holder}")
            appendLine("if-eqz v0, :compose_$index")
            appendLine("check-cast p0, ${actions.holder}")
            appendLine("iget-object v0, p0, ${actions.item}")
            appendLine("if-eqz v0, :none")
            appendLine("instance-of v1, v0, ${row.comment.type}")
            appendLine("if-eqz v1, :compose_caption_$index")
            appendLine("check-cast v0, ${row.comment.type}")
            appendLine("iget-boolean v1, v0, ${row.flag}")
            appendLine("if-eqz v1, :none")
            appendLine("iget-object v1, v0, ${row.state}")
            appendLine("sget-object v2, ${row.original}")
            appendLine("if-ne v1, v2, :none")
            appendLine("iget-object v1, p0, ${actions.activity}")
            appendLine("if-eqz v1, :none")
            appendLine("iget-object v2, p0, ${actions.delegate}")
            appendLine("if-eqz v2, :none")
            appendLine("iget-object v3, v0, ${row.first}")
            appendLine("iget-object v4, v0, ${row.second}")
            appendLine("sget-object v0, ${row.translated}")
            appendLine("invoke-interface { v2, v1, v0, v3, v4 }, ${row.translate}")
            appendLine("const/4 v0, 0x1")
            appendLine("return v0")
            appendLine(":compose_caption_$index")
            val caption = actions.caption
            if (caption == null) {
                appendLine("goto :none")
            } else {
                appendLine("instance-of v1, v0, ${caption.caption.type}")
                appendLine("if-eqz v1, :none")
                appendLine("check-cast v0, ${caption.caption.type}")
                appendLine("iget-boolean v1, v0, ${caption.offered}")
                appendLine("if-eqz v1, :none")
                appendLine("iget-object v1, v0, ${caption.state}")
                appendLine("sget-object v2, ${caption.original}")
                appendLine("if-ne v1, v2, :none")
                appendLine("iget-object v2, p0, ${actions.delegate}")
                appendLine("if-eqz v2, :none")
                appendLine("invoke-interface { v2, v0 }, ${caption.translate}")
                appendLine("const/4 v0, 0x1")
                appendLine("return v0")
            }
            appendLine(":compose_$index")
        }
        links.forEachIndexed { index, link ->
            appendLine("instance-of v0, p0, ${link.span}")
            appendLine("if-eqz v0, :link_$index")
            appendLine("check-cast p0, ${link.span}")
            appendLine("iget-object v1, p0, ${link.state}")
            appendLine("sget-object v2, ${link.original}")
            appendLine("if-ne v1, v2, :none")
            appendLine("iget-object v1, p0, ${link.media}")
            appendLine("if-eqz v1, :none")
            appendLine("const/4 v1, 0x0")
            appendLine("invoke-virtual { p0, v1 }, ${link.click}")
            appendLine("const/4 v0, 0x1")
            appendLine("return v0")
            appendLine(":link_$index")
        }
        appendLine(":none")
        appendLine("const/4 v0, 0x0")
        appendLine("return v0")
    })
}

private fun com.android.tools.smali.dexlib2.iface.Field.asReference(definingClass: String): FieldReference =
    com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference(definingClass, name, type)

private fun Instruction.writes(register: Int) = opcode.setsRegister() &&
    (this as? OneRegisterInstruction)?.let { it.registerA == register || opcode.setsWideRegister() && it.registerA + 1 == register } == true

/** The registers a call hands over, in order. */
private fun Instruction.registers(): List<Int> = when (this) {
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}

/** Whether this reads or writes [register] in any of its operands. */
private fun Instruction.mentions(register: Int): Boolean = when (this) {
    is RegisterRangeInstruction, is FiveRegisterInstruction -> register in registers()
    else -> (this as? OneRegisterInstruction)?.registerA == register || (this as? TwoRegisterInstruction)?.registerB == register ||
        (this as? ThreeRegisterInstruction)?.registerC == register
}

/**
 * Comments Instagram offers to translate, and a post's caption where Instagram shows See translation
 * under it, are translated as they show, as if See translation had been tapped (#920). See
 * AutoTranslate in the extension.
 *
 * Each comment row's and caption header's render goes to the extension first, and so does the See
 * translation link under a feed caption each time it's drawn. A comments sheet Instagram draws with
 * Compose hands each comment's and caption's item actions over from its composables instead. The
 * extension reads the translation state and asks for a translation the way the row's or link's own
 * See translation does, through Instagram's own translate call, one at a time. In the default
 * selection with its switch off.
 */
@Suppress("unused")
val autoTranslateCommentsPatch = bytecodePatch(
    name = "Translate comments automatically",
    description = "Comments and post captions Instagram offers to translate are translated as they show, as if " +
        "you'd tapped See translation, one a second. You can list languages to leave alone. Starts off. Turn it " +
        "on in HushGram settings > Comments. Meta can see this one.",
) {
    category("Comments")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(AUTO_TRANSLATE_STATUS)
        val rows = translateRows(PATCH)
        val captions = captionRows(PATCH)
        val footers = captionFooters(PATCH)
        val compose = composeActions(PATCH)
        if (compose.isEmpty()) patchLog.warning("$PATCH: no Compose comment list found, so comments it draws stay as written.")
        fillTranslateBridges(rows, captions, footers, compose)
        noteShownComments(rows, captions)
        noteShownComposeRows(compose)
        noteShownFooters(footers)
        enableStatus(AUTO_TRANSLATE_STATUS)
    }
}
