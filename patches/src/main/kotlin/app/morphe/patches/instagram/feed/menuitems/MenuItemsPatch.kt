/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.menuitems

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.reel.OPTION
import app.morphe.patches.instagram.download.reel.code
import app.morphe.patches.instagram.download.reel.reelRowAdder
import app.morphe.patches.instagram.download.story.HELPER_NAME
import app.morphe.patches.instagram.download.video.findFeedMenu
import app.morphe.patches.instagram.download.video.mutable
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.methodsCalling
import app.morphe.patches.instagram.misc.extension.originalName
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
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

internal const val MENU_ITEMS_STATUS = "menuItems"
internal const val MENU_ITEMS = "$EXTENSION_PACKAGE/feed/MenuItems;"
internal const val FEED_ROWS = "$MENU_ITEMS->feedRows(Ljava/lang/Object;)V"
internal const val SHORT_OPTIONS = "$MENU_ITEMS->shortOptions(Ljava/util/List;)Ljava/util/List;"
internal const val REEL_ROW = "$MENU_ITEMS->reelRow(Ljava/lang/Object;)Z"
internal const val REEL_ROW_ADDING = "$MENU_ITEMS->reelRowAdding(Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val REEL_ROW_ADDED = "$MENU_ITEMS->reelRowAdded()V"
internal const val STORY_MENU = "$MENU_ITEMS->storyMenu(Ljava/lang/Object;)V"
internal const val STORY_LABELS = "$MENU_ITEMS->storyLabels([Ljava/lang/CharSequence;)[Ljava/lang/CharSequence;"
internal const val EDITS_ROWS = "$MENU_ITEMS->editsRows(Ljava/util/List;)Ljava/util/List;"
internal const val EDITS_TITLE =
    "$MENU_ITEMS->editsTitle(Ljava/lang/CharSequence;Ljava/util/List;Ljava/util/List;)Ljava/lang/CharSequence;"

/**
 * The key of Remix and sequence, the first row of the Made with Edits part of a reel's menu.
 * Instagram keeps it: it's the server's name for the row.
 */
internal const val EDITS_KEY = "remix_and_sequence"

/** Instagram's Report option, which every feed menu row's option is read against. */
internal const val REPORT = "$OPTION->REPORT:$OPTION"

private const val PATCH = "Three-dot menu items"
private const val OBJECT = "Ljava/lang/Object;"
private const val LABEL = "Ljava/lang/CharSequence;"
private const val LABEL_ARRAY = "[Ljava/lang/CharSequence;"
private const val RESOURCES = "Landroid/content/res/Resources;"
private const val LIST = "Ljava/util/List;"
private const val LINKED_LIST = "Ljava/util/LinkedList;"
private const val STRING = "Ljava/lang/String;"

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

private fun String.width() = if (this == "J" || this == "D") 2 else 1

private fun Method.where() = "$definingClass->$name"

/**
 * One menu's hooks, found, and changed only when [write] is called. [late] is a change that has to
 * come after every other patch's, made in [writeLate] from the patch's finalize.
 */
internal class MenuPart(val menu: String, private val late: (() -> Unit)? = null, private val change: () -> Unit) {
    fun write() = change()

    fun writeLate() {
        late?.invoke()
    }
}

/** The parts found in execute, whose late changes finalize makes. */
private var lateParts: List<MenuPart> = emptyList()

/**
 * The feed menu's builder, found as Download any video finds it, with a call handing its rows to
 * the extension before each return, and the extension's Report stub, the sample a row's option is
 * read against. Throws naming the patch when the builder moved.
 *
 * A post's three dots open Instagram's simplified sheet on 457, which keeps only the rows whose
 * option is in the list one static (Z)List method makes, and sorts them by where the option stands
 * in that list (#1016). Download any video, Save in the post menu and Hide this account add their
 * options to that list before its returns, so the late change hands the list to the extension right
 * before each return after theirs, for Menu order. When the method moved, a warning says so and the
 * rest goes in.
 */
