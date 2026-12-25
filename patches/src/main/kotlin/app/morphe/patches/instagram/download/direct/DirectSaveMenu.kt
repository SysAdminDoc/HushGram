/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 *
 * Moving the chat menu's Save hook here, so two patches share it without hooking it twice, is
 * jizzy002's, from PR #1040:
 * https://github.com/SysAdminDoc/HushGram/pull/1040
 */
package app.morphe.patches.instagram.download.direct

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.voice.MEDIA_SAVER
import app.morphe.patches.instagram.download.voice.SAVER_CHECK
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCreating
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.originalName
import app.morphe.patches.instagram.misc.extension.parameterRegister
import app.morphe.util.ControlFlow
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

internal const val DIRECT_SAVE_MENU_PATCH = "Direct save menu"
internal const val DIRECT_SAVE_MENU = "$EXTENSION_PACKAGE/download/DirectSaveMenu;"
internal const val OFFER_DIRECT_SAVE = "$DIRECT_SAVE_MENU->offer(ILjava/lang/Object;)Z"
internal const val SAVE_DIRECT = "$DIRECT_SAVE_MENU->save(Landroid/content/Context;Ljava/lang/Object;)Z"

private const val ACTIVITY = "Landroid/app/Activity;"

/** The trace name of the method that builds a chat message's long-press menu. */
internal const val MESSAGE_MENU = "DirectThreadFragment.showMessageActionDialog"

/** What the menu's Save action calls itself. */
internal const val SAVE_ACTION = "SaveMedia"

private const val STRING = "Ljava/lang/String;"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"

/** The one-register copies a lookup's arguments may be put in place with. */
private val COPIES = setOf(
    Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16,
    Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16,
)

/**
 * Where the menu builder asks a message's kind whether it can be saved: [at] is the `if-eqz` on
 * the answer in [answer], and [message] holds the message it asked about.
 */
internal class SaveOffer(
    val messageType: String,
    val method: MutableMethod,
    val at: Int,
    val answer: Int,
    val message: Int,
)

/**
 * Hooks the chat message long-press menu's savability check once and delegates to
 * [DirectSaveMenu.offer]. Safe to call from multiple patches in any order.
 */
internal fun BytecodePatchContext.hookDirectSaveMenu() {
    requireDirectSaveMenuStub()
    val (message, flag) = findSaveFlag()
    val alreadyHooked = classesCreating(flag.definingClass).any { builder ->
        mutableClassDefBy(builder.type).methods.any { method ->
            method.implementation?.instructions?.any {
                (it as? ReferenceInstruction)?.reference?.toString() == OFFER_DIRECT_SAVE
            } == true
        }
    }
    if (alreadyHooked) return
    applyDirectSaveOffer(findSaveOffer(message, flag))
}

private fun refuse(why: String): Nothing = throw PatchException("$DIRECT_SAVE_MENU_PATCH: $why")

internal fun BytecodePatchContext.requireDirectSaveMenuStub() {
    val extension = classDefByOrNull(DIRECT_SAVE_MENU) ?: refuse("the extension has no $DIRECT_SAVE_MENU")
    for (hook in listOf(OFFER_DIRECT_SAVE, SAVE_DIRECT)) {
        if (extension.methods.none {
                it.signature() == hook &&
                    AccessFlags.PUBLIC.isSet(it.accessFlags) &&
                    AccessFlags.STATIC.isSet(it.accessFlags)
            }
        ) {
            refuse("the extension has no public static $hook")
        }
    }
}

/**
 * The chat media saver's entry, [method], with the declared parameters holding the saver and the
 * request, the request's message field, the saver's activity field and two locals the hook may use
 * at its top.
 */
internal class DirectSaver(
    val method: MutableMethod,
    val saver: Int,
    val request: Int,
    val message: FieldReference,
    val activity: FieldReference,
    val free: List<Int>,
)

/**
 * The saver's entry: in the class keeping [MEDIA_SAVER] as its name, the static method that checks a
 * message's kind holds [SAVER_CHECK], and the one other static method taking the same parameters
 * calls it. Its parameters include the saver and a request whose one field of the message type
 * holds the message, and the saver has one activity. Up to 457 the saver's own code loaded its
 * name; 458's asks a string pool for it, so there the name is read off the class's kept-name field.
 * Download voice messages and Save chat photos and videos share it (#1264).
 */
