/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Clean up Reels"

/** The author's profile photo on a reel, a component of its own whose render loads this name. */
internal const val AUTHOR_PHOTO_RENDER = "clips_author_info_profile_pic_component"

private const val ARRAY_LIST = "Ljava/util/ArrayList;"

/** The adds a row's list of parts may be called through once Redex has had it: the list's own or a parent's. */
private val ADDS = setOf(ARRAY_LIST, "Ljava/util/AbstractList;", "Ljava/util/AbstractCollection;", "Ljava/util/List;", "Ljava/util/Collection;")

/**
 * Where the author-info component's render [render] adds the author's photo to its row (#927): the
 * add at instruction [add] hands the list in v[list] the photo in v[photo], a new [photoType].
 */
internal class AuthorPhotoAdd(val render: Method, val add: Int, val list: Int, val photo: Int, val photoType: String)

/**
 * Finds the photo's add before anything changes. The author-info component's render is the one
 * method of a render's shape (an instance method taking one scope and answering a component) loading
 * [AUTHOR_INFO]; the photo's renders are the ones of the same shape loading [AUTHOR_PHOTO_RENDER].
 * The photo is the one component the render makes whose own render makes one of those, and it goes
 * into the row once: one add of an object the render made as that component, to a new ArrayList. The
 * row's list and the photo have to be in registers a plain call can name, and nothing may jump to
 * just after the add, where the hook goes.
 */
internal fun findAuthorPhoto(): AuthorPhotoAdd {
    fun loading(value: String): List<Method> =
        classesLoadingString(value).flatMap { classDef -> classDef.methods.filter { loadsString(it, value) } }
    fun Method.isRenderShaped() = !AccessFlags.STATIC.isSet(accessFlags) && implementation != null &&
        parameterTypes.size == 1 && parameterTypes.single().toString().let { it.startsWith("L") && it != OBJECT } &&
        returnType.startsWith("L") && returnType != OBJECT
    fun Method.shape() = parameterTypes.single().toString() to returnType

    val authors = loading(AUTHOR_INFO).filter { it.isRenderShaped() }
    val render = authors.singleOrNull() ?: throw PatchException(
        "$PATCH: expected one render loading \"$AUTHOR_INFO\" for the author's photo, found ${authors.size}: ${authors.map { it.at() }}",
    )
    val what = "$PATCH: the author's photo in ${render.at()}"
    val photoRenders = loading(AUTHOR_PHOTO_RENDER).filter { it.isRenderShaped() && it.shape() == render.shape() }
    if (photoRenders.isEmpty()) throw PatchException("$what: no render of its shape loads \"$AUTHOR_PHOTO_RENDER\"")
    val photoClasses = photoRenders.map { it.definingClass }.toSet()
    val made = render.instructionList().filter { it.opcode == Opcode.NEW_INSTANCE }.map { it.typeMade() }.distinct()
    val photos = made.filter { type ->
        type !in photoClasses && classDefByOrNull(type)?.methods?.any { method ->
            method.isRenderShaped() && method.shape() == render.shape() &&
                method.instructionList().any { it.opcode == Opcode.NEW_INSTANCE && it.typeMade() in photoClasses }
        } == true
    }
    val photoType = photos.singleOrNull() ?: throw PatchException(
        "$what: expected one component it makes whose render makes the photo's (${photoClasses.sorted()}), found ${photos.size}: $photos",
    )
    val (add, list, photo) = photoAddIn(render, photoType, what)
    return AuthorPhotoAdd(render, add, list, photo, photoType)
}

/**
 * Puts [LEAVE_OUT_AUTHOR_PHOTO] right after the photo's add, with the row's list and the photo. The
 * add is looked for again in the method as it is now, so a part's guard put first in the render
 * since [findAuthorPhoto] moves nothing out of place, and it has to be the same add.
 */
internal fun leaveOutAuthorPhoto(found: AuthorPhotoAdd) {
    val method = mutableClassDefBy(found.render.definingClass).methods.single {
        it.name == found.render.name && it.parameterTypes.map(Any::toString) == found.render.parameterTypes.map(Any::toString) &&
            it.returnType == found.render.returnType
    }
    val what = "$PATCH: the author's photo in ${found.render.at()}"
    val (add, list, photo) = photoAddIn(method, found.photoType, what)
    if (list != found.list || photo != found.photo) {
        throw PatchException("$what: the photo's add has moved to v$list and v$photo since it was found in v${found.list} and v${found.photo}")
    }
    method.addInstructions(add + 1, "invoke-static { v$list, v$photo }, $LEAVE_OUT_AUTHOR_PHOTO")
}

/**
 * The one add in [render] of a new [photoType] to a new ArrayList, as its index and the list's and
 * the photo's registers. Each register is followed back through the moves before the add to what put
 * it there; the add answers nothing anyone keeps, and nothing jumps to just after it.
 */
private fun photoAddIn(render: Method, photoType: String, what: String): Triple<Int, Int, Int> {
    val code = render.instructionList()
    val adds = code.indices.mapNotNull { at ->
        val call = code[at]
        val called = (call as? ReferenceInstruction)?.reference as? MethodReference ?: return@mapNotNull null
        if ((call.opcode != Opcode.INVOKE_VIRTUAL && call.opcode != Opcode.INVOKE_INTERFACE) || called.name != "add" ||
            called.definingClass !in ADDS || called.parameterTypes.map(Any::toString) != listOf(OBJECT) || called.returnType != "Z"
        ) return@mapNotNull null
        val registers = (call as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD) }
        if (code.madeAt(at, registers[1]) != photoType) return@mapNotNull null
        Triple(at, registers[0], registers[1])
    }
    val (add, list, photo) = adds.singleOrNull() ?: throw PatchException("$what: expected one add of a new $photoType, found ${adds.size}")
    if (code.madeAt(add, list) != ARRAY_LIST) throw PatchException("$what: the photo is added to something other than a new ArrayList")
    if (list > 15 || photo > 15) throw PatchException("$what: the row's list v$list or the photo v$photo is past v15")
    if (code.getOrNull(add + 1)?.opcode == Opcode.MOVE_RESULT) throw PatchException("$what: the photo's add answers something that's kept")
    if (add + 1 >= code.size || add + 1 in render.jumpTargets()) {
        throw PatchException("$what: something jumps to just after the photo's add, so the hook would be skipped")
    }
    return Triple(add, list, photo)
}

/**
 * The type of the new-instance that left its object in v[register] at instruction [at], followed
 * back through the moves and the lines before [at] in order, or null when something else wrote it last.
 */
private fun List<Instruction>.madeAt(at: Int, register: Int): String? {
    var wanted = register
    for (index in at - 1 downTo 0) {
        val instruction = this[index]
        if (!instruction.opcode.setsRegister()) continue
        val written = (instruction as? OneRegisterInstruction)?.registerA ?: continue
        val wide = instruction.opcode.setsWideRegister()
        if (written != wanted && !(wide && written + 1 == wanted)) continue
        when (instruction.opcode) {
            Opcode.NEW_INSTANCE -> return instruction.typeMade()
            Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16 -> wanted = (instruction as TwoRegisterInstruction).registerB
            else -> return null
        }
    }
    return null
}

private const val OBJECT = "Ljava/lang/Object;"

private fun Instruction.typeMade(): String = ((this as ReferenceInstruction).reference as TypeReference).type

private fun Method.instructionList(): List<Instruction> = readOnly().implementation?.instructions?.toList() ?: emptyList()

private fun Method.at() = "$definingClass->$name"