internal fun BytecodePatchContext.findFeedMenuItems(): MenuPart {
    val menu = try {
        findFeedMenu()
    } catch (moved: PatchException) {
        throw PatchException(moved.message.orEmpty().replace("Download any video:", "$PATCH:"))
    }
    val builder = menu.builder
    if (builder.code().none { it.opcode == Opcode.RETURN_OBJECT }) {
        refuse("${builder.where()}, the feed menu's builder, never hands back its rows")
    }
    if (classDefBy(OPTION).fields.none { it.name == "REPORT" && it.type == OPTION && AccessFlags.STATIC.isSet(it.accessFlags) }) {
        refuse("$OPTION has no REPORT option")
    }
    val reportOf = stub("reportOption", OBJECT)
    val shortList = menu.shortLists.singleOrNull()
    if (shortList == null) {
        patchLog.warning(
            "$PATCH: expected one list of the options the short feed menu keeps, found ${menu.shortLists.size}. " +
                "Menu order leaves that menu's rows in Instagram's order.",
        )
    }
    val late = shortList?.let { list ->
        {
            val method = mutable(list)
            val code = method.code()
            // The highest index first, so the ones below it stay where they were.
            for (index in code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }.reversed()) {
                val options = (code[index] as OneRegisterInstruction).registerA
                method.addInstructionsAtControlFlowLabel(
                    index,
                    "invoke-static/range { v$options .. v$options }, $SHORT_OPTIONS\nmove-result-object v$options",
                )
            }
        }
    }
    return MenuPart("feed posts", late) {
        val method = mutable(builder)
        val code = method.code()
        // The highest index first, so the ones below it stay where they were.
        for (index in code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }.reversed()) {
            val rows = (code[index] as OneRegisterInstruction).registerA
            method.addInstructionsAtControlFlowLabel(index, "invoke-static/range { v$rows .. v$rows }, $FEED_ROWS")
        }
        reportOf.addInstructions(0, "sget-object v0, $REPORT\nreturn-object v0")
    }
}

/**
 * The parameter of [adder] that is the reel menu's sheet, by its index, with the sheet's list of
 * rows: a public class with one LinkedList of its own, public, which the adder reads to add its row.
 * Null when no parameter is.
 */
private fun BytecodePatchContext.reelSheet(adder: Method, parameters: List<String>): Pair<Int, FieldReference>? {
    val read = adder.code().filter { it.opcode == Opcode.IGET_OBJECT }
        .mapNotNull { (it as ReferenceInstruction).reference as? FieldReference }
    return parameters.indices.mapNotNull { index ->
        val type = parameters[index]
        val sheet = classDefByOrNull(type)?.takeIf { AccessFlags.PUBLIC.isSet(it.accessFlags) } ?: return@mapNotNull null
        val rows = sheet.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == LINKED_LIST }.singleOrNull()
            ?.takeIf { AccessFlags.PUBLIC.isSet(it.accessFlags) } ?: return@mapNotNull null
        read.firstOrNull { it.definingClass == type && it.name == rows.name && it.type == LINKED_LIST }?.let { index to it }
    }.singleOrNull()
}

/**
 * The one method that adds a row to the menu of a reel or a feed video, found as Download any reel
 * finds it, with a check at its start that leaves the row out when the extension says so. Menu order
 * (#1016) is told the row's option and the menu's sheet before the check, and that the row is done
 * before each return, and the extension's sheetRows stub reads the sheet's rows. Throws naming the
 * patch when there isn't exactly one adder, or it doesn't take one option. With no sheet to read, the
 * check still goes in and reel menus keep Instagram's order.
 */
