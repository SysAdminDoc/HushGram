/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.sharelinks

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.handleTargets
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.misc.extension.writeTargetCoverage
import app.morphe.patches.instagram.misc.settings.EXTENSION_ROOT
import app.morphe.patches.instagram.misc.settings.sendToStandIn
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderInstruction
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Sanitize sharing links"

private const val CLEANER = "$EXTENSION_PACKAGE/misc/LinkCleaner;"

internal const val SANITIZE = "$CLEANER->sanitizeShared(Ljava/lang/String;)Ljava/lang/String;"

internal const val BROWSER_LINK = "$CLEANER->browserLink(Ljava/lang/String;)Ljava/lang/String;"

/** What the hook in the ask for a post's link calls, with the post's id (#1178). */
internal const val PERMALINK_ASKED = "$CLEANER->permalinkAsked(Ljava/lang/String;)V"

/** The path of the ask for a post or reel's link, its id put in by String.format. */
internal const val PERMALINK_PATH = "media/%s/permalink/"

private const val REQUEST_TASK = "Lcom/instagram/common/api/base/HttpRequestTaskImpl;"
private const val STRING = "Ljava/lang/String;"
private const val OBJECT_ARRAY = "[Ljava/lang/Object;"

/**
 * A framework call a link leaves Instagram through, and whether it's an instance call, whose
 * stand-in takes the receiver first.
 */
internal data class LinkExit(val definingClass: String, val name: String, val shape: String, val virtual: Boolean) {
    /** The LinkCleaner method of the same name that stands in for this call. */
    val standIn: String
        get() {
            val parameters = shape.substringAfter('(').substringBefore(')')
            val receiver = if (virtual) definingClass else ""
            return "$CLEANER->$name($receiver$parameters)${shape.substringAfter(')')}"
        }

    fun matches(instruction: Instruction): Boolean {
        val expected = if (virtual) {
            instruction.opcode == Opcode.INVOKE_VIRTUAL || instruction.opcode == Opcode.INVOKE_VIRTUAL_RANGE
        } else {
            instruction.opcode == Opcode.INVOKE_STATIC || instruction.opcode == Opcode.INVOKE_STATIC_RANGE
        }
        if (!expected) return false
        val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference ?: return false
        return call.definingClass == definingClass && call.name == name &&
            call.parameterTypes.joinToString("", "(", ")") + call.returnType == shape
    }
}

/**
 * Every copy to the clipboard: most build the clip as plain text and set it, and the share sheet's
 * Copy link sets the link as text through the older android.text call (#667).
 */
internal val CLIPBOARD_EXITS = listOf(
    LinkExit("Landroid/content/ClipboardManager;", "setPrimaryClip", "(Landroid/content/ClipData;)V", virtual = true),
    LinkExit("Landroid/text/ClipboardManager;", "setText", "(Ljava/lang/CharSequence;)V", virtual = true),
    LinkExit("Landroid/content/ClipboardManager;", "setText", "(Ljava/lang/CharSequence;)V", virtual = true),
)

/** Every system share sheet: the shared text rides in the target intent's EXTRA_TEXT. */
internal val SHARE_SHEET_EXITS = listOf(
    LinkExit(
        "Landroid/content/Intent;", "createChooser",
        "(Landroid/content/Intent;Ljava/lang/CharSequence;)Landroid/content/Intent;", virtual = false,
    ),
    LinkExit(
        "Landroid/content/Intent;", "createChooser",
        "(Landroid/content/Intent;Ljava/lang/CharSequence;Landroid/content/IntentSender;)Landroid/content/Intent;",
        virtual = false,
    ),
)

/**
 * Every activity Instagram starts. A share straight to one app, the row of app icons in Instagram's
 * own share sheet among them, is an ACTION_SEND intent with no share sheet in between, and it leaves
 * through here whichever way its text was filled in. The stand-ins clean only ACTION_SEND intents.
 * Instagram's launchers all end in these two; it never starts an activity through Activity's own.
 */
