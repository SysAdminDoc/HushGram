/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tapvolume

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.reel.rewriteStub
import app.morphe.patches.instagram.media.taptoplay.reelsPlayerPause
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.classesTouching
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.reels.abovecomments.TAP_PAUSE_REASON
import app.morphe.patches.instagram.reels.abovecomments.TAP_RESUME_REASON
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

internal const val LONG_PRESS_BUTTONS = "$EXTENSION_PACKAGE/reels/LongPressButtons;"
internal const val LONG_PRESS_SHOW = "$LONG_PRESS_BUTTONS->show(Ljava/lang/Object;Landroid/content/Context;)Z"

/** The experiment name the Reels long press sheet's builder loads, once, as its stamps' name. */
internal const val LONG_PRESS_REDESIGN = "clips_long_press_redesign"

private const val LONG_PRESS_PATCH = "Control taps and volume on Reels"
private const val ANY = "Ljava/lang/Object;"
private const val LIST = "Ljava/util/List;"
private const val CONTEXT_TYPE = "Landroid/content/Context;"
private const val STRING_TYPE = "Ljava/lang/String;"
private const val CHAR_SEQUENCE = "Ljava/lang/CharSequence;"
private const val LONG_BOX = "Ljava/lang/Long;"
private const val FUNCTION1 = "Lkotlin/jvm/functions/Function1;"
private const val CLICK_LISTENER = "Landroid/view/View\$OnClickListener;"
private const val CHECKED_LISTENER = "Landroid/widget/CompoundButton\$OnCheckedChangeListener;"
private const val ICON_DRAWABLE = "getIconDrawable"

/** The extension's stubs the patch fills, by name, as their parameters and return. */
internal val LONG_PRESS_STUBS = linkedMapOf(
    "sheetConfig" to "($ANY)$ANY",
    "sheetRows" to "($ANY)$LIST",
    "sheetStamps" to "($ANY)$LIST",
    "rowIn" to "($ANY)$ANY",
    "rowKind" to "($ANY)I",
    "clickListener" to "($ANY)$CLICK_LISTENER",
    "clickLabel" to "($ANY)$STRING_TYPE",
    "clickIcon" to "($ANY)I",
    "speedTitle" to "($ANY)$CHAR_SEQUENCE",
    "speedLabels" to "($ANY)$LIST",
    "speedPicked" to "($ANY)I",
    "speedIcon" to "($ANY)I",
    "pickSpeed" to "(${ANY}I)V",
    "toggleListener" to "($ANY)$CHECKED_LISTENER",
    "toggleOn" to "($ANY)Z",
    "toggleTitle" to "($ANY)I",
    "toggleIcon" to "($ANY)I",
    "sheetClosing" to "($ANY)V",
    "sheetClosed" to "($ANY$ANY)V",
)

/** The stubs the patch fills so the buttons hold the reel still while they show (#943), by name, as their parameters and return. */
internal val LONG_PRESS_PAUSE_STUBS = linkedMapOf(
    "reelPlaying" to "($ANY)I",
    "pauseReel" to "($ANY)V",
    "resumeReel" to "($ANY)V",
)

/**
 * The Reels controller and the calls the buttons pause and resume its reel with (#943): the pause and
 * resume a tap on a reel makes, and the current player and playing check Instagram asks of it when a
 * sheet opens over a reel.
 */
internal class LongPressPause(val controller: String, val pause: Method, val resume: Method, val current: Method, val isPlaying: Method)

/** A plain row of the sheet: its class and the fields holding its listener, label and icon. */
internal class ClickRow(val type: String, val listener: FieldReference, val label: FieldReference, val icon: FieldReference)

/** The speed row: its class, title, choices' labels, picked choice, icon and the pick it calls. */
internal class SpeedRow(
    val type: String,
    val title: FieldReference,
    val labels: FieldReference,
    val picked: FieldReference,
    val icon: FieldReference,
    val pick: FieldReference,
)

/** A switch row: its class, listener, whether it's on, its title string and icon. */
internal class ToggleRow(val type: String, val listener: FieldReference, val on: FieldReference, val title: FieldReference, val icon: FieldReference)

