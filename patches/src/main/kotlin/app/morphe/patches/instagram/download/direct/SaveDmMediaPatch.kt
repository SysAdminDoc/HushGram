/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 *
 * The patch is jizzy002's, from PR #1040:
 * https://github.com/SysAdminDoc/HushGram/pull/1040
 */
package app.morphe.patches.instagram.download.direct

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.direct.keep.MEDIA_ITEM_KEY
import app.morphe.patches.instagram.direct.keep.VISUAL_MEDIA_KEY
import app.morphe.patches.instagram.direct.keep.findMessageParser
import app.morphe.patches.instagram.direct.keep.findViewModeStore
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation

internal const val DM_MEDIA_PATCH = "Save chat photos and videos"
internal const val DM_MEDIA_SAVE = "$EXTENSION_PACKAGE/download/DmMediaSave;"
internal const val OFFER_DM_MEDIA = "$DM_MEDIA_SAVE->offer(ILjava/lang/Object;)Z"

private const val PLAIN_MEDIA_KEY = "media"
private const val OBJECT = "Ljava/lang/Object;"

/**
 * Save in a chat photo or video's long-press menu, handing the save to Instagram's own
 * DirectThreadMediaSaver. Only a message holding a plain photo or video gets it, never one holding
 * visual media, the kind sent to be viewed once or replayed. The saver's entry asks the extension
 * first, which saves a plain photo or video itself when a folder was picked for chat photos or chat
 * videos (#1264). Included in the default selection with its switch off.
 */
@Suppress("unused")
val saveDmMediaPatch = bytecodePatch(
    name = "Save chat photos and videos",
    description = "Adds Save to the menu you get when you hold a photo or video in a chat. One sent to be " +
        "viewed once or replayed never gets it. Starts off. Turn it on in HushGram settings > Downloads.",
    default = true,
) {
    category("Downloads")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())
    execute {
        requireStatusMethod("dmMediaSave")
        val found = findDmMediaReads()
        val saver = findDirectSaver(found.messageClass)
        hookDirectSaveMenu()
        applyDirectSaver(saver)
        applyDmMediaReads(found)
        enableStatus("dmMediaSave")
    }
}

internal class DmMediaReads(
    val messageClass: String,
    val visualMediaClass: String,
    val plainMedia: FieldReference,
    val visual: FieldReference,
    val item: FieldReference,
)

private fun refuse(why: String): Nothing = throw PatchException("$DM_MEDIA_PATCH: $why")

/**
 * Finds the extension's stubs and the fields read from Instagram's direct message before changing
 * anything. The visual media class is the one whose view mode Keep in chat's parser stores; the
 * message's visual media and item fields have to hold it.
 */
internal fun BytecodePatchContext.findDmMediaReads(): DmMediaReads {
    stubs()
    val (messageClass, _) = findSaveFlag()
    val (mediaParse, viewModeStore) = findViewModeStore()
    val viewMode = (mediaParse.implementation!!.instructions.toList()[viewModeStore] as ReferenceInstruction).reference as FieldReference
    val visualMediaClass = viewMode.definingClass

    val parse = findMessageParser()
    val code = parse.implementation!!.instructions.toList()
    fun keyAt(key: String): Int = code.indices.filter { stringLoadedAt(code, it) == key }.singleOrNull()
        ?: refuse("the message parser doesn't load \"$key\" once")
    fun storeAfter(key: String): Int = (keyAt(key) + 1 until code.size).firstOrNull { code[it].opcode == Opcode.IPUT_OBJECT }
        ?: refuse("the message parser has no object store after \"$key\"")
    fun field(at: Int) = (code[at] as ReferenceInstruction).reference as FieldReference

    val plainMedia = field(storeAfter(PLAIN_MEDIA_KEY))
    val visual = field(storeAfter(VISUAL_MEDIA_KEY))
    val item = field(storeAfter(MEDIA_ITEM_KEY))

    if (plainMedia.type != MEDIA) refuse("the message's $PLAIN_MEDIA_KEY isn't $MEDIA")
    if (visual.type != visualMediaClass) refuse("the message's $VISUAL_MEDIA_KEY isn't $visualMediaClass")
    if (item.type != visualMediaClass) refuse("the message's $MEDIA_ITEM_KEY isn't $visualMediaClass")
    if (visual == item) refuse("$VISUAL_MEDIA_KEY and $MEDIA_ITEM_KEY go into one field")

    val messageAncestors = generateSequence(messageClass) { classDefByOrNull(it)?.superclass }.toList()
    for (owner in listOf(plainMedia.definingClass, visual.definingClass, item.definingClass)) {
        if (owner !in messageAncestors) refuse("a message field is in $owner, which the message $messageClass isn't")
    }

    return DmMediaReads(messageClass, visualMediaClass, plainMedia, visual, item)
}