internal val DIRECT_SHARE_EXITS = listOf(
    LinkExit("Landroid/content/Context;", "startActivity", "(Landroid/content/Intent;)V", virtual = true),
    LinkExit(
        "Landroid/content/Context;", "startActivity",
        "(Landroid/content/Intent;Landroid/os/Bundle;)V", virtual = true,
    ),
)

/**
 * The ways a link leaves Instagram. Each one cleaned is a real protection on its own. 454 has no
 * parser of its own for a story's share link any more, so a story's link is cleaned where it leaves.
 */
internal val SHARE_LINK_TARGETS = listOf(
    "permalink parser", "clipboard copies", "share sheets", "direct shares", "in-app browser menu",
)

@Suppress("unused")
val sanitizeSharingLinksPatch = bytecodePatch(
    name = "Sanitize sharing links",
    description = "Removes tracking tags from the links you copy or share, and opens bio links without " +
        "Instagram's click tracker. The link still opens the same post, reel, story or profile. On by default. " +
        "Turn it off in HushGram settings > Ads and privacy.",
    default = true,
) {
    category("Privacy")
    dependsOn(settingsPatch)
    compatibleWith(*AppCompatibilities.instagram())
    dependsOn(instagramExtensionPatch)

    execute {
        requireStatusMethod("sanitizeSharingLinks")

        handleTargets(PATCH, "ways a link leaves Instagram", SHARE_LINK_TARGETS,
            coverage = { writeTargetCoverage("sanitizeSharingLinks", it) }) { target ->
            when (target) {
                "permalink parser" -> cleanPermalink()
                "clipboard copies" -> if (rerouteLinkExits(CLIPBOARD_EXITS) > 0) null
                    else "no code calls ClipboardManager.setPrimaryClip"
                "share sheets" -> if (rerouteLinkExits(SHARE_SHEET_EXITS) > 0) null
                    else "no code calls Intent.createChooser"
                "direct shares" -> if (rerouteLinkExits(DIRECT_SHARE_EXITS) > 0) null
                    else "no code calls Context.startActivity"
                else -> cleanBrowserMenu()
            }
        }

        enableStatus("sanitizeSharingLinks")
    }
}

/**
 * Cleans the link a post or reel's copy-link answer carries, in the one unsafeParseFromJson
 * answering an object that loads both [PERMALINK_FIELD] and [PERMALINK_TYPE]. Redex asks a pool of
 * shared strings for the type name in 450's x86 build (385611439), where the others load it
 * themselves (#95), so both are read through the pools.
 */
internal fun BytecodePatchContext.cleanPermalink(): String? {
    val parsers = parsersLoading(PERMALINK_TYPE, PERMALINK_FIELD)
    sanitizeParsedLink(parsers, PERMALINK_TYPE)?.let { return it }
    rememberPermalinkAsks(parsers.single().definingClass)?.let { why ->
        patchLog.warning("$PATCH: $why. Links Instagram gives as /share/ links keep their share id.")
    }
    return null
}

/**
 * Hands the post's id to [PERMALINK_ASKED] where Instagram asks the server for a post or reel's link
 * (#1178), so the parser's hook can turn a /share/ answer into the post's plain link: in the one
 * static method answering a request task that loads [PERMALINK_PATH] and reads the instance of
 * [parser]'s class, the only asker whose answers that parser reads, right before the id goes into
 * the path's arguments. Answers null when done, or why not, before anything changes.
 */