internal fun BytecodePatchContext.findDirectSaver(message: String): DirectSaver {
    requireDirectSaveMenuStub()
    val savers = classesHolding(SAVER_CHECK).filter { holder ->
        holder.originalName() == MEDIA_SAVER || holder.methods.any { MEDIA_SAVER in it.strings() }
    }
    val saver = savers.singleOrNull() ?: refuse("expected one class named \"$MEDIA_SAVER\" holding \"$SAVER_CHECK\", found ${savers.size}")
    val statics = saver.methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" }
    val checkers = statics.filter { SAVER_CHECK in it.strings() }
    val checker = checkers.singleOrNull() ?: refuse("expected one check of a message's kind in ${saver.type}, found ${checkers.size}")
    val entries = statics.filter { method ->
        method !== checker && method.parameters() == checker.parameters() &&
            method.code().any { it.call()?.let { call -> call.definingClass == saver.type && call.name == checker.name && call.parameters() == checker.parameters() } == true }
    }
    val entry = entries.singleOrNull() ?: refuse("expected one entry calling ${saver.type}->${checker.name}, found ${entries.size}")
    val parameters = entry.parameters()
    val selves = parameters.indices.filter { parameters[it] == saver.type }
    val self = selves.singleOrNull() ?: refuse("the saver's entry takes ${selves.size} savers")
    val requests = parameters.indices.mapNotNull { index ->
        val type = classDefByOrNull(parameters[index]) ?: return@mapNotNull null
        type.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == message }.singleOrNull()?.let { index to it }
    }
    val (request, held) = requests.singleOrNull() ?: refuse("expected one request holding the message in the saver's entry, found ${requests.size}")
    val activities = saver.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == ACTIVITY }
    val activity = activities.singleOrNull() ?: refuse("expected one activity on ${saver.type}, found ${activities.size}")
    val mutable = mutableClassDefBy(saver.type).methods.single { it.name == entry.name && it.parameters() == parameters && it.returnType == "V" }
    val free = mutable.freeLocalsAt(DIRECT_SAVE_MENU_PATCH, 0, 2)
    return DirectSaver(mutable, self, request, held, activity, free)
}

/**
 * The saver's entry asks [SAVE_DIRECT] first thing, with the saver's activity and the request's
 * message, and a yes ends the save there. Once, however many patches ask for it.
 */
internal fun applyDirectSaver(found: DirectSaver) {
    if (found.method.implementation?.instructions?.any { (it as? ReferenceInstruction)?.reference?.toString() == SAVE_DIRECT } == true) return
    val (held, activity) = found.free
    found.method.addInstructionsWithLabels(
        0,
        """
            iget-object v$held, ${found.method.parameterRegister(found.request)}, ${found.message}
            iget-object v$activity, ${found.method.parameterRegister(found.saver)}, ${found.activity}
            invoke-static { v$activity, v$held }, $SAVE_DIRECT
            move-result v$held
            if-eqz v$held, :instagram
            return-void
        """,
        ExternalLabel("instagram", found.method.getInstruction(0)),
    )
}

internal fun BytecodePatchContext.findDirectSaveOffer(): SaveOffer {
    val (message, flag) = findSaveFlag()
    return findSaveOffer(message, flag)
}

internal fun applyDirectSaveOffer(offer: SaveOffer) {
    offer.method.addInstructions(
        offer.at,
        """
            invoke-static { v${offer.answer}, v${offer.message} }, $OFFER_DIRECT_SAVE
            move-result v${offer.answer}
        """,
    )
}

/**
 * The menu's message type and the boolean of the menu's model that decides whether Save goes in.
 * The menu method holds [MESSAGE_MENU] and hands it to the call that looks the message up, whose
 * return type is the message's. Each time the menu adds the Save action (the one singleton whose
 * toString is [SAVE_ACTION]) it first tests that boolean, read off one of the menu's parameters.
 *
 * 438 called the lookup right after loading the name. The x86_64 build 385611440, no longer a
 * declared build, called a static copy of it taking one more argument, and copied that argument
 * into place in between, so copies of other registers before the call are passed over.
 */
