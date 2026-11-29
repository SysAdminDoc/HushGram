/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.commentphotoback

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val COMMENT_PHOTO_BACK_STATUS = "commentPhotoBack"

private const val PATCH = "Back closes the comment photo"

internal const val PHOTO_BACK = "$EXTENSION_PACKAGE/comment/CommentPhotoBack;"
internal const val PHOTO_OPENED = "$PHOTO_BACK->opened(Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val PHOTO_OVER = "$PHOTO_BACK->photoOver(Ljava/lang/Object;)Ljava/lang/Object;"

/** Instagram's base activity. The build keeps its name, and its Back asks the bottom sheets first. */
internal const val IG_ACTIVITY = "Lcom/instagram/base/activity/IgFragmentActivity;"

/** The trace title the base activity's Back handling gives itself, which tells that method from the rest. */
internal const val BACK_TRACE = "IgFragmentActivity.onBackPressed"

/** AndroidX's activity, whose back dispatcher the photo viewer registers its close with. */
internal const val COMPONENT_ACTIVITY = "Landroidx/activity/ComponentActivity;"

/**
 * The comment screen's handler for what its view model asks of the screen, a comment's photo
 * opening among them. Kotlin's name for the coroutine stays in the build.
 */
internal const val EFFECT_HANDLER =
    "Lcom/instagram/comments/mvvm/view/fragment/CommentViewUiEffectHandler\$handleCommentUiEffects\$1;"

private const val ACTIVITY = "Landroid/app/Activity;"
private const val IMAGE_URL = "Lcom/instagram/common/typedurl/ImageUrl;"

/**
 * Where the patch goes: the photo viewer's [viewer] class, its open method [open], the field
 * [callback] it keeps its registered close in, and its static [close]. In [open], the call at
 * [getter] asks the activity in [activityRegister] for its back dispatcher, right after the viewer
 * in [viewerRegister] stored the close. [sheetsField] is the base activity's bottom sheet
 * controller, and [sheetsBack] that controller's Back, which the base activity asks first.
 */
internal class PhotoBackSite(
    val viewer: String,
    val open: MethodReference,
    val callback: FieldReference,
    val close: MethodReference,
    val getter: Int,
    val viewerRegister: Int,
    val activityRegister: Int,
    val sheetsField: FieldReference,
    val sheetsBack: MethodReference,
)

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * The comment photo viewer and its open method, for [patch]: the one call in [EFFECT_HANDLER]
 * taking an Activity first and an ImageUrl among its arguments (`LX/0TRo;->A01` on 386314341,
 * `LX/0Txp;->A01` on 386314286). The comment composer's own photo opens through it too. Fails with
 * [patch]'s name when there isn't exactly one such call or the viewer isn't public.
 */
internal fun BytecodePatchContext.findPhotoOpen(patch: String): Pair<ClassDef, MethodReference> {
    fun no(detail: String): Nothing = throw PatchException("$patch: $detail")
    val handler = classDefByOrNull(EFFECT_HANDLER) ?: no("no $EFFECT_HANDLER")
    val opens = handler.methods.flatMap { it.code() }.mapNotNull { it.call() }.filter { call ->
        call.returnType == "V" && call.parameters().firstOrNull() == ACTIVITY && IMAGE_URL in call.parameters()
    }.distinctBy { it.toString() }
    val open = opens.singleOrNull() ?: no("expected one photo viewer opening in $EFFECT_HANDLER, found ${opens.size}")
    val viewer = classDefByOrNull(open.definingClass) ?: no("no ${open.definingClass}")
    if (!AccessFlags.PUBLIC.isSet(viewer.accessFlags)) no("${viewer.type} isn't public")
    return viewer to open
}

/**
 * Finds the bottom sheet controller's Back and the comment photo viewer.
 *
 * The base activity's Back handling is the one method of [IG_ACTIVITY] loading [BACK_TRACE]. Its
 * first call answering a boolean with no arguments goes to what it last read from one of its own
 * fields, the activity's bottom sheet controller: that's the controller's Back (`LX/04hD;->A0t` on
 * 386314341), which closes the sheet on top and answers true.
 *
 * The viewer is what [EFFECT_HANDLER] opens a comment's photo with: the one call there taking an
 * Activity first and an ImageUrl among its arguments (`LX/0TRo;->A01` on 386314341). That method
 * makes the viewer's close, stores it in a field of the viewer, asks the [COMPONENT_ACTIVITY] for
 * its back dispatcher and hands it the close. It does that once, in a straight run. The close is
 * the viewer's one static method taking the viewer that reads that field, calls it to take the
 * close back off the dispatcher and clears it (`LX/0TRo;->A00`), the one the close itself calls.
 * Fails before anything changes when any of that isn't so.
 */
