/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.mediawalk

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.direct.reels.MEDIA
import app.morphe.patches.instagram.direct.reels.MESSAGE_ID
import app.morphe.patches.instagram.download.mediaIdCall
import app.morphe.patches.instagram.direct.reels.THREAD_KEY
import app.morphe.patches.instagram.download.pandoGetter
import app.morphe.patches.instagram.feed.carousel.REBOUND_VIEW_PAGER
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCallingInto
import app.morphe.patches.instagram.misc.extension.classesCreating
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.methodsCalling
import app.morphe.patches.instagram.misc.extension.parameterRegister
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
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
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import app.morphe.patches.instagram.misc.extension.modelMediaCache

private const val PATCH = "Swipe through a chat's photos and posts"
internal const val MEDIA_WALK = "$EXTENSION_PACKAGE/direct/ChatMediaWalk;"
internal const val WALK_OPEN = "$MEDIA_WALK->open(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/List;I)Ljava/util/List;"
internal const val WALK_START = "$MEDIA_WALK->startIndex()I"
internal const val WALK_PAGER = "$MEDIA_WALK->pager(Ljava/lang/Object;)V"
internal const val WALK_HOLD = "$MEDIA_WALK->holdDismiss()I"
internal const val WALK_TAP = "$MEDIA_WALK->tap(Ljava/lang/Object;Ljava/lang/Object;Landroid/view/View;Ljava/lang/Object;)I"

/** Loaded where a tap on a post shared to a chat opens it, past the chat's tap delegate, which hands the tap on. */
internal const val SHARED_OPEN = "sparse_media_viewer_reply_thread_subtype"

/** The chat's media viewer. Redex keeps its name, and it holds the session, the activity and the page builder. */
internal const val MEDIA_VIEWER = "Lcom/instagram/direct/fragment/permanentmedia/DirectAggregatedMediaViewerController;"

/** Loaded by the drag delegate of the viewer, which also decides whether a swipe up or down starts a dismiss. */
internal const val DRAG_NAN = "DirectMediaViewerDragControllerDelegate.onDrag scale is NaN"

/** Loaded by the reader of the attachment a shared post holds, among a few others that take something else. */
internal const val ATTACHMENT_CAST = "null cannot be cast to non-null type com.instagram.direct.model.GenericFBAttachment"

/** Loaded by the store that reads a chat's messages: in the reader itself or in a helper of it, depending on the build. */
internal const val THREAD_ENTRY = "ThreadEntry not found"

/** What Instagram's converter of a shared post's attachment to media asks for its media. */
internal val BytecodePatchContext.MEDIA_CACHE: String get() = modelMediaCache

private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
private const val ACTIVITY = "Landroidx/fragment/app/FragmentActivity;"
private const val PREVIEW_IMAGE = "Lcom/instagram/model/mediasize/ExtendedImageUrl;"
private const val IMAGE_INFO = "Lcom/instagram/model/mediasize/ImageInfo;"
private const val LIST = "Ljava/util/List;"
private const val INTEGER = "Ljava/lang/Integer;"
private const val LONG = "Ljava/lang/Long;"
private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"
private const val RECT = "Landroid/graphics/RectF;"
private const val VIEW = "Landroid/view/View;"
private const val CONTEXT = "Landroid/content/Context;"

/** How many arguments the page builder's call takes up to 457, and where Instagram's flags at its end start. */
private const val PAGE_ARGUMENTS = 20
private const val FIRST_FIXED_FLAG = 15

/**
 * What a tap on a photo that isn't AI generated hands those flags. The plain reader's own are no model,
 * since the first of its flags makes a small round page with no header.
 */
private val PAGE_FLAGS = listOf(0, 1, 0, 0, 1)

/** The plain reader's own five, which say where the flags sit in a builder that takes more than them. */
private val PLAIN_FLAGS = listOf(1, 0, 0, 1, 1)

private val CONSTANTS = setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST)
private const val BOOLEAN_FALSE = "Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;"

/** What the shared post's stub hands the page builder for one argument. */
internal enum class PageArgument { BUILDER, NOTHING, YES, FALSE_BOX, MEDIA, KIND, TYPE, TIME, SENDER, FIRST_TEXT, SECOND_TEXT }

/** The registers the shared post's stub keeps ahead of the builder's arguments: the message, two to work in, a wide pair's half and the media. */
internal const val SHARED_ITEM_BASE = 5

/** One of the extension's stubs: what its body becomes, and the registers that needs, its parameters among them. */
internal class WalkStub(val name: String, val registers: Int, val body: String)

/** Everything the patch writes into a build, read in full before it changes anything. */
internal class MediaWalkSite(
    val open: Method,
    val key: String,
    val mode: String,
    val list: String,
    val index: String,
    val albumMode: String,
    val pagerWrite: Int,
    val pagerRegister: Int,
    val hold: Method,
    val tap: Method,
    val tapRect: String,
    val tapView: String,
    val tapIdentifier: String,
    val stubs: List<WalkStub>,
)

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Method.types(): List<String> = parameterTypes.map(Any::toString)

private fun Method.isStatic(): Boolean = AccessFlags.STATIC.isSet(accessFlags)