/**
 * The Reels long press sheet (#943): its presenter's show, the sheet's settings and what they hold,
 * the three kinds of row the builder makes, and the two calls the sheet's close listener makes.
 */
internal class LongPressSite(
    val presenter: Method,
    val presenterType: String,
    val config: String,
    val configField: FieldReference,
    val rows: FieldReference,
    val stamps: FieldReference,
    val wrapper: FieldReference,
    val close: FieldReference,
    val closing: Method,
    val closed: Method,
    val click: ClickRow,
    val speed: SpeedRow,
    val toggle: ToggleRow,
)

private class LongPressMissing(why: String) : Exception(why)

private fun missing(why: String): Nothing = throw LongPressMissing(why)

/**
 * The Reels long press sheet, found from its builder, the one method loading [LONG_PRESS_REDESIGN]
 * that makes and returns the sheet's settings (0djt.A01 making 0clZ on 386614099). The settings take each
 * row through their one `(Object)V`, which wraps it and adds it to their rows list; their other list
 * holds the stamps, and the field whose interface declares a `()V` and an `(X, Long)V` holds the
 * close calls. The presenter is the class made from the settings (0cxL), and its show the one
 * `(Context)V` it has. The builder shows which field of each row holds what: a plain row's
 * constructor takes a listener, a label and two ints, one of them a `getIconDrawable()` result; the
 * speed row gets a title, a list, a Function1 and two ints, the icon and the picked choice; a switch
 * row gets a checked listener, one boolean and two ints, its icon and its title. Null with a note
 * when any of it differs: the rest of the patch still goes in, and a long press keeps the sheet.
 */
internal fun findLongPressButtons(): LongPressSite? = try {
    longPressSite()
} catch (missing: LongPressMissing) {
    patchLog.info("$LONG_PRESS_PATCH: ${missing.message}. A long press on a reel keeps Instagram's sheet in this build.")
    null
}