internal fun BytecodePatchContext.findReelMenuItems(): MenuPart {
    val adder = reelRowAdder(PATCH)
    val parameters = adder.parameterTypes.map(Any::toString)
    val options = parameters.indices.filter { parameters[it] == OPTION }
    val option = options.singleOrNull()
    if (AccessFlags.STATIC.isSet(adder.accessFlags) || adder.returnType != "V" || option == null) {
        refuse("${adder.where()}, the adder of one reel menu row, takes ${parameters.joinToString("")} and answers ${adder.returnType}")
    }
    if (0 in adder.jumpTargets()) refuse("a branch in ${adder.where()} lands on its first instruction, where the check goes")
    // p0 is the helper itself, so the option is one past the words of the parameters before it.
    val register = 1 + parameters.take(option).sumOf { it.width() }
    val sheet = reelSheet(adder, parameters)
    if (sheet == null) {
        patchLog.warning(
            "$PATCH: none of ${adder.where()}'s parameters is a reel menu's sheet with one list of rows the extension " +
                "can read. Menu order goes in leaving the rows of reel menus in Instagram's order.",
        )
    }
    val rowsOf = sheet?.let { stub("sheetRows", LIST, OBJECT) }
    val method = mutable(adder)
    method.requireLocals(PATCH, if (sheet == null) 1 else 2)
    return MenuPart("reels") {
        var told = ""
        var done = ""
        if (sheet != null && rowsOf != null) {
            val code = method.code()
            // The highest index first, so the ones below it stay where they were.
            for (index in code.indices.filter { code[it].opcode == Opcode.RETURN_VOID }.reversed()) {
                method.addInstructionsAtControlFlowLabel(index, "invoke-static { }, $REEL_ROW_ADDED")
            }
            rowsOf.addInstructions(
                0,
                """
                    check-cast p0, ${sheet.second.definingClass}
                    iget-object p0, p0, ${sheet.second}
                    return-object p0
                """,
            )
            val sheetRegister = 1 + parameters.take(sheet.first).sumOf { it.width() }
            told = """
                move-object/from16 v0, p$register
                move-object/from16 v1, p$sheetRegister
                invoke-static { v0, v1 }, $REEL_ROW_ADDING
            """
            done = "invoke-static { }, $REEL_ROW_ADDED"
        }
        method.addInstructionsWithLabels(
            0,
            """
                $told
                move-object/from16 v0, p$register
                invoke-static { v0 }, $REEL_ROW
                move-result v0
                if-eqz v0, :keep
                $done
                return-void
            """,
            ExternalLabel("keep", method.getInstruction(0)),
        )
    }
}

/**
 * The story menu's helper, found by the name Instagram kept for it, its builders of labels and the
 * method that gives each label its icon, which the extension calls to tell Report and Mute. Each
 * builder tells the extension its menu first and hands its labels through it before each return.
 * Throws naming the patch when the icon method moved or the extension can't call it.
 */
internal fun BytecodePatchContext.findStoryMenuItems(): MenuPart {
    val helpers = mutableListOf<ClassDef>()
    classDefForEach { if (it.originalName() == HELPER_NAME) helpers += it }
    val helper = helpers.singleOrNull() ?: refuse(
        "expected one class named $HELPER_NAME, found " + if (helpers.isEmpty()) "none" else helpers.joinToString { it.type },
    )
    val type = helper.type
    val statics = helper.methods.map(Method::readOnly).filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null }
    val builders = statics.filter { it.returnType == LABEL_ARRAY && type in it.parameterTypes.map(Any::toString) }
    if (builders.isEmpty()) refuse("$type builds no story menu from its labels")
    builders.firstOrNull { builder -> builder.code().none { it.opcode == Opcode.RETURN_OBJECT } }?.let {
        refuse("${it.where()} never returns its labels")
    }
    builders.firstOrNull { 0 in it.jumpTargets() }?.let {
        refuse("a branch in ${it.where()} lands on its first instruction, where the hook goes")
    }
    val icons = statics.filter { method ->
        method.returnType == "I" && method.parameterTypes.map(Any::toString) == listOf(type, LABEL) &&
            method.code().any { it.isLabelCheck() }
    }
    val icon = icons.singleOrNull() ?: refuse(
        "expected one method of $type giving a label its icon, found " +
            if (icons.isEmpty()) "none" else icons.joinToString { it.where() },
    )
    if (!AccessFlags.PUBLIC.isSet(helper.accessFlags) || !AccessFlags.PUBLIC.isSet(icon.accessFlags)) {
        refuse("${icon.where()}, the story menu's icon for a label, isn't public for the extension to call")
    }
    val iconOf = stub("storyIcon", "I", OBJECT, LABEL)
    // Each builder's menu, its parameter of the helper's class, read before the body can reuse it.
    val menus = builders.associateWith { builder ->
        val types = builder.parameterTypes.map(Any::toString)
        builder.implementation!!.registerCount - types.sumOf { it.width() } +
            types.take(types.indexOf(type)).sumOf { it.width() }
    }
    return MenuPart("stories") {
        menus.forEach { (builder, menu) ->
            val method = mutable(builder)
            val code = method.code()
            for (index in code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }.reversed()) {
                val labels = (code[index] as OneRegisterInstruction).registerA
                method.addInstructionsAtControlFlowLabel(
                    index,
                    """
                        invoke-static/range { v$labels .. v$labels }, $STORY_LABELS
                        move-result-object v$labels
                    """,
                )
            }
            method.addInstructions(0, "invoke-static/range { v$menu .. v$menu }, $STORY_MENU")
        }
        iconOf.addInstructions(
            0,
            """
                check-cast p0, $type
                invoke-static { p0, p1 }, $type->${icon.name}($type$LABEL)I
                move-result p0
                return p0
            """,
        )
    }
}