private fun Instruction.field(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun Instruction.called(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun FieldReference.text(): String = "$definingClass->$name:$type"

private fun MethodReference.text(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

/**
 * Where [register] was written last in the listed code before [before], past any moves and from a
 * move-result to its invoke, or -1 when nothing did and it holds what the method was given.
 */
private fun originAt(code: List<Instruction>, before: Int, register: Int): Int {
    var wanted = register
    for (at in before - 1 downTo 0) {
        val step = code[at]
        if (!step.opcode.setsRegister()) continue
        val written = (step as? OneRegisterInstruction)?.registerA ?: continue
        if (written != wanted && !(step.opcode.setsWideRegister() && written + 1 == wanted)) continue
        when (step.opcode) {
            Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16, Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16 ->
                wanted = (step as TwoRegisterInstruction).registerB
            Opcode.MOVE_RESULT, Opcode.MOVE_RESULT_OBJECT, Opcode.MOVE_RESULT_WIDE -> return at - 1
            else -> return at
        }
    }
    return -1
}

/** The single register a call of the form with up to five registers reads first. */
private fun firstArgument(step: Instruction): Int =
    (step as? FiveRegisterInstruction)?.registerC ?: refuse("$step has no argument register")

/**
 * The viewer's opener: the one method handed a chat's key and the list of pages, which it stores the
 * key from. Its first Integer picks how it pages (0 an album it was given, 1 a chat's media it asks
 * the repository for, which would replace the list).
 */
private fun openerOf(viewer: ClassDef): Method = viewer.methods.singleOrNull { method ->
    !method.isStatic() && method.returnType == "V" && THREAD_KEY in method.types() && LIST in method.types() &&
        method.code().any { it.opcode == Opcode.IPUT_OBJECT && it.field()?.definingClass == MEDIA_VIEWER && it.field()?.type == THREAD_KEY }
} ?: refuse("$MEDIA_VIEWER has no one method taking a $THREAD_KEY and a $LIST and storing the key")

private fun Method.onlyParameter(type: String): Int =
    types().indices.singleOrNull { types()[it] == type } ?: refuse("$name takes no one $type: ${types()}")

/**
 * The viewer's opener writes the album mode to its mode field before anything else, then the mode
 * it was handed, so the first write says which value a walk has to hand it.
 */
private fun albumModeIn(open: Method, mode: Int): FieldReference {
    val code = open.code()
    val write = code.indexOfFirst { it.opcode == Opcode.IPUT_OBJECT && it.field()?.definingClass == MEDIA_VIEWER && it.field()?.type == INTEGER }
    if (write < 1) refuse("${open.name} writes no Integer field of the viewer")
    val value = code[write - 1]
    if (value.opcode != Opcode.SGET_OBJECT || value.field()?.type != INTEGER ||
        (value as OneRegisterInstruction).registerA != (code[write] as TwoRegisterInstruction).registerA
    ) refuse("${open.name} writes its mode field from something other than a constant")
    val register = open.parameterRegisterNumber(mode)
    val readsMode = code.take(write).any { step ->
        step.opcode == Opcode.MOVE_OBJECT_FROM16 && (step as TwoRegisterInstruction).registerB == register
    }
    if (!readsMode) refuse("${open.name} doesn't read its first Integer ahead of its mode field")
    return value.field()!!
}

/**
 * What the page builder's call is given, read from the plain reader of a message's page: [call] is
 * the builder a shared post's page is made through, and [arguments] what the stub hands it, in order.
 */
private class PageCall(
    val builder: String,
    val message: String,
    val item: String,
    val read: Method,
    val call: MethodReference,
    val arguments: List<PageArgument>,
    val kind: FieldReference,
    val wrap: MethodReference,
    val type: MethodReference,
    val time: MethodReference,
    val sender: FieldReference,
    val firstText: MethodReference,
    val secondText: MethodReference,
    val expiring: MethodReference,
)

/**
 * The page builder is the type the viewer holds with a public method taking a message and a Long and
 * calling its own builder of a page with the message's media. A shared post gets a page by a call of
 * that kind with the post's media, so what each argument is comes from this method's code: after the
 * media come the message's kind, the media's type, the boxed time, the Long the reader was handed,
 * the sender and two texts, and further on the message's own answer to whether it expires.
 *
 * Up to 457 that call takes all [PAGE_ARGUMENTS], the five flags at its end among them, and the stub
 * makes the same call with a tap's flags. 458's Redex cut the call down to what the readers hand it
 * (386421780: eleven arguments, the last one flag): the rest, four of the flags with them, are
 * constants in the callee, which only hands everything on to the full builder. There the stub calls
 * that full builder, with what the callee would have handed it and a tap's flags (see [forwarded]).
 */
private fun BytecodePatchContext.pageCall(viewer: ClassDef): PageCall {
    val candidates = viewer.fields.map { it.type }.filter { it.startsWith("L") }.distinct()
        .mapNotNull { classDefByOrNull(it) }
        .flatMap { held ->
            held.methods.filter { method ->
                !method.isStatic() && AccessFlags.PUBLIC.isSet(method.accessFlags) && method.types().size == 2 &&
                    method.types()[1] == LONG && method.code().count { step -> isPageCall(step, held.type, method.returnType, MEDIA) } == 1
            }.map { held to it }
        }
    val (holder, read) = candidates.singleOrNull()
        ?: refuse("$MEDIA_VIEWER holds no one type with a method building a page: ${candidates.map { it.second.text() }}")
    val code = read.code()
    val at = code.indexOfFirst { isPageCall(it, holder.type, read.returnType, MEDIA) }
    val call = code[at].called()!!
    val start = (code[at] as RegisterRangeInstruction).startRegister
    val message = read.types()[0]
    val types = call.parameterTypes.map(Any::toString)
    val media = types.indexOf(MEDIA)
    if (types[0] != holder.type) refuse("${read.name}: the builder's call doesn't start with the builder")
    if (types.size < media + 9) refuse("${read.name}: the builder's call takes too little after the media: $types")
    fun what(position: Int) = code.getOrNull(originAt(code, at, start + position))
    fun fieldAt(position: Int, wanted: String): FieldReference =
        what(position)?.field()?.takeIf { it.type == wanted } ?: refuse("${read.name}: argument $position isn't a field of type $wanted")
    fun callOn(position: Int, wanted: String): MethodReference =
        what(position)?.called()?.takeIf { it.definingClass == message && it.parameterTypes.isEmpty() && it.returnType == wanted }
            ?: refuse("${read.name}: argument $position isn't the message's own ()$wanted")
    fun constant(position: Int): Int? =
        what(position)?.takeIf { it.opcode in CONSTANTS }?.let { (it as NarrowLiteralInstruction).narrowLiteral }

    val typeAt = originAt(code, at, start + media + 2)
    val typeCall = code.getOrNull(typeAt)?.called()?.takeIf { it.parameterTypes.size == 1 && it.returnType == types[media + 2] }
        ?: typeWrittenOut(code, typeAt, types[media + 2])
        ?: refuse("${read.name}: argument ${media + 2} isn't made from one value")
    val wrap = (code[typeAt].called()?.let { code.getOrNull(originAt(code, typeAt, firstArgument(code[typeAt])))?.called() } ?: wrapOf(code, typeCall))
        ?.takeIf { it.parameterTypes.map(Any::toString) == listOf(MEDIA) }
        ?: refuse("${read.name}: argument ${media + 2} isn't read from the media")
    val boxAt = originAt(code, at, start + media + 3)
    code.getOrNull(boxAt)?.called()?.takeIf { it.definingClass == LONG && it.name == "valueOf" }
        ?: refuse("${read.name}: argument ${media + 3} isn't a boxed time")
    val time = code.getOrNull(originAt(code, boxAt, firstArgument(code[boxAt])))?.called()
        ?.takeIf { it.definingClass == message && it.parameterTypes.isEmpty() && it.returnType == "J" }
        ?: refuse("${read.name}: argument ${media + 3} isn't the message's own time")
    if (types[media + 4] != LONG || originAt(code, at, start + media + 4) != -1) {
        refuse("${read.name}: argument ${media + 4} isn't the Long the reader was handed")
    }
    val kind = fieldAt(media + 1, types[media + 1])
    val sender = fieldAt(media + 5, STRING)
    val firstText = callOn(media + 6, STRING)
    val secondText = callOn(media + 7, STRING)
    val expiringAt = (media + 8 until types.size).filter { position ->
        types[position] == "Z" && what(position)?.called()?.let { it.definingClass == message && it.parameterTypes.isEmpty() } == true
    }.singleOrNull() ?: refuse("${read.name}: no one argument past the texts is the message's own ()Z")
    val expiring = callOn(expiringAt, "Z")

    // What the stub hands each argument of the reader's own call: its own values where the reader has the message's, nothing elsewhere.
    val own = MutableList(types.size) { PageArgument.NOTHING }
    own[0] = PageArgument.BUILDER
    own[media] = PageArgument.MEDIA
    own[media + 1] = PageArgument.KIND
    own[media + 2] = PageArgument.TYPE
    own[media + 3] = PageArgument.TIME
    own[media + 5] = PageArgument.SENDER
    own[media + 6] = PageArgument.FIRST_TEXT
    own[media + 7] = PageArgument.SECOND_TEXT

    val whole = types.size == PAGE_ARGUMENTS && media == 4 && expiringAt == FIRST_FIXED_FLAG - 1
    val (built, arguments) = if (whole) {
        for (position in listOf(1, 2, 3, 12, 13)) {
            if (constant(position) != 0) refuse("${read.name}: argument $position isn't null")
        }
        val flags = types.subList(FIRST_FIXED_FLAG, PAGE_ARGUMENTS)
        if (flags.any { it != "Z" }) refuse("${read.name}: the builder's last arguments aren't its flags: $flags")
        PAGE_FLAGS.forEachIndexed { flag, value -> own[FIRST_FIXED_FLAG + flag] = if (value == 1) PageArgument.YES else PageArgument.NOTHING }
        call to own.toList()
    } else {
        // The reader's own constants, which the callee hands on among its own: the one flag it still takes.
        forwarded(holder, call, own, types.indices.map { constant(it) }, expiringAt)
    }
    return PageCall(
        builder = holder.type,
        message = message,
        item = read.returnType,
        read = read,
        call = built,
        arguments = arguments,
        kind = kind,
        wrap = wrap,
        type = typeCall,
        time = time,
        sender = sender,
        firstText = firstText,
        secondText = secondText,
        expiring = expiring,
    )
}

/** The one static call in [code] making what [type] takes. */
private fun wrapOf(code: List<Instruction>, type: MethodReference): MethodReference? =
    code.filter { it.opcode == Opcode.INVOKE_STATIC }.mapNotNull { it.called() }
        .filter { it.returnType == type.parameterTypes.single().toString() }.distinctBy { it.text() }.singleOrNull()

/**
 * The media's [type] where the reader works it out itself, the constant at [at] its last answer: 460's
 * arm64 reader (0DyZ.A0A on 386614099) has the steps of the helper its other readers call written into
 * it (024Q.A0Q: the media's own type, or an album's or an unknown one's when it names none). The helper
 * is the public static method from the media's wrapper to [type] whose every reference is, in order,
 * what the reader reads off the wrapper and off [type]. Null when no such method exists.
 */
private fun BytecodePatchContext.typeWrittenOut(code: List<Instruction>, at: Int, type: String): MethodReference? {
    val last = code.getOrNull(at) ?: return null
    if (last.opcode != Opcode.SGET_OBJECT || last.field()?.definingClass != type) return null
    val wrapper = code.take(at).filter { it.opcode == Opcode.INVOKE_STATIC }.mapNotNull { it.called() }
        .filter { it.parameterTypes.map(Any::toString) == listOf(MEDIA) && it.returnType.startsWith("L") }.map { it.returnType }.distinct().singleOrNull() ?: return null
    fun Instruction.owned(): String? = called()?.takeIf { it.definingClass == wrapper || it.definingClass == type }?.text()
        ?: field()?.takeIf { it.definingClass == wrapper || it.definingClass == type }?.text()
    val steps = code.mapNotNull { it.owned() }
    if (steps.size < 2) return null
    val helpers = mutableListOf<MethodReference>()
    classDefForEach { owner ->
        owner.methods.filterTo(helpers) { method ->
            method.isStatic() && AccessFlags.PUBLIC.isSet(method.accessFlags) && method.returnType == type && method.types() == listOf(wrapper) &&
                method.code().filterIsInstance<ReferenceInstruction>().let { all -> all.size == steps.size && all.map { (it as Instruction).owned() } == steps }
        }
    }
    return helpers.minByOrNull { it.text() }
}

/** A call of [builder]'s own static maker of a [page] that takes [media] once, in the form with a range of registers. */
private fun isPageCall(step: Instruction, builder: String, page: String, media: String): Boolean {
    if (step.opcode != Opcode.INVOKE_STATIC_RANGE) return false
    val call = step.called() ?: return false
    val types = call.parameterTypes.map(Any::toString)
    return call.definingClass == builder && call.returnType == page && types.count { it == media } == 1 &&
        types.none { it == "J" || it == "D" } && (step as RegisterRangeInstruction).registerCount == types.size
}

/** What a register of a method that only hands its arguments on holds: one of its parameters, a small constant, or Boolean.FALSE. */
private sealed class Handed {
    class Parameter(val position: Int) : Handed()
    class Constant(val value: Int) : Handed()
    object FalseBox : Handed()
}

/**
 * The full builder behind [cut], the cut-down call 458's readers make, and what the stub hands it.
 * [cut] must do nothing but hand on: constants, Boolean.FALSE and moves, one call of another static
 * maker of the same class and page, and a return of what that gave. Each argument of that call is
 * then one of [cut]'s own parameters, for which the stub hands what [own] says, or a constant, which
 * the stub hands as it stands.
 *
 * The five flags are found by the one the reader still hands over, its last argument: with the
 * constants before it they must read [PLAIN_FLAGS], the plain reader's five up to 457, and they get
 * [PAGE_FLAGS] instead. The message's answer on expiring sits ahead of them and gets nothing, since a
 * walk leaves expiring messages out.
 */
private fun BytecodePatchContext.forwarded(
    holder: ClassDef,
    cut: MethodReference,
    own: List<PageArgument>,
    handed: List<Int?>,
    expiringAt: Int,
): Pair<MethodReference, List<PageArgument>> {
    val where = cut.text()
    val method = holder.methods.singleOrNull {
        it.name == cut.name && it.returnType == cut.returnType && it.types() == cut.parameterTypes.map(Any::toString)
    } ?: refuse("$where isn't on its class")
    if (!method.isStatic()) refuse("$where isn't static")
    if (method.jumpTargets().isNotEmpty()) refuse("$where branches, so it does more than hand its arguments on")
    val code = method.code()
    val callAt = code.indexOfFirst { it.opcode == Opcode.INVOKE_STATIC_RANGE }
    if (callAt < 0) refuse("$where calls no builder with a range of registers")
    val full = code[callAt].called()!!
    val fullTypes = full.parameterTypes.map(Any::toString)
    if (full.definingClass != holder.type || full.returnType != cut.returnType || fullTypes.any { it == "J" || it == "D" } ||
        (code[callAt] as RegisterRangeInstruction).registerCount != fullTypes.size ||
        code.drop(callAt + 1).map { it.opcode } != listOf(Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT)
    ) {
        refuse("$where doesn't end in one call of its class's full builder and a return of its page")
    }

    val state = HashMap<Int, Handed>()
    val locals = method.localRegisterCount()
    own.indices.forEach { state[locals + it] = Handed.Parameter(it) }
    for (step in code.take(callAt)) {
        val into = (step as? OneRegisterInstruction)?.registerA
        val value: Handed? = when (step.opcode) {
            in CONSTANTS -> Handed.Constant((step as NarrowLiteralInstruction).narrowLiteral)
            Opcode.SGET_OBJECT -> if (step.field()?.text() == BOOLEAN_FALSE) Handed.FalseBox else null
            Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16, Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16 ->
                state[(step as TwoRegisterInstruction).registerB]
            else -> null
        }
        if (into == null || value == null) refuse("$where does more than hand its arguments on at ${code.indexOf(step)}")
        state[into] = value
    }
    val start = (code[callAt] as RegisterRangeInstruction).startRegister
    val given = fullTypes.indices.map { state[start + it] ?: refuse("$where hands ${full.name} an argument $it it never set") }

    fun landing(position: Int): Int = given.indices.singleOrNull { (given[it] as? Handed.Parameter)?.position == position }
        ?: refuse("$where hands its argument $position on to no one place")
    if (cut.parameterTypes.last().toString() != "Z") refuse("$where doesn't end in a flag")
    val lastFlag = landing(own.lastIndex)
    val firstFlag = lastFlag - PAGE_FLAGS.lastIndex
    if (firstFlag < 0 || (firstFlag..lastFlag).any { fullTypes[it] != "Z" }) {
        refuse("$where hands on no run of five flags ending in its own last argument")
    }
    val plain = (firstFlag..lastFlag).map { position ->
        when (val value = given[position]) {
            is Handed.Constant -> value.value
            is Handed.Parameter -> handed[value.position]
            is Handed.FalseBox -> null
        }
    }
    if (plain != PLAIN_FLAGS) refuse("$where gives a plain page the flags $plain, not $PLAIN_FLAGS, so which flag is which isn't told")
    val expiring = landing(expiringAt)
    if (fullTypes[expiring] != "Z" || expiring >= firstFlag) refuse("$where hands the message's expiring on past its flags")

    val arguments = given.mapIndexed { position, value ->
        when {
            position in firstFlag..lastFlag -> if (PAGE_FLAGS[position - firstFlag] == 1) PageArgument.YES else PageArgument.NOTHING
            value is Handed.Parameter -> own[value.position]
            value is Handed.FalseBox && fullTypes[position] == "Ljava/lang/Boolean;" -> PageArgument.FALSE_BOX
            value is Handed.Constant && value.value == 0 -> PageArgument.NOTHING
            value is Handed.Constant && value.value == 1 && fullTypes[position] in listOf("Z", "I") -> PageArgument.YES
            else -> refuse("$where hands argument $position of ${full.name} something the stub can't")
        }
    }
    for (wanted in listOf(
        PageArgument.BUILDER, PageArgument.MEDIA, PageArgument.KIND, PageArgument.TYPE, PageArgument.TIME,
        PageArgument.SENDER, PageArgument.FIRST_TEXT, PageArgument.SECOND_TEXT,
    )) {
        val times = arguments.count { it == wanted }
        if (times != 1) refuse("$where hands the ${wanted.name.lowercase()} on $times times")
    }
    return full to arguments
}

/**
 * The attachment a current shared post holds, and how a page is made of one: through media made of it
 * where the build has a converter ([preview]), from the attachment's own image where it doesn't ([paged]).
 */
private class SharedPost(
    val attachment: MethodReference,
    val preview: SharedPreview?,
    val paged: AttachmentPage?,
    val album: AlbumChildren? = null,
)

/** Instagram's converter of an attachment to media, and the id and image of the post it previews. */
private class SharedPreview(val convert: MethodReference, val previewId: FieldReference, val preview: FieldReference)

/**
 * A current shared post's page as Instagram's own pager of a chat's media makes it where the build makes
 * no media of an attachment: [image] makes the attachment's image and [info] the image info of its
 * preview [url] and [sizes]. The viewer's full builder takes one of each, at [imageAt] and [infoAt], no
 * media, and the [kind] the viewer's builder pages such a page as, at [kindAt]. Such a page has no media
 * to say which post it shows, so [post] is the id the image is made with, [held] the page's own field
 * holding the image and [product] the attachment's product type of the post it shares (see [postOf]).
 */
private class AttachmentPage(
    val image: MethodReference,
    val url: FieldReference,
    val sizes: FieldReference,
    val info: MethodReference,
    val kind: FieldReference,
    val imageAt: Int,
    val infoAt: Int,
    val kindAt: Int,
    val post: FieldReference,
    val held: FieldReference,
    val product: MethodReference,
)

/** One place Instagram makes a [page] of an attachment's image and image info, as [attachmentPage] reads it. */
private class PagerMake(val page: String, val image: MethodReference, val url: FieldReference, val sizes: FieldReference, val info: MethodReference) {
    val key get() = "$page ${image.text()} ${url.text()} ${sizes.text()} ${info.text()}"
}

private fun BytecodePatchContext.sharedPost(page: PageCall): SharedPost {
    val message = page.message
    val getters = classesLoadingString(ATTACHMENT_CAST).flatMap { it.methods }.filter { method ->
        method.isStatic() && method.types() == listOf(message) && method.returnType.startsWith("L") && method.returnType != STRING &&
            loadsString(method, ATTACHMENT_CAST)
    }
    val getter = getters.singleOrNull() ?: refuse("no one method reads a message's attachment: ${getters.map { it.text() }}")
    val attachment = getter.returnType
    fun Method.converts() = isStatic() && returnType == MEDIA && types() == listOf(USER_SESSION, attachment)
    val converters = classesCallingInto(MEDIA_CACHE).flatMap { it.methods }.filter { it.converts() }
    if (converters.isEmpty()) {
        // 458 (386421780) makes no media of an attachment anywhere: its pager of a chat's media pages a
        // current shared post from the attachment itself (0AMh.A03 there), and the walk makes its page the
        // same way. Any converter at all, though, is one this lost track of.
        val anywhere = mutableListOf<String>()
        classDefForEach { owner -> owner.methods.filter { it.converts() }.mapTo(anywhere) { it.text() } }
        if (anywhere.isNotEmpty()) refuse("no method making media of an attachment asks the media cache, but $anywhere make it some other way")
        return SharedPost(getter, null, attachmentPage(page, attachment), albumChildren(attachment))
    }
    val converter = converters.singleOrNull() ?: refuse("no one method makes media of an attachment: ${converters.map { it.text() }}")
    val code = converter.code()
    val previewId = code.firstOrNull { it.opcode == Opcode.IGET_WIDE && it.field()?.definingClass == attachment }?.field()
        ?: refuse("${converter.text()} reads no id from the attachment")
    val preview = code.firstOrNull { it.opcode == Opcode.IGET_OBJECT && it.field()?.definingClass == attachment && it.field()?.type == PREVIEW_IMAGE }?.field()
        ?: refuse("${converter.text()} reads no image from the attachment")
    return SharedPost(getter, SharedPreview(converter, previewId, preview), null)
}

/**
 * How Instagram's own pager of a chat's media pages a current shared post where the build makes no media
 * of an attachment. 458 (386421780) pages it as Pair(null, attachment) in 0AMh.A03 and wraps it in an
 * 0Irp, made of the image 07Yj.A01 makes of the attachment and the image info 07Yj.A03 makes of the
 * attachment's preview image and sizes, and the viewer's builder hands that image and image info on to
 * its full builder with no media and the media kind (0F7m.A07, 06nQ.A19), not the message's own. So
 * the page is a type a method of the viewer's builder class takes, in a method that calls the full
 * builder, and whose maker takes an image info; the place that makes one hands its maker a static
 * method's make of an attachment and a static (ImageUrl, ImageInfo) make of two fields of the same
 * attachment. Exactly one such make must turn up, the full builder must take one of the image's type
 * and one image info that the walk's own call leaves empty, and every call of it from a method taking
 * that page must hand it one and the same kind constant. Anything else refuses.
 */
private fun BytecodePatchContext.attachmentPage(page: PageCall, attachment: String): AttachmentPage {
    val where = page.call.text()
    val pages = classDefBy(page.builder).methods.filter { method -> method.code().any { it.called()?.text() == where } }
        .flatMap { it.types() }.distinct()
        .filter { type -> type.startsWith("L") && classDefByOrNull(type)?.methods?.any { it.name == "<init>" && IMAGE_INFO in it.types() } == true }
    val made = pages.flatMap { type -> classesCreating(type).flatMap { it.methods }.flatMap { madeOf(it, type, attachment) } }.distinctBy { it.key }
    val make = made.singleOrNull()
        ?: refuse("no one page of a shared post's attachment is made for the viewer's builder, among ${pages.size} it takes: ${made.map { it.key }}")
    val types = page.call.parameterTypes.map(Any::toString)
    val imageAt = types.indices.singleOrNull { types[it] == make.image.returnType } ?: refuse("$where takes no one ${make.image.returnType}")
    val infoAt = types.indices.singleOrNull { types[it] == IMAGE_INFO } ?: refuse("$where takes no one $IMAGE_INFO")
    for (slot in listOf(imageAt, infoAt)) {
        if (page.arguments[slot] != PageArgument.NOTHING) refuse("$where gets ${page.arguments[slot]} at $slot, where a page of an attachment takes its image")
    }
    val kindAt = page.arguments.indices.singleOrNull { page.arguments[it] == PageArgument.KIND } ?: refuse("$where gets no one message kind")
    val pagings = classDefBy(page.builder).methods.filter { make.page in it.types() }
    val kinds = pagings.flatMap { method ->
        val code = method.code()
        code.indices.filter { code[it].called()?.text() == where }.map { at ->
            val handed = handedIn(code[at], page.call, instance = false) ?: refuse("${method.text()} calls $where with too few registers")
            code.getOrNull(originAt(code, at, handed[kindAt]))?.takeIf { it.opcode == Opcode.SGET_OBJECT }?.field()?.takeIf { it.type == types[kindAt] }
                ?: refuse("${method.text()} hands $where a kind at $kindAt that is no constant")
        }
    }.distinctBy { it.text() }
    val kind = kinds.singleOrNull()
        ?: refuse("the viewer's builder pages a ${make.page} as no one kind, in ${pagings.size} methods taking one: ${kinds.map { it.text() }}")
    val (post, held, product) = postOf(page, attachment, make.image)
    return AttachmentPage(make.image, make.url, make.sizes, make.info, kind, imageAt, infoAt, kindAt, post, held, product)
}

private const val PRODUCT_TYPE = "Lcom/instagram/model/mediatype/ProductType;"
private const val LONG_TEXT = "Ljava/lang/String;->valueOf(J)Ljava/lang/String;"

/**
 * Which post a page made of an attachment shows, since it holds no media to say so. The attachment is a
 * plain class with no schema of its own (460: GenericFBAttachment, 02Za on 386614099, its JSON writer
 * 02Yy naming the fields), so this is read off what Instagram's code does with it: the id is the one
 * wide field of the attachment the [image] make turns into text, which makes it the image's own id
 * (05CV.A01 reads 02Za.A0N, written as preview_media_fbid). The page keeps that image in its one field
 * of the image's type, which the tap delegate's copies of a page keep, and the attachment's one getter
 * of a product type says whether the post is a reel or an album (02Za.A02, which reads ig_product_type).
 */
private fun BytecodePatchContext.postOf(page: PageCall, attachment: String, image: MethodReference): Triple<FieldReference, FieldReference, MethodReference> {
    val make = classDefBy(image.definingClass).methods.singleOrNull {
        it.name == image.name && it.returnType == image.returnType && it.types() == image.parameterTypes.map(Any::toString)
    } ?: refuse("${image.text()} isn't on its class")
    val code = make.code()
    val ids = code.indices.filter { code[it].called()?.text() == LONG_TEXT }.mapNotNull { at ->
        code.getOrNull(originAt(code, at, firstArgument(code[at])))?.takeIf { it.opcode == Opcode.IGET_WIDE }?.field()
            ?.takeIf { it.definingClass == attachment && it.type == "J" }
    }.distinctBy { it.text() }
    val post = ids.singleOrNull() ?: refuse("${image.text()} makes its image's id of no one long of the attachment: ${ids.map { it.text() }}")
    val holds = classDefBy(page.item).fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == image.returnType }
    val held = holds.singleOrNull() ?: refuse("${page.item} holds no one ${image.returnType}: ${holds.size}")
    val products = classDefBy(attachment).methods.filter { method ->
        !method.isStatic() && AccessFlags.PUBLIC.isSet(method.accessFlags) && method.parameterTypes.isEmpty() && method.returnType == PRODUCT_TYPE
    }
    val product = products.singleOrNull() ?: refuse("$attachment has no one getter of its $PRODUCT_TYPE: ${products.map { it.text() }}")
    return Triple(post, held, product)
}

/** Loaded where the attachment's reader reads the attachments one holds itself, which a shared album's holds one of for each photo. */
internal const val CHILDREN = "children"

/** The attachments a current shared album's own holds (#350): the list of their entries, and the field of an entry holding one. */
private class AlbumChildren(val list: FieldReference, val held: FieldReference)

/**
 * Where the attachment's reader reads [CHILDREN] (460: 02Yy, into 02Za.A27 on 386614099), it reads each
 * entry through a reader of its own, a singleton (0A1c), and puts the entries in a list of the
 * attachment. That reader makes an entry (0CmN) of one field, the attachment it holds. Optional: an album
 * this can't read keeps its cover in a walk, and a tap on it stays Instagram's.
 */
private fun BytecodePatchContext.albumChildren(attachment: String): AlbumChildren? {
    val reads = classesLoadingString(CHILDREN).flatMap { it.methods }.flatMap { method ->
        val code = method.code()
        code.indices.filter { stringLoadedAt(code, it) == CHILDREN }.mapNotNull { at ->
            val case = (at + 1 until code.size).takeWhile { stringLoadedAt(code, it) == null }.map { code[it] }
            val list = case.firstOrNull { it.opcode == Opcode.IPUT_OBJECT && it.field()?.definingClass == attachment }?.field()
                ?.takeIf { it.type == LIST } ?: return@mapNotNull null
            // The case also reads the JSON reader's token constants, singletons of their own type too.
            val held = case.mapNotNull { step -> step.takeIf { it.opcode == Opcode.SGET_OBJECT }?.field()?.takeIf { it.type == it.definingClass }?.type }
                .distinct().mapNotNull { reader -> entryOf(reader, attachment) }.distinctBy { it.text() }.singleOrNull()
                ?: return@mapNotNull null
            AlbumChildren(list, held)
        }
    }.distinctBy { "${it.list.text()} ${it.held.text()}" }
    return reads.singleOrNull() ?: run {
        patchLog.warning("$PATCH: no one list of $attachment is read as its \"$CHILDREN\" with an entry of one (${reads.size}), so a shared album keeps its cover.")
        null
    }
}

/** The one field of an entry [reader] makes, when that's an [attachment] in a class of that one field, or null. */
private fun BytecodePatchContext.entryOf(reader: String, attachment: String): FieldReference? {
    val holds = (classDefByOrNull(reader)?.methods ?: emptyList()).flatMap { it.code() }
        .filter { it.opcode == Opcode.IPUT_OBJECT && it.field()?.type == attachment && it.field()?.definingClass != attachment }
        .mapNotNull { it.field() }.distinctBy { it.text() }
    return holds.singleOrNull()?.takeIf { field -> classDefByOrNull(field.definingClass)?.fields?.count { !AccessFlags.STATIC.isSet(it.accessFlags) } == 1 }
}

/** The registers a call reads, in order. */
private fun registersOf(step: Instruction): List<Int> = when (step) {
    is FiveRegisterInstruction -> listOf(step.registerC, step.registerD, step.registerE, step.registerF, step.registerG).take(step.registerCount)
    is RegisterRangeInstruction -> (step.startRegister until step.startRegister + step.registerCount).toList()
    else -> emptyList()
}

/** The register each parameter of [call] is handed in at [step], past the instance when [instance]. */
private fun handedIn(step: Instruction, call: MethodReference, instance: Boolean): List<Int>? {
    val registers = registersOf(step)
    var at = if (instance) 1 else 0
    return call.parameterTypes.map { type ->
        val register = registers.getOrNull(at) ?: return null
        at += if (type.toString() == "J" || type.toString() == "D") 2 else 1
        register
    }
}

private val STATIC_CALLS = setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)

/**
 * Each place in [method] that makes a [page] of an attachment's image and image info: a call of the
 * page's maker that's handed an image info a static (ImageUrl, ImageInfo) method made of the preview
 * image and another field of an [attachment], and one other argument a static method made of that same
 * attachment, of a type the maker takes once.
 */
private fun madeOf(method: Method, page: String, attachment: String): List<PagerMake> {
    val code = method.code()
    return code.indices.mapNotNull make@{ at ->
        val step = code[at]
        val maker = step.called()?.takeIf {
            (step.opcode == Opcode.INVOKE_DIRECT || step.opcode == Opcode.INVOKE_DIRECT_RANGE) && it.definingClass == page && it.name == "<init>"
        } ?: return@make null
        val types = maker.parameterTypes.map(Any::toString)
        val handed = handedIn(step, maker, instance = true) ?: return@make null
        val infoAt = types.indices.singleOrNull { types[it] == IMAGE_INFO } ?: return@make null
        val infoFrom = originAt(code, at, handed[infoAt])
        val info = code.getOrNull(infoFrom)?.takeIf { it.opcode in STATIC_CALLS }?.called()
            ?.takeIf { it.parameterTypes.size == 2 && it.parameterTypes[1].toString() == IMAGE_INFO } ?: return@make null
        val read = handedIn(code[infoFrom], info, instance = false) ?: return@make null
        fun attachmentField(from: Int) = code.getOrNull(from)?.takeIf { it.opcode == Opcode.IGET_OBJECT }?.field()?.takeIf { it.definingClass == attachment }
        val urlFrom = originAt(code, infoFrom, read[0])
        val sizesFrom = originAt(code, infoFrom, read[1])
        val url = attachmentField(urlFrom)?.takeIf { it.type == PREVIEW_IMAGE } ?: return@make null
        val sizes = attachmentField(sizesFrom) ?: return@make null
        // The attachment both fields are read off, which must be one value the method made, as the image's is.
        val held = originAt(code, urlFrom, (code[urlFrom] as TwoRegisterInstruction).registerB)
        if (held < 0 || originAt(code, sizesFrom, (code[sizesFrom] as TwoRegisterInstruction).registerB) != held) return@make null
        val images = types.indices.filter { it != infoAt }.mapNotNull image@{ position ->
            val from = originAt(code, at, handed[position])
            val image = code.getOrNull(from)?.takeIf { it.opcode in STATIC_CALLS }?.called()
                ?.takeIf { it.parameterTypes.map(Any::toString) == listOf(attachment) && it.returnType == types[position] } ?: return@image null
            val of = handedIn(code[from], image, instance = false)?.single() ?: return@image null
            image.takeIf { originAt(code, from, of) == held }
        }
        val image = images.singleOrNull()?.takeIf { made -> types.count { it == made.returnType } == 1 } ?: return@make null
        PagerMake(page, image, url, sizes, info)
    }
}

/** The store's reader of a chat's messages and how the opener gets the store for a session. */
private class Store(val type: String, val read: Method, val get: MethodReference)

private fun BytecodePatchContext.store(open: Method): Store {
    // Two public methods have this shape. One trims what the other returns, so the reader is the one that
    // doesn't call a sibling of its own shape. The string can sit in a helper of the reader, depending on the build.
    val readers = classesLoadingString(THREAD_ENTRY).filter { type -> type.methods.any { loadsString(it, THREAD_ENTRY) } }
        .flatMap { type ->
            val shaped = type.methods.filter { method ->
                !method.isStatic() && AccessFlags.PUBLIC.isSet(method.accessFlags) && method.returnType == LIST &&
                    method.types() == listOf(THREAD_KEY, "Z")
            }
            shaped.filter { method ->
                method.code().none { line ->
                    val called = (line as? ReferenceInstruction)?.reference as? MethodReference
                    called != null && shaped.any { it.text() == called.text() }
                }
            }
        }
    val read = readers.singleOrNull() ?: refuse("no one store method reads a chat's messages: ${readers.map { it.text() }}")
    val code = open.code()
    val gets = code.indices.filter { at ->
        code[at].opcode == Opcode.CHECK_CAST && ((code[at] as ReferenceInstruction).reference as? TypeReference)?.type == read.definingClass && at >= 2 &&
            code[at - 1].opcode == Opcode.MOVE_RESULT_OBJECT && code[at - 2].opcode == Opcode.INVOKE_STATIC &&
            code[at - 2].called()?.parameterTypes?.map(Any::toString) == listOf(USER_SESSION)
    }.map { code[it - 2].called()!! }.distinctBy { it.text() }
    val get = gets.singleOrNull() ?: refuse("${open.name} gets no one store from the session: ${gets.map { it.text() }}")
    return Store(read.definingClass, read, get)
}

/** Refuses a member a class outside Instagram's package can't reach, which would only fail on the phone. */
private fun BytecodePatchContext.requireClassReachable(type: String) {
    val owner = classDefByOrNull(type) ?: refuse("no class $type")
    if (!AccessFlags.PUBLIC.isSet(owner.accessFlags)) refuse("$type isn't public")
}

private fun BytecodePatchContext.requireReachable(field: FieldReference) {
    requireClassReachable(field.definingClass)
    val found = classDefBy(field.definingClass).fields.singleOrNull { it.name == field.name && it.type == field.type }
        ?: refuse("${field.text()} isn't on its class")
    if (!AccessFlags.PUBLIC.isSet(found.accessFlags)) refuse("${field.text()} isn't public")
}

private fun BytecodePatchContext.requireReachable(method: MethodReference) {
    requireClassReachable(method.definingClass)
    val found = classDefBy(method.definingClass).methods.singleOrNull {
        it.name == method.name && it.returnType == method.returnType && it.types() == method.parameterTypes.map(Any::toString)
    } ?: refuse("${method.text()} isn't on its class")
    if (!AccessFlags.PUBLIC.isSet(found.accessFlags)) refuse("${method.text()} isn't public")
}

private val INSTANCE_CALLS = setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE, Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE)

