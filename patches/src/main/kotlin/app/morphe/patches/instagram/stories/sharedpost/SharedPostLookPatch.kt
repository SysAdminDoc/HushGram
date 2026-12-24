/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.sharedpost

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val SHARED_POST_LOOK_STATUS = "sharedPostLook"

private const val PATCH = "iOS look for shared posts"

internal const val SHARED_POST_LOOK = "$EXTENSION_PACKAGE/stories/SharedPostLook;"
internal const val CARD_WIDTH = "$SHARED_POST_LOOK->cardWidth(F)F"
internal const val CORNER_RADIUS = "$SHARED_POST_LOOK->cornerRadius(F)F"
internal const val CARD_SHADOW = "$SHARED_POST_LOOK->cardShadow(Landroid/graphics/Canvas;Landroid/graphics/Path;Landroid/graphics/Paint;)V"
internal const val NAME_PAINT = "$SHARED_POST_LOOK->namePaint(Landroid/graphics/Paint;)V"
internal const val NAME_SIZE = "$SHARED_POST_LOOK->nameSize(Landroid/graphics/Paint;)F"
internal const val NAME_BUILT = "$SHARED_POST_LOOK->nameBuilt(Landroid/graphics/Paint;)V"

/** The error the story composer throws for a post it can't size, held where it picks the card's width. */
internal const val MEDIA_WIDTH_ERROR = "Media width must be greater than zero"

/** Instagram's share of the story's width for a feed post's card, 0.8, as the bits its `const` loads. */
internal val STOCK_WIDTH_BITS = java.lang.Float.floatToRawIntBits(0.8f)

/** How many of the sticker's styles draw the card flat, each with a drawPath of its own. */
internal const val CARD_DRAWS = 4

private const val DRAWABLE = "Landroid/graphics/drawable/Drawable;"
private const val CANVAS = "Landroid/graphics/Canvas;"
private const val PATH = "Landroid/graphics/Path;"
private const val PAINT = "Landroid/graphics/Paint;"
private const val TEXT_PAINT = "Landroid/text/TextPaint;"
private const val CONTEXT = "Landroid/content/Context;"
private val STICKER_PARAMETERS = listOf(
    "Lcom/instagram/common/typedurl/ImageUrl;",
    "Lcom/instagram/model/mediatype/MediaType;",
    "Lcom/instagram/model/mediatype/ProductType;",
)
private const val DRAW_PATH = "$CANVAS->drawPath($PATH$PAINT)V"
private const val CLIP_PATH = "$CANVAS->clipPath($PATH)Z"
private const val GET_SHADER = "$PAINT->getShader()Landroid/graphics/Shader;"
private const val SET_FAKE_BOLD = "$PAINT->setFakeBoldText(Z)V"
private const val SET_TEXT_SIZE = "$PAINT->setTextSize(F)V"

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/** A drawPath of the card in the sticker's draw method, at [index], with its three registers. */
internal class CardDraw(val index: Int, val canvas: Int, val path: Int, val paint: Int)

/**
 * Where the name is finished once Instagram has set its own size and shadow on it (#968): before
 * each return of the sticker's constructor in [returns], each with the three locals [registers]
 * leaves free there. The name drawable is in the sticker's [nameField] and its TextPaint in
 * [paintField], and [sizeSetter] is the drawable's own text size setter, which lays the text out
 * again (LX/0JxR;->A0j on 459).
 */
internal class NameFinish(
    val nameField: String,
    val paintField: String,
    val sizeSetter: String,
    val returns: List<Int>,
    val registers: Map<Int, List<Int>>,
)

/**
 * Where the four hooks go. The composer's sizing method [sizer] loads Instagram's 0.8 into
 * [widthRegister] at [widthAt]. The sticker drawable [sticker] keeps its corner radius from
 * [radiusRegister] by the iput at [radiusAt] in its constructor [constructor], makes its name's
 * paint in [nameRegister] fake bold at [nameAt] there, and draws its card at each of [cardDraws]
 * in its draw method.
 */