internal fun BytecodePatchContext.findSaveFlag(): Pair<String, FieldReference> {
    val menus = classesHolding(MESSAGE_MENU).flatMap { host -> host.methods.filter { MESSAGE_MENU in it.strings() } }
    val menu = menus.singleOrNull() ?: refuse("expected one method loading \"$MESSAGE_MENU\", found ${menus.size}")
    val code = menu.code()
    val loads = code.indices.filter { (code[it].reference() as? StringReference)?.string == MESSAGE_MENU }
    val load = loads.singleOrNull() ?: refuse("expected one load of \"$MESSAGE_MENU\", found ${loads.size}")
    val name = (code[load] as OneRegisterInstruction).registerA
    var at = load + 1
    while (code.getOrNull(at)?.let { it.opcode in COPIES && (it as OneRegisterInstruction).registerA != name } == true) at++
    val lookup = code.getOrNull(at)
    val message = lookup?.call()?.returnType
    if (lookup?.call() == null || name !in lookup.arguments() ||
        message == null || !message.startsWith("L") || code.getOrNull(at + 1)?.opcode != Opcode.MOVE_RESULT_OBJECT
    ) refuse("\"$MESSAGE_MENU\" isn't handed to the call that looks the message up")

    // Other menus have a Save action of their own; this menu reads one of them. Its toString may
    // ask a string pool for the name: 451's 385713073 menu, no longer declared, read the one Save
    // action that does.
    val named = classesLoadingString(SAVE_ACTION).filter { action ->
        action.fields.any { AccessFlags.STATIC.isSet(it.accessFlags) && it.type == action.type } &&
            action.methods.any { it.name == "toString" && it.returnType == STRING && loadsString(it, SAVE_ACTION) }
    }.mapTo(HashSet()) { it.type }
    val singletons = code.indices.filter { index ->
        code[index].opcode == Opcode.SGET_OBJECT && code[index].field()?.let { it.definingClass == it.type && it.type in named } == true
    }
    val actions = singletons.mapTo(HashSet()) { code[it].field()!!.type }
    val action = actions.singleOrNull() ?: refuse("expected the menu to add one Save action named \"$SAVE_ACTION\", found ${actions.size}")
    val sites = singletons.filter { code[it].field()!!.type == action }

    val models = menu.parameters().toSet()
    val flags = mutableSetOf<String>()
    var flag: FieldReference? = null
    val flagRegisters = mutableSetOf<Int>()
    val guards = sites.map { site ->
        var cursor = site - 1
        val tests = mutableListOf<Instruction>()
        while (cursor >= 0 && (code[cursor].opcode == Opcode.IF_EQZ || code[cursor].opcode == Opcode.IF_NEZ)) tests += code[cursor--]
        val read = code.getOrNull(cursor)
        val field = read?.field()
        if (read?.opcode == Opcode.IGET_BOOLEAN && field != null && field.definingClass in models) {
            flags += field.toString()
            flag = field
            flagRegisters += (read as TwoRegisterInstruction).registerA
        }
        tests
    }
    if (flags.size != 1) refuse("expected one boolean of the menu's model guarding Save, found ${flags.size}")
    guards.forEachIndexed { index, tests ->
        if (tests.none { it.opcode == Opcode.IF_EQZ && (it as OneRegisterInstruction).registerA in flagRegisters }) {
            refuse("Save at instruction ${sites[index]} isn't added only when $flag is true")
        }
    }
    return message!! to flag!!
}

/**
 * Where the model's [flag] is worked out: the model's constructor stores one of its boolean
 * parameters in it, and the one method building the model hands that parameter a register it sets
 * to 1 or 0. Right before it's set to 1, the builder asks an interface whether the message's kind
 * can be saved, with the account and the message, and a no goes straight to setting it to 0. That
 * `if-eqz` is where the hook goes.
 */
internal fun BytecodePatchContext.findSaveOffer(message: String, flag: FieldReference): SaveOffer {
    val model = classDefByOrNull(flag.definingClass) ?: refuse("the menu's model ${flag.definingClass} isn't in the app")
    val stores = model.methods.filter { it.name == "<init>" }.flatMap { init ->
        val code = init.code()
        code.indices.filter { code[it].opcode == Opcode.IPUT_BOOLEAN && code[it].field()?.toString() == flag.toString() }.map { init to it }
    }
    val (init, store) = stores.singleOrNull() ?: refuse("expected one constructor storing $flag, found ${stores.size}")
    val parameter = init.storedParameter(store)
    if (init.parameters()[parameter] != "Z") refuse("$flag is stored from a parameter that isn't a boolean")
    val slot = init.parameterRegister(parameter).removePrefix("p").toInt()
    val initParameters = init.parameters()

    val candidates = classesCreating(model.type).flatMap { builder ->
        builder.methods.flatMap { method ->
            val code = method.code()
            code.indices.filter { at ->
                val call = code[at].call()
                (code[at].opcode == Opcode.INVOKE_DIRECT || code[at].opcode == Opcode.INVOKE_DIRECT_RANGE) &&
                    call?.definingClass == model.type && call.name == "<init>" && call.parameters() == initParameters
            }.mapNotNull { at -> offerAt(builder, method, code, code[at].arguments()[slot], message) }
        }
    }
    val (builder, method, at) = candidates.distinct().singleOrNull()
        ?: refuse("expected one place the model's builder asks whether a message can be saved, found ${candidates.size}")
    val mutable = mutableClassDefBy(builder.type).methods.single {
        it.name == method.name && it.parameters() == method.parameters() && it.returnType == method.returnType
    }
    val test = mutable.getInstruction(at) as OneRegisterInstruction
    val ask = mutable.getInstruction(at - 2)
    val held = ask.arguments()[2]
    if (test.registerA > 15 || held > 15) refuse("the builder keeps the answer or the message in a register over v15")
    if (test.registerA == held) refuse("the builder's answer lands in the message's register")
    if (at in mutable.jumpTargets()) refuse("something jumps to the builder's check of the answer, so the hook would be skipped")
    return SaveOffer(message, mutable, at, test.registerA, held)
}