/** The register a call reads first: its receiver on an instance call. */
private fun receiver(step: Instruction): Int = when (step) {
    is FiveRegisterInstruction -> step.registerC
    is RegisterRangeInstruction -> step.startRegister
    else -> refuse("$step has no argument register")
}

/** The call a stub makes on [method]'s class: an interface's call when the class is one. */
private fun BytecodePatchContext.invokeOn(method: MethodReference): String =
    if (AccessFlags.INTERFACE.isSet(classDefBy(method.definingClass).accessFlags)) "invoke-interface" else "invoke-virtual"

/** A tap on a post shared to a chat, and what the extension needs to open the viewer from it. */
private class SharedTap(
    val tap: Method,
    val identifier: Int,
    val show: Method,
    val rectMaker: Method,
    val session: FieldReference,
    val keyField: FieldReference,
    val keyGet: MethodReference,
    val store: MethodReference,
    val find: MethodReference,
    val messageId: FieldReference,
)

/**
 * The chat's tap delegate opens this viewer on a tapped photo through one method of its own, handed
 * the tapped view, where it sits, the mode, the pages and three flags, which reads the chat's key and
 * session off the delegate and calls the viewer's opener. A tap on a shared post comes to the same
 * delegate, which hands it unchanged to a method of the same name and shape loading [SHARED_OPEN].
 * The tap's message comes from the chat's message lookup, by the id Instagram's code reads off a tap.
 */
