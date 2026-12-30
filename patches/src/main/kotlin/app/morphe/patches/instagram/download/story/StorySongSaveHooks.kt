/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download.story

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.download.stickerMusicBridges
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.originalName
import app.morphe.patches.instagram.misc.extension.parameterRegister
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val STORY_SONG_PATCH = "Download any story"

/** The extension's side of Save stories with their song (#1112). */
internal const val STORY_SONG_SAVE = "$EXTENSION_PACKAGE/download/StorySongSave;"
internal const val SONG_SAVING = "$STORY_SONG_SAVE->saving(Ljava/lang/Object;)V"
internal const val SONG_SAVED = "$STORY_SONG_SAVE->saved(Ljava/lang/String;)V"

/** The story editor's photo screen, by the name Redex keeps in it, and a string it loads. */
internal const val PHOTO_EDITOR_NAME = "PhotoViewController"
internal const val PHOTO_EDITOR_STRING = "PhotoViewController#getMediaScreenshot_mediaScreen_is_null"

/** What the editor's send to a chat loads when the story's overlay fails. Its gallery save doesn't. */
internal const val EDITOR_SEND_STRING = "required_photo_overlay_failed"

private const val BITMAP_TYPE = "Landroid/graphics/Bitmap;"
private const val SAVED_PATH = "Ljava/lang/String;"

/**
 * The editor's composition of a story, the one class holding the photo's crop, its place on the canvas and its
 * filter, each by a type Instagram keeps the name of. Its stickers, a music sticker among them, hang off it.
 */
private val COMPOSITION_FIELDS = setOf(
    "Lcom/instagram/creation/base/cropinfo/CropInfo;",
    "Lcom/instagram/creation/capture/quickcapture/freetransform/transformmatrix/TransformMatrixConfig;",
    "Lcom/instagram/filterkit/filtergroup/model/intf/FilterGroupModel;",
)

/**
 * Where Save stories with their song goes: the editor's [save], which renders the story for a save or a send,
 * the index of its [composition] parameter, and the gallery save's [saved] callback, `onSuccess(String)`.
 */
internal class StorySongSites(val save: Method, val composition: Int, val saved: Method)

/**
 * Finds what Save stories with their song needs (#1112), before anything changes:
 * - the story editor's photo screen, the class Redex left the name [PHOTO_EDITOR_NAME] in that loads
 *   [PHOTO_EDITOR_STRING] (LX/042P on 386614099);
 * - its one instance method taking the story's Bitmap first and the composition after it, which renders the
 *   story for a save or a send (042P.A07, the composition its p2 and the callback the parameter after it), with
 *   nothing jumping to its first instruction;
 * - the one method calling it that doesn't load [EDITOR_SEND_STRING], the gallery save (042P.A08; the send,
 *   042P.A09, loads it), and the one class it creates that implements the callback, whose `onSuccess(String)`
 *   gets the saved file's path (LX/0NNq), again with nothing jumping to its first instruction.
 */