internal class SharedPostSites(
    val composer: String,
    val sizer: MethodReference,
    val widthAt: Int,
    val widthRegister: Int,
    val sticker: String,
    val constructor: MethodReference,
    val radiusAt: Int,
    val radiusRegister: Int,
    val nameAt: Int,
    val nameRegister: Int,
    val cardDraws: List<CardDraw>,
    val nameFinish: NameFinish? = null,
)

/**
 * Finds every place the patch writes, reading only, and fails naming the patch before anything
 * changes when any of them is missing, doubled or in a shape the hooks can't take.
 */
internal fun BytecodePatchContext.findSharedPostSites(): SharedPostSites {
    val composers = classesLoadingString(MEDIA_WIDTH_ERROR)
    if (composers.isEmpty()) refuse("no class loads \"$MEDIA_WIDTH_ERROR\"")

    // The composer's sizing method loads the error and Instagram's 0.8 for a feed post, once.
    val widths = composers.flatMap { composer ->
        composer.methods.filter { it.implementation != null && loadsString(it, MEDIA_WIDTH_ERROR) }.flatMap { method ->
            method.code().withIndex().filter { (_, instruction) ->
                instruction.opcode == Opcode.CONST && (instruction as NarrowLiteralInstruction).narrowLiteral == STOCK_WIDTH_BITS
            }.map { Triple(composer, method, it.index) }
        }
    }
    val (composerClass, sizer, widthAt) = widths.singleOrNull()
        ?: refuse("found ${widths.size} loads of the feed post's 0.8 width where the composer sizes a post, needs 1")
    val composer = composerClass.type
    val widthRegister = (sizer.code()[widthAt] as OneRegisterInstruction).registerA
    if (widthRegister > 255) refuse("the width is in v$widthRegister, past what move-result can write")
    if (widthAt + 1 in sizer.jumpTargets()) refuse("something jumps right after the width loads")

    // The sticker drawable the composer builds, the one constructor taking the post's ImageUrl and types.
    val built = composerClass.methods.flatMap { it.code() }.mapNotNull { it.call() }
        .filter { it.name == "<init>" && it.parameterTypes.map(Any::toString).containsAll(STICKER_PARAMETERS) }
        .distinctBy { it.toString() }
    val constructor = built.singleOrNull()
        ?: refuse("found ${built.size} sticker constructors taking a post's ImageUrl and types, needs 1")
    val sticker = constructor.definingClass
    val chain = generateSequence(sticker) { classDefByOrNull(it)?.superclass }.take(8).toList()
    if (DRAWABLE !in chain) refuse("$sticker is not a Drawable")
    val stickerClass = classDefByOrNull(sticker) ?: refuse("this build has no $sticker")
    val build = stickerClass.methods.singleOrNull { it.named(constructor) && it.implementation != null }
        ?: refuse("$constructor has no body in its own class")
    val builder = build.code()

    // The corner radius: a static (Context)F call, its result kept in one of the sticker's float fields.
    val radii = (0 until builder.size - 2).filter { at ->
        val call = builder[at].call()
        builder[at].opcode == Opcode.INVOKE_STATIC && call != null && call.returnType == "F" &&
            call.parameterTypes.map(Any::toString) == listOf(CONTEXT) &&
            builder[at + 1].opcode == Opcode.MOVE_RESULT &&
            builder[at + 2].opcode == Opcode.IPUT &&
            (builder[at + 2] as TwoRegisterInstruction).registerA == (builder[at + 1] as OneRegisterInstruction).registerA &&
            builder[at + 2].field()?.let { it.definingClass == sticker && it.type == "F" } == true
    }
    val radius = radii.singleOrNull() ?: refuse("found ${radii.size} corner radii kept from a (Context)F call, needs 1")
    val radiusAt = radius + 2
    val radiusRegister = (builder[radius + 1] as OneRegisterInstruction).registerA

    // The name: a text drawable the constructor keeps in a field of its own, whose TextPaint it makes fake bold.
    val names = builder.indices.filter { at ->
        builder[at].opcode == Opcode.INVOKE_VIRTUAL && builder[at].call()?.toString() == SET_FAKE_BOLD &&
            nameDrawableBefore(builder, at, sticker)
    }
    val nameAt = names.singleOrNull() ?: refuse("found ${names.size} fake bold names kept by the sticker, needs 1")
    val nameRegister = (builder[nameAt] as FiveRegisterInstruction).registerC
    val buildTargets = build.jumpTargets()
    if (radiusAt in buildTargets) refuse("something jumps onto where the sticker keeps its corner radius")
    if (nameAt + 1 in buildTargets) refuse("something jumps right after the name is made fake bold")

    // The card: the Path the draw method clips the picture to, filled with the Paint whose shader it asks for.
    val draw = stickerClass.methods.singleOrNull {
        it.name == "draw" && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(CANVAS) && it.implementation != null
    } ?: refuse("$sticker has no draw(Canvas) of its own")
    val drawing = draw.code()
    val cardPath = drawing.indices.filter { drawing[it].call()?.toString() == CLIP_PATH }
        .mapNotNull { at -> fieldRead(drawing, at, (drawing[at] as FiveRegisterInstruction).registerD, sticker, PATH) }.distinct()
        .singleOrNull() ?: refuse("$sticker's draw doesn't clip to one Path of its own")
    val mediaPaint = drawing.indices.filter { it > 0 && drawing[it].call()?.toString() == GET_SHADER }
        .mapNotNull { at ->
            drawing[at - 1].field()?.takeIf {
                drawing[at - 1].opcode == Opcode.IGET_OBJECT && it.definingClass == sticker && it.type == PAINT &&
                    (drawing[at - 1] as TwoRegisterInstruction).registerA == (drawing[at] as FiveRegisterInstruction).registerC
            }?.toString()
        }.distinct().singleOrNull() ?: refuse("$sticker's draw doesn't ask one Paint of its own for its shader")
    val drawTargets = draw.jumpTargets()
    val cardDraws = (2 until drawing.size).filter { at ->
        val call = drawing[at]
        call.opcode == Opcode.INVOKE_VIRTUAL && call.call()?.toString() == DRAW_PATH &&
            readsInto(drawing[at - 2], cardPath, (call as FiveRegisterInstruction).registerD) &&
            readsInto(drawing[at - 1], mediaPaint, call.registerE)
    }.map { at ->
        if (at in drawTargets) refuse("something jumps onto the card's drawPath at $at")
        val call = drawing[at] as FiveRegisterInstruction
        if (maxOf(call.registerC, call.registerD, call.registerE) > 15) refuse("the card at $at is drawn from registers past v15")
        CardDraw(at, call.registerC, call.registerD, call.registerE)
    }
    if (cardDraws.size != CARD_DRAWS) refuse("found ${cardDraws.size} flat card draws in $sticker's draw, needs $CARD_DRAWS")

    val nameFinish = findNameFinish(build, builder, nameAt)
    if (nameFinish == null) {
        patchLog.warning("$PATCH: no single place to finish the name before the sticker is built. It keeps Instagram's size and shadow.")
    }
    return SharedPostSites(
        composer, sizer.reference(), widthAt, widthRegister,
        sticker, constructor, radiusAt, radiusRegister, nameAt, nameRegister, cardDraws, nameFinish,
    )
}