private fun BytecodePatchContext.sharedTap(open: Method, page: PageCall): SharedTap {
    val opener = open.types()
    val shows = methodsCalling(MEDIA_VIEWER, open.name).filter { method ->
        val types = method.types()
        !method.isStatic() && method.returnType == "V" && types.size == 7 && types[0] == VIEW && types[2] == INTEGER &&
            types[3] == LIST && types.subList(4, 7) == listOf("I", "Z", "Z") &&
            method.code().any { step -> step.called()?.let { it.definingClass == MEDIA_VIEWER && it.name == open.name && it.parameterTypes.map(Any::toString) == opener } == true }
    }.distinctBy { it.text() }
    val show = shows.singleOrNull() ?: refuse("no one tap delegate opens the viewer on a tapped photo: ${shows.map { it.text() }}")
    val owner = show.definingClass
    val code = show.code()
    val holder = show.types()[1]
    val rectMaker = classDefByOrNull(holder)?.methods?.singleOrNull { it.name == "<init>" && it.types() == listOf(RECT, "F") }
        ?: refuse("$holder has no one maker taking where a view sits and a float")
    if (code.none { it.opcode == Opcode.CHECK_CAST && ((it as ReferenceInstruction).reference as? TypeReference)?.type == page.item }) {
        refuse("${show.text()} reads no pages")
    }
    val session = code.firstOrNull { it.opcode == Opcode.IGET_OBJECT && it.field()?.definingClass == owner && it.field()?.type == USER_SESSION }?.field()
        ?: refuse("${show.text()} reads no session of its own")

    // The key: a field of the delegate holding something that answers it, read, asked and cast in a row.
    val keys = code.indices.filter { at ->
        at >= 3 && code[at].opcode == Opcode.CHECK_CAST && ((code[at] as ReferenceInstruction).reference as? TypeReference)?.type == THREAD_KEY &&
            code[at - 1].opcode == Opcode.MOVE_RESULT_OBJECT && code[at - 2].opcode in INSTANCE_CALLS &&
            code[at - 2].called()?.let { it.parameterTypes.isEmpty() && it.returnType == OBJECT } == true &&
            code[at - 3].opcode == Opcode.IGET_OBJECT &&
            code[at - 3].field()?.let { it.definingClass == owner && it.type == code[at - 2].called()!!.definingClass } == true &&
            receiver(code[at - 2]) == (code[at - 3] as TwoRegisterInstruction).registerA
    }.distinctBy { code[it - 3].field()!!.text() }
    val keyAt = keys.singleOrNull() ?: refuse("${show.text()} reads no one chat key off the delegate: ${keys.size}")

    // The lookup: a call taking a key and an id on what a static call makes of the session.
    val lookups = code.indices.mapNotNull { at ->
        val find = code[at].called()?.takeIf { code[at].opcode in INSTANCE_CALLS && it.parameterTypes.map(Any::toString) == listOf(THREAD_KEY, STRING) }
            ?: return@mapNotNull null
        val made = code.getOrNull(originAt(code, at, receiver(code[at])))
            ?.takeIf { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE }?.called()
            ?.takeIf { it.parameterTypes.map(Any::toString) == listOf(USER_SESSION) && it.returnType == find.definingClass }
            ?: return@mapNotNull null
        made to find
    }.distinctBy { it.second.text() }
    val (store, find) = lookups.singleOrNull() ?: refuse("${show.text()} looks no one message up: ${lookups.map { it.second.text() }}")
    var answer: String? = find.returnType
    while (answer != null && answer != page.message) answer = classDefByOrNull(answer)?.superclass
    if (answer != page.message) refuse("${find.text()} answers no ${page.message}")

    // The id: what Instagram's code reads off a tap's message identifier to look its message up.
    val ids = methodsCalling(find.definingClass, find.name).flatMap { caller ->
        val lines = caller.code()
        lines.indices.mapNotNull { at ->
            val step = lines[at]
            if (step.called()?.text() != find.text()) return@mapNotNull null
            val id = when (step) {
                is FiveRegisterInstruction -> step.registerE
                is RegisterRangeInstruction -> step.startRegister + 2
                else -> return@mapNotNull null
            }
            lines.getOrNull(originAt(lines, at, id))?.takeIf { it.opcode == Opcode.IGET_OBJECT }?.field()
                ?.takeIf { it.definingClass == MESSAGE_ID && it.type == STRING }
        }
    }.distinctBy { it.text() }
    val messageId = ids.singleOrNull() ?: refuse("no one id of a $MESSAGE_ID is looked up: ${ids.map { it.text() }}")

    // An opener of a shared post writes that chat's kind for the viewer, or has the viewer's own maker write it
    // (460's x86 build: LX/0b9j;->A00 makes the page and LX/0jl0;->Ezd, the opener, only calls it).
    val writers = classesLoadingString(SHARED_OPEN).flatMap { it.methods }.filter { loadsString(it, SHARED_OPEN) }
    val makers = writers.filter { it.isStatic() && it.returnType == it.definingClass && THREAD_KEY in it.types() }
    val targets = (writers + makers.flatMap { methodsCalling(it.definingClass, it.name) })
        .filter { it.types().take(2) == listOf(RECT, VIEW) }.map { it.text() }.toSet()
    val taps = classDefBy(owner).methods.filter { method ->
        val types = method.types()
        !method.isStatic() && method.returnType == "V" && types.take(2) == listOf(RECT, VIEW) && types.count { it == MESSAGE_ID } == 1 &&
            method.code().any { step ->
                step.called()?.let { it.definingClass != owner && it.name == method.name && it.parameterTypes.map(Any::toString) == types && it.text() in targets } == true
            }
    }
    val tap = taps.singleOrNull() ?: refuse("$owner hands no one tap on a shared post on: ${taps.map { it.text() }}, to ${targets.size} openers")
    if (tap.localRegisterCount() < 4) refuse("${tap.text()} has fewer than four locals for the hook")
    if (0 in tap.jumpTargets()) refuse("${tap.text()} branches to its own first instruction")

    return SharedTap(
        tap = tap,
        identifier = tap.types().indexOf(MESSAGE_ID),
        show = show,
        rectMaker = rectMaker,
        session = session,
        keyField = code[keyAt - 3].field()!!,
        keyGet = code[keyAt - 2].called()!!,
        store = store,
        find = find,
        messageId = messageId,
    )
}

