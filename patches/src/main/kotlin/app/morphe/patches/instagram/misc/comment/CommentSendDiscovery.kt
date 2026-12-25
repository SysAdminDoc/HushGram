/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.comment

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.methodsCalling
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

internal const val COMMENT_SEND = "$EXTENSION_PACKAGE/comment/CommentSend;"
internal const val SEND_NATIVE = "$EXTENSION_PACKAGE/comment/CommentSendNative;"
internal const val COMMENT_SEND_STATUS = "commentSend"
internal const val SEND_MENU = "$COMMENT_SEND->menu(Ljava/lang/Object;)V"
internal const val SEND_SHEET = "$COMMENT_SEND->sheet(Landroid/os/Bundle;)V"
internal const val SEND_PREFILL = "$COMMENT_SEND->prefill(Ljava/lang/String;)Ljava/lang/String;"
internal const val SHARE_SHEET_FRAGMENT = "Linstagram/features/direct/fragment/sharesheet/DirectShareSheetFragment;"
private const val SET_ARGUMENTS = "Landroidx/fragment/app/Fragment;->setArguments(Landroid/os/Bundle;)V"
private const val REQUEST_FOCUS = "Landroid/view/View;->requestFocus()Z"
/** The lateinit name the share sheet's message box text keeps, which it loads right after reading it. */
internal const val PREFILL_NAME = "prefillReshareText"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
private const val BUNDLE = "Landroid/os/Bundle;"
private val PK_KEY = "pk".hashCode()

private fun Instruction.loadsLiteral(value: Int): Boolean =
    (opcode == Opcode.CONST || opcode == Opcode.CONST_16 || opcode == Opcode.CONST_HIGH16 || opcode == Opcode.CONST_4) &&
        (this as NarrowLiteralInstruction).narrowLiteral == value

/**
 * Send in a chat (#1244), on top of Copy username's row. The comment menu's Share sends the comment
 * itself and Instagram leaves it out for a comment with a GIF or photo, so the row goes through that
 * same Share ([dispatch] handed [share]) and the share sheet it builds is changed into the post's: the
 * extension drops the comment from the sheet's [builder] arguments and puts the comment's text in the
 * message box where the sheet reads its pre-fill ([prefillIn], [prefillAt]). [renderer] hands the
 * extension itself first thing, so a row knows whose Share to ask. [id] reads the comment's id from the
 * raw comment the way Copy username reads its author. All of it holds plain references only.
 */
internal class SendPlan(
    val id: MethodReference, val rendererModel: FieldReference, val dispatch: MethodReference, val share: FieldReference,
    val builder: MethodReference, val prefillIn: MethodReference,
)

/** Send in a chat's boundaries, or null after the patch log says why, so the rest of Copy comment still goes in. */
internal fun BytecodePatchContext.sendOrNull(surface: CommentSurface, classes: Map<String, ClassDef>): SendPlan? = try {
    findSend(surface, classes)
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. Copy comment goes in without Send in a chat.")
    null
}

