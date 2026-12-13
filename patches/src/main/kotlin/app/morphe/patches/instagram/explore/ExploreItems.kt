/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.download.exploreMediaBridges
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.util.ControlFlow
import app.morphe.util.reachingWrites
import app.morphe.util.returnEarlyClass
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

/** The extension's bridges to an Explore section's content and items, whose bodies [exploreItemBridges] writes. */
internal const val EXPLORE_MODEL = "$EXTENSION_PACKAGE/explore/ExploreModel;"

/**
 * Keys of an Explore section's content: the posts its grid lays out, and the posts beside a tall
 * reel, which only the content's parser reads with them.
 */
internal const val GRID_ITEMS = "medias"
internal const val TALL_REEL_ITEMS = "one_by_two_items"

/** Keys of an Explore item: its post, and an ad's, which only the item's parser reads with it. */
internal const val ITEM_MEDIA = "media"
internal const val ITEM_AD = "media_or_ad"

/**
 * An Explore section's content and its items as the extension reads them (#985): the content's
 * type, its list of grid items and the Integer naming the item its ad takes the place of, and the
 * item's type and its post.
 */
internal class ExploreItems(
    val content: String,
    val items: FieldReference,
    val adSlot: FieldReference,
    val item: String,
    val media: FieldReference,
)

/**
 * Finds what Hide wide videos in Explore reads to take single wide videos out of a grid section.
 * On 457's 386314341: the content parser LX/087B makes LX/087C and reads [GRID_ITEMS] into its
 * List A0D, each item through the item parser LX/087D, which makes LX/087G and reads [ITEM_MEDIA]
 * into its Media A09. The content's one Integer, A0B, is the item its ad replaces (the grid builder,
 * LX/07M3->A0G, swaps the ad in at that index). Fails when any of it isn't there exactly once.
 *
 * 458's 386421780 reads the content's keys in a static method beside the parser, LX/097J->A00, which
 * is handed the LX/097K the parser made, and stores each list where its loop ends, at the method's
 * foot: [GRID_ITEMS] into A0D, each item through LX/097L, which makes LX/097Y.
 */
internal fun BytecodePatchContext.findExploreItems(): ExploreItems {
    val contentParser = parsersReading(TALL_REEL_ITEMS, GRID_ITEMS, "Ljava/util/List;").let { found ->
        found.singleOrNull()
            ?: refuseItems("expected one parser loading $TALL_REEL_ITEMS and reading $GRID_ITEMS into a List, found ${found.size}")
    }

    // More than one parser reads an ad's post and a post into a Media of a type it makes (two on
    // 386314341). The grid's is the one whose instance the content parser's loop asks for each item.
    val itemParsers = parsersReading(ITEM_AD, ITEM_MEDIA, MEDIA)
    if (itemParsers.isEmpty()) refuseItems("no parser loads $ITEM_AD and reads $ITEM_MEDIA into a $MEDIA")
    val asked = (contentParser.keyAt until contentParser.keyEnd).mapNotNullTo(HashSet()) { at ->
        val instruction = contentParser.code[at]
        if (instruction.opcode != Opcode.SGET_OBJECT) return@mapNotNullTo null
        ((instruction as ReferenceInstruction).reference as FieldReference).definingClass
    }
    val itemParser = itemParsers.filter { it.method.definingClass in asked }.let { readers ->
        readers.singleOrNull() ?: refuseItems(
            "${contentParser.method.definingClass} reads its $GRID_ITEMS through ${readers.size} of the item parsers " +
                itemParsers.joinToString { it.method.definingClass } + ", expected one",
        )
    }
    val items = contentParser.field
    val content = items.definingClass
    val media = itemParser.field
    val item = media.definingClass

    val integers = classDefBy(content).fields.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == "Ljava/lang/Integer;"
    }
    val adSlot = integers.singleOrNull() ?: refuseItems("$content has ${integers.size} Integer fields, expected one, its ad's place")

    for (field in listOf(items, adSlot, media)) {
        if (!AccessFlags.PUBLIC.isSet(accessFlagsOf(field))) refuseItems("${field.definingClass}->${field.name} isn't public")
    }
    if (AccessFlags.FINAL.isSet(adSlot.accessFlags)) refuseItems("$content->${adSlot.name}, its ad's place, is final")
    for (type in listOf(content, item)) {
        if (!AccessFlags.PUBLIC.isSet(classDefBy(type).accessFlags)) refuseItems("$type isn't public")
    }
    return ExploreItems(content, items, adSlot, item, media)
}

/**
 * A parser method, where it loads its key, where the code reading that key's value ends (its field
 * write, or the next key when the write sits elsewhere), and the field the value goes into.
 */
private class ParsedKey(val method: Method, val code: List<Instruction>, val keyAt: Int, val keyEnd: Int, val field: FieldReference)

/**
 * Each parser method loading both [only] and [key] that writes [key]'s value into a [fieldType]
 * field of a type it makes: the first such field write after the key, before the next key is
 * loaded, or the one such write that code branches out to with a value made there. A method
 * loading the keys without making what it writes into, as a model's writer would, isn't a parser.
 */