internal fun BytecodePatchContext.findMediaWalk(): MediaWalkSite {
    val viewer = classDefByOrNull(MEDIA_VIEWER) ?: refuse("no $MEDIA_VIEWER")
    val pager = classDefByOrNull(REBOUND_VIEW_PAGER) ?: refuse("no $REBOUND_VIEW_PAGER")

    val open = openerOf(viewer)
    val modeAt = open.types().indexOf(INTEGER)
    if (modeAt < 0) refuse("${open.name} takes no Integer")
    val keyAt = open.onlyParameter(THREAD_KEY)
    val listAt = open.onlyParameter(LIST)
    val indexAt = open.onlyParameter("I")
    if (open.localRegisterCount() < 4) refuse("${open.name} has too few locals")
    if (0 in open.jumpTargets()) refuse("${open.name} branches to its own first instruction")
    val albumMode = albumModeIn(open, modeAt)

    val code = open.code()
    val pagerWrites = code.indices.filter { code[it].opcode == Opcode.IPUT_BOOLEAN && code[it].field()?.definingClass == REBOUND_VIEW_PAGER }
    val pagerWrite = pagerWrites.singleOrNull() ?: refuse("${open.name} sets no one flag on the pager: $pagerWrites")
    if (pagerWrite + 1 in open.jumpTargets()) refuse("${open.name} branches to right after it readies the pager")
    val pagerRegister = (code[pagerWrite] as TwoRegisterInstruction).registerB

    val page = pageCall(viewer)
    val shared = sharedPost(page)
    val store = store(open)

    val messageClass = classDefBy(page.message)
    val legacy = messageClass.methods.firstOrNull { method ->
        !method.isStatic() && method.returnType == MEDIA && method.parameterTypes.isEmpty() &&
            AccessFlags.PUBLIC.isSet(method.accessFlags) && method.code().any { it.opcode == Opcode.INSTANCE_OF }
    } ?: refuse("${page.message} has no reader of the media a message holds")

    val direction = pager.methods.singleOrNull { method ->
        method.name == "setScrollDirection" && method.returnType == "V" && method.parameterTypes.size == 1 && AccessFlags.PUBLIC.isSet(method.accessFlags)
    } ?: refuse("$REBOUND_VIEW_PAGER has no setScrollDirection")
    val directionType = direction.types().single()
    val directionOf = classDefByOrNull(directionType)?.methods?.singleOrNull { method ->
        method.isStatic() && method.name == "valueOf" && method.types() == listOf(STRING) && method.returnType == directionType
    } ?: refuse("$directionType has no valueOf(String)")
    requireClassReachable(directionType)
    if (!AccessFlags.PUBLIC.isSet(directionOf.accessFlags)) refuse("${directionOf.text()} isn't public")
    val reverse = pager.methods.singleOrNull { method ->
        method.name == "setReverseLayout" && method.returnType == "V" && method.types() == listOf("Z") && AccessFlags.PUBLIC.isSet(method.accessFlags)
    } ?: refuse("$REBOUND_VIEW_PAGER has no setReverseLayout")

    val drags = classesLoadingString(DRAG_NAN).flatMap { it.methods }.filter { loadsString(it, DRAG_NAN) }
    val drag = drags.singleOrNull() ?: refuse("no one method loads \"$DRAG_NAN\": ${drags.map { it.text() }}")
    val dragTypes = listOf(drag.types().firstOrNull() ?: refuse("${drag.text()} takes nothing"), "F", "F", "F")
    val hold = classDefBy(drag.definingClass).methods.singleOrNull { method ->
        !method.isStatic() && method.returnType == "Z" && method.types() == dragTypes
    } ?: refuse("${drag.definingClass} has no one method deciding on a drag")
    if (hold.localRegisterCount() < 1) refuse("${hold.text()} has no local")
    if (0 in hold.jumpTargets()) refuse("${hold.text()} branches to its own first instruction")

    val session = viewer.fields.singleOrNull { it.type == USER_SESSION && !AccessFlags.STATIC.isSet(it.accessFlags) }
        ?: refuse("$MEDIA_VIEWER holds no one $USER_SESSION")
    val activity = viewer.fields.singleOrNull { it.type == ACTIVITY && !AccessFlags.STATIC.isSet(it.accessFlags) }
        ?: refuse("$MEDIA_VIEWER holds no one $ACTIVITY")
    val builderOf = classDefBy(page.builder).methods.singleOrNull { method ->
        method.isStatic() && method.returnType == page.builder && method.types() == listOf("Landroid/content/Context;", USER_SESSION)
    } ?: refuse("${page.builder} has no one maker taking a context and a session")
    val itemMedia = classDefBy(page.item).fields.singleOrNull { it.type == MEDIA && !AccessFlags.STATIC.isSet(it.accessFlags) }
        ?: refuse("${page.item} holds no one media")
    val attachmentType = shared.attachment.returnType
    val mediaType = pandoGetter(PATCH, MEDIA, "media_type", INTEGER)
    val tap = sharedTap(open, page)

    for (type in listOf(
        MEDIA_VIEWER, REBOUND_VIEW_PAGER, MEDIA, USER_SESSION, page.builder, page.message, page.item, attachmentType, store.type, directionType,
        tap.show.definingClass, tap.rectMaker.definingClass, tap.keyGet.definingClass, tap.store.definingClass, tap.find.definingClass, MESSAGE_ID,
    ) + listOfNotNull(shared.album?.held?.definingClass)) requireClassReachable(type)
    for (field in listOf(
        session, activity, page.kind, page.sender, itemMedia, albumMode, tap.session, tap.keyField, tap.messageId,
    ) + listOfNotNull(shared.preview?.previewId, shared.preview?.preview, shared.paged?.url, shared.paged?.sizes, shared.paged?.kind,
        shared.paged?.post, shared.paged?.held, shared.album?.list, shared.album?.held)) requireReachable(field)
    for (method in listOf(
        builderOf, page.read, page.call, page.wrap, page.type, page.time, page.firstText, page.secondText, page.expiring,
        shared.attachment, store.read, store.get, legacy, direction, reverse, mediaType,
        tap.show, tap.rectMaker, tap.keyGet, tap.store, tap.find,
    ) + listOfNotNull(shared.preview?.convert, shared.paged?.image, shared.paged?.info, shared.paged?.product)) requireReachable(method)

    val declared = classDefBy(MEDIA_WALK).methods.map { it.name }.toSet()
    val stubs = stubs(page, shared, store, legacy, direction, directionOf, reverse, session, activity, builderOf, itemMedia, mediaIdCall(PATCH)) +
        tapStubs(tap, builderOf, albumMode, mediaType)
    for (stub in stubs) if (stub.name !in declared) refuse("$MEDIA_WALK has no ${stub.name}")

    return MediaWalkSite(
        open = open,
        key = open.parameterRegister(keyAt),
        mode = open.parameterRegister(modeAt),
        list = open.parameterRegister(listAt),
        index = open.parameterRegister(indexAt),
        albumMode = albumMode.text(),
        pagerWrite = pagerWrite,
        pagerRegister = pagerRegister,
        hold = hold,
        tap = tap.tap,
        tapRect = tap.tap.parameterRegister(0),
        tapView = tap.tap.parameterRegister(1),
        tapIdentifier = tap.tap.parameterRegister(tap.identifier),
        stubs = stubs,
    )
}