internal fun BytecodePatchContext.findPhotoBack(): PhotoBackSite {
    val activity = classDefByOrNull(IG_ACTIVITY) ?: refuse("no $IG_ACTIVITY")
    val back = activity.methods.filter { it.implementation != null && loadsString(it, BACK_TRACE) }
    val backHandling = back.singleOrNull() ?: refuse("expected one $IG_ACTIVITY method loading \"$BACK_TRACE\", found ${back.size}")
    val backCode = backHandling.code()
    val ask = backCode.indices.firstOrNull { at ->
        backCode[at].opcode == Opcode.INVOKE_VIRTUAL && backCode[at].call()?.let { it.returnType == "Z" && it.parameterTypes.isEmpty() } == true
    } ?: refuse("$IG_ACTIVITY's Back asks nothing first")
    val sheetsBack = backCode[ask].call()!!
    val receiver = (backCode[ask] as FiveRegisterInstruction).registerC
    val read = backCode.take(ask).lastOrNull { it.writes(receiver) }
    val sheetsField = read?.takeIf { it.opcode == Opcode.IGET_OBJECT }?.field()
        ?.takeIf { it.definingClass == IG_ACTIVITY && it.type == sheetsBack.definingClass }
        ?: refuse("$IG_ACTIVITY's Back doesn't ask its own bottom sheet controller first")
    if (activity.fields.none { it.name == sheetsField.name && it.type == sheetsField.type && AccessFlags.PUBLIC.isSet(it.accessFlags) }) {
        refuse("$sheetsField isn't public")
    }
    val sheets = classDefByOrNull(sheetsBack.definingClass) ?: refuse("no ${sheetsBack.definingClass}")
    val sheetsBackMethod = sheets.methods.filter { it.matches(sheetsBack) && it.implementation != null }.singleOrNull()
        ?: refuse("$sheetsBack has no body in its own class")
    if (AccessFlags.STATIC.isSet(sheetsBackMethod.accessFlags)) refuse("$sheetsBack is static")
    if (sheetsBackMethod.code().any { it.opcode == Opcode.PACKED_SWITCH || it.opcode == Opcode.SPARSE_SWITCH }) {
        refuse("$sheetsBack switches, so it may be several methods in one")
    }
    if (0 in sheetsBackMethod.jumpTargets()) refuse("$sheetsBack jumps back to its start")

    val (viewer, open) = findPhotoOpen(PATCH)
    val openMethod = viewer.methods.filter { it.matches(open) && it.implementation != null }.singleOrNull()
        ?: refuse("$open has no body in its own class")
    val code = openMethod.code()

    val adds = code.indices.filter { at ->
        val getter = code.getOrNull(at - 2)?.takeIf { it.opcode == Opcode.INVOKE_VIRTUAL }?.call()
        val add = code[at].takeIf { it.opcode == Opcode.INVOKE_VIRTUAL }?.call()
        getter != null && add != null && getter.definingClass == COMPONENT_ACTIVITY && getter.parameterTypes.isEmpty() &&
            add.definingClass == getter.returnType && add.returnType == "V" && add.parameterTypes.size == 1 &&
            code[at - 1].opcode == Opcode.MOVE_RESULT_OBJECT
    }
    val added = adds.singleOrNull() ?: refuse("expected one close handed to the back dispatcher in $open, found ${adds.size}")
    val getterAt = added - 2
    val add = code[added] as FiveRegisterInstruction
    if (add.registerCount != 2 || add.registerC != (code[added - 1] as OneRegisterInstruction).registerA) {
        refuse("$open hands the close to something other than the dispatcher it got")
    }
    val closeRegister = add.registerD
    val activityRegister = (code[getterAt] as FiveRegisterInstruction).registerC
    val store = (0 until getterAt).lastOrNull { at ->
        code[at].opcode == Opcode.IPUT_OBJECT && (code[at] as TwoRegisterInstruction).registerA == closeRegister
    } ?: refuse("$open doesn't keep the close it hands the dispatcher")
    val callback = code[store].field()!!
    if (callback.definingClass != viewer.type || callback.type != code[added].call()!!.parameterTypes.single().toString()) {
        refuse("$open keeps the close in $callback, not a field of its own")
    }
    if (viewer.fields.none { it.name == callback.name && it.type == callback.type && AccessFlags.PUBLIC.isSet(it.accessFlags) }) {
        refuse("$callback isn't public")
    }
    val viewerRegister = (code[store] as TwoRegisterInstruction).registerB
    val targets = openMethod.jumpTargets()
    if ((store + 1..getterAt).any { it in targets }) refuse("something jumps between keeping the close and handing it over")
    if ((store + 1 until getterAt).any { code[it].writes(viewerRegister) || code[it].writes(activityRegister) || code[it].writes(closeRegister) }) {
        refuse("$open changes the viewer or the activity before handing the close over")
    }

    val closes = viewer.methods.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
            method.parameterTypes.map(Any::toString) == listOf(viewer.type) && method.implementation != null &&
            method.code().any { it.opcode == Opcode.IGET_OBJECT && it.field().sameAs(callback) } &&
            method.code().any { it.opcode == Opcode.IPUT_OBJECT && it.field().sameAs(callback) } &&
            method.code().any { it.opcode == Opcode.INVOKE_VIRTUAL && it.call()?.let { call -> call.definingClass == callback.type && call.parameterTypes.isEmpty() } == true }
    }
    val close = closes.singleOrNull() ?: refuse("expected one static close of ${viewer.type}, found ${closes.size}")
    if (!AccessFlags.PUBLIC.isSet(close.accessFlags)) refuse("${viewer.type}->${close.name} isn't public")
    return PhotoBackSite(
        viewer.type, open, callback, close, getterAt, viewerRegister, activityRegister, sheetsField, sheetsBack,
    )
}

