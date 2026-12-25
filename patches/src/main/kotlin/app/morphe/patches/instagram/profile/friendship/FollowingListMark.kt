/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.friendship

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.settings.EXTENSION_ROOT
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.instagram.reels.partnership.isStaticStub
import app.morphe.util.ControlFlow
import app.morphe.util.namedRegisters
import app.morphe.util.reachingWrites
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import java.util.BitSet

internal const val FOLLOWING_LIST = "$EXTENSION_PACKAGE/profile/FollowingList;"
internal const val FOLLOWING_ROW = "$FOLLOWING_LIST->row(Ljava/lang/Object;ILandroid/view/View;Ljava/lang/Object;)V"

/**
 * Kotlin's message for the follow list binder's cast of a row's state, which keeps the name
 * Instagram's source gives that class. Only the binder of a follow list's rows loads it.
 */
internal const val FOLLOW_ROW_STATE =
    "null cannot be cast to non-null type com.instagram.user.userlist.adapter.FollowRowState"

/** What a follow list is, a class Instagram keeps the name of: the kind of list, and whose it is. */
internal const val FOLLOW_LIST_DATA = "Lcom/instagram/follow/analytics/FollowListData;"

/** The name of Instagram's enum constant for a Following list, which its class initializer hands to Enum. */
internal const val FOLLOWING_KIND = "FOLLOWING"

/** The keys the user model's getters of a display name and a full name load. A row's name line shows one of them. */
internal val NAME_KEYS = setOf("extra_display_name", "full_name")

/** The signed-in account's ID, a field whose name Instagram keeps. Its check of whether a list is yours reads it. */
internal const val SESSION_USER_ID = "$USER_SESSION->userId:$STRING"

private const val BINDER_SHAPE = "(ILandroid/view/View;Ljava/lang/Object;Ljava/lang/Object;)V"

/**
 * The follow list's row binder and what the hook and its stubs need: where the hook goes, the row's
 * view holder and its name line, and the fields from the binder to the kind of list, its owner and
 * the account signed in.
 */
internal class FollowRow(
    val type: String,
    val name: String,
    val parameters: List<String>,
    /**
     * The instruction right after each call that fills a row in, where a hook goes. 458 and 459 fill
     * a row with a checkbox and a plain one on two ways through the binder, so there's one for each.
     */
    val at: List<Int>,
    /** The row's view holder, which the binder takes from the row's tag, and its name line. */
    val holder: String,
    val subtitle: FieldReference,
    /** The binder's list config, the config's [FOLLOW_LIST_DATA], and that one's kind of list and owner ID. */
    val config: FieldReference,
    val data: FieldReference,
    val kind: FieldReference,
    val owner: FieldReference,
    /** The binder's signed-in account. */
    val session: FieldReference,
)

/**
 * Finds the one method outside the extension that loads [FOLLOW_ROW_STATE], the follow list's
 * `bindView(int, View, Object, Object)`, and in it:
 * - the row state's class, the one class its last parameter is cast to;
 * - the view holder's class, the one class each `getTag()` of the row's view is cast to;
 * - the calls that fill a row in, every static call taking a [USER], the row state and the holder.
 *   Up to 457 there's one. 458's binder (`LX/0Ytu;` on 386421780) fills a row with a checkbox and a
 *   plain one on two ways through, each with a call of its own. 459's checkbox row takes the user's
 *   tree instead of the user, so a static call taking the row state and the holder also fills a row
 *   in when it calls the method one of those hands the user on to ([handedOn]): `LX/0fzy;->A02`,
 *   which the binder `LX/0Zwh;` calls straight and `A01` hands the user's tree, on 386513489. A hook
 *   goes right after each, where no jump lands, and no way through the binder passes two of them;
 * - one cast of the third parameter to [USER], so the hook's account is a user.
 *
 * In each call it finds the name line ([nameLine]), the same one for all of them.
 *
 * The binder's one field whose class keeps one [FOLLOW_LIST_DATA] is the list config, and that
 * class's one enum field whose class initializer names [FOLLOWING_KIND] the kind of list. The
 * owner's ID is the one String of it the config hands, with the signed-in account, straight to a
 * static check that reads [SESSION_USER_ID]: Instagram's own test of whether the list is yours. The
 * binder's one [USER_SESSION] is the account signed in.
 *
 * Fails when any of them isn't there, or there's more than one, since that's an update this patch
 * hasn't seen, and when `this` or a parameter the hook hands on is written over before it.
 */