private fun BytecodePatchContext.findSend(surface: CommentSurface, classes: Map<String, ClassDef>): SendPlan {
    for (type in listOf(COMMENT_SEND, SEND_NATIVE)) {
        if (type !in classes) refuse("missing extension boundary $type")
    }
    fun clazz(type: String) = classes[type] ?: refuse("missing native class $type")
    requireRawField(surface, clazz(surface.selectedType))

    // The comment's id: the raw comment's getter whose tree implementation loads the hash of "pk",
    // the key Instagram reads a field by. Looked up only, so a build without one changes nothing.
    val raw = clazz(surface.raw)
    requirePublic(raw)
    val pando = clazz(surface.pando)
    val id = raw.methods.filter { getter -> getter.parameterTypes.isEmpty() && getter.returnType == STRING &&
        pando.methods.any { it.name == getter.name && it.parameterTypes.isEmpty() && it.returnType == STRING &&
            !AccessFlags.STATIC.isSet(it.accessFlags) && it.code().any { load -> load.loadsLiteral(PK_KEY) } }
    }.one("raw comment's id getter")

    // The menu's own Share: the item the row builder adds right after a static (comment, session, flag)
    // check says yes, the check that leaves it out for a comment with a GIF or photo.
    val select = commentSelect()
    val model = clazz(select.definingClass)
    requirePublic(model)
    val builder = model.methods.filter { COMMENT_ROWS in it.strings() }.one("comment row builder")
    val code = builder.code()
    val shares = code.indices.mapNotNull { at ->
        val gate = code[at].call() ?: return@mapNotNull null
        if (code[at].opcode != Opcode.INVOKE_STATIC || gate.returnType != "Z" ||
            gate.parameters() != listOf(surface.selectedType, USER_SESSION, "Z")) return@mapNotNull null
        val result = (code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT } as? OneRegisterInstruction)?.registerA
            ?: return@mapNotNull null
        val test = code.getOrNull(at + 2)?.takeIf { it.opcode == Opcode.IF_EQZ } as? OneRegisterInstruction ?: return@mapNotNull null
        if (test.registerA != result) return@mapNotNull null
        code.getOrNull(at + 3)?.takeIf { it.opcode == Opcode.SGET_OBJECT }?.field()?.takeIf { it.type == it.definingClass }
    }.distinctBy { it.toString() }
    val share = shares.one("comment menu Share item")
    val item = clazz(share.definingClass)
    requirePublic(item)
    if (item.fields.none { it.name == share.name && it.type == share.type && AccessFlags.PUBLIC.isSet(it.accessFlags) &&
            AccessFlags.STATIC.isSet(it.accessFlags) }) refuse("Share item isn't a public singleton")
    // The screen's one handler of a menu item, which the stock rows' taps call with theirs.
    val dispatch = model.methods.filter { method -> method.publicInstance() && method.returnType == "V" &&
        method.parameters().singleOrNull()?.let { it in item.interfaces } == true &&
        method.code().any { it.opcode == Opcode.SGET_OBJECT && it.field()?.toString() == share.toString() }
    }.one("comment menu item handler")
    val rendererClass = clazz(surface.renderer.definingClass)
    requirePublic(rendererClass)
    val rendererModel = rendererClass.fields.filter { it.type == model.type && !AccessFlags.STATIC.isSet(it.accessFlags) }
        .one("renderer's comment screen field").let { ImmutableFieldReference.of(it) }
    requirePublicField(rendererClass, rendererModel)
    val renderer = rendererClass.methods.single { it.matches(surface.renderer) }
    if (0 in renderer.jumpTargets()) refuse("a branch enters the renderer's first instruction")

    // The share sheet's builder and its one setArguments, and the sheet's read of its pre-fill.
    val sheetBuilder = methodsCalling(SHARE_SHEET_FRAGMENT, "<init>").filter {
        it.returnType == SHARE_SHEET_FRAGMENT && it.parameterTypes.isEmpty() && it.publicInstance()
    }.distinctBy { "${it.definingClass}->${it.name}" }.one("share sheet builder")
    sheetArguments(sheetBuilder)
    val fragment = clazz(SHARE_SHEET_FRAGMENT)
    val prefillIn = fragment.methods.filter { method -> prefillReads(method).isNotEmpty() &&
        method.code().any { it.call()?.toString() == REQUEST_FOCUS } }.one("share sheet's pre-fill read")
    prefillAt(prefillIn)

    stub(SEND_NATIVE, "id", listOf(OBJECT), STRING)
    stub(SEND_NATIVE, "share", listOf(OBJECT), "I")
    for ((name, parameters, returns) in listOf(Triple("menu", listOf(OBJECT), "V"), Triple("sheet", listOf(BUNDLE), "V"),
            Triple("prefill", listOf(STRING), STRING))) stub(COMMENT_SEND, name, parameters, returns)
    return SendPlan(ImmutableMethodReference.of(id), rendererModel, ImmutableMethodReference.of(dispatch), share,
        ImmutableMethodReference.of(sheetBuilder), ImmutableMethodReference.of(prefillIn))
}