private fun longPressSite(): LongPressSite {
    val builders = classesLoadingString(LONG_PRESS_REDESIGN).flatMap { holder ->
        holder.methods.filter { method ->
            method.returnType.startsWith("L") && method.implementation != null &&
                method.lpCode().any { it.opcode == Opcode.NEW_INSTANCE && it.lpType() == method.returnType } &&
                loadsString(method, LONG_PRESS_REDESIGN)
        }
    }
    val builder = builders.singleOrNull()
        ?: missing("expected one method loading \"$LONG_PRESS_REDESIGN\" and making what it returns, found ${builders.size}")
    val config = builder.returnType
    val configDef = publicClass(config)

    val adds = configDef.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(ANY) &&
            it.implementation != null
    }
    val add = adds.singleOrNull() ?: missing("expected $config to take its rows through one (Object)V, found ${adds.size}")
    val addCode = add.lpCode()
    val rowLists = addCode.filter { it.opcode == Opcode.IGET_OBJECT }.mapNotNull { it.lpField() }
        .filter { it.definingClass == config && it.type == LIST }.distinctBy { it.name }
    val rows = rowLists.singleOrNull() ?: missing("expected $config->${add.name} to read one list of $config, found ${rowLists.size}")
    if (addCode.none { it.lpMethod()?.let { call -> call.name == "add" && call.definingClass == LIST } == true }) {
        missing("$config->${add.name} adds nothing to a list")
    }
    val made = addCode.filter { it.opcode == Opcode.NEW_INSTANCE }.mapNotNull { it.lpType() }.distinct()
    val wrapperType = made.singleOrNull() ?: missing("expected $config->${add.name} to wrap a row in one class, found ${made.size}")
    val wraps = addCode.filter { it.opcode == Opcode.IPUT_OBJECT }.mapNotNull { it.lpField() }
        .filter { it.definingClass == wrapperType && it.type == ANY }.distinctBy { it.name }
    val wrapper = wraps.singleOrNull() ?: missing("expected $config->${add.name} to put the row in one field of $wrapperType, found ${wraps.size}")
    publicField(wrapper)

    val otherLists = configDef.fields.filter { it.type == LIST && it.name != rows.name && !AccessFlags.STATIC.isSet(it.accessFlags) }
    val stamps = otherLists.singleOrNull() ?: missing("expected $config to hold one list besides its rows, found ${otherLists.size}")

    val closes = configDef.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.mapNotNull { field ->
        val type = classDefByOrNull(field.type)?.takeIf { AccessFlags.INTERFACE.isSet(it.accessFlags) } ?: return@mapNotNull null
        val closing = type.methods.filter { AccessFlags.ABSTRACT.isSet(it.accessFlags) && it.returnType == "V" && it.parameterTypes.isEmpty() }
        val closed = type.methods.filter {
            val parameters = it.parameterTypes.map(Any::toString)
            AccessFlags.ABSTRACT.isSet(it.accessFlags) && it.returnType == "V" && parameters.size == 2 &&
                parameters[0].startsWith("L") && parameters[1] == LONG_BOX
        }
        if (closing.size == 1 && closed.size == 1) Triple(field, closing.single(), closed.single()) else null
    }
    val (close, closing, closed) = closes.singleOrNull()
        ?: missing("expected one field of $config holding the sheet's close calls, found ${closes.size}")
    publicClass(close.type)

    val presenters = (classesTouching(config, rows.name) + classesTouching(config, stamps.name)).distinctBy { it.type }.filter { candidate ->
        candidate.type != config && candidate.methods.any { it.name == "<init>" && it.parameterTypes.map(Any::toString) == listOf(config) }
    }
    val presenterDef = presenters.singleOrNull() ?: missing("expected one class made from $config, found ${presenters.size}")
    publicClass(presenterDef.type)
    val shows = presenterDef.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(CONTEXT_TYPE) &&
            it.implementation != null
    }
    val presenter = shows.singleOrNull() ?: missing("expected ${presenterDef.type} to have one show taking a Context, found ${shows.size}")
    val held = presenterDef.fields.filter { it.type == config && !AccessFlags.STATIC.isSet(it.accessFlags) }
    val configField = held.singleOrNull() ?: missing("expected ${presenterDef.type} to hold one $config, found ${held.size}")
    publicField(configField)
    if (presenter.localRegisterCount() < 1) missing("${presenterDef.type}->${presenter.name} has no local to borrow")
    if (0 in presenter.jumpTargets()) missing("something in ${presenterDef.type}->${presenter.name} jumps to its start")
    // A return at its start skips the whole show, so it has to be the sheet's alone, not one Redex merged with others.
    if (presenter.lpCode().any { it.opcode == Opcode.PACKED_SWITCH || it.opcode == Opcode.SPARSE_SWITCH }) {
        missing("${presenterDef.type}->${presenter.name} switches like a method Redex merged")
    }

    val stubs = (classDefByOrNull(LONG_PRESS_BUTTONS)?.methods?.toList() ?: emptyList()).filter { AccessFlags.STATIC.isSet(it.accessFlags) }
        .map { it.name + it.parameterTypes.joinToString("", "(", ")") + it.returnType }.toSet()
    val absent = LONG_PRESS_STUBS.map { (name, signature) -> name + signature }.filter { it !in stubs }
    if (absent.isNotEmpty()) missing("$LONG_PRESS_BUTTONS doesn't have its stubs ${absent.joinToString()}")

    val code = builder.lpCode()
    val where = "${builder.definingClass}->${builder.name}"
    return LongPressSite(
        presenter, presenterDef.type, config, configField, rows, stamps, wrapper, close, closing, closed,
        clickRow(code, where), speedRow(code, where), toggleRow(code, where),
    )
}

/**
 * What holds the reel still under the buttons (#943): the Reels controller, the class of
 * [reelsPlayerPause], which is its pauseCurrentPlayer taking a reason and two booleans; its one public
 * (String, long, boolean, boolean, boolean) method, resumeCurrentPlayer; its one public boolean method
 * taking a player of Instagram's that its one public no-argument method answers, the playing check and
 * the current player. A tap on a reel pauses and resumes through those two, and a sheet opening over a
 * reel asks those last two. Null with a note when any of it differs: the buttons still come up, and
 * the reel plays on under them.
 */