internal fun findStorySongSites(): StorySongSites {
    fun refuse(why: String): Nothing = throw PatchException("$STORY_SONG_PATCH: $why")
    val editors = classesLoadingString(PHOTO_EDITOR_STRING).filter { it.originalName() == PHOTO_EDITOR_NAME }
    val editor = editors.singleOrNull() ?: refuse("expected one $PHOTO_EDITOR_NAME loading its screenshot string, found ${editors.size}")

    fun isComposition(type: String): Boolean {
        val fields = classDefByOrNull(type)?.fields ?: return false
        return fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.map { it.type }.containsAll(COMPOSITION_FIELDS)
    }
    val saves = editor.methods.filter { method ->
        val parameters = method.parameterTypes.map(Any::toString)
        method.returnType == "V" && method.implementation != null && !AccessFlags.STATIC.isSet(method.accessFlags) &&
            parameters.firstOrNull() == BITMAP_TYPE && parameters.drop(1).any(::isComposition)
    }
    val save = saves.singleOrNull() ?: refuse("expected one render of the story in ${editor.type} taking its Bitmap and composition, found ${saves.size}")
    val parameters = save.parameterTypes.map(Any::toString)
    val composition = parameters.indexOfFirst(::isComposition)
    val callback = parameters.getOrNull(composition + 1) ?: refuse("${editor.type}->${save.name} takes nothing after the composition")
    if (0 in save.jumpTargets()) refuse("something in ${editor.type}->${save.name} jumps to its first instruction")

    val callers = editor.methods.filter { method -> method.implementation?.instructions?.any { it.calls(save) } == true }
    val gallery = callers.filterNot { loadsString(it, EDITOR_SEND_STRING) }
    val saver = gallery.singleOrNull()
        ?: refuse("expected one gallery save calling ${editor.type}->${save.name}, found ${gallery.size} of ${callers.size} callers")
    val created = saver.implementation!!.instructions.filter { it.opcode == Opcode.NEW_INSTANCE }
        .map { ((it as ReferenceInstruction).reference as TypeReference).type }.distinct()
    val callbacks = created.mapNotNull { classDefByOrNull(it) }.filter { callback in it.interfaces }
    val callbackClass = callbacks.singleOrNull()
        ?: refuse("expected one $callback the gallery save ${editor.type}->${saver.name} creates, found ${callbacks.size}")
    val successes = callbackClass.methods.filter {
        it.name == "onSuccess" && it.returnType == "V" && it.implementation != null &&
            it.parameterTypes.map(Any::toString) == listOf(SAVED_PATH)
    }
    val saved = successes.singleOrNull() ?: refuse("${callbackClass.type} has no onSuccess(String) of its own")
    if (0 in saved.jumpTargets()) refuse("something in ${callbackClass.type}->onSuccess jumps to its first instruction")
    return StorySongSites(save, composition, saved)
}

/**
 * The step that puts Save stories with their song in, or null with a note when the editor or its music sticker's
 * bridges can't be told, so the rest of Download any story still goes in without that switch.
 */
internal fun findStorySongSave(): (() -> Unit)? {
    return try {
        val sites = findStorySongSites()
        val writeBridges = stickerMusicBridges(STORY_SONG_PATCH)
        val write: () -> Unit = {
            writeBridges()
            saveStoriesWithTheirSong(sites)
            enableStatus("storySongSave")
        }
        write
    } catch (refusal: PatchException) {
        patchLog.info("${refusal.message}. $STORY_SONG_PATCH goes in without Save stories with their song.")
        null
    }
}

/**
 * First thing in the editor's render, hands the composition to [SONG_SAVING], which reads a music sticker's song
 * before the body can reuse the register; and first thing in the gallery save's onSuccess, hands the saved file's
 * path to [SONG_SAVED]. The send's callback isn't touched, so only a gallery save ends with the song.
 */
internal fun saveStoriesWithTheirSong(sites: StorySongSites) {
    val save = sites.save.mutable()
    // The range form, since the render has far more than sixteen registers.
    val composition = save.parameterRegister(sites.composition)
    save.addInstructions(0, "invoke-static/range { $composition .. $composition }, $SONG_SAVING")
    val saved = sites.saved.mutable()
    val path = saved.parameterRegister(0)
    saved.addInstructions(0, "invoke-static/range { $path .. $path }, $SONG_SAVED")
}

private fun com.android.tools.smali.dexlib2.iface.instruction.Instruction.calls(method: Method): Boolean {
    val reference = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    return reference.definingClass == method.definingClass && reference.name == method.name &&
        reference.returnType == method.returnType &&
        reference.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
}

private fun Method.mutable(): MutableMethod = mutableClassDefBy(definingClass).methods.single {
    it.name == name && it.returnType == returnType && it.parameterTypes.map(Any::toString) == parameterTypes.map(Any::toString)
}