private fun BytecodePatchContext.parsersReading(only: String, key: String, fieldType: String): List<ParsedKey> =
    classesLoadingString(only).flatMap { classDef ->
        classDef.methods.filter { loadsString(it, only) && loadsString(it, key) }.map { classDef to it }
    }.mapNotNull { (owner, method) ->
        val code = method.implementation?.instructions?.toList() ?: return@mapNotNull null
        val at = code.indices.firstOrNull { stringLoadedAt(code, it) == key } ?: return@mapNotNull null
        val next = code.indices.firstOrNull { it > at && stringLoadedAt(code, it) != null } ?: code.size
        val own = at + 1 until next
        fun writes(index: Int) = code[index].opcode == Opcode.IPUT_OBJECT &&
            ((code[index] as ReferenceInstruction).reference as FieldReference).type == fieldType
        val write = own.firstOrNull(::writes) ?: writeBranchedTo(method, code, own, ::writes) ?: return@mapNotNull null
        val field = (code[write] as ReferenceInstruction).reference as FieldReference
        if (makes(owner, method, code, field.definingClass)) ParsedKey(method, code, at, minOf(write, next), field) else null
    }

/**
 * The one field write that the key's code in [own] branches out to and that stores a value made in
 * [own]. 458's content reader builds a key's list in a loop and stores it where the loop ends,
 * after every other key's code.
 */
private fun writeBranchedTo(method: Method, code: List<Instruction>, own: IntRange, writes: (Int) -> Boolean): Int? {
    val flow = ControlFlow.of(method)
    val landings = own.filter {
        code[it] is OffsetInstruction && code[it].opcode !in setOf(Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH, Opcode.FILL_ARRAY_DATA)
    }.mapNotNull { flow.normal[it].firstOrNull() }.filter { it !in own && it < code.size && writes(it) }.distinct()
    return landings.singleOrNull()?.takeIf { write ->
        val made = reachingWrites(method, code, (code[write] as TwoRegisterInstruction).registerA, write)
        made.isNotEmpty() && made.all { it in own }
    }
}

/**
 * Whether [method] makes a [type] itself, or is a static method of [owner] filling a [type] that
 * another of [owner]'s methods makes and hands it.
 */
private fun makes(owner: ClassDef, method: Method, code: List<Instruction>, type: String): Boolean {
    fun news(body: List<Instruction>) = body.any {
        it.opcode == Opcode.NEW_INSTANCE && ((it as ReferenceInstruction).reference as TypeReference).type == type
    }
    if (news(code)) return true
    val parameters = method.parameterTypes.map(Any::toString)
    if (!AccessFlags.STATIC.isSet(method.accessFlags) || type !in parameters) return false
    return owner.methods.any { parser ->
        val body = parser.implementation?.instructions?.toList().orEmpty()
        news(body) && body.any { call ->
            val called = (call as? ReferenceInstruction)?.reference as? MethodReference
            (call.opcode == Opcode.INVOKE_STATIC || call.opcode == Opcode.INVOKE_STATIC_RANGE) && called != null &&
                called.definingClass == method.definingClass && called.name == method.name &&
                called.returnType == method.returnType && called.parameterTypes.map(Any::toString) == parameters
        }
    }
}

private fun BytecodePatchContext.accessFlagsOf(field: FieldReference): Int =
    classDefBy(field.definingClass).fields.single { it.name == field.name && it.type == field.type }.accessFlags

/**
 * Finds the bridges' stubs and Media's getters, and answers the step that writes the bodies, or null
 * after the patch log says why when this build can't be read. The grid's sections then still go
 * whole, and its single posts stay.
 */
internal fun BytecodePatchContext.exploreItemBridges(patch: String): (() -> Unit)? = try {
    val found = findExploreItems()
    val media = exploreMediaBridges(patch)
    val stubs = mutableClassDefBy(EXPLORE_MODEL).methods
    fun stub(name: String, vararg parameters: String) = stubs.singleOrNull {
        it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(Any::toString) == parameters.toList()
    } ?: refuseItems("$EXPLORE_MODEL has no static $name")
    fun ref(field: FieldReference) = "${field.definingClass}->${field.name}:${field.type}"
    val contentType = stub("contentType")
    val items = stub("items", "Ljava/lang/Object;")
    val adSlot = stub("adSlot", "Ljava/lang/Object;")
    val setAdSlot = stub("setAdSlot", "Ljava/lang/Object;", "Ljava/lang/Integer;")
    val itemMedia = stub("media", "Ljava/lang/Object;")
    val write: () -> Unit = {
        contentType.returnEarlyClass(found.content)
        items.addInstructions(0, "check-cast p0, ${found.content}\niget-object p0, p0, ${ref(found.items)}\nreturn-object p0")
        adSlot.addInstructions(0, "check-cast p0, ${found.content}\niget-object p0, p0, ${ref(found.adSlot)}\nreturn-object p0")
        setAdSlot.addInstructions(0, "check-cast p0, ${found.content}\niput-object p1, p0, ${ref(found.adSlot)}\nreturn-void")
        itemMedia.addInstructions(0, "check-cast p0, ${found.item}\niget-object p0, p0, ${ref(found.media)}\nreturn-object p0")
        media()
    }
    write
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. Hide wide videos in Explore goes in taking out whole wide sections only.")
    null
}

private fun refuseItems(detail: String): Nothing = throw PatchException("Hide the Explore grid: $detail")