internal fun findLongPressPause(): LongPressPause? = try {
    longPressPause()
} catch (missing: LongPressMissing) {
    patchLog.info("$LONG_PRESS_PATCH: ${missing.message}. The long press buttons leave the reel playing in this build.")
    null
}

private fun longPressPause(): LongPressPause {
    val pause = reelsPlayerPause { missing(it) }
    val controller = pause.definingClass
    val controllerDef = publicClass(controller)
    val calls = controllerDef.methods.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags) }
    if (calls.none { it.name == pause.name && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(STRING_TYPE, "Z", "Z") }) {
        missing("$controller->${pause.name}, its pauseCurrentPlayer, isn't a public instance (String, boolean, boolean) void method")
    }
    val resumes = calls.filter { it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(STRING_TYPE, "J", "Z", "Z", "Z") }
    val resume = resumes.singleOrNull()
        ?: missing("expected $controller to have one public (String, long, boolean, boolean, boolean) void method, its resumeCurrentPlayer, found ${resumes.size}")
    fun instagrams(type: String) = type.startsWith("L") && !type.startsWith("Ljava/") && !type.startsWith("Landroid/") && !type.startsWith("Lkotlin/")
    val checks = calls.filter { method ->
        val parameters = method.parameterTypes.map(Any::toString)
        method.returnType == "Z" && parameters.size == 1 && instagrams(parameters[0]) &&
            calls.count { it.parameterTypes.isEmpty() && it.returnType == parameters[0] } == 1
    }
    val isPlaying = checks.singleOrNull()
        ?: missing("expected $controller to have one public boolean method taking the player its one no-argument call answers, found ${checks.size}")
    val player = isPlaying.parameterTypes.single().toString()
    val current = calls.single { it.parameterTypes.isEmpty() && it.returnType == player }

    val stubs = (classDefByOrNull(LONG_PRESS_BUTTONS)?.methods?.toList() ?: emptyList()).filter { AccessFlags.STATIC.isSet(it.accessFlags) }
        .map { it.name + it.parameterTypes.joinToString("", "(", ")") + it.returnType }.toSet()
    val absent = LONG_PRESS_PAUSE_STUBS.map { (name, signature) -> name + signature }.filter { it !in stubs }
    if (absent.isNotEmpty()) missing("$LONG_PRESS_BUTTONS doesn't have its stubs ${absent.joinToString()}")
    return LongPressPause(controller, pause, resume, current, isPlaying)
}

private val CLICK_ROW_INIT = listOf(CLICK_LISTENER, STRING_TYPE, "I", "I")

/** The plain row: the class whose (OnClickListener, String, int, int) constructor the builder calls. */
private fun clickRow(code: List<Instruction>, where: String): ClickRow {
    val calls = code.indices.filter { at ->
        code[at].opcode in setOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE) &&
            code[at].lpMethod()?.let { it.name == "<init>" && it.parameterTypes.map(Any::toString) == CLICK_ROW_INIT } == true
    }
    val types = calls.map { code[it].lpMethod()!!.definingClass }.distinct()
    val type = types.singleOrNull() ?: missing("expected $where to make its plain rows with one class, found ${types.size}")
    // The constructor's arguments are this, the listener, the label and the two ints.
    val iconArguments = calls.flatMap { at ->
        val arguments = code[at].lpArguments()
        listOf(3, 4).filter { code.fromIconDrawable(at, arguments[it]) }
    }.distinct()
    val iconArgument = iconArguments.singleOrNull()
        ?: missing("expected $where to hand its plain rows an icon in one place, found ${iconArguments.size}")
    val classDef = publicClass(type)
    val init = classDef.methods.singleOrNull { it.name == "<init>" && it.parameterTypes.map(Any::toString) == CLICK_ROW_INIT && it.implementation != null }
        ?: missing("$type has no (OnClickListener, String, int, int) constructor with a body")
    val initCode = init.lpCode()
    val registers = init.implementation!!.registerCount
    val self = registers - 5
    fun stored(parameter: Int, opcode: Opcode): FieldReference {
        val register = registers - 4 + parameter
        val puts = initCode.indices.filter { at ->
            val put = initCode[at]
            put.opcode == opcode && put is TwoRegisterInstruction && put.registerA == register && put.registerB == self &&
                put.lpField()?.definingClass == type && initCode.lpWriter(at, register) < 0
        }.map { initCode[it].lpField()!! }.distinctBy { it.name }
        val field = puts.singleOrNull() ?: missing("expected $type's constructor to keep its parameter ${parameter + 1} in one field, found ${puts.size}")
        return publicField(field)
    }
    return ClickRow(type, stored(0, Opcode.IPUT_OBJECT), stored(1, Opcode.IPUT_OBJECT), stored(iconArgument - 1, Opcode.IPUT))
}