internal fun BytecodePatchContext.rememberPermalinkAsks(parser: String): String? {
    val askers = classesLoadingString(PERMALINK_PATH).flatMap { it.methods }.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == REQUEST_TASK && loadsString(method, PERMALINK_PATH) &&
            method.implementation?.instructions?.any { instruction ->
                instruction.opcode == Opcode.SGET_OBJECT &&
                    ((instruction as ReferenceInstruction).reference as FieldReference).definingClass == parser
            } == true
    }
    val found = askers.singleOrNull() ?: return "expected one ask for a post's link reading $parser, found ${askers.size}"
    val asker = mutableClassDefBy(found.definingClass).methods.single {
        it.name == found.name && it.returnType == found.returnType &&
            it.parameterTypes.map(Any::toString) == found.parameterTypes.map(Any::toString)
    }
    val (at, id) = permalinkIdAt(asker) ?: return "the ask for a post's link doesn't put a String id in its path's arguments"
    asker.addInstructions(at, "invoke-static/range { v$id .. v$id }, $PERMALINK_ASKED")
    return null
}

/**
 * Where [asker] puts the post's id in the arguments of [PERMALINK_PATH]: the one-object array made
 * right before the path is loaded, handed with the path to the call right after it, filled from a
 * register a String call's answer was just moved into. Answers the array's index and the id's
 * register, or null when the method isn't so or something jumps onto the array.
 */
private fun BytecodePatchContext.permalinkIdAt(asker: Method): Pair<Int, Int>? {
    val code = asker.implementation?.instructions?.toList() ?: return null
    val path = code.indices.singleOrNull { stringLoadedAt(code, it) == PERMALINK_PATH } ?: return null
    val pathRegister = if (code[path].opcode == Opcode.INVOKE_STATIC) {
        (code.getOrNull(path + 1) as? OneRegisterInstruction)?.takeIf { code[path + 1].opcode == Opcode.MOVE_RESULT_OBJECT }?.registerA
    } else {
        (code[path] as OneRegisterInstruction).registerA
    } ?: return null
    val format = (path + 1 until code.size).firstOrNull { (code[it] as? ReferenceInstruction)?.reference is MethodReference } ?: return null
    val arguments = code[format].argumentRegisters()
    val formatCall = (code[format] as ReferenceInstruction).reference as MethodReference
    val types = formatCall.parameterTypes.map(Any::toString)
    if (types.size < 2 || types.takeLast(2) != listOf(STRING, OBJECT_ARRAY) || arguments.size < 2) return null
    val (pathArgument, array) = arguments.takeLast(2)
    if (pathArgument != pathRegister) return null
    val made = (path - 1 downTo 1).firstOrNull { at ->
        code[at].opcode == Opcode.MOVE_RESULT_OBJECT && (code[at] as OneRegisterInstruction).registerA == array
    } ?: return null
    val fill = made - 1
    val filled = code[fill]
    if (filled.opcode != Opcode.FILLED_NEW_ARRAY && filled.opcode != Opcode.FILLED_NEW_ARRAY_RANGE) return null
    if (((filled as ReferenceInstruction).reference as TypeReference).type != OBJECT_ARRAY) return null
    val id = filled.argumentRegisters().singleOrNull() ?: return null
    val written = (fill - 1 downTo 1).firstOrNull { at -> (code[at] as? OneRegisterInstruction)?.registerA == id && code[at].opcode.setsRegister() }
        ?: return null
    val call = (code[written - 1] as? ReferenceInstruction)?.reference as? MethodReference
    if (code[written].opcode != Opcode.MOVE_RESULT_OBJECT || call?.returnType != STRING) return null
    if (fill in asker.jumpTargets()) return null
    return fill to id
}

/**
 * The unsafeParseFromJson methods answering an object that load [typeName] and each of [fields],
 * themselves or from a pool of shared strings, as mutable methods.
 */
private fun BytecodePatchContext.parsersLoading(typeName: String, vararg fields: String): List<MutableMethod> =
    classesLoadingString(typeName).flatMap { it.methods }.filter { method ->
        method.name == "unsafeParseFromJson" && method.returnType == "Ljava/lang/Object;" &&
            loadsString(method, typeName) && fields.all { loadsString(method, it) }
    }.map { parser ->
        mutableClassDefBy(parser.definingClass).methods.single {
            it.name == parser.name && it.returnType == parser.returnType &&
                it.parameterTypes.map(Any::toString) == parser.parameterTypes.map(Any::toString)
        }
    }