/** The bodies a shared post's tap reads its chat and opens the viewer through. */
private fun BytecodePatchContext.tapStubs(tap: SharedTap, builderOf: Method, albumMode: FieldReference, mediaType: Method): List<WalkStub> {
    val owner = tap.show.definingClass
    return listOf(
        WalkStub("mediaType", 2, """
            check-cast p0, $MEDIA
            invoke-virtual { p0 }, ${mediaType.text()}
            move-result-object v0
            if-nez v0, :typed
            const/4 v0, 0x0
            return v0
            :typed
            invoke-virtual { v0 }, $INTEGER->intValue()I
            move-result v0
            return v0
        """),
        WalkStub("tapSession", 2, """
            check-cast p0, $owner
            iget-object v0, p0, ${tap.session.text()}
            return-object v0
        """),
        WalkStub("tapKey", 2, """
            check-cast p0, $owner
            iget-object v0, p0, ${tap.keyField.text()}
            ${invokeOn(tap.keyGet)} { v0 }, ${tap.keyGet.text()}
            move-result-object v0
            check-cast v0, $THREAD_KEY
            return-object v0
        """),
        WalkStub("maker", 3, """
            check-cast p0, $CONTEXT
            check-cast p1, $USER_SESSION
            invoke-static { p0, p1 }, ${builderOf.text()}
            move-result-object v0
            return-object v0
        """),
        WalkStub("lookup", 4, """
            check-cast p0, $USER_SESSION
            invoke-static { p0 }, ${tap.store.text()}
            move-result-object v0
            check-cast p1, $THREAD_KEY
            ${invokeOn(tap.find)} { v0, p1, p2 }, ${tap.find.text()}
            move-result-object v0
            return-object v0
        """),
        WalkStub("messageId", 2, """
            check-cast p0, $MESSAGE_ID
            iget-object v0, p0, ${tap.messageId.text()}
            return-object v0
        """),
        // What a tap on a photo hands the delegate, with the post's page alone and the album mode, as a walk opens in it.
        WalkStub("showPage", 12, """
            check-cast p0, $owner
            move-object v0, p0
            move-object v1, p2
            new-instance v2, ${tap.rectMaker.definingClass}
            check-cast p1, $RECT
            const/4 v3, 0x0
            invoke-direct { v2, p1, v3 }, ${tap.rectMaker.text()}
            sget-object v3, ${albumMode.text()}
            invoke-static { p3 }, Ljava/util/Collections;->singletonList($OBJECT)$LIST
            move-result-object v4
            const/4 v5, 0x0
            const/4 v6, 0x0
            const/4 v7, 0x0
            invoke-virtual/range { v0 .. v7 }, ${tap.show.text()}
            return-void
        """),
    )
}