/** The speed row: the class the builder gives a CharSequence, a List and a Function1. */
private fun speedRow(code: List<Instruction>, where: String): SpeedRow {
    val type = rowClass(code, where, "speed row") { fields -> FUNCTION1 in fields && LIST in fields && CHAR_SEQUENCE in fields }
    fun one(fieldType: String): FieldReference {
        val fields = code.puts(type).map { code[it].lpField()!! }.filter { it.type == fieldType }.distinctBy { it.name }
        return publicField(fields.singleOrNull() ?: missing("expected $where to give the speed row one $fieldType, found ${fields.size}"))
    }
    val (icon, picked) = iconAndOther(code, type, where, "speed row")
    return SpeedRow(type, one(CHAR_SEQUENCE), one(LIST), picked, icon, one(FUNCTION1))
}

/** The switch row: the class the builder gives a checked listener. */
private fun toggleRow(code: List<Instruction>, where: String): ToggleRow {
    if (code.none { it.lpIsPut() && it.lpField()?.type == CHECKED_LISTENER }) return madeToggleRow(code, where)
    val type = rowClass(code, where, "switch row") { fields -> CHECKED_LISTENER in fields }
    val puts = code.puts(type).map { code[it].lpField()!! }
    val listeners = puts.filter { it.type == CHECKED_LISTENER }.distinctBy { it.name }
    val listener = listeners.singleOrNull() ?: missing("expected $where to give the switch row one listener, found ${listeners.size}")
    val flags = code.puts(type).filter { code[it].opcode == Opcode.IPUT_BOOLEAN }.map { code[it].lpField()!! }.distinctBy { it.name }
    val on = flags.singleOrNull() ?: missing("expected $where to set one boolean of the switch row, found ${flags.size}")
    val (icon, title) = iconAndOther(code, type, where, "switch row")
    return ToggleRow(type, publicField(listener), publicField(on), title, icon)
}

private val STATIC_CALLS = setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)

/**
 * The switch row where Redex moved its making out of the builder into a static factory taking the
 * checked listener and ints (0SH1.A0k on 460's x86_64 build 386614101): the factory makes the row's
 * class, keeps each parameter in one of its fields and returns it. One int goes in a boolean field,
 * whether it's on, and of the other two the icon is the one the builder hands a getIconDrawable() result.
 */