/**
 * Where the name is finished, or null when this build's sticker has no place those hooks fit. Then
 * the name keeps Instagram's size and shadow, as it did before they were added, and the rest of the
 * look still goes in. Instagram sets the name's size, and on some styles its own shadow, through the
 * text drawable after namePaint has run (A0j and A0m on 0JxR in 459), so only values set once the
 * constructor is done stick.
 */
private fun BytecodePatchContext.findNameFinish(build: Method, builder: List<Instruction>, nameAt: Int): NameFinish? {
    val paint = (builder[nameAt] as FiveRegisterInstruction).registerC
    val read = (nameAt - 1 downTo maxOf(1, nameAt - 3)).firstOrNull {
        builder[it].opcode == Opcode.IGET_OBJECT && (builder[it] as TwoRegisterInstruction).registerA == paint
    } ?: return null
    val paintField = builder[read].field() ?: return null
    val nameField = builder[read - 1].field() ?: return null
    // The finish reads the name drawable off this, so it must be a field of the sticker's own.
    if (nameField.definingClass != build.definingClass || paintField.definingClass != nameField.type) return null
    val drawable = classDefByOrNull(nameField.type) ?: return null
    val setters = drawable.methods.filter { method ->
        method.name != "<init>" && method.returnType == "V" && method.parameterTypes.map(Any::toString) == listOf("F") &&
            !AccessFlags.STATIC.isSet(method.accessFlags) && !AccessFlags.PRIVATE.isSet(method.accessFlags) &&
            method.setsTextSize(paintField.toString())
    }
    val setter = setters.singleOrNull() ?: return null
    val returns = builder.indices.filter { builder[it].opcode == Opcode.RETURN_VOID }
    if (returns.isEmpty()) return null
    return try {
        build.requireThisIntact(PATCH, returns)
        val registers = returns.associateWith { build.freeLocalsAt(PATCH, it, 3) }
        NameFinish(nameField.toString(), paintField.toString(), "${nameField.type}->${setter.name}(F)V", returns, registers)
    } catch (refused: PatchException) {
        null
    }
}

