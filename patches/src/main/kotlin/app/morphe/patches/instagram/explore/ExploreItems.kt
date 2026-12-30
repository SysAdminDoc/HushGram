/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.download.exploreMediaBridges
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.util.returnEarlyClass
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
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
 * The content parser makes the content and reads [GRID_ITEMS] into its List, each item through the
 * item parser, which makes the item and reads [ITEM_MEDIA] into its Media. The content's one Integer
 * is the item its ad replaces (the grid builder swaps the ad in at that index). Fails when any of it
 * isn't there exactly once.
 *
 * Every 460 build's content parser reads the keys in its unsafeParseFromJson itself: on 386614099
 * LX/0A7E makes LX/0A7G and stores [GRID_ITEMS] into A0D before it loads the next key, each item
 * through LX/0A7H, which makes LX/0A84.
 */
internal fun findExploreItems(): ExploreItems {
    val contentParser = parsersReading(TALL_REEL_ITEMS, GRID_ITEMS, "Ljava/util/List;").let { found ->
        found.singleOrNull()
            ?: refuseItems("expected one parser loading $TALL_REEL_ITEMS and reading $GRID_ITEMS into a List, found ${found.size}")
    }

    // More than one parser reads an ad's post and a post into a Media of a type it makes (LX/0Dl0 and
    // LX/0nAw on 386614098). The grid's is the one whose instance the content parser's loop asks for each item.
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
 * write), and the field the value goes into.
 */
private class ParsedKey(val method: Method, val code: List<Instruction>, val keyAt: Int, val keyEnd: Int, val field: FieldReference)

/**
 * Each parser method loading both [only] and [key] that writes [key]'s value into a [fieldType]
 * field of a type it makes: the first such field write after the key, before the next key is
 * loaded. A method loading the keys without making what it writes into, as a model's writer
 * would, isn't a parser.
 */
private fun parsersReading(only: String, key: String, fieldType: String): List<ParsedKey> =
    classesLoadingString(only).flatMap { classDef ->
        classDef.methods.filter { loadsString(it, only) && loadsString(it, key) }
    }.mapNotNull { method ->
        val code = method.implementation?.instructions?.toList() ?: return@mapNotNull null
        val at = code.indices.firstOrNull { stringLoadedAt(code, it) == key } ?: return@mapNotNull null
        val next = code.indices.firstOrNull { it > at && stringLoadedAt(code, it) != null } ?: code.size
        val write = (at + 1 until next).firstOrNull { index ->
            code[index].opcode == Opcode.IPUT_OBJECT && ((code[index] as ReferenceInstruction).reference as FieldReference).type == fieldType
        } ?: return@mapNotNull null
        val field = (code[write] as ReferenceInstruction).reference as FieldReference
        val makes = code.any { it.opcode == Opcode.NEW_INSTANCE && ((it as ReferenceInstruction).reference as TypeReference).type == field.definingClass }
        if (makes) ParsedKey(method, code, at, write, field) else null
    }

private fun accessFlagsOf(field: FieldReference): Int =
    classDefBy(field.definingClass).fields.single { it.name == field.name && it.type == field.type }.accessFlags

/**
 * Finds the bridges' stubs and Media's getters, and answers the step that writes the bodies, or null
 * after the patch log says why when this build can't be read. The grid's sections then still go
 * whole, and its single posts stay.
 */
internal fun exploreItemBridges(patch: String): (() -> Unit)? = try {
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
    patchLog.info("${unknown.message}. Hide wide videos in Explore goes in taking out whole wide sections only.")
    null
}

private fun refuseItems(detail: String): Nothing = throw PatchException("Hide the Explore grid: $detail")