private fun madeToggleRow(code: List<Instruction>, where: String): ToggleRow {
    val calls = code.indices.filter { at ->
        code[at].opcode in STATIC_CALLS && code[at].lpMethod()?.let { call ->
            val parameters = call.parameterTypes.map(Any::toString)
            parameters.size > 1 && parameters[0] == CHECKED_LISTENER && parameters.drop(1).all { it == "I" } && call.returnType.startsWith("L")
        } == true
    }
    val factories = calls.map { code[it].lpMethod()!! }.distinctBy { "$it" }
    val factory = factories.singleOrNull() ?: missing("expected $where to fill one switch row, found ${factories.size}")
    val made = "${factory.definingClass}->${factory.name}"
    val type = factory.returnType
    publicClass(type)
    val parameters = factory.parameterTypes.map(Any::toString)
    val method = classDefByOrNull(factory.definingClass)?.methods?.singleOrNull {
        it.name == factory.name && AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == type &&
            it.parameterTypes.map(Any::toString) == parameters && it.implementation != null
    } ?: missing("$made, which $where makes its switch row with, has no body")
    val body = method.lpCode()
    val first = method.implementation!!.registerCount - parameters.size
    val news = body.indices.filter { body[it].opcode == Opcode.NEW_INSTANCE }
    val new = news.singleOrNull()?.takeIf { body[it].lpType() == type } ?: missing("expected $made to make one $type")
    val self = (body[new] as OneRegisterInstruction).registerA
    if (body.none { it.opcode == Opcode.RETURN_OBJECT && (it as OneRegisterInstruction).registerA == self }) {
        missing("$made doesn't return the $type it makes")
    }
    fun stored(parameter: Int): Pair<FieldReference, Opcode> {
        val register = first + parameter
        val puts = body.indices.filter { at ->
            val put = body[at]
            put.lpIsPut() && put is TwoRegisterInstruction && put.registerA == register && put.registerB == self &&
                put.lpField()?.definingClass == type && body.lpWriter(at, register) < 0 && body.lpWriter(at, self) == new
        }.map { body[it].lpField()!! to body[it].opcode }.distinctBy { it.first.name }
        val put = puts.singleOrNull() ?: missing("expected $made to keep its parameter ${parameter + 1} in one field, found ${puts.size}")
        return publicField(put.first) to put.second
    }
    val (listener, kept) = stored(0)
    if (kept != Opcode.IPUT_OBJECT || listener.type != CHECKED_LISTENER) missing("$made doesn't keep its listener")
    val ints = (1 until parameters.size).map { it to stored(it) }
    val flags = ints.filter { it.second.second == Opcode.IPUT_BOOLEAN }
    val on = flags.singleOrNull()?.second?.first ?: missing("expected $made to set one boolean of the switch row, found ${flags.size}")
    val numbers = ints.filter { it.second.second == Opcode.IPUT }
    if (numbers.size != 2) missing("expected $made to give the switch row two ints, found ${numbers.size}")
    val icons = numbers.filter { (parameter, _) -> calls.all { at -> code.fromIconDrawable(at, code[at].lpArguments()[parameter]) } }
    val icon = icons.singleOrNull() ?: missing("expected $where to give the switch row one icon, found ${icons.size}")
    val title = numbers.single { it !== icon }
    return ToggleRow(type, listener, on, title.second.first, icon.second.first)
}

/** The one class whose fields the builder writes that [wanted] picks by those fields' types. */
private fun rowClass(code: List<Instruction>, where: String, what: String, wanted: (Set<String>) -> Boolean): String {
    val owners = code.filter { it.lpIsPut() }.mapNotNull { it.lpField() }.groupBy { it.definingClass }
    val picked = owners.filter { (_, fields) -> wanted(fields.mapTo(HashSet()) { it.type }) }.keys
    val type = picked.singleOrNull() ?: missing("expected $where to fill one $what, found ${picked.size}")
    publicClass(type)
    return type
}

/** Of the two ints the builder gives [type], the one handed a getIconDrawable() result, and the other. */
private fun iconAndOther(code: List<Instruction>, type: String, where: String, what: String): Pair<FieldReference, FieldReference> {
    val ints = code.puts(type).filter { code[it].opcode == Opcode.IPUT }
    val fields = ints.map { code[it].lpField()!! }.distinctBy { it.name }
    if (fields.size != 2) missing("expected $where to give the $what two ints, found ${fields.size}")
    val icons = ints.filter { code.fromIconDrawable(it, (code[it] as TwoRegisterInstruction).registerA) }.map { code[it].lpField()!! }.distinctBy { it.name }
    val icon = icons.singleOrNull() ?: missing("expected $where to give the $what one icon, found ${icons.size}")
    return publicField(icon) to publicField(fields.single { it.name != icon.name })
}

private fun publicClass(type: String): ClassDef {
    val classDef = classDefByOrNull(type) ?: missing("this build has no $type")
    if (!AccessFlags.PUBLIC.isSet(classDef.accessFlags)) missing("$type isn't public, so the extension can't read it")
    return classDef
}