/**
 * The Made with Edits part of a reel's menu: the [adder] its builder hands the rows and the part's
 * title to, the parameter registers of the [rows] and [title] there, and the [key] field of a row.
 */
private class EditsRows(val adder: MethodReference, val rows: Int, val title: Int, val key: FieldReference)

/** The registers an invoke passes, in order. */
private fun Instruction.arguments(): List<Int> = when (this) {
    is RegisterRangeInstruction -> List(registerCount) { startRegister + it }
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}

/** The register [code] holds an object in after the instruction at [at], when a move-result-object follows it. */
private fun resultAfter(code: List<Instruction>, at: Int): Int? =
    code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT }?.let { (it as OneRegisterInstruction).registerA }

/**
 * The String field of a row the key in register [key] goes into, after [at]: put there by the
 * builder itself, or (from 457) handed to the row's constructor, which puts it there.
 */
private fun BytecodePatchContext.rowKeyField(code: List<Instruction>, at: Int, key: Int): FieldReference? {
    for (index in at + 1 until code.size) {
        val instruction = code[index]
        val reference = (instruction as? ReferenceInstruction)?.reference
        if (instruction.opcode == Opcode.IPUT_OBJECT && (instruction as TwoRegisterInstruction).registerA == key) {
            if ((reference as FieldReference).type == STRING) return reference
        }
        if (instruction.opcode != Opcode.INVOKE_DIRECT && instruction.opcode != Opcode.INVOKE_DIRECT_RANGE) continue
        val made = reference as MethodReference
        if (made.name != "<init>") continue
        val types = made.parameterTypes.map(Any::toString)
        val slots = types.indices.map { 1 + types.take(it).sumOf { type -> type.width() } }
        val arguments = instruction.arguments()
        val parameter = types.indices.singleOrNull { types[it] == STRING && arguments.getOrNull(slots[it]) == key } ?: continue
        val constructor = classDefByOrNull(made.definingClass)?.methods?.singleOrNull {
            it.name == "<init>" && it.parameterTypes.map(Any::toString) == types
        } ?: return null
        val registers = constructor.implementation?.registerCount ?: return null
        val self = registers - 1 - types.sumOf { it.width() }
        return constructor.code().firstNotNullOfOrNull { store ->
            val field = (store as? ReferenceInstruction)?.reference as? FieldReference
            field?.takeIf {
                store.opcode == Opcode.IPUT_OBJECT && it.type == STRING && it.definingClass == made.definingClass &&
                    (store as TwoRegisterInstruction).registerA == self + slots[parameter] && store.registerB == self
            }
        }
    }
    return null
}

/**
 * The Made with Edits part [method] builds, or null when it builds none: [EDITS_KEY] (loaded, or
 * asked of Redex's string pool) put into a String field of a row (by the builder, or from 457 by the
 * row's constructor), an array of those rows made into a List, and that List handed to one adder
 * that also takes the part's title. On 460 [method] only makes the row and answers it (0DSo.A06 on
 * 386614099, 0Ecv.A06 on 386614098, 0Ddw.A06 on 386614100), and the two methods of its class that
 * call it, one for each way a reel's menu opens, put it in the array.
 */
private fun BytecodePatchContext.editsRowsIn(method: Method): EditsRows? {
    val code = method.code()
    val at = code.indices.firstOrNull { stringLoadedAt(code, it) == EDITS_KEY } ?: return null
    val key = when (code[at].opcode) {
        Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO -> (code[at] as OneRegisterInstruction).registerA
        else -> resultAfter(code, at)
    } ?: return null
    val field = rowKeyField(code, at, key) ?: return null
    if (method.returnType != field.definingClass) return rowsHandedOn(code, field)
    return methodsCalling(method.definingClass, method.name)
        .filter { caller ->
            caller.definingClass == method.definingClass &&
                caller.code().any { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.toString() == method.toString() }
        }
        .map { rowsHandedOn(it.code(), field) ?: return null }.distinctBy { it.adder.toString() }.singleOrNull()
}