/**
 * Hands the extension each photo viewer as it opens, and has the sheet controller's Back close
 * the photo first.
 *
 * In the viewer's open method, right before it asks the activity for its back dispatcher (the
 * close is in its field by then), the patch reads the activity's bottom sheet controller, or null
 * for an activity that isn't Instagram's own, and calls [PHOTO_OPENED] with the viewer and it.
 *
 * First in the controller's Back, [PHOTO_OVER] gets the controller and answers the viewer last
 * opened over it. When there is one and its close is still in its field, so it's still up, the
 * patch closes it the way its own Back does and answers true, Back taken. Otherwise the controller
 * goes on as before.
 */
internal fun BytecodePatchContext.closePhotoFirst(site: PhotoBackSite) {
    val open = mutableClassDefBy(site.viewer).methods.single { it.matches(site.open) && it.implementation != null }
    val code = open.code()
    val getter = code.getOrNull(site.getter)?.call()
    if (getter?.definingClass != COMPONENT_ACTIVITY || site.getter in open.jumpTargets()) {
        refuse("${site.open} changed before its back dispatcher call could be hooked")
    }
    val (sheets, flag, held) = open.freeLocalsAt(
        PATCH, site.getter, 3, except = listOf(site.viewerRegister, site.activityRegister),
    )
    open.addInstructionsWithLabels(
        site.getter,
        """
            const/4 v$sheets, 0x0
            move-object/from16 v$held, v${site.activityRegister}
            instance-of v$flag, v$held, $IG_ACTIVITY
            if-eqz v$flag, :hushgram_photo_opened
            check-cast v$held, $IG_ACTIVITY
            iget-object v$sheets, v$held, ${site.sheetsField}
            :hushgram_photo_opened
            move-object/from16 v$held, v${site.viewerRegister}
            invoke-static { v$held, v$sheets }, $PHOTO_OPENED
        """,
    )

    val back = mutableClassDefBy(site.sheetsBack.definingClass).methods.single { it.matches(site.sheetsBack) && it.implementation != null }
    val (photo, close) = back.freeLocalsAt(PATCH, 0, 2)
    val self = back.localRegisterCount()
    back.addInstructionsWithLabels(
        0,
        """
            move-object/from16 v$photo, v$self
            invoke-static { v$photo }, $PHOTO_OVER
            move-result-object v$photo
            if-eqz v$photo, :sheets_back
            check-cast v$photo, ${site.viewer}
            iget-object v$close, v$photo, ${site.callback}
            if-eqz v$close, :sheets_back
            invoke-static { v$photo }, ${site.close}
            const/4 v$photo, 0x1
            return v$photo
        """,
        ExternalLabel("sheets_back", back.getInstruction(0)),
    )
}

/**
 * Back on a comment's photo closes the photo and leaves the comments where they were (#916). See
 * CommentPhotoBack in the extension.
 *
 * Instagram registers the photo's close with the activity's back dispatcher, but the activity's
 * Back asks its bottom sheet controller first, and the comments sheet closes and takes Back, so the
 * photo stays up over a reel or post with nothing under it. The patch has the controller close the
 * photo first. In the default selection with its switch on.
 */
@Suppress("unused")
val commentPhotoBackPatch = bytecodePatch(
    name = "Back closes the comment photo",
    description = "Back on a photo you opened from a comment closes the photo and leaves the comments where they " +
        "were, instead of closing the comments under it. Starts on. Turn it off in HushGram settings > Comments.",
) {
    category("Comments")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(COMMENT_PHOTO_BACK_STATUS)
        closePhotoFirst(findPhotoBack())
        enableStatus(COMMENT_PHOTO_BACK_STATUS)
    }
}

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()
private fun Instruction.call(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
private fun Instruction.field(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference
private fun MethodReference.parameters(): List<String> = parameterTypes.map(Any::toString)
private fun Method.matches(other: MethodReference) =
    name == other.name && returnType == other.returnType && parameterTypes.map(Any::toString) == other.parameters()
private fun FieldReference?.sameAs(other: FieldReference) =
    this != null && definingClass == other.definingClass && name == other.name && type == other.type
private fun Instruction.writes(register: Int) = opcode.setsRegister() &&
    (this as? OneRegisterInstruction)?.let { it.registerA == register || opcode.setsWideRegister() && it.registerA + 1 == register } == true