private fun publicField(field: FieldReference): FieldReference {
    val owner = publicClass(field.definingClass)
    val declared = owner.fields.singleOrNull { it.name == field.name && it.type == field.type }
        ?: missing("${field.definingClass} doesn't declare ${field.name}")
    if (!AccessFlags.PUBLIC.isSet(declared.accessFlags)) missing("${field.definingClass}->${field.name} isn't public, so the extension can't read it")
    return field
}

/**
 * Puts the question first in the presenter's show: a yes means the buttons came up in its place,
 * so the show returns before it builds the sheet, and a no goes on to it unchanged. The range form
 * names the presenter and the Context wherever they sit, and the answer borrows the first local,
 * which holds nothing yet. Then fills the extension's stubs from what the site found.
 */
internal fun applyLongPressButtons(site: LongPressSite) {
    lpMutable(site.presenter).apply {
        addInstructions(
            0,
            """
                invoke-static/range { p0 .. p1 }, $LONG_PRESS_SHOW
                move-result v0
                if-eqz v0, :sheet
                return-void
            """,
            ExternalLabel("sheet", getInstruction(0)),
        )
    }

    val bridges = mutableClassDefBy(LONG_PRESS_BUTTONS)
    fun fill(name: String, locals: Int, body: String) {
        val signature = LONG_PRESS_STUBS.getValue(name)
        val stub = bridges.methods.single {
            it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.joinToString("", "(", ")") + it.returnType == signature
        }
        rewriteStub(bridges, stub, locals, body)
    }
    fun read(name: String, owner: String, field: FieldReference) {
        val (get, back) = when (field.type) {
            "I" -> "iget" to "return"
            "Z" -> "iget-boolean" to "return"
            else -> "iget-object" to "return-object"
        }
        fill(
            name, 0,
            """
                check-cast p0, $owner
                $get p0, p0, $field
                $back p0
            """,
        )
    }
    read("sheetConfig", site.presenterType, site.configField)
    read("sheetRows", site.config, site.rows)
    read("sheetStamps", site.config, site.stamps)
    fill(
        "rowIn", 1,
        """
            instance-of v0, p0, ${site.wrapper.definingClass}
            if-eqz v0, :none
            check-cast p0, ${site.wrapper.definingClass}
            iget-object p0, p0, ${site.wrapper}
            return-object p0
            :none
            const/4 p0, 0x0
            return-object p0
        """,
    )
    fill(
        "rowKind", 1,
        """
            instance-of v0, p0, ${site.click.type}
            if-eqz v0, :speed
            const/4 v0, 0x1
            return v0
            :speed
            instance-of v0, p0, ${site.speed.type}
            if-eqz v0, :toggle
            const/4 v0, 0x2
            return v0
            :toggle
            instance-of v0, p0, ${site.toggle.type}
            if-eqz v0, :unknown
            const/4 v0, 0x3
            return v0
            :unknown
            const/4 v0, 0x0
            return v0
        """,
    )
    read("clickListener", site.click.type, site.click.listener)
    read("clickLabel", site.click.type, site.click.label)
    read("clickIcon", site.click.type, site.click.icon)
    read("speedTitle", site.speed.type, site.speed.title)
    read("speedLabels", site.speed.type, site.speed.labels)
    read("speedPicked", site.speed.type, site.speed.picked)
    read("speedIcon", site.speed.type, site.speed.icon)
    fill(
        "pickSpeed", 2,
        """
            check-cast p0, ${site.speed.type}
            iget-object v0, p0, ${site.speed.pick}
            invoke-static { p1 }, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
            move-result-object v1
            invoke-interface { v0, v1 }, $FUNCTION1->invoke($ANY)$ANY
            return-void
        """,
    )
    read("toggleListener", site.toggle.type, site.toggle.listener)
    read("toggleOn", site.toggle.type, site.toggle.on)
    read("toggleTitle", site.toggle.type, site.toggle.title)
    read("toggleIcon", site.toggle.type, site.toggle.icon)
    fill(
        "sheetClosing", 0,
        """
            check-cast p0, ${site.config}
            iget-object p0, p0, ${site.close}
            if-eqz p0, :none
            invoke-interface { p0 }, ${site.closing.lpText()}
            :none
            return-void
        """,
    )
    fill(
        "sheetClosed", 1,
        """
            check-cast p0, ${site.config}
            iget-object p0, p0, ${site.close}
            if-eqz p0, :none
            check-cast p1, $LONG_BOX
            const/4 v0, 0x0
            invoke-interface { p0, v0, p1 }, ${site.closed.lpText()}
            :none
            return-void
        """,
    )
}