private fun stubs(
    page: PageCall,
    shared: SharedPost,
    store: Store,
    legacy: Method,
    direction: Method,
    directionOf: Method,
    reverse: Method,
    session: FieldReference,
    activity: FieldReference,
    builderOf: Method,
    itemMedia: FieldReference,
    mediaId: String,
): List<WalkStub> {
    val message = page.message
    val builder = page.builder
    val attachment = shared.attachment.returnType
    return listOf(
        WalkStub("session", 2, """
            check-cast p0, $MEDIA_VIEWER
            iget-object v0, p0, ${session.text()}
            return-object v0
        """),
        WalkStub("factory", 3, """
            check-cast p0, $MEDIA_VIEWER
            iget-object v0, p0, ${activity.text()}
            iget-object v1, p0, ${session.text()}
            invoke-static { v0, v1 }, ${builderOf.text()}
            move-result-object v0
            return-object v0
        """),
        WalkStub("messages", 4, """
            check-cast p0, $USER_SESSION
            invoke-static { p0 }, ${store.get.text()}
            move-result-object v0
            check-cast v0, ${store.type}
            check-cast p1, $THREAD_KEY
            const/4 v1, 0x0
            invoke-virtual { v0, p1, v1 }, ${store.read.text()}
            move-result-object v0
            return-object v0
        """),
        WalkStub("kind", 2, """
            check-cast p0, $message
            iget-object v0, p0, ${page.kind.text()}
            if-nez v0, :named
            const/4 v0, 0x0
            return-object v0
            :named
            invoke-virtual { v0 }, Ljava/lang/Enum;->name()$STRING
            move-result-object v0
            return-object v0
        """),
        WalkStub("time", 3, """
            check-cast p0, $message
            invoke-virtual { p0 }, ${page.time.text()}
            move-result-wide v0
            return-wide v0
        """),
        WalkStub("expiring", 2, """
            check-cast p0, $message
            invoke-virtual { p0 }, ${page.expiring.text()}
            move-result v0
            return v0
        """),
        WalkStub("plainItem", 3, """
            check-cast p0, $builder
            check-cast p1, $message
            const/4 v0, 0x0
            invoke-virtual { p0, p1, v0 }, ${page.read.text()}
            move-result-object v0
            return-object v0
        """),
        WalkStub("legacyMedia", 2, """
            check-cast p0, $message
            invoke-virtual { p0 }, ${legacy.text()}
            move-result-object v0
            return-object v0
        """),
        WalkStub("attachment", 2, """
            check-cast p0, $message
            invoke-static { p0 }, ${shared.attachment.text()}
            move-result-object v0
            return-object v0
        """),
    ) + previewStubs(shared.preview, attachment) + shared.paged?.let { listOf(attachmentItem(page, attachment, it)) + postStubs(page, attachment, it) }.orEmpty() +
        albumStubs(attachment, shared.album) + listOf(
        sharedItem(page, itemMedia),
        WalkStub("itemMedia", 2, """
            check-cast p0, ${page.item}
            iget-object v0, p0, ${itemMedia.text()}
            return-object v0
        """),
        WalkStub("itemId", 2, """
            check-cast p0, ${page.item}
            iget-object v0, p0, ${itemMedia.text()}
            if-nez v0, :has
            const/4 v0, 0x0
            return-object v0
            :has
            invoke-virtual { v0 }, $mediaId
            move-result-object v0
            return-object v0
        """),
        WalkStub("scroll", 3, """
            check-cast p0, $REBOUND_VIEW_PAGER
            invoke-static { p1 }, ${directionOf.text()}
            move-result-object v0
            invoke-virtual { p0, v0 }, ${direction.text()}
            return-void
        """),
        WalkStub("forward", 2, """
            check-cast p0, $REBOUND_VIEW_PAGER
            const/4 v0, 0x0
            invoke-virtual { p0, v0 }, ${reverse.text()}
            return-void
        """),
    )
}

/**
 * The bodies reading what an attachment previews and making media of it. With no converter in the
 * build (458), the extension's own bodies stay (no id, no image, no media), and [attachmentItem] makes
 * the post's page instead.
 */
private fun previewStubs(preview: SharedPreview?, attachment: String): List<WalkStub> = if (preview == null) emptyList() else listOf(
    WalkStub("previewId", 3, """
        check-cast p0, $attachment
        iget-wide v0, p0, ${preview.previewId.text()}
        return-wide v0
    """),
    WalkStub("preview", 2, """
        check-cast p0, $attachment
        iget-object v0, p0, ${preview.preview.text()}
        return-object v0
    """),
    WalkStub("previewMedia", 3, """
        check-cast p0, $USER_SESSION
        check-cast p1, $attachment
        invoke-static { p0, p1 }, ${preview.convert.text()}
        move-result-object v0
        return-object v0
    """),
)

/**
 * The call a tap makes for media that isn't the message's own to read: no expiry, since a walk leaves
 * those out. The builder's arguments go in a row of registers from [SHARED_ITEM_BASE] on, each filled
 * through the working registers below it, so the stub is the same for a builder of any length: v0 the
 * message, v1 one value at a time, v2 and v3 the time, v4 the media.
 */
private fun sharedItem(page: PageCall, itemMedia: FieldReference): WalkStub = itemStub("sharedItem", page, itemMedia.type)