/** Whether this (float) void method hands its float to setTextSize on its own [paint] field first thing. */
private fun Method.setsTextSize(paint: String): Boolean {
    val code = code()
    if (code.size < 2 || implementation == null) return false
    val self = localRegisterCount()
    val read = code[0]
    val set = code[1]
    return read.opcode == Opcode.IGET_OBJECT && read.field()?.toString() == paint &&
        (read as TwoRegisterInstruction).registerB == self &&
        set.opcode == Opcode.INVOKE_VIRTUAL && set.call()?.toString() == SET_TEXT_SIZE &&
        (set as FiveRegisterInstruction).registerC == read.registerA && set.registerD == self + 1
}

/**
 * Writes the four hooks at [sites]: the width after Instagram's 0.8 loads, the corner radius before
 * the sticker keeps it, the name's face right after it's made fake bold and the shadow right before
 * each flat card is drawn. Each call is one instruction (and a move-result) that nothing jumps over.
 * Where [SharedPostSites.nameFinish] was found, the name's size and shadow are set once more before
 * each return of the constructor, from locals nothing reads there, skipped while the name is unset.
 */
internal fun BytecodePatchContext.hookSharedPostLook(sites: SharedPostSites) {
    val sizer = mutableClassDefBy(sites.composer).methods.single { it.named(sites.sizer) }
    sizer.addInstructions(
        sites.widthAt + 1,
        """
            invoke-static/range { v${sites.widthRegister} .. v${sites.widthRegister} }, $CARD_WIDTH
            move-result v${sites.widthRegister}
        """,
    )

    val sticker = mutableClassDefBy(sites.sticker)
    val build = sticker.methods.single { it.named(sites.constructor) }
    // The later ones first, so the earlier indices still point where they did. Each return keeps its
    // label on the first instruction put before it, so a branch to the return runs the finish too.
    sites.nameFinish?.let { finish ->
        for (at in finish.returns.sortedDescending()) {
            val (name, paint, size) = finish.registers.getValue(at)
            build.addInstructionsAtControlFlowLabel(
                at,
                """
                    move-object/from16 v$name, p0
                    iget-object v$name, v$name, ${finish.nameField}
                    if-eqz v$name, :hushgram_no_name
                    iget-object v$paint, v$name, ${finish.paintField}
                    if-eqz v$paint, :hushgram_no_name
                    invoke-static { v$paint }, $NAME_SIZE
                    move-result v$size
                    invoke-virtual { v$name, v$size }, ${finish.sizeSetter}
                    invoke-static { v$paint }, $NAME_BUILT
                    :hushgram_no_name
                    nop
                """,
            )
        }
    }
    build.addInstructions(sites.nameAt + 1, "invoke-static/range { v${sites.nameRegister} .. v${sites.nameRegister} }, $NAME_PAINT")
    build.addInstructions(
        sites.radiusAt,
        """
            invoke-static/range { v${sites.radiusRegister} .. v${sites.radiusRegister} }, $CORNER_RADIUS
            move-result v${sites.radiusRegister}
        """,
    )

    val draw = sticker.methods.single { it.name == "draw" && it.parameterTypes.map(Any::toString) == listOf(CANVAS) }
    for (card in sites.cardDraws.sortedByDescending { it.index }) {
        draw.addInstructions(card.index, "invoke-static { v${card.canvas}, v${card.path}, v${card.paint} }, $CARD_SHADOW")
    }
}