/**
 * Cleans the link a share-link parser reads, just before it's stored in the model the parser
 * builds. The model is named by [typeName], loaded right before it's made, and the link is the first
 * String field stored after that. Answers null when done, or why not.
 */
private fun BytecodePatchContext.sanitizeParsedLink(parsers: List<MutableMethod>, typeName: String): String? {
    if (parsers.size != 1) return "expected one parser naming $typeName, found ${parsers.size}"
    val parser = parsers.single()
    val store = linkStore(parser, typeName)
        ?: return "the parser naming $typeName stores no String field after loading its type name"
    val (index, register) = store
    parser.addInstructions(
        index,
        """
            invoke-static/range { v$register .. v$register }, $SANITIZE
            move-result-object v$register
        """,
    )
    return null
}

/**
 * Hands the page address the in-app browser's menu sends for Share and for Copy link to
 * LinkCleaner.browserLink, in the main app's handler for those messages, right before the share puts
 * it in its text and the copy hands it to Instagram's clipboard helper. Each branch reads the address
 * from the message, or logs its failure line and falls back to an empty one, and the two paths meet
 * before that call, so the hook sits on both. Everything is checked before anything changes.
 * Answers null when done, or why not.
 */
internal fun BytecodePatchContext.cleanBrowserMenu(): String? {
    val matches = BrowserMenuHandlerFingerprint.matchAllOrNull().orEmpty()
    if (matches.size != 1) return "expected one handler for the in-app browser's menu, found ${matches.size}"
    val handler = matches.single().method
    val share = handler.browserLinkUse(BROWSER_SHARE_FAILURE) { code, at, register -> putsSharedText(code, at, register) }
        ?: return "the browser menu's Share puts no address in a share's text"
    val copy = handler.browserLinkUse(BROWSER_COPY_FAILURE, ::copiesText)
        ?: return "the browser menu's Copy link hands no address to a clipboard helper"
    if (share.first == copy.first) return "the browser menu's Share and Copy link meet in one call"
    for ((index, register) in listOf(share, copy).sortedByDescending { it.first }) {
        handler.addInstructions(
            index,
            """
                invoke-static/range { v$register .. v$register }, $BROWSER_LINK
                move-result-object v$register
            """,
        )
    }
    return null
}

/**
 * Where the branch logging [failure] hands its address on: the first call after the empty address
 * the branch falls back to that takes that register, with the register, when [takes] says it's the
 * call the address is for. Null when there's no such call, it's another call, something branches
 * straight to it past the hook, or the register is too high to write back.
 */
private fun MutableMethod.browserLinkUse(failure: String, takes: (List<Instruction>, Int, Int) -> Boolean): Pair<Int, Int>? {
    val instructions = implementation!!.instructions
    val logged = instructions.indexOfFirst { it.loadsText(failure) }
    if (logged < 0) return null
    val fallback = (logged + 1 until instructions.size).firstOrNull { instructions[it].loadsText("") } ?: return null
    val register = (instructions[fallback] as OneRegisterInstruction).registerA
    if (register > 255) return null
    val use = (fallback + 1 until instructions.size).firstOrNull { register in instructions[it].argumentRegisters() }
        ?: return null
    if (!takes(instructions, use, register)) return null
    if ((instructions[use] as BuilderInstruction).location.labels.isNotEmpty()) return null
    return use to register
}

/**
 * Whether the call at [index] puts [register] in an intent's EXTRA_TEXT, its key loaded right
 * before, or, as 453 has it, asked of a string pool right before.
 */