/**
 * The call for a current shared post where the build makes no media of an attachment, as its own pager
 * of a chat's media makes the page ([attachmentPage]): no media and so no media type, the attachment's
 * image and the image info of its preview in the full builder's slots for them, the kind the viewer's
 * builder pages such a page as, and the rest as [sharedItem] hands it. v4 holds the attachment, and v1
 * and v2 the two fields the image info is made of.
 */
private fun attachmentItem(page: PageCall, attachment: String, made: AttachmentPage): WalkStub =
    itemStub("attachmentItem", page, attachment) { position, argument, register ->
        when {
            position == made.imageAt -> listOf("invoke-static { v4 }, ${made.image.text()}", "move-result-object v1", "move-object/from16 $register, v1")
            position == made.infoAt -> listOf(
                "iget-object v1, v4, ${made.url.text()}",
                "iget-object v2, v4, ${made.sizes.text()}",
                "invoke-static { v1, v2 }, ${made.info.text()}",
                "move-result-object v1",
                "move-object/from16 $register, v1",
            )
            position == made.kindAt -> listOf("sget-object $register, ${made.kind.text()}")
            argument == PageArgument.MEDIA || argument == PageArgument.TYPE -> listOf("const/16 $register, 0x0")
            else -> null
        }
    }

/**
 * Which post a page [attachmentItem] made shows ([postOf]): the id its image is made with, 0 where the
 * attachment has no preview image to show the post by, the name of the post's product type, and the
 * image the page holds.
 */
private fun postStubs(page: PageCall, attachment: String, made: AttachmentPage): List<WalkStub> = listOf(
    WalkStub("postId", 3, """
        check-cast p0, $attachment
        iget-object v0, p0, ${made.url.text()}
        if-nez v0, :shown
        const-wide/16 v0, 0x0
        return-wide v0
        :shown
        iget-wide v0, p0, ${made.post.text()}
        return-wide v0
    """),
    WalkStub("postType", 2, """
        check-cast p0, $attachment
        invoke-virtual { p0 }, ${made.product.text()}
        move-result-object v0
        if-nez v0, :typed
        const/4 v0, 0x0
        return-object v0
        :typed
        invoke-virtual { v0 }, Ljava/lang/Enum;->name()$STRING
        move-result-object v0
        return-object v0
    """),
    WalkStub("itemImage", 2, """
        check-cast p0, ${page.item}
        iget-object v0, p0, ${made.held.text()}
        return-object v0
    """),
)

/**
 * What a current shared album's attachment holds ([albumChildren]): the list of entries, and the
 * attachment an entry holds, null for anything else in the list.
 */
private fun albumStubs(attachment: String, album: AlbumChildren?): List<WalkStub> = if (album == null) emptyList() else listOf(
    WalkStub("albumEntries", 2, """
        check-cast p0, $attachment
        iget-object v0, p0, ${album.list.text()}
        return-object v0
    """),
    WalkStub("childAttachment", 2, """
        instance-of v0, p0, ${album.held.definingClass}
        if-nez v0, :held
        const/4 v0, 0x0
        return-object v0
        :held
        check-cast p0, ${album.held.definingClass}
        iget-object v0, p0, ${album.held.text()}
        return-object v0
    """),
)

/**
 * A stub [name] taking the builder, a message and what goes in v4, of type [held], and calling the page
 * builder with what [PageCall.arguments] says for each argument, unless [instead] has its own lines.
 */
private fun itemStub(
    name: String,
    page: PageCall,
    held: String,
    instead: (position: Int, argument: PageArgument, register: String) -> List<String>? = { _, _, _ -> null },
): WalkStub {
    val first = SHARED_ITEM_BASE
    val last = SHARED_ITEM_BASE + page.arguments.size - 1
    val lines = mutableListOf(
        "move-object/from16 v0, p1",
        "check-cast v0, ${page.message}",
        "move-object/from16 v4, p2",
        "check-cast v4, $held",
    )
    page.arguments.forEachIndexed { position, argument ->
        val register = "v${first + position}"
        lines += instead(position, argument, register) ?: when (argument) {
            PageArgument.NOTHING -> listOf("const/16 $register, 0x0")
            PageArgument.YES -> listOf("const/16 $register, 0x1")
            PageArgument.FALSE_BOX -> listOf("sget-object $register, $BOOLEAN_FALSE")
            PageArgument.MEDIA -> listOf("move-object/from16 $register, v4")
            PageArgument.BUILDER -> listOf("move-object/from16 v1, p0", "check-cast v1, ${page.builder}", "move-object/from16 $register, v1")
            PageArgument.KIND -> listOf("iget-object v1, v0, ${page.kind.text()}", "move-object/from16 $register, v1")
            PageArgument.SENDER -> listOf("iget-object v1, v0, ${page.sender.text()}", "move-object/from16 $register, v1")
            PageArgument.TYPE -> listOf(
                "invoke-static { v4 }, ${page.wrap.text()}",
                "move-result-object v1",
                "invoke-static { v1 }, ${page.type.text()}",
                "move-result-object v1",
                "move-object/from16 $register, v1",
            )
            PageArgument.TIME -> listOf(
                "invoke-virtual { v0 }, ${page.time.text()}",
                "move-result-wide v2",
                "invoke-static { v2, v3 }, Ljava/lang/Long;->valueOf(J)$LONG",
                "move-result-object v1",
                "move-object/from16 $register, v1",
            )
            PageArgument.FIRST_TEXT -> listOf("invoke-virtual { v0 }, ${page.firstText.text()}", "move-result-object v1", "move-object/from16 $register, v1")
            PageArgument.SECOND_TEXT -> listOf("invoke-virtual { v0 }, ${page.secondText.text()}", "move-result-object v1", "move-object/from16 $register, v1")
        }
    }
    lines += listOf("invoke-static/range { v$first .. v$last }, ${page.call.text()}", "move-result-object v0", "return-object v0")
    // Its three parameters sit past the row.
    return WalkStub(name, last + 1 + 3, lines.joinToString("\n"))
}

/** [stub] with an empty body of [registers] registers, its parameters among them. */
private fun replaced(stub: Method, registers: Int): MutableMethod = ImmutableMethod(
    stub.definingClass, stub.name, stub.parameters, stub.returnType, stub.accessFlags, stub.annotations,
    stub.hiddenApiRestrictions, ImmutableMethodImplementation(registers, emptyList(), null, null),
).toMutable()

internal fun BytecodePatchContext.applyMediaWalk(site: MediaWalkSite) {
    val walk = mutableClassDefBy(MEDIA_WALK)
    for (stub in site.stubs) {
        val old = walk.methods.single { it.name == stub.name }
        walk.methods.remove(old)
        walk.methods.add(replaced(old, stub.registers).apply { addInstructions(0, stub.body) })
    }

    val hold = mutableClassDefBy(site.hold.definingClass).methods.single {
        it.name == site.hold.name && it.parameterTypes.map(Any::toString) == site.hold.types()
    }
    hold.addInstructionsWithLabels(
        0,
        """
            invoke-static { }, $WALK_HOLD
            move-result v0
            if-eqz v0, :instagram
            const/4 v0, 0x0
            return v0
        """,
        ExternalLabel("instagram", hold.getInstruction(0)),
    )

    // A tap on a shared post opens the walk at that post when the extension says so, and Instagram's viewer otherwise.
    val tap = mutableClassDefBy(site.tap.definingClass).methods.single {
        it.name == site.tap.name && it.parameterTypes.map(Any::toString) == site.tap.types()
    }
    tap.addInstructionsWithLabels(
        0,
        """
            move-object/from16 v0, p0
            move-object/from16 v1, ${site.tapRect}
            move-object/from16 v2, ${site.tapView}
            move-object/from16 v3, ${site.tapIdentifier}
            invoke-static { v0, v1, v2, v3 }, $WALK_TAP
            move-result v0
            if-eqz v0, :instagram
            return-void
        """,
        ExternalLabel("instagram", tap.getInstruction(0)),
    )

    val open = mutableClassDefBy(site.open.definingClass).methods.single {
        it.name == site.open.name && it.parameterTypes.map(Any::toString) == site.open.types()
    }
    open.addInstructions(site.pagerWrite + 1, "invoke-static/range { v${site.pagerRegister} .. v${site.pagerRegister} }, $WALK_PAGER")
    open.addInstructionsWithLabels(
        0,
        """
            move-object/from16 v0, p0
            move-object/from16 v1, ${site.key}
            move-object/from16 v2, ${site.list}
            move/from16 v3, ${site.index}
            invoke-static { v0, v1, v2, v3 }, $WALK_OPEN
            move-result-object v0
            if-eq v0, v2, :instagram
            move-object/from16 ${site.list}, v0
            invoke-static { }, $WALK_START
            move-result v0
            move/from16 ${site.index}, v0
            sget-object v0, ${site.albumMode}
            move-object/from16 ${site.mode}, v0
        """,
        ExternalLabel("instagram", open.getInstruction(0)),
    )
}

@Suppress("unused")
val chatMediaWalkPatch = bytecodePatch(
    name = "Swipe through a chat's photos and posts",
    description = "Open a photo, video or shared post from a chat and swipe up through the chat's other photos, videos and shared " +
        "posts, in chat order. Starts off. Turn it on in HushGram settings > Messages.",
) {
    category("Interaction")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("chatMediaWalk")
        applyMediaWalk(findMediaWalk())
        enableStatus("chatMediaWalk")
    }
}