/** Where the builder hands the sheet its arguments, and the register holding them, read where the hook goes after it. */
internal fun sheetArguments(builder: Method): Pair<Int, Int> {
    val code = builder.code()
    val at = code.indices.filter { code[it].call()?.toString() == SET_ARGUMENTS }.one("share sheet builder's setArguments")
    val bundle = code[at].arguments()[1]
    if (bundle > 15) refuse("share sheet arguments are outside the low registers")
    if (at + 1 >= code.size || at + 1 in builder.jumpTargets()) refuse("a branch enters the share sheet builder right after setArguments")
    return at to bundle
}

/** The sheet's reads of its pre-fill field: the field, then its lateinit name loaded right after. */
private fun prefillReads(method: Method): List<Int> {
    val code = method.code()
    return code.indices.filter { at ->
        code[at].opcode == Opcode.IGET_OBJECT && code[at].field()?.let { it.type == STRING && it.definingClass == SHARE_SHEET_FRAGMENT } == true &&
            code.getOrNull(at + 1)?.let { it.opcode == Opcode.CONST_STRING && (it.reference() as? StringReference)?.string == PREFILL_NAME } == true
    }
}

/** The one read of the pre-fill in [method] and the register it lands in. */
internal fun prefillAt(method: Method): Pair<Int, Int> {
    val at = prefillReads(method).one("share sheet's pre-fill field read")
    val register = (method.code()[at] as TwoRegisterInstruction).registerA
    if (register > 15) refuse("share sheet's pre-fill is read outside the low registers")
    if (at + 1 in method.jumpTargets()) refuse("a branch enters the share sheet right after its pre-fill read")
    return at to register
}

/** Only called once [sendOrNull] found every boundary, after Copy username's row is written. */
internal fun BytecodePatchContext.applySend(surface: CommentSurface, plan: SendPlan) {
    keepRawComment(surface)
    replace(stub(SEND_NATIVE, "id", listOf(OBJECT), STRING), 2, """
        instance-of v0, p0, ${surface.selectedType}
        if-eqz v0, :unsupported
        check-cast p0, ${surface.selectedType}
        iget-object p0, p0, ${surface.rawField}
        if-eqz p0, :unsupported
        invoke-interface { p0 }, ${plan.id}
        move-result-object p0
        return-object p0
        :unsupported
        const/4 v0, 0x0
        return-object v0
    """)
    val renderer = surface.renderer.definingClass
    replace(stub(SEND_NATIVE, "share", listOf(OBJECT), "I"), 3, """
        instance-of v0, p0, $renderer
        if-eqz v0, :none
        check-cast p0, $renderer
        iget-object v0, p0, ${plan.rendererModel}
        if-eqz v0, :none
        sget-object v1, ${plan.share}
        invoke-virtual { v0, v1 }, ${plan.dispatch}
        const/4 v0, 0x1
        return v0
        :none
        const/4 v0, 0x0
        return v0
    """)
    // First thing in the renderer, where its own register still holds it.
    mutableClassDefBy(renderer).methods.single { it.matches(surface.renderer) }
        .addInstructions(0, "invoke-static/range { p0 .. p0 }, $SEND_MENU")
    val builder = mutableClassDefBy(plan.builder.definingClass).methods.single { it.matches(plan.builder) }
    val (argumentsAt, bundle) = sheetArguments(builder)
    builder.addInstructions(argumentsAt + 1, "invoke-static { v$bundle }, $SEND_SHEET")
    val sheet = mutableClassDefBy(plan.prefillIn.definingClass).methods.single { it.matches(plan.prefillIn) }
    val (readAt, text) = prefillAt(sheet)
    sheet.addInstructions(readAt + 1, """
        invoke-static { v$text }, $SEND_PREFILL
        move-result-object v$text
    """.trimIndent())
}