/**
 * The index of the `if-eqz` in [method] testing the answer to whether [message]'s kind can be saved,
 * when [flag] (the register handed to the model's boolean) is set to 1 right after that check and
 * the `if-eqz` goes to where it's set to 0. Null when this call of the constructor isn't that.
 */
private fun offerAt(builder: ClassDef, method: Method, code: List<Instruction>, flag: Int, message: String): Triple<ClassDef, Method, Int>? {
    val sets = code.indices.filter { code[it].setsLiteral(flag, 1) }
    val set = sets.singleOrNull() ?: return null
    val asks = (0 until set).filter { at ->
        val call = code[at].call()
        code[at].opcode == Opcode.INVOKE_INTERFACE && call?.returnType == "Z" && call.parameters() == listOf(USER_SESSION, message)
    }
    val ask = asks.lastOrNull() ?: return null
    val result = code.getOrNull(ask + 1)
    val test = code.getOrNull(ask + 2)
    if (result?.opcode != Opcode.MOVE_RESULT || test?.opcode != Opcode.IF_EQZ ||
        (test as OneRegisterInstruction).registerA != (result as OneRegisterInstruction).registerA
    ) return null
    val no = ControlFlow.of(method).normal[ask + 2].firstOrNull() ?: return null
    if (!code[no].setsLiteral(flag, 0)) return null
    return Triple(builder, method, ask + 2)
}

/**
 * The declared parameter the constructor's store at [store] takes its value from, through any moves
 * in between. Everything up to the store runs straight through, so the last write before it is the
 * one it sees.
 */
private fun Method.storedParameter(store: Int): Int {
    val code = code()
    if (jumpTargets().any { it <= store }) refuse("$definingClass's constructor branches before it stores the flag")
    var register = (code[store] as TwoRegisterInstruction).registerA
    for (at in store - 1 downTo 0) {
        val instruction = code[at]
        val written = (instruction as? OneRegisterInstruction)?.registerA
        if (!instruction.opcode.setsRegister() || written == null) continue
        if (instruction.opcode.setsWideRegister() && written + 1 == register) refuse("$definingClass's constructor writes over the flag's register")
        if (written != register) continue
        if (instruction.opcode !in setOf(Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16)) {
            refuse("$definingClass's constructor doesn't store the flag straight from a parameter")
        }
        register = (instruction as TwoRegisterInstruction).registerB
    }
    val locals = localRegisterCount()
    val self = if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    val parameter = parameters().indices.firstOrNull { parameterRegister(it) == "p${register - locals}" }
    if (register < locals + self || parameter == null) refuse("$definingClass's constructor doesn't store the flag from a parameter")
    return parameter
}

private fun Instruction.setsLiteral(register: Int, value: Int): Boolean =
    (opcode == Opcode.CONST_4 || opcode == Opcode.CONST_16 || opcode == Opcode.CONST) &&
        (this as OneRegisterInstruction).registerA == register && (this as NarrowLiteralInstruction).narrowLiteral == value

private fun Method.signature() = "$definingClass->$name(${parameters().joinToString("")})$returnType"
private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()
private fun Method.parameters(): List<String> = parameterTypes.map { it.toString() }
private fun Method.strings(): Set<String> = code().mapNotNull { (it.reference() as? StringReference)?.string }.toSet()
private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference
private fun Instruction.call() = reference() as? MethodReference
private fun Instruction.field() = reference() as? FieldReference
private fun MethodReference.parameters(): List<String> = parameterTypes.map { it.toString() }
private fun Instruction.arguments(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}