/** The adder [code] hands a List of rows keyed by [field] to, with the part's title, or null when there isn't exactly one. */
private fun rowsHandedOn(code: List<Instruction>, field: FieldReference): EditsRows? {
    val lists = code.indices.mapNotNull { index ->
        val array = code[index]
        if (array.opcode != Opcode.FILLED_NEW_ARRAY && array.opcode != Opcode.FILLED_NEW_ARRAY_RANGE) return@mapNotNull null
        if (((array as ReferenceInstruction).reference as TypeReference).type != "[${field.definingClass}") return@mapNotNull null
        val made = resultAfter(code, index) ?: return@mapNotNull null
        val wrap = code.getOrNull(index + 2) ?: return@mapNotNull null
        val call = (wrap as? ReferenceInstruction)?.reference as? MethodReference ?: return@mapNotNull null
        val wraps = (wrap.opcode == Opcode.INVOKE_STATIC || wrap.opcode == Opcode.INVOKE_STATIC_RANGE) &&
            call.returnType == LIST && wrap.arguments() == listOf(made)
        if (wraps) resultAfter(code, index + 2) else null
    }.toSet()
    if (lists.isEmpty()) return null
    return code.mapNotNull { call ->
        if (call.opcode != Opcode.INVOKE_VIRTUAL && call.opcode != Opcode.INVOKE_VIRTUAL_RANGE) return@mapNotNull null
        val adder = (call as ReferenceInstruction).reference as MethodReference
        val types = adder.parameterTypes.map(Any::toString)
        if (adder.returnType != "V" || types.count { it == LABEL } != 1) return@mapNotNull null
        // p0 is the adder's own object, so each parameter is one past the words of the ones before it.
        val registers = types.indices.map { 1 + types.take(it).sumOf { type -> type.width() } }
        val arguments = call.arguments()
        val rows = types.indices.singleOrNull { types[it] == LIST && arguments.getOrNull(registers[it]) in lists }
            ?: return@mapNotNull null
        EditsRows(adder, registers[rows], registers[types.indexOf(LABEL)], field)
    }.distinctBy { it.adder.toString() }.singleOrNull()
}

/**
 * The adder of the Made with Edits part of a reel's menu (#707), found from the builder that puts
 * [EDITS_KEY] into a row, with a call at its start handing the rows through the extension, which
 * leaves out the unticked ones, and the title too, which goes when no row is left. The extension's
 * key stub reads a row's key off the row's own field. Throws naming the patch when there isn't
 * exactly one adder, or the extension can't read a row's key.
 */
internal fun BytecodePatchContext.findEditsMenuItems(): MenuPart {
    val loaders = classesLoadingString(EDITS_KEY).flatMap { it.methods }.filter { loadsString(it, EDITS_KEY) }
    if (loaders.isEmpty()) refuse("nothing loads $EDITS_KEY, the key of a reel's Remix and sequence row")
    val found = loaders.mapNotNull { editsRowsIn(it) }.distinctBy { it.adder.toString() }
    val edits = found.singleOrNull() ?: refuse(
        "expected one adder of a reel's Made with Edits rows, found " +
            if (found.isEmpty()) "none" else found.joinToString { it.adder.toString() },
    )
    val row = classDefBy(edits.key.definingClass)
    val keys = row.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == STRING }
    if (!AccessFlags.PUBLIC.isSet(row.accessFlags) || keys.map { it.name } != listOf(edits.key.name) ||
        !AccessFlags.PUBLIC.isSet(keys.single().accessFlags)
    ) {
        refuse("${row.type}, a row of a reel's Made with Edits part, doesn't keep its key in one public field for the extension to read")
    }
    val adder = classDefBy(edits.adder.definingClass).methods.singleOrNull {
        it.name == edits.adder.name && it.returnType == "V" && it.implementation != null &&
            it.parameterTypes.map(Any::toString) == edits.adder.parameterTypes.map(Any::toString)
    } ?: refuse("${edits.adder}, the adder of a reel's Made with Edits rows, has no body to hook")
    if (0 in adder.jumpTargets()) refuse("a branch in ${adder.where()} lands on its first instruction, where the hook goes")
    val method = mutable(adder)
    method.requireLocals(PATCH, 3)
    val keyOf = stub("editsRowKey", STRING, OBJECT)
    return MenuPart("reels' Edits rows") {
        method.addInstructions(
            0,
            """
                move-object/from16 v0, p${edits.rows}
                invoke-static { v0 }, $EDITS_ROWS
                move-result-object v1
                move-object/16 p${edits.rows}, v1
                move-object/from16 v2, p${edits.title}
                invoke-static { v2, v0, v1 }, $EDITS_TITLE
                move-result-object v2
                move-object/16 p${edits.title}, v2
            """,
        )
        keyOf.addInstructions(
            0,
            """
                check-cast p0, ${row.type}
                iget-object p0, p0, ${edits.key}
                return-object p0
            """,
        )
    }
}