/**
 * Whether the paint made fake bold at [at] is the TextPaint of a text drawable the constructor has
 * just kept in one of [sticker]'s fields: `iput-object vD, this, field; iget-object vP, vD, paint`,
 * then up to two instructions that leave vP alone before the call.
 */
private fun nameDrawableBefore(code: List<Instruction>, at: Int, sticker: String): Boolean {
    val paint = (code[at] as FiveRegisterInstruction).registerC
    for (read in at - 1 downTo maxOf(1, at - 3)) {
        val instruction = code[read]
        if (instruction.opcode == Opcode.IGET_OBJECT && (instruction as TwoRegisterInstruction).registerA == paint) {
            if (instruction.field()?.type != TEXT_PAINT) return false
            val kept = code[read - 1]
            return kept.opcode == Opcode.IPUT_OBJECT && (kept as TwoRegisterInstruction).registerA == instruction.registerB &&
                kept.field()?.definingClass == sticker
        }
        if (instruction.writes(paint)) return false
    }
    return false
}

/** The [sticker] field of [type] read into [register] right before [at], or null. */
private fun fieldRead(code: List<Instruction>, at: Int, register: Int, sticker: String, type: String): String? {
    for (read in at - 1 downTo maxOf(0, at - 3)) {
        val instruction = code[read]
        if (instruction.opcode == Opcode.IGET_OBJECT && (instruction as TwoRegisterInstruction).registerA == register) {
            return instruction.field()?.takeIf { it.definingClass == sticker && it.type == type }?.toString()
        }
        if (instruction.writes(register)) return null
    }
    return null
}

/** Whether [instruction] is an iget-object of [field] into [register]. */
private fun readsInto(instruction: Instruction, field: String, register: Int) =
    instruction.opcode == Opcode.IGET_OBJECT && (instruction as TwoRegisterInstruction).registerA == register &&
        instruction.field()?.toString() == field

/** Whether [instruction] writes [register], as far as a short look back needs. */
private fun Instruction.writes(register: Int) =
    opcode.setsRegister() && this is OneRegisterInstruction && registerA == register

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Method.reference(): MethodReference = readOnly()

private fun Method.named(reference: MethodReference) = name == reference.name && returnType == reference.returnType &&
    parameterTypes.map(Any::toString) == reference.parameterTypes.map(Any::toString)

private fun Instruction.call(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.field(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

/**
 * A feed post or reel shared to your story gets the card the iPhone app draws for it (#968). See
 * SharedPostLook in the extension.
 *
 * Instagram's story composer sizes a shared feed post's card at 0.8 of the story's width and draws
 * it flat, with square-ish 12 dp corners and a fake bold name. The patch hands the extension the
 * width as the composer picks it, the corner radius as the sticker keeps it, the name's paint right
 * after it's made fake bold and again where the sticker is done setting it up, and the canvas right
 * before each flat card is drawn. The sticker's
 * styles and the tap that cycles them aren't touched. Starts off.
 */
@Suppress("unused")
val sharedPostLookPatch = bytecodePatch(
    name = "iOS look for shared posts",
    description = "A post you share to your story gets a bigger card with a soft shadow and a semibold name, " +
        "the way the iPhone app draws it. Tapping the sticker still cycles its styles. " +
        "Starts off. Turn it on in HushGram settings > Stories.",
) {
    category("Stories")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(SHARED_POST_LOOK_STATUS)
        val sites = findSharedPostSites()
        hookSharedPostLook(sites)
        enableStatus(SHARED_POST_LOOK_STATUS)
    }
}