/**
 * Fills the stubs that hold the reel still under the buttons with the controller's own calls, the way a
 * tap on a reel makes them: the pause with the tap's reason and both its flags, the resume with the
 * tap's reason, no delay, then true, false, false. The playing check asks the current player and
 * answers -1 when there's none.
 */
internal fun applyLongPressPause(site: LongPressPause) {
    val bridges = mutableClassDefBy(LONG_PRESS_BUTTONS)
    fun fill(name: String, locals: Int, body: String) {
        val signature = LONG_PRESS_PAUSE_STUBS.getValue(name)
        val stub = bridges.methods.single {
            it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.joinToString("", "(", ")") + it.returnType == signature
        }
        rewriteStub(bridges, stub, locals, body)
    }
    fill(
        "reelPlaying", 1,
        """
            check-cast p0, ${site.controller}
            invoke-virtual { p0 }, ${site.current.lpText()}
            move-result-object v0
            if-eqz v0, :none
            invoke-virtual { p0, v0 }, ${site.isPlaying.lpText()}
            move-result v0
            return v0
            :none
            const/4 v0, -0x1
            return v0
        """,
    )
    fill(
        "pauseReel", 2,
        """
            check-cast p0, ${site.controller}
            const-string v0, "$TAP_PAUSE_REASON"
            const/4 v1, 0x1
            invoke-virtual { p0, v0, v1, v1 }, ${site.pause.lpText()}
            return-void
        """,
    )
    fill(
        "resumeReel", 7,
        """
            move-object v0, p0
            check-cast v0, ${site.controller}
            const-string v1, "$TAP_RESUME_REASON"
            const-wide/16 v2, 0x0
            const/4 v4, 0x1
            const/4 v5, 0x0
            const/4 v6, 0x0
            invoke-virtual/range { v0 .. v6 }, ${site.resume.lpText()}
            return-void
        """,
    )
}

private fun lpMutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
            it.returnType == method.returnType
    }

private fun Method.lpCode(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Method.lpText(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun Instruction.lpMethod(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.lpField(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun Instruction.lpType(): String? = ((this as? ReferenceInstruction)?.reference as? TypeReference)?.type

private val PUTS = setOf(Opcode.IPUT, Opcode.IPUT_OBJECT, Opcode.IPUT_BOOLEAN, Opcode.IPUT_WIDE, Opcode.IPUT_BYTE, Opcode.IPUT_CHAR, Opcode.IPUT_SHORT)

private fun Instruction.lpIsPut(): Boolean = opcode in PUTS

/** The indices of the builder's writes to fields of [type]. */
private fun List<Instruction>.puts(type: String): List<Int> = indices.filter { this[it].lpIsPut() && this[it].lpField()?.definingClass == type }

private fun Instruction.lpArguments(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}

/** The index of the last instruction before [at], in the order of the code, that writes [register]; -1 for none. */
private fun List<Instruction>.lpWriter(at: Int, register: Int): Int {
    for (index in at - 1 downTo 0) {
        val instruction = this[index]
        if (instruction.opcode.setsRegister() && instruction is OneRegisterInstruction && instruction.registerA == register) return index
    }
    return -1
}

/** Whether [register] at [at] was last written with the result of a `getIconDrawable()I` call. */
private fun List<Instruction>.fromIconDrawable(at: Int, register: Int): Boolean {
    val writer = lpWriter(at, register)
    if (writer < 1 || this[writer].opcode != Opcode.MOVE_RESULT) return false
    val call = this[writer - 1].lpMethod() ?: return false
    return call.name == ICON_DRAWABLE && call.returnType == "I" && call.parameterTypes.isEmpty()
}