internal fun BytecodePatchContext.applyDmMediaReads(found: DmMediaReads) {
    replace(
        "hasPlainMedia",
        listOf(OBJECT),
        "Z",
        2,
        """
            const/4 v0, 0x0
            if-eqz p0, :none
            instance-of v1, p0, ${found.messageClass}
            if-eqz v1, :none
            check-cast p0, ${found.messageClass}
            iget-object v1, p0, ${found.plainMedia}
            if-eqz v1, :none
            const/4 v0, 0x1
            :none
            return v0
        """,
    )
    replace(
        "visualMedia",
        listOf(OBJECT),
        OBJECT,
        2,
        """
            const/4 v0, 0x0
            if-eqz p0, :none
            instance-of v1, p0, ${found.messageClass}
            if-eqz v1, :none
            check-cast p0, ${found.messageClass}
            iget-object v1, p0, ${found.visual}
            if-eqz v1, :try_item
            return-object v1
            :try_item
            iget-object v0, p0, ${found.item}
            :none
            return-object v0
        """,
    )
    replace(
        "plainMedia",
        listOf(OBJECT),
        OBJECT,
        2,
        """
            const/4 v0, 0x0
            if-eqz p0, :none
            instance-of v1, p0, ${found.messageClass}
            if-eqz v1, :none
            check-cast p0, ${found.messageClass}
            iget-object v0, p0, ${found.plainMedia}
            :none
            return-object v0
        """,
    )
}

private fun BytecodePatchContext.stubs() {
    val extension = classDefByOrNull(DM_MEDIA_SAVE) ?: refuse("the extension has no $DM_MEDIA_SAVE")
    if (extension.methods.none {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == OFFER_DM_MEDIA &&
                AccessFlags.PUBLIC.isSet(it.accessFlags) &&
                AccessFlags.STATIC.isSet(it.accessFlags)
        }
    ) {
        refuse("the extension has no public static $OFFER_DM_MEDIA")
    }
    for ((name, returns) in listOf("hasPlainMedia" to "Z", "visualMedia" to OBJECT, "plainMedia" to OBJECT)) {
        extension.methods.singleOrNull {
            it.name == name && it.parameterTypes.map(Any::toString) == listOf(OBJECT) &&
                it.returnType == returns && AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: refuse("$DM_MEDIA_SAVE has no static $returns $name(Object)")
    }
}

private fun BytecodePatchContext.replace(
    name: String,
    parameters: List<String>,
    returnType: String,
    registers: Int,
    body: String,
) {
    val owner = mutableClassDefBy(DM_MEDIA_SAVE)
    val stub = owner.methods.single {
        it.name == name && it.parameterTypes.map(Any::toString) == parameters && it.returnType == returnType
    }
    val replacement = ImmutableMethod(
        stub.definingClass,
        stub.name,
        stub.parameters,
        stub.returnType,
        stub.accessFlags,
        stub.annotations,
        stub.hiddenApiRestrictions,
        ImmutableMethodImplementation(registers + 1, emptyList(), null, null),
    ).toMutable().apply {
        addInstructionsWithLabels(0, body.trimIndent())
    }
    owner.methods.remove(stub)
    owner.methods.add(replacement)
}