/** A static (Resources, Object, int) check answering a boolean, the way the icon method matches a label to a string. */
private fun Instruction.isLabelCheck(): Boolean {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return false
    val call = (this as ReferenceInstruction).reference as? MethodReference ?: return false
    return call.returnType == "Z" && call.parameterTypes.map(Any::toString) == listOf(RESOURCES, OBJECT, "I")
}

/** The extension's static stub [name], which the patch writes the body of. */
private fun BytecodePatchContext.stub(name: String, returns: String, vararg parameters: String) =
    mutableClassDefBy(MENU_ITEMS).methods.singleOrNull {
        it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == returns &&
            it.parameterTypes.map(Any::toString) == parameters.toList()
    } ?: refuse("$MENU_ITEMS has no static $returns $name(${parameters.joinToString()})")

/**
 * Every menu part found, each one that moved left out with a warning, so the other menus still get
 * their items left out. Throws when none was found, with each one's reason. Nothing is changed here.
 */
internal fun BytecodePatchContext.findMenuItems(): List<MenuPart> {
    val finders = listOf<Pair<String, BytecodePatchContext.() -> MenuPart>>(
        "feed posts" to { findFeedMenuItems() },
        "reels" to { findReelMenuItems() },
        "stories" to { findStoryMenuItems() },
        "reels' Edits rows" to { findEditsMenuItems() },
    )
    val parts = mutableListOf<MenuPart>()
    val refusals = mutableListOf<Pair<String, String>>()
    for ((menu, find) in finders) {
        try {
            parts += find()
        } catch (refusal: PatchException) {
            refusals += menu to refusal.message.orEmpty()
        }
    }
    if (parts.isEmpty()) throw PatchException("$PATCH: found none of the menus. ${refusals.joinToString(" ") { it.second }}")
    for ((menu, reason) in refusals) {
        patchLog.warning("$reason. $PATCH goes in leaving the menu on $menu as Instagram builds it.")
    }
    return parts
}

/**
 * Three-dot menu items (#697, #707): leaves the items the user unticks, Report, Mute, Unfollow,
 * Interested, Not interested, Why you're seeing this post and the playback rows, out of the menus
 * behind the three dots on feed posts, reels, feed videos and stories (Report and Mute there), and
 * the Made with Edits rows (Remix and sequence, Use as reference, Use template, Get Edits) out of a
 * reel's menu, with the part's title once none is left. HushGram's own Loop this video row reads
 * the same choice through Stop looping. In the default selection with nothing left out, so every
 * menu shows as Instagram builds it until the user picks.
 *
 * Menu order (#1016) reads the same hooks: the feed menu's rows and a story's labels move where
 * they're handed through, and a reel's rows move among themselves as its adder adds them. The list
 * of options a post's simplified sheet sorts its rows by is handed through last, in finalize, after
 * the patches that add to it.
 *
 * Its Interested switch (#815, InterestedEverywhere.kt) hands the reel menus' follow tests and the
 * post menu's Interested flag to the extension, so with it on these menus offer Interested where
 * Instagram leaves it out. Off to start; when any of them moved, the rest goes in without it.
 */
@Suppress("unused")
val menuItemsPatch = bytecodePatch(
    name = "Three-dot menu items",
    description = "Lets you leave Report, Mute and other items out of the menus behind the three dots on posts, reels " +
        "and stories. Every item shows until you untick it in HushGram settings > Feed. A switch there also adds " +
        "Interested to the menus that leave it out, like reels from accounts you follow. It starts off. " +
        "Meta can see Interested on every post and reel.",
) {
    category("Fixes")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(MENU_ITEMS_STATUS)
        requireStatusMethod(INTERESTED_STATUS)
        lateParts = findMenuItems().onEach { it.write() }
        findInterestedOrWarn()?.let {
            offerInterested(it)
            enableStatus(INTERESTED_STATUS)
        }
        enableStatus(MENU_ITEMS_STATUS)
    }

    finalize {
        val parts = lateParts
        lateParts = emptyList()
        parts.forEach { it.writeLate() }
    }
}