internal fun BytecodePatchContext.findFollowRow(): FollowRow {
    val binders = mutableListOf<Pair<ClassDef, Method>>()
    val loaders = classesHolding(FOLLOW_ROW_STATE).mapTo(HashSet()) { it.type }
    classDefForEach { classDef ->
        if (classDef.type !in loaders || classDef.type.startsWith(EXTENSION_ROOT)) return@classDefForEach
        classDef.methods.filter { it.holdsString(FOLLOW_ROW_STATE) }.forEach { binders += classDef to it }
    }
    val (binderClass, binder) = binders.singleOrNull()
        ?: refuse("expected one method loading \"$FOLLOW_ROW_STATE\", found ${binders.size}")
    val where = "${binderClass.type}->${binder.name}"
    val shape = binder.parameterTypes.joinToString("", "(", ")") + binder.returnType
    if (AccessFlags.STATIC.isSet(binder.accessFlags) || shape != BINDER_SHAPE) {
        refuse("$where isn't an instance method $BINDER_SHAPE, the follow list's row binder")
    }
    val code = binder.implementation!!.instructions.toList()
    val view = binder.parameterRegisterNumber(1)
    val item = binder.parameterRegisterNumber(2)
    val state = binder.parameterRegisterNumber(3)

    val states = code.indices.filter { at ->
        code[at].opcode == Opcode.CHECK_CAST && binder.holdsParameter(code, at, (code[at] as OneRegisterInstruction).registerA, state)
    }.mapNotNull { code[it].castType() }.distinct()
    val rowState = states.singleOrNull() ?: refuse("expected $where to cast its row state to one class, found $states")

    val tags = code.indices.filter { at ->
        val called = code[at].methodReference()
        code[at].opcode == Opcode.INVOKE_VIRTUAL && called?.name == "getTag" && called.parameterTypes.isEmpty() &&
            called.returnType == OBJECT && code[at].namedRegisters().singleOrNull()?.let { binder.holdsParameter(code, at, it, view) } == true
    }
    if (tags.isEmpty()) refuse("$where never asks the row's view for its tag")
    val holders = tags.map { tag ->
        val tagged = (code.getOrNull(tag + 1) as? OneRegisterInstruction)?.takeIf { code[tag + 1].opcode == Opcode.MOVE_RESULT_OBJECT }
            ?.registerA ?: refuse("$where drops the row's tag")
        val cast = (tag + 2 until code.size).firstOrNull {
            code[it].opcode == Opcode.CHECK_CAST && (code[it] as OneRegisterInstruction).registerA == tagged
        }?.takeIf { reachingWrites(binder, code, tagged, it) == setOf(tag + 1) }
            ?: refuse("$where doesn't cast the row's tag to its view holder")
        code[cast].castType() ?: refuse("$where doesn't cast the row's tag to its view holder")
    }.distinct()
    val holder = holders.singleOrNull() ?: refuse("expected $where to cast the row's tag to one view holder, found $holders")

    fun staticTaking(at: Int, types: List<String>): MethodReference? {
        val called = code[at].methodReference()
        return called?.takeIf {
            (code[at].opcode == Opcode.INVOKE_STATIC || code[at].opcode == Opcode.INVOKE_STATIC_RANGE) &&
                it.parameterTypes.map(CharSequence::toString).containsAll(types)
        }
    }
    val userFills = code.indices.filter { staticTaking(it, listOf(USER, rowState, holder)) != null }
    if (userFills.isEmpty()) refuse("$where doesn't hand a $USER, its $rowState and its $holder to a static call")
    val handed = userFills.flatMap { handedOn(code[it].methodReference()!!, holder) }.mapTo(HashSet()) { it.toString() }
    val calls = code.indices.filter { at ->
        at in userFills || staticTaking(at, listOf(rowState, holder))?.let { it.toString() in handed } == true
    }
    val jumped = binder.jumpTargets()
    for (call in calls) {
        // A call answering something is followed by its move-result, which the hook mustn't split off.
        val fills = code[call].methodReference()!!.returnType
        if (fills != "V") refuse("$where fills the row in with a call answering $fills, not void")
        if (call + 1 >= code.size || call + 1 in jumped) {
            refuse("$where has no place right after the call filling the row in that only that call leads to")
        }
    }
    // The hook marks a row once, so no way through the binder may pass two of the calls.
    val flow = ControlFlow.of(binder)
    if (calls.any { first -> calls.any { it != first && flow.leadsOn(first, it) } }) {
        refuse("$where fills a row in twice on one way through it")
    }
    val at = calls.map { it + 1 }

    val users = code.indices.filter { code[it].opcode == Opcode.CHECK_CAST && code[it].castType() == USER }
    val user = users.singleOrNull() ?: refuse("expected $where to cast one value to $USER, found ${users.size}")
    if (calls.any { user > it } || !binder.holdsParameter(code, user, (code[user] as OneRegisterInstruction).registerA, item)) {
        refuse("$where doesn't cast the row's item to $USER before filling the row in")
    }

    val subtitles = calls.map { nameLine(code[it].methodReference()!!, holder) }.distinctBy { it.toString() }
    val subtitle = subtitles.singleOrNull()
        ?: refuse("expected $where to fill the same name line in on every way through it, found $subtitles")

    val configs = binderClass.publicInstanceFields().mapNotNull { field ->
        classDefByOrNull(field.type)?.instanceFields(FOLLOW_LIST_DATA)?.singleOrNull()?.let { field to it }
    }
    val (config, data) = configs.singleOrNull()
        ?: refuse("expected ${binderClass.type} to keep one config holding a $FOLLOW_LIST_DATA, found ${configs.size}")
    val dataClass = classDefByOrNull(FOLLOW_LIST_DATA) ?: refuse("$FOLLOW_LIST_DATA isn't in this build")
    val kinds = dataClass.publicInstanceFields().filter { field ->
        val kindClass = classDefByOrNull(field.type)
        kindClass != null && AccessFlags.ENUM.isSet(kindClass.accessFlags) &&
            kindClass.methods.any { it.name == "<clinit>" && it.holdsString(FOLLOWING_KIND) }
    }
    val kind = kinds.singleOrNull()
        ?: refuse("expected $FOLLOW_LIST_DATA to keep one list kind naming $FOLLOWING_KIND, found ${kinds.size}")

    val configClass = classDefByOrNull(config.type)!!
    val owners = configClass.methods.flatMap { method ->
        val body = method.implementation?.instructions?.toList() ?: return@flatMap emptyList()
        body.indices.mapNotNull { index -> ownerCheckedAt(body, index) }
    }.distinct()
    val owner = owners.singleOrNull()
        ?: refuse("expected ${config.type} to check one $FOLLOW_LIST_DATA ID against $SESSION_USER_ID, found $owners")

    val session = binderClass.instanceFields(USER_SESSION).singleOrNull()
        ?: refuse("expected ${binderClass.type} to keep one $USER_SESSION")
    val sessionClass = classDefByOrNull(USER_SESSION) ?: refuse("$USER_SESSION isn't in this build")
    sessionClass.methods.singleOrNull {
        it.name == GET_USER_ID && it.parameterTypes.isEmpty() && it.returnType == STRING && AccessFlags.PUBLIC.isSet(it.accessFlags) &&
            !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("$USER_SESSION has no public $GET_USER_ID()")

    // The stubs reach these from the extension, outside Instagram's packages.
    val holderClass = classDefByOrNull(holder) ?: refuse("$holder, the row's view holder, isn't in this build")
    if (holderClass.instanceFields(TEXT_VIEW).none { it.name == subtitle.name }) refuse("$holder->${subtitle.name} isn't public")
    listOf(binderClass, configClass, dataClass, holderClass, classDefByOrNull(kind.type)!!, sessionClass).forEach { reachable ->
        if (!AccessFlags.PUBLIC.isSet(reachable.accessFlags)) refuse("${reachable.type} isn't public, so the extension can't reach it")
    }

    // The hook reads this, the position, the row's view and its item where it goes.
    binder.requireThisIntact(PATCH, at)
    (0..2).forEach { binder.requireParameterIntact(PATCH, it, at) }

    return FollowRow(
        binderClass.type, binder.name, binder.parameterTypes.map(CharSequence::toString), at, holder, subtitle,
        config, data, kind, owner, session,
    )
}

/**
 * The holder's name line in [called], a static call filling a row in: the one TextView field of
 * [holder] it reads and straight away gives a user's name ([nameLines]). 458's plain row is filled
 * by a call that hands the row on to the checkbox row's, which writes the name line (`LX/0bmQ;->A01`
 * to `A02` on 386421780), so a filler writing none itself is followed into the calls it hands the
 * row on to ([handedOn]).
 */
private fun BytecodePatchContext.nameLine(called: MethodReference, holder: String): FieldReference {
    val where = "${called.definingClass}->${called.name}"
    val method = builtMethod(called) ?: refuse("$where, which fills a follow list's row in, isn't in this build")
    method.implementation ?: refuse("$where has no body")
    val fields = nameLines(method, holder).ifEmpty {
        handedOn(called, holder).mapNotNull { builtMethod(it) }.flatMap { nameLines(it, holder) }.distinctBy { it.toString() }
    }
    return fields.singleOrNull()
        ?: refuse("expected $where to give one $holder TextView a user's name, found ${fields.size}")
}

/**
 * The static calls of its own class that [called], a filler taking a [USER], hands [holder] and
 * that user, or what a call on that user answered: 458's plain row filler hands the user on to the
 * checkbox row's (`LX/0bmQ;->A01` to `A02` on 386421780), and 459's hands on the tree it asks the
 * user for (`LX/0fzy;->A01` to `A02` on 386513489). Empty when [called] isn't in this build or
 * takes no single user.
 */
private fun BytecodePatchContext.handedOn(called: MethodReference, holder: String): List<MethodReference> {
    val method = builtMethod(called) ?: return emptyList()
    val code = method.implementation?.instructions?.toList() ?: return emptyList()
    val users = method.parameterTypes.map(CharSequence::toString).withIndex().filter { it.value == USER }
    val user = users.singleOrNull()?.let { method.parameterRegisterNumber(it.index) } ?: return emptyList()
    return code.indices.filter { at ->
        val handed = code[at].methodReference()
        (code[at].opcode == Opcode.INVOKE_STATIC || code[at].opcode == Opcode.INVOKE_STATIC_RANGE) && handed != null &&
            handed.definingClass == called.definingClass && handed.toString() != called.toString() &&
            holder in handed.parameterTypes.map(CharSequence::toString) &&
            code[at].namedRegisters().any { method.handsUser(code, at, it, user) }
    }.map { code[it].methodReference()!! }.distinctBy { it.toString() }
}

/**
 * Whether [register] holds, at [at], the user parameter in register [user], or what a call on that
 * user answered (459's `LX/02gr;->AH5` tree on 386513489).
 */
private fun Method.handsUser(code: List<Instruction>, at: Int, register: Int, user: Int): Boolean {
    if (holdsParameter(code, at, register, user)) return true
    val writes = reachingWrites(this, code, register, at)
    return writes.isNotEmpty() && writes.all { write ->
        val asked = code.getOrNull(write - 1)
        code[write].opcode == Opcode.MOVE_RESULT_OBJECT && asked != null && asked.opcode in INSTANCE_CALLS &&
            asked.namedRegisters().firstOrNull()?.let { holdsParameter(code, write - 1, it, user) } == true
    }
}

private val INSTANCE_CALLS = setOf(
    Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE, Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE,
)

/**
 * The TextView fields of [holder] that [method] reads and straight away gives a user's name: a text
 * every write of which reaching there keeps a read of one of [NAME_KEYS] ([readsName]).
 */
private fun BytecodePatchContext.nameLines(method: Method, holder: String): List<FieldReference> {
    val code = method.implementation?.instructions?.toList() ?: return emptyList()
    val userClass = classDefByOrNull(USER) ?: refuse("$USER isn't in this build")
    val nameGetters = userClass.methods.filter { getter ->
        getter.parameterTypes.isEmpty() && getter.returnType == STRING && NAME_KEYS.any { getter.holdsString(it) }
    }.map { it.name }.toSet()
    return code.indices.mapNotNull { at ->
        val read = code[at].fieldReference()
        if (code[at].opcode != Opcode.IGET_OBJECT || read?.definingClass != holder || read.type != TEXT_VIEW) return@mapNotNull null
        val line = (code[at] as TwoRegisterInstruction).registerA
        val set = code.getOrNull(at + 1)?.methodReference() ?: return@mapNotNull null
        if (set.name != "setText" || set.parameterTypes.map(CharSequence::toString) != listOf("Ljava/lang/CharSequence;")) return@mapNotNull null
        val (target, text) = code[at + 1].namedRegisters().takeIf { it.size == 2 } ?: return@mapNotNull null
        if (target != line) return@mapNotNull null
        val written = reachingWrites(method, code, text, at + 1)
        if (written.isNotEmpty() && written.all { readsName(method, code, it, nameGetters) }) read else null
    }.distinctBy { it.toString() }
}

/**
 * Whether the write at [write] keeps a user's name: the answer of a [USER] getter loading one of
 * [NAME_KEYS], as up to 457, or from 458 of a tree's `(I)String` handed the Java hash of one of
 * them, asked straight or through a static helper that takes the tree and only does that
 * (`LX/0222;->A0l` on 386421780).
 */
private fun BytecodePatchContext.readsName(method: Method, code: List<Instruction>, write: Int, nameGetters: Set<String>): Boolean {
    if (code[write].opcode != Opcode.MOVE_RESULT_OBJECT || write == 0) return false
    val call = code[write - 1]
    val got = call.methodReference() ?: return false
    if (got.returnType != STRING) return false
    if (got.definingClass == USER && got.parameterTypes.isEmpty() && got.name in nameGetters) return true
    if (asksNameByHash(method, code, write - 1)) return true
    if (call.opcode != Opcode.INVOKE_STATIC || got.parameterTypes.size != 1) return false
    val helper = builtMethod(got) ?: return false
    val body = helper.implementation?.instructions?.toList() ?: return false
    val ask = body.indices.singleOrNull { body[it].methodReference() != null } ?: return false
    val kept = body.getOrNull(ask + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction ?: return false
    val answered = body.getOrNull(ask + 2)?.takeIf { it.opcode == Opcode.RETURN_OBJECT } as? OneRegisterInstruction ?: return false
    return asksNameByHash(helper, body, ask) && answered.registerA == kept.registerA
}

/**
 * Whether the call at [at] asks an object for a `(I)String` handing it the Java hash of one of
 * [NAME_KEYS], whichever way the hash got to the call.
 */
private fun asksNameByHash(method: Method, code: List<Instruction>, at: Int): Boolean {
    val call = code[at]
    val asked = call.methodReference() ?: return false
    if (call.opcode != Opcode.INVOKE_INTERFACE && call.opcode != Opcode.INVOKE_VIRTUAL) return false
    if (asked.returnType != STRING || asked.parameterTypes.map(CharSequence::toString) != listOf("I")) return false
    val key = call.namedRegisters().takeIf { it.size == 2 }?.get(1) ?: return false
    val loads = reachingWrites(method, code, key, at)
    return loads.isNotEmpty() && loads.all { load ->
        val loaded = code[load]
        loaded is NarrowLiteralInstruction && loaded.opcode in KEY_LOADS && loaded.narrowLiteral in NAME_HASHES
    }
}

private val KEY_LOADS = setOf(Opcode.CONST, Opcode.CONST_16, Opcode.CONST_HIGH16, Opcode.CONST_4)

private val NAME_HASHES = NAME_KEYS.map { it.hashCode() }.toSet()

/** The method [called] names, as this build has it, or null. */
private fun BytecodePatchContext.builtMethod(called: MethodReference): Method? {
    val parameters = called.parameterTypes.map(CharSequence::toString)
    return classDefByOrNull(called.definingClass)?.methods?.singleOrNull {
        it.name == called.name && it.parameterTypes.map(CharSequence::toString) == parameters && it.returnType == called.returnType
    }
}

/** Whether some way on from the instruction at [from] gets to the one at [to]. */
private fun ControlFlow.leadsOn(from: Int, to: Int): Boolean {
    val seen = BitSet()
    val pending = ArrayDeque<Int>()
    fun visit(next: List<Int>) = next.forEach { if (!seen[it]) { seen.set(it); pending += it } }
    visit(normal[from])
    visit(exceptional[from])
    while (pending.isNotEmpty()) {
        val index = pending.removeFirst()
        if (index == to) return true
        visit(normal[index])
        visit(exceptional[index])
    }
    return false
}

/**
 * The [FOLLOW_LIST_DATA] String field read at [index] when the next instruction hands it, with the
 * signed-in account, to a static `(UserSession, String)Z` reading [SESSION_USER_ID], or null.
 */
private fun BytecodePatchContext.ownerCheckedAt(code: List<Instruction>, index: Int): FieldReference? {
    val read = code[index].fieldReference() ?: return null
    if (code[index].opcode != Opcode.IGET_OBJECT || read.definingClass != FOLLOW_LIST_DATA || read.type != STRING) return null
    val check = code.getOrNull(index + 1) ?: return null
    val called = check.methodReference() ?: return null
    if (check.opcode != Opcode.INVOKE_STATIC || called.returnType != "Z" ||
        called.parameterTypes.map(CharSequence::toString) != listOf(USER_SESSION, STRING) ||
        check.namedRegisters().getOrNull(1) != (code[index] as TwoRegisterInstruction).registerA
    ) {
        return null
    }
    val body = classDefByOrNull(called.definingClass)?.methods?.singleOrNull {
        it.name == called.name && it.parameterTypes.map(CharSequence::toString) == listOf(USER_SESSION, STRING) && it.returnType == "Z"
    }?.implementation?.instructions ?: return null
    return if (body.any { it.fieldReference()?.toString() == SESSION_USER_ID }) read else null
}

/**
 * Whether [register] holds the parameter in register [parameter] at [at]: it's that register and
 * nothing wrote it on a way there, or every write of it that reaches [at] moved the parameter in
 * while it still held what the method was handed. 458's binder branches between the moves and the
 * reads, so the last write in the code's order says nothing.
 */
private fun Method.holdsParameter(code: List<Instruction>, at: Int, register: Int, parameter: Int): Boolean {
    if (register == parameter) return holdsAt(parameter, null, at)
    val writes = reachingWrites(this, code, register, at)
    return writes.isNotEmpty() && writes.all { write ->
        val move = code[write]
        move.opcode in MOVES && (move as TwoRegisterInstruction).registerB == parameter && holdsAt(parameter, null, write)
    }
}

private val MOVES = setOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16)

internal fun Instruction.writes(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val destination = (this as? OneRegisterInstruction)?.registerA ?: return false
    return destination == register || (opcode.setsWideRegister() && destination + 1 == register)
}

private fun Instruction.castType(): String? = ((this as? ReferenceInstruction)?.reference as? TypeReference)?.type

private fun ClassDef.publicInstanceFields() = fields.filter {
    !AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
}

/**
 * Right after each place the row binder fills a row in, hands the binder, the row's position, its
 * view and its item to [FOLLOWING_ROW]: a range call on `this` and the first three parameters, which
 * sit side by side in their own registers, so no local is borrowed. The last place goes first, so
 * the ones ahead of it stay where they were found.
 */
internal fun BytecodePatchContext.markFollowRow(found: FollowRow) {
    val method = mutableClassDefBy(found.type).methods.single {
        it.name == found.name && it.parameterTypes.map(CharSequence::toString) == found.parameters
    }
    for (at in found.at.sortedDescending()) method.addInstructions(at, "invoke-static/range { p0 .. p3 }, $FOLLOWING_ROW")
}

/** The Following list's stubs, found before anything changes, and the step that fills them. */
internal class FollowingStubs(
    private val listKind: MutableMethod,
    private val listOwnerId: MutableMethod,
    private val viewerId: MutableMethod,
    private val subtitle: MutableMethod,
    private val fetchKind: MutableMethod,
    private val fetchOwnerId: MutableMethod,
    private val fetchViewerId: MutableMethod,
    private val statusFollowedBy: MutableMethod,
    private val sessionUserId: MutableMethod,
    internal val orderBinder: MutableMethod,
    internal val rebuildRows: MutableMethod,
) {
    fun fill(found: FollowRow, answers: FollowAnswers) {
        // Answers an Object, so its ways out may meet at one return.
        listKind.addInstructionsWithLabels(
            0,
            """
                check-cast p0, ${found.type}
                iget-object p0, p0, ${found.config}
                if-eqz p0, :none
                iget-object p0, p0, ${found.data}
                if-eqz p0, :none
                iget-object p0, p0, ${found.kind}
                :none
                return-object p0
            """,
        )
        // Each way out of a stub answering a String returns on its own (see FriendshipStubs).
        listOwnerId.addInstructionsWithLabels(
            0,
            """
                check-cast p0, ${found.type}
                iget-object p0, p0, ${found.config}
                if-nez p0, :config
                const/4 p0, 0x0
                return-object p0
                :config
                iget-object p0, p0, ${found.data}
                if-nez p0, :data
                const/4 p0, 0x0
                return-object p0
                :data
                iget-object p0, p0, ${found.owner}
                return-object p0
            """,
        )
        viewerId.addInstructionsWithLabels(
            0,
            """
                check-cast p0, ${found.type}
                iget-object p0, p0, ${found.session}
                if-nez p0, :signed_in
                const/4 p0, 0x0
                return-object p0
                :signed_in
                invoke-virtual { p0 }, $USER_SESSION->$GET_USER_ID()$STRING
                move-result-object p0
                return-object p0
            """,
        )
        subtitle.addInstructionsWithLabels(
            0,
            """
                check-cast p0, ${found.holder}
                iget-object p0, p0, ${found.subtitle}
                return-object p0
            """,
        )
        // The page fetch's list keeps the same data as the binder's config, so the kind and owner are
        // the same fields. These three answer an Object, so their ways out may meet at one return.
        for ((stub, field) in listOf(fetchKind to found.kind, fetchOwnerId to found.owner)) {
            stub.addInstructionsWithLabels(
                0,
                """
                    check-cast p0, ${answers.listType}
                    iget-object p0, p0, ${answers.listData}
                    if-eqz p0, :none
                    iget-object p0, p0, $field
                    :none
                    return-object p0
                """,
            )
        }
        // Answers an Object too, so its ways out may meet at one return.
        fetchViewerId.addInstructionsWithLabels(
            0,
            """
                check-cast p0, ${answers.listType}
                iget-object p0, p0, ${answers.listSession}
                if-eqz p0, :none
                invoke-virtual { p0 }, $USER_SESSION->$GET_USER_ID()$STRING
                move-result-object p0
                :none
                return-object p0
            """,
        )
        statusFollowedBy.addInstructionsWithLabels(
            0,
            """
                check-cast p0, ${answers.followedBy.definingClass}
                iget-object p0, p0, ${answers.followedBy}
                return-object p0
            """,
        )
        sessionUserId.addInstructionsWithLabels(
            0,
            """
                check-cast p0, $USER_SESSION
                invoke-virtual { p0 }, $USER_SESSION->$GET_USER_ID()$STRING
                move-result-object p0
                return-object p0
            """,
        )
    }
}

internal fun BytecodePatchContext.followingStubs(): FollowingStubs {
    val extension = mutableClassDefBy(FOLLOWING_LIST)
    fun stub(name: String, returns: String): MutableMethod = extension.methods.singleOrNull {
        it.name == name && it.returnType == returns && AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(Any::toString) == listOf(OBJECT)
    } ?: refuse("$FOLLOWING_LIST has no static $returns $name($OBJECT)")
    for (hook in listOf(FOLLOWING_ROW, KNOWN, ANSWERED, ORDERED)) {
        extension.methods.singleOrNull {
            "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == hook.substringAfter("->") &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } ?: refuse("$FOLLOWING_LIST has no public static hook ${hook.substringAfter("->")}")
    }

    return FollowingStubs(
        listKind = stub("listKind", OBJECT),
        listOwnerId = stub("listOwnerId", STRING),
        viewerId = stub("viewerId", STRING),
        subtitle = stub("subtitle", TEXT_VIEW),
        fetchKind = stub("fetchKind", OBJECT),
        fetchOwnerId = stub("fetchOwnerId", OBJECT),
        fetchViewerId = stub("fetchViewerId", OBJECT),
        statusFollowedBy = stub("statusFollowedBy", "Ljava/lang/Boolean;"),
        sessionUserId = stub("sessionUserId", STRING),
        orderBinder = stub("orderBinder", OBJECT),
        rebuildRows = extension.methods.singleOrNull {
            it.name == "rebuildRows" && it.returnType == "V" && AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.parameterTypes.map(Any::toString) == listOf(OBJECT, "Z", "Z")
        } ?: refuse("$FOLLOWING_LIST has no static V rebuildRows($OBJECT" + "ZZ)"),
    )
}

internal const val FOLLOW_LIST_BLOCK = "$EXTENSION_PACKAGE/profile/FollowListBlock;"

/**
 * A string only the method opening Instagram's block sheet holds, a surface it tells apart there
 * (`LX/0N0J;->A00` on 386614099).
 */
internal const val BLOCK_SHEET_MARK = "comment_deletion_bottom_sheet_upsell"

private const val CONTEXT = "Landroid/content/Context;"
private const val ACTIVITY = "Landroid/app/Activity;"
private const val FRAGMENT_ACTIVITY = "Landroidx/fragment/app/FragmentActivity;"
private const val GET_MODULE_NAME = "getModuleName"

/**
 * Instagram's own block sheet as a profile's menu opens it ([open], an instance method of the class
 * holding [BLOCK_SHEET_MARK], on its one [instance]), and the follow list binder's activity and
 * analytics module ([activity], [module], whose [moduleType] declares getModuleName).
 */
internal class BlockSheet(
    val open: Method,
    val instance: FieldReference,
    val activity: FieldReference,
    val module: FieldReference,
    val moduleType: String,
    val moduleInterface: Boolean,
)

/**
 * Finds the block sheet: the one class outside the extension loading [BLOCK_SHEET_MARK], its one
 * public instance method taking (Context, FragmentActivity, UserSession, a user, a listener, String,
 * String) and answering nothing, the call the profile menu and the other block buttons make with
 * the screen's module name, and the class's one static field of its own type. On the follow list
 * binder [row], the one Activity field and the one field whose type declares getModuleName.
 *
 * Fails when any of them isn't there exactly once, the class isn't public, or the extension lacks
 * the stubs [fillFollowListBlock] fills.
 */
internal fun BytecodePatchContext.findBlockSheet(row: FollowRow): BlockSheet {
    val extension = classDefByOrNull(FOLLOW_LIST_BLOCK) ?: refuse("the extension has no $FOLLOW_LIST_BLOCK")
    for ((stub, parameters) in listOf("ready" to emptyList(), "openBlock" to listOf(OBJECT, OBJECT))) {
        if (extension.methods.none { it.isStaticStub(stub, parameters, "Z") }) refuse("$FOLLOW_LIST_BLOCK has no static boolean $stub to fill")
    }
    val holders = classesLoadingString(BLOCK_SHEET_MARK).filter { !it.type.startsWith(EXTENSION_ROOT) }
    val sheet = holders.singleOrNull() ?: refuse("expected one class loading \"$BLOCK_SHEET_MARK\", found ${holders.map { it.type }}")
    val user = USER
    val opens = sheet.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && AccessFlags.PUBLIC.isSet(method.accessFlags) && method.returnType == "V" &&
            method.parameterTypes.map(Any::toString).let {
                it.size == 7 && it[0] == CONTEXT && it[1] == FRAGMENT_ACTIVITY && it[2] == USER_SESSION && it[3] == user &&
                    it[4].startsWith("L") && it[4] != STRING && it[5] == STRING && it[6] == STRING
            }
    }
    val open = opens.singleOrNull() ?: refuse("expected one block sheet opener on ${sheet.type}, found ${opens.map { it.name }}")
    if (!AccessFlags.PUBLIC.isSet(sheet.accessFlags)) refuse("${sheet.type}, the block sheet, isn't public")
    val instances = sheet.fields.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.type == sheet.type }
    val instance = instances.singleOrNull() ?: refuse("expected one instance of ${sheet.type} in its own static field, found ${instances.size}")

    val binder = classDefBy(row.type)
    val activities = binder.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == ACTIVITY }
    val activity = activities.singleOrNull() ?: refuse("expected one Activity on the follow list binder ${row.type}, found ${activities.size}")
    val modules = binder.fields.filter { field ->
        !AccessFlags.STATIC.isSet(field.accessFlags) && classDefByOrNull(field.type)?.methods?.any {
            it.name == GET_MODULE_NAME && it.parameterTypes.isEmpty() && it.returnType == STRING
        } == true
    }
    val module = modules.singleOrNull() ?: refuse("expected one analytics module on the follow list binder ${row.type}, found ${modules.size}")
    val moduleInterface = AccessFlags.INTERFACE.isSet(classDefBy(module.type).accessFlags)
    return BlockSheet(open, instance, activity, module, module.type, moduleInterface)
}