private fun BytecodePatchContext.putsSharedText(instructions: List<Instruction>, index: Int, register: Int): Boolean {
    val call = instructions[index]
    val method = (call as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    if (call.opcode != Opcode.INVOKE_VIRTUAL && call.opcode != Opcode.INVOKE_VIRTUAL_RANGE) return false
    if (method.definingClass != "Landroid/content/Intent;" || method.name != "putExtra") return false
    if (method.parameterTypes.map(Any::toString) !in listOf(
            listOf("Ljava/lang/String;", "Ljava/lang/String;"),
            listOf("Ljava/lang/String;", "Ljava/lang/CharSequence;"),
        )
    ) return false
    val (_, key, value) = call.argumentRegisters()
    if (value != register || index == 0) return false
    val before = instructions[index - 1]
    if (before.loadsText("android.intent.extra.TEXT")) return (before as OneRegisterInstruction).registerA == key
    if (before.opcode != Opcode.MOVE_RESULT_OBJECT || (before as OneRegisterInstruction).registerA != key || index < 2) return false
    return stringLoadedAt(instructions, index - 2) == "android.intent.extra.TEXT"
}

/** Whether the call at [index] is a static (Context, String) helper taking [register] as its String. */
private fun copiesText(instructions: List<Instruction>, index: Int, register: Int): Boolean {
    val call = instructions[index]
    val method = (call as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    if (call.opcode != Opcode.INVOKE_STATIC && call.opcode != Opcode.INVOKE_STATIC_RANGE) return false
    if (method.parameterTypes.map(Any::toString) != listOf("Landroid/content/Context;", "Ljava/lang/String;")) return false
    return call.argumentRegisters()[1] == register
}

private fun Instruction.loadsText(text: String): Boolean =
    (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) &&
        ((this as ReferenceInstruction).reference as StringReference).string == text

/** The registers an invoke hands over, in order. */
private fun Instruction.argumentRegisters(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}

/**
 * The index and source register of the first `iput-object` of a String after [typeName] is loaded,
 * by the parser itself or from a pool of shared strings.
 */
internal fun BytecodePatchContext.linkStore(method: Method, typeName: String): Pair<Int, Int>? {
    val instructions = method.implementation?.instructions?.toList() ?: return null
    val load = instructions.indices.firstOrNull { stringLoadedAt(instructions, it) == typeName } ?: return null
    for (index in load + 1 until instructions.size) {
        val instruction = instructions[index]
        if (instruction.opcode != Opcode.IPUT_OBJECT) continue
        val field = (instruction as ReferenceInstruction).reference as FieldReference
        if (field.type == "Ljava/lang/String;") return index to (instruction as TwoRegisterInstruction).registerA
    }
    return null
}

/**
 * Sends each call to one of [exits] in Instagram's own code to its LinkCleaner stand-in, which
 * cleans the text and makes the real call. Answers how many calls it sent.
 */
internal fun BytecodePatchContext.rerouteLinkExits(exits: List<LinkExit>): Int {
    val owners = mutableListOf<String>()
    val calling = exits.flatMapTo(HashSet()) { exit -> classesCalling(exit.definingClass, exit.name).map { it.type } }
    classDefForEach { classDef ->
        if (classDef.type !in calling || classDef.type.startsWith(EXTENSION_ROOT)) return@classDefForEach
        if (classDef.methods.any { method -> method.readOnly().exitSites(exits).isNotEmpty() }) owners += classDef.type
    }
    return owners.sumOf { type ->
        mutableClassDefBy(type).methods.sumOf { method -> method.rerouteExits(exits) }
    }
}

private fun MutableMethod.rerouteExits(exits: List<LinkExit>): Int {
    val sites = readOnly().exitSites(exits)
    sites.asReversed().forEach { (index, exit) -> sendToStandIn(index, exit.standIn) }
    return sites.size
}

private fun Method.exitSites(exits: List<LinkExit>): List<Pair<Int, LinkExit>> =
    implementation?.instructions?.withIndex()?.mapNotNull { (index, instruction) ->
        exits.firstOrNull { it.matches(instruction) }?.let { index to it }
    }.orEmpty()