/** [findBlockSheet], or null with a warning, so the follow list goes in without Block button on follow lists. */
internal fun BytecodePatchContext.blockSheetOrWarn(row: FollowRow): BlockSheet? = try {
    findBlockSheet(row)
} catch (moved: PatchException) {
    patchLog.warning("${moved.message}. The follow list goes in without Block button on follow lists.")
    null
}

/**
 * Fills FollowListBlock's stubs: ready answers true, and openBlock(binder, user) opens the block
 * sheet for the user from the binder's activity (as the FragmentActivity it hands on when it is
 * one), its signed-in account and its module's name, with no listener and no extra, and answers
 * true. With no activity it answers false and opens nothing.
 */
internal fun BytecodePatchContext.fillFollowListBlock(row: FollowRow, sheet: BlockSheet) {
    val open = sheet.open
    val opener = "${open.definingClass}->${open.name}(${open.parameterTypes.joinToString("")})${open.returnType}"
    fillStub(FOLLOW_LIST_BLOCK, "ready", "Z", 1, "const/4 v0, 0x1\nreturn v0", emptyList())
    // Eight locals for the range call, then the binder and the user.
    fillStub(
        FOLLOW_LIST_BLOCK, "openBlock", "Z", 10,
        """
            check-cast p0, ${row.type}
            iget-object v1, p0, ${sheet.activity}
            if-nez v1, :activity
            const/4 v0, 0x0
            return v0
            :activity
            const/4 v2, 0x0
            instance-of v0, v1, $FRAGMENT_ACTIVITY
            if-eqz v0, :plain
            move-object v2, v1
            check-cast v2, $FRAGMENT_ACTIVITY
            :plain
            iget-object v3, p0, ${row.session}
            move-object v4, p1
            check-cast v4, $USER
            const/4 v5, 0x0
            iget-object v6, p0, ${sheet.module}
            ${if (sheet.moduleInterface) "invoke-interface" else "invoke-virtual"} { v6 }, ${sheet.moduleType}->$GET_MODULE_NAME()$STRING
            move-result-object v6
            const-string v7, ""
            sget-object v0, ${sheet.instance}
            invoke-virtual/range { v0 .. v7 }, $opener
            const/4 v0, 0x1
            return v0
        """,
        listOf(OBJECT, OBJECT),
    )
}
