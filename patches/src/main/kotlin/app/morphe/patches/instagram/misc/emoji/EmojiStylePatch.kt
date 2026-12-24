/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.emoji

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.parameterRegister
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import app.morphe.util.namedRegisters
import app.morphe.util.readsAfter
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import app.morphe.patches.instagram.misc.extension.modelMedia

private const val PATCH = "Emoji style"

internal const val EMOJI_STYLE = "$EXTENSION_PACKAGE/misc/EmojiStyle;"
internal const val REPLACE_STRATEGY = "$EMOJI_STYLE->replaceStrategy(I)I"
internal const val EMOJI_FONTS = "$EXTENSION_PACKAGE/misc/EmojiFonts;"
internal const val SPAN_DRAWN = "$EMOJI_FONTS->drawn(Ljava/lang/Object;Landroid/graphics/Canvas;Ljava/lang/CharSequence;" +
    "IIFIIILandroid/graphics/Paint;)Z"

/** Two of EmojiCompat's checks of the range process is given, which no other method holds. */
internal const val RANGE_CHECK = "start should be <= than end"
internal const val LENGTH_CHECK = "end should be < than charSequence length"

private const val CHAR_SEQUENCE = "Ljava/lang/CharSequence;"

/** What ReplacementSpan's draw takes, and how EmojiCompat's span draws its emoji's two characters. */
internal val SPAN_DRAW = listOf("Landroid/graphics/Canvas;", CHAR_SEQUENCE, "I", "I", "F", "I", "I", "I", "Landroid/graphics/Paint;")
internal const val DRAW_CHARACTERS = "Landroid/graphics/Canvas;->drawText([CIIFFLandroid/graphics/Paint;)V"
private val TYPEFACE_READS = setOf(
    "Landroid/graphics/Paint;->getTypeface()Landroid/graphics/Typeface;",
    "Landroid/text/TextPaint;->getTypeface()Landroid/graphics/Typeface;",
)

internal const val VIEW_TEXT = "$EMOJI_FONTS->viewText(Ljava/lang/CharSequence;)Ljava/lang/CharSequence;"

/**
 * Instagram's own text views that extend TextView itself, names its build keeps. EmojiCompat reaches
 * AppCompat's text views, edit texts and Compose text, never these, so their emoji stayed the
 * phone's under a chosen pack or file (#946).
 */
internal val PLAIN_TEXT_VIEWS = listOf(
    "Lcom/instagram/common/ui/base/IgTextView;",
    "Lcom/instagram/feed/ui/text/components/shared/LinkTextView;",
)

/** What a text view's setText takes: the text and its buffer type. */
internal val SET_TEXT = listOf(CHAR_SEQUENCE, "Landroid/widget/TextView\$BufferType;")

internal const val COMPOSE_TEXT = "$EMOJI_FONTS->composeText(Ljava/lang/CharSequence;)Ljava/lang/CharSequence;"

/** What Compose's LayoutIntrinsics takes: the paint, the paragraph's text and its text direction. */
internal val LAYOUT_INTRINSICS = listOf("Landroid/text/TextPaint;", CHAR_SEQUENCE, "I")

internal const val LITHO_TEXT = "$EMOJI_FONTS->lithoText(Ljava/lang/CharSequence;)Ljava/lang/CharSequence;"
internal const val RENDERCORE_TEXT = "$EMOJI_FONTS->rendercoreText(Ljava/lang/CharSequence;)Ljava/lang/CharSequence;"

/** What fbui's TextLayoutBuilder says of a text with a null span, in its setText and nowhere else. */
internal const val NULL_SPAN = "The given text contains a null span. Due to an Android framework bug, this will cause an exception " +
    "later down the line."

private const val LAYOUT = "Landroid/text/Layout;"

/** How Litho's text layout (TextSpec's createTextLayout) starts: the text's colors and its typeface. */
internal val LITHO_LAYOUT_START = listOf("Landroid/content/res/ColorStateList;", "Landroid/graphics/Typeface;")

/**
 * What rendercore's text layout (TextMeasurementUtils' createTextLayout) takes, its style's type left as `*`. 460 hands
 * it the typeface too (02z3.A02 on 386614099), which 459's 03Fd.A02 worked out from the style itself.
 */
internal val RENDERCORE_LAYOUT = listOf("Landroid/content/Context;", "Landroid/graphics/Typeface;", "*", CHAR_SEQUENCE, "I", "I")

internal const val LAYOUT_TEXT = "$EMOJI_FONTS->layoutText(Ljava/lang/CharSequence;)Ljava/lang/CharSequence;"

/** What the params IgTextLayoutView's layouts are built from say when one can't be built, in their own build only. */
internal const val INVALID_LAYOUT = "InvalidTextLayoutCreation"

internal val BytecodePatchContext.FEED_MEDIA: String get() = modelMedia
private const val STATIC_LAYOUT = "Landroid/text/StaticLayout;"
private const val TEXT_PAINT = "Landroid/text/TextPaint;"

/** The StaticLayout constructor a caption is laid out with: the text, its paint, width, alignment, spacing and padding. */
internal val CAPTION_LAYOUT = listOf(CHAR_SEQUENCE, TEXT_PAINT, "I", "Landroid/text/Layout\$Alignment;", "F", "F", "Z")
internal val CAPTION_INIT = "$STATIC_LAYOUT-><init>(${CAPTION_LAYOUT.joinToString("")})V"

/**
 * Every emoji draws in Google's style while the switch is on, or from an emoji pack or font file
 * chosen in settings (#166). Included in the default selection with its switch off and the phone's
 * emoji chosen.
 *
 * Instagram draws emoji through AndroidX EmojiCompat, which loads Google's emoji font from Google
 * Play services. Its config was built to replace only the emoji the phone's own font lacks, and
 * each piece of text goes through EmojiCompat's process with a replace strategy that falls back on
 * that config. The patch has process ask the extension for the strategy first, and with the switch
 * on or a pack chosen it answers replace-all, so EmojiCompat swaps every emoji it knows for its span.
 * Where the span is about to draw from Google's font, the patch hands it to the extension, which
 * draws the emoji from the chosen pack instead and skips the rest, or leaves it be.
 *
 * Most of Instagram's text never reaches EmojiCompat, so the patch hands it to the extension before
 * it's measured, which lays the chosen pack over each emoji (#946): first thing in the setText of
 * Instagram's own text views, right before a caption's StaticLayout is built for IgTextLayoutView,
 * first thing in Litho's and rendercore's text layouts (a comment's body, its Reply line), and right
 * after Compose's paragraph keeps its text (a profile's bio).
 */
@Suppress("unused")
val emojiStylePatch = bytecodePatch(
    name = "Emoji style",
    description = "Shows every emoji in Google's style instead of your phone's own, or in a free emoji pack " +
        "(Twemoji, OpenMoji, Blobmoji) or a color emoji font file you pick. The full change shows after you " +
        "restart Instagram. Starts off. Turn it on in HushGram settings > Layout.",
    default = true,
) {
    category("Interface")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("emojiStyle")
        styleEmoji()
        enableStatus("emojiStyle")
    }
}

/**
 * Process asks for the strategy, the span draws through the extension, and Instagram's own text
 * views, caption layouts, Litho and rendercore text layouts and Compose's paragraph hand their text
 * to it. All are found and checked before any changes.
 */
internal fun BytecodePatchContext.styleEmoji() {
    val process = findEmojiProcess().method
    val draw = findEmojiSpanDraw(process.definingClass)
    val views = findViewTexts()
    val paragraph = findComposeParagraph(process)
    val builders = findBuilderTexts()
    val captions = findCaptionTexts()
    askReplaceStrategy()
    drawEmojiSpans(draw)
    layViewEmoji(views)
    paragraph?.let(::layComposeEmoji)
    layBuilderEmoji(builders)
    layCaptionEmoji(captions)
}

private fun refuse(why: String): Nothing = throw PatchException("$PATCH: $why")

/** EmojiCompat's process, and the `p` register of the replace strategy it's handed. */
internal class EmojiProcess(val method: MutableMethod, val strategy: String)

/**
 * Finds EmojiCompat's process and checks it before anything changes: the one method holding
 * [RANGE_CHECK] and [LENGTH_CHECK], an instance method taking the text, its start, its end and the
 * replace strategy and answering the text. The build folded the most emoji to replace into a
 * constant, so a fourth number means a build this wasn't written for. The start and the end are
 * the numbers process checks for being negative. The strategy is the one it doesn't, and process
 * compares it, or a copy of it, for equality with a strategy. Nothing jumps to process's start.
 */
internal fun BytecodePatchContext.findEmojiProcess(): EmojiProcess {
    // Only classes holding both strings are read, which the patcher's index names. Reading every method
    // in the app was a measured share of patching (#173).
    val found = classesHolding(RANGE_CHECK, LENGTH_CHECK).flatMap { it.methods }.filter { it.holds(RANGE_CHECK) && it.holds(LENGTH_CHECK) }
    val process = found.singleOrNull()
        ?: refuse("expected one method holding \"$RANGE_CHECK\" and \"$LENGTH_CHECK\", found ${found.size}")
    val where = "${process.definingClass}->${process.name}"
    val parameters = process.parameterTypes.map(Any::toString)
    if (AccessFlags.STATIC.isSet(process.accessFlags) || process.returnType != CHAR_SEQUENCE ||
        parameters != listOf(CHAR_SEQUENCE, "I", "I", "I")
    ) {
        refuse("$where, EmojiCompat's process, doesn't take the text, its range and a strategy")
    }
    val code = process.implementation?.instructions?.toList().orEmpty()
    val numbers = (1..3).associateWith { process.parameterRegisterNumber(it) }
    val tested = code.filter { it.opcode == Opcode.IF_LTZ }.map { (it as OneRegisterInstruction).registerA }.toSet()
    val untested = numbers.filterValues { it !in tested }
    val strategy = untested.keys.singleOrNull()
        ?: refuse("$where checks ${3 - untested.size} of its numbers for being negative, not the start and the end")
    val register = numbers.getValue(strategy)
    val copies = code.filter { it.opcode in MOVES && (it as TwoRegisterInstruction).registerB == register }
        .map { (it as OneRegisterInstruction).registerA }.toSet() + register
    val compared = code.any { instruction ->
        instruction.opcode in EQUALITY && (instruction as TwoRegisterInstruction).let { it.registerA in copies || it.registerB in copies }
    }
    if (!compared) refuse("$where never compares its strategy, parameter $strategy, with another")
    if (0 in process.jumpTargets()) refuse("a jump lands on the start of $where")
    if (classDefByOrNull(EMOJI_STYLE)?.methods?.any {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == REPLACE_STRATEGY &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } != true
    ) {
        refuse("the extension has no public static $REPLACE_STRATEGY")
    }
    val method = mutableClassDefBy(process.definingClass).methods.single {
        it.name == process.name && it.parameterTypes.map(Any::toString) == parameters && it.returnType == process.returnType
    }
    return EmojiProcess(method, process.parameterRegister(strategy))
}

/**
 * First thing in process, hands the strategy Instagram asked for to the extension and keeps the
 * one it answers. The range form names a register past v15, and move-result can write it.
 */
internal fun BytecodePatchContext.askReplaceStrategy() {
    val found = findEmojiProcess()
    found.method.addInstructions(
        0,
        """
            invoke-static/range { ${found.strategy} .. ${found.strategy} }, $REPLACE_STRATEGY
            move-result ${found.strategy}
        """,
    )
}

/** EmojiCompat's span's draw, the typeface read the hook goes in front of, and the paint it draws with there. */
internal class EmojiSpanDraw(val method: MutableMethod, val at: Int, val paint: Int)

/**
 * Finds the draw of EmojiCompat's span, [compat] being EmojiCompat, and checks it before anything
 * changes. EmojiCompat's get is its one static method taking nothing and answering it. The draw is
 * the one instance `draw` taking what ReplacementSpan's does that asks get (for its debug outline)
 * and draws characters ([DRAW_CHARACTERS]). It reads its paint's typeface once, to put it back after
 * drawing in EmojiCompat's font, and the hook goes in front of that read, which nothing jumps to.
 * From there to its return the code runs straight, no try block covers it, it draws the characters
 * and never names the paint parameter, which the hook takes over. `this` and every other parameter
 * still hold what draw was handed when the hook reads them.
 */
internal fun BytecodePatchContext.findEmojiSpanDraw(compat: String): EmojiSpanDraw {
    val gets = classDefBy(compat).methods.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.isEmpty() && it.returnType == compat
    }
    val get = gets.singleOrNull() ?: refuse("expected one static method of $compat answering it, EmojiCompat's get, found ${gets.size}")
    val asked = "$compat->${get.name}()$compat"
    val found = classesCalling(compat, get.name).flatMap { it.methods }.filter {
        it.name == "draw" && !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
            it.parameterTypes.map(Any::toString) == SPAN_DRAW && it.calls(asked) && it.calls(DRAW_CHARACTERS)
    }
    val draw = found.singleOrNull()
        ?: refuse("expected one span draw asking $asked and drawing characters, found ${found.size}")
    val where = "${draw.definingClass}->draw"
    val code = draw.implementation?.instructions?.toList().orEmpty()
    val reads = code.indices.filter { (code[it] as? ReferenceInstruction)?.reference?.toString() in TYPEFACE_READS }
    val at = reads.singleOrNull() ?: refuse("$where reads a paint's typeface ${reads.size} times, not once")
    val paint = code[at].namedRegisters().first()
    if (at in draw.jumpTargets()) refuse("a jump lands where $where reads its paint's typeface")
    val end = (at until code.size).firstOrNull { code[it].opcode == Opcode.RETURN_VOID }
        ?: refuse("$where never returns after it reads its paint's typeface")
    val rest = code.subList(at, end)
    if (rest.any { it is OffsetInstruction || !it.opcode.canContinue() }) {
        refuse("$where doesn't run straight from its typeface read to its return")
    }
    if (rest.none { (it as? ReferenceInstruction)?.reference?.toString() == DRAW_CHARACTERS }) {
        refuse("$where doesn't draw the characters after it reads its paint's typeface")
    }
    val flow = ControlFlow.of(draw)
    if ((at..end).any { flow.exceptional[it].isNotEmpty() }) refuse("a try block covers where $where draws")
    val taken = draw.parameterRegisterNumber(SPAN_DRAW.lastIndex)
    if (taken > 255) refuse("$where keeps its paint in v$taken, past what the hook can write")
    if (rest.any { taken in it.namedRegisters() }) refuse("$where uses its paint parameter, v$taken, after the typeface read")
    draw.requireThisIntact(PATCH, listOf(at))
    for (parameter in 0 until SPAN_DRAW.lastIndex) draw.requireParameterIntact(PATCH, parameter, listOf(at))
    if (classDefByOrNull(EMOJI_FONTS)?.methods?.any {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == SPAN_DRAWN &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } != true
    ) {
        refuse("the extension has no public static $SPAN_DRAWN")
    }
    val method = mutableClassDefBy(draw.definingClass).methods.single {
        it.name == draw.name && it.parameterTypes.map(Any::toString) == SPAN_DRAW && it.returnType == "V"
    }
    return EmojiSpanDraw(method, at, paint)
}

/**
 * In front of the span's typeface read, hands the span, what its draw was handed and the paint it
 * draws with to the extension, in the paint parameter's place, and returns when the extension drew
 * the emoji. Otherwise the span draws as before; the answer left in the paint parameter is never read.
 */
internal fun drawEmojiSpans(found: EmojiSpanDraw) {
    val method = found.method
    val last = method.parameterRegister(SPAN_DRAW.lastIndex)
    method.addInstructionsWithLabels(
        found.at,
        """
            move-object/from16 $last, v${found.paint}
            invoke-static/range { p0 .. $last }, $SPAN_DRAWN
            move-result $last
            if-eqz $last, :keep
            return-void
        """,
        ExternalLabel("keep", method.getInstruction(found.at)),
    )
}

/**
 * Finds the setText each of [PLAIN_TEXT_VIEWS] declares and checks it before anything changes: an
 * instance method taking the text and its buffer type, where nothing jumps to the start, the hook's
 * place, and the text's register fits move-result-object. A view this build doesn't have, or one
 * that doesn't declare its own setText, is left out, as every view is in a build without them.
 */
internal fun BytecodePatchContext.findViewTexts(): List<MutableMethod> {
    val found = PLAIN_TEXT_VIEWS.mapNotNull { type ->
        classDefByOrNull(type)?.methods?.singleOrNull {
            it.name == "setText" && it.returnType == "V" && it.parameterTypes.map(Any::toString) == SET_TEXT
        }
    }
    for (setText in found) {
        val where = "${setText.definingClass}->setText"
        if (AccessFlags.STATIC.isSet(setText.accessFlags) || setText.implementation == null) refuse("$where isn't a view's own setText")
        if (0 in setText.jumpTargets()) refuse("a jump lands on the start of $where")
        if (setText.parameterRegisterNumber(0) > 255) refuse("$where keeps its text in a register past what the hook can write")
    }
    if (found.isNotEmpty() && classDefByOrNull(EMOJI_FONTS)?.methods?.any {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == VIEW_TEXT &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } != true
    ) {
        refuse("the extension has no public static $VIEW_TEXT")
    }
    return found.map { setText ->
        mutableClassDefBy(setText.definingClass).methods.single {
            it.name == "setText" && it.returnType == "V" && it.parameterTypes.map(Any::toString) == SET_TEXT
        }
    }
}

/**
 * First thing in each view's setText, the text goes to the extension and the view goes on with its
 * answer: the text itself, or a copy that draws each emoji in the chosen pack or file.
 */
internal fun layViewEmoji(found: List<MutableMethod>) {
    for (method in found) {
        val text = method.parameterRegister(0)
        method.addInstructions(
            0,
            """
                invoke-static/range { $text .. $text }, $VIEW_TEXT
                move-result-object $text
            """,
        )
    }
}

/** Compose's paragraph constructor, the field write keeping its text, and that write's registers and field. */
internal class ComposeParagraph(val method: MutableMethod, val at: Int, val text: Int, val holder: Int, val field: String)

/**
 * Finds Compose's paragraph (AndroidParagraphIntrinsics) and checks it before anything changes: the
 * one constructor asking EmojiCompat's [process] that writes a CharSequence field of its own class,
 * and writes it once. Compose builds the paragraph's text there, through EmojiCompat only when
 * EmojiCompat loaded its font and the style allows it, keeps it in that field and lays it out with a
 * constructor taking [LAYOUT_INTRINSICS]. The hook goes right after the write, where nothing jumps:
 * from there the code runs straight to its return and hands the text it kept to that constructor, so
 * what Compose measures, lays out and keeps is the hook's answer. A build without one, as one without
 * Compose would be, is left out like a text view it lacks; every declared build has it.
 */
internal fun BytecodePatchContext.findComposeParagraph(process: Method): ComposeParagraph? {
    val asked = "${process.definingClass}->${process.name}(${process.parameterTypes.joinToString("")})${process.returnType}"
    val found = classesCalling(process.definingClass, process.name).flatMap { it.methods }.filter {
        it.name == "<init>" && it.calls(asked) && it.textKept().isNotEmpty()
    }
    if (found.isEmpty()) return null
    val paragraph = found.singleOrNull()
        ?: refuse("expected one constructor asking $asked and keeping a CharSequence, Compose's paragraph, found ${found.size}")
    val where = "${paragraph.definingClass}-><init>"
    val code = paragraph.implementation?.instructions?.toList().orEmpty()
    val at = paragraph.textKept().singleOrNull() ?: refuse("$where keeps its text ${paragraph.textKept().size} times, not once")
    val write = code[at] as TwoRegisterInstruction
    val end = (at until code.size).firstOrNull { code[it].opcode == Opcode.RETURN_VOID }
        ?: refuse("$where never returns after it keeps its text")
    val rest = code.subList(at + 1, end)
    if (rest.isEmpty() || rest.any { it is OffsetInstruction || !it.opcode.canContinue() }) {
        refuse("$where doesn't run straight from keeping its text to its return")
    }
    if (rest.none { instruction ->
            val called = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            instruction.opcode == Opcode.INVOKE_DIRECT && called?.name == "<init>" &&
                called.parameterTypes.map(Any::toString) == LAYOUT_INTRINSICS && write.registerA in instruction.namedRegisters()
        }
    ) {
        refuse("$where doesn't lay out the text it keeps")
    }
    if (at + 1 in paragraph.jumpTargets()) refuse("a jump lands right after $where keeps its text")
    if (classDefByOrNull(EMOJI_FONTS)?.methods?.any {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == COMPOSE_TEXT &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } != true
    ) {
        refuse("the extension has no public static $COMPOSE_TEXT")
    }
    val parameters = paragraph.parameterTypes.map(Any::toString)
    val method = mutableClassDefBy(paragraph.definingClass).methods.single {
        it.name == "<init>" && it.parameterTypes.map(Any::toString) == parameters
    }
    return ComposeParagraph(method, at, write.registerA, write.registerB, (code[at] as ReferenceInstruction).reference.toString())
}

/** The places this constructor writes a CharSequence field of its own class. */
private fun Method.textKept(): List<Int> {
    val code = implementation?.instructions?.toList().orEmpty()
    return code.indices.filter { at ->
        val field = (code[at] as? ReferenceInstruction)?.reference as? FieldReference
        code[at].opcode == Opcode.IPUT_OBJECT && field?.definingClass == definingClass && field.type == CHAR_SEQUENCE
    }
}

/**
 * Right after Compose's paragraph keeps its text, hands it to the extension and keeps the answer in
 * the same register and field: the text itself, or one that draws each emoji in the chosen pack or
 * file, measured with the paragraph (#946). The write's own registers fit the range form and iput.
 */
internal fun layComposeEmoji(found: ComposeParagraph) {
    val text = "v${found.text}"
    found.method.addInstructions(
        found.at + 1,
        """
            invoke-static/range { $text .. $text }, $COMPOSE_TEXT
            move-result-object $text
            iput-object $text, v${found.holder}, ${found.field}
        """,
    )
}

/** A text layout handing its text to TextLayoutBuilder, the text's parameter and the hook it goes to. */
internal class BuilderText(val method: MutableMethod, val text: Int, val hook: String)

/**
 * Finds the two text layouts that hand their text to fbui's TextLayoutBuilder and checks them before
 * anything changes. The builder's setText is the one instance method taking a CharSequence that loads
 * [NULL_SPAN]. Its callers are Litho's text layout, a static method answering a Layout that starts
 * with [LITHO_LAYOUT_START] (a comment's body), and rendercore's, a static method answering a Layout
 * that takes [RENDERCORE_LAYOUT] (RCTextView, a comment's Reply line). In each, setText is handed the
 * one CharSequence parameter, still in its own register there, nothing jumps to the start, the hook's
 * place, and the parameter's register fits move-result-object. Both setText calls sit among branches
 * landing on them, so the hook goes at the start, where the text is still the parameter. A build
 * without the builder is left out like a text view it lacks; every declared build has it.
 */
internal fun BytecodePatchContext.findBuilderTexts(): List<BuilderText> {
    val setters = classesLoadingString(NULL_SPAN).flatMap { it.methods }.filter { loadsString(it, NULL_SPAN) }
    if (setters.isEmpty()) return emptyList()
    val setText = setters.singleOrNull() ?: refuse("expected one method loading \"$NULL_SPAN\", found ${setters.size}")
    val set = "${setText.definingClass}->${setText.name}($CHAR_SEQUENCE)V"
    if (AccessFlags.STATIC.isSet(setText.accessFlags) || setText.returnType != "V" ||
        setText.parameterTypes.map(Any::toString) != listOf(CHAR_SEQUENCE)
    ) {
        refuse("${setText.definingClass}->${setText.name}, TextLayoutBuilder's setText, doesn't take a CharSequence")
    }
    val callers = classesCalling(setText.definingClass, setText.name, listOf(CHAR_SEQUENCE), "V").flatMap { it.methods }
        .filter { it.calls(set) }
    fun layout(route: String, shape: (List<String>) -> Boolean) = callers.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == LAYOUT && shape(it.parameterTypes.map(Any::toString))
    }.let { it.singleOrNull() ?: refuse("expected one static $route text layout handing its text to $set, found ${it.size}") }
    val litho = layout("Litho") { it.take(LITHO_LAYOUT_START.size) == LITHO_LAYOUT_START && it.count { type -> type == CHAR_SEQUENCE } == 1 }
    val rendercore = layout("rendercore") { types ->
        types.size == RENDERCORE_LAYOUT.size && RENDERCORE_LAYOUT.indices.all { RENDERCORE_LAYOUT[it] == "*" || RENDERCORE_LAYOUT[it] == types[it] }
    }
    return listOf(litho to LITHO_TEXT, rendercore to RENDERCORE_TEXT).map { (layout, hook) -> builderText(layout, set, hook) }
}

/** Checks [layout] hands its one CharSequence parameter to [set] untouched and that [hook] is there to take it. */
private fun BytecodePatchContext.builderText(layout: Method, set: String, hook: String): BuilderText {
    val parameters = layout.parameterTypes.map(Any::toString)
    val where = "${layout.definingClass}->${layout.name}"
    val text = parameters.indexOf(CHAR_SEQUENCE)
    val register = layout.parameterRegisterNumber(text)
    val code = layout.implementation?.instructions?.toList().orEmpty()
    val sets = code.indices.filter { (code[it] as? ReferenceInstruction)?.reference?.toString() == set }
    if (sets.isEmpty() || sets.any { code[it].namedRegisters().getOrNull(1) != register }) {
        refuse("$where doesn't hand its text, parameter $text, to $set")
    }
    layout.requireParameterIntact(PATCH, text, sets)
    if (0 in layout.jumpTargets()) refuse("a jump lands on the start of $where")
    if (register > 255) refuse("$where keeps its text in v$register, past what the hook can write")
    if (classDefByOrNull(EMOJI_FONTS)?.methods?.any {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == hook &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } != true
    ) {
        refuse("the extension has no public static $hook")
    }
    val method = mutableClassDefBy(layout.definingClass).methods.single {
        it.name == layout.name && it.parameterTypes.map(Any::toString) == parameters && it.returnType == layout.returnType
    }
    return BuilderText(method, text, hook)
}

/**
 * First thing in each text layout, the text goes to the extension and the layout goes on with its
 * answer: the text itself, or a copy that draws each emoji in the chosen pack or file, which the
 * builder measures with the line and keys any layout it keeps by (#946).
 */
internal fun layBuilderEmoji(found: List<BuilderText>) {
    for (layout in found) {
        val text = layout.method.parameterRegister(layout.text)
        layout.method.addInstructions(
            0,
            """
                invoke-static/range { $text .. $text }, ${layout.hook}
                move-result-object $text
            """,
        )
    }
}

/** A caption's layout, where it builds its StaticLayout, and the text's register there. */
internal class CaptionText(val method: MutableMethod, val at: Int, val text: Int)

/**
 * Finds the caption layouts IgTextLayoutView draws and checks them before anything changes. The
 * view takes a Layout already built, off the main thread, so no setText ever sees a caption's text.
 * The params those layouts are built from are the class of the one method loading [INVALID_LAYOUT],
 * an instance method making a StaticLayout of a CharSequence. The caption layouts are the methods
 * taking a post ([FEED_MEDIA]) and answering a Layout that read the params' paint and build a
 * StaticLayout with [CAPTION_LAYOUT], once each: three up to 457, two on 458, which merged the two
 * search caption layouts into one (`LX/02f5;->A01` on 386421780). The hook goes right
 * before that constructor, where nothing jumps, the text's register fits move-result-object, and
 * nothing reads the register after the constructor, so only the layout gets the hook's answer. A
 * build without the params is left out like a text view it lacks.
 */
internal fun BytecodePatchContext.findCaptionTexts(): List<CaptionText> {
    val builds = classesLoadingString(INVALID_LAYOUT).flatMap { it.methods }.filter { loadsString(it, INVALID_LAYOUT) }
    if (builds.isEmpty()) return emptyList()
    val build = builds.singleOrNull() ?: refuse("expected one method loading \"$INVALID_LAYOUT\", found ${builds.size}")
    val params = build.definingClass
    if (AccessFlags.STATIC.isSet(build.accessFlags) || build.returnType != STATIC_LAYOUT ||
        build.parameterTypes.map(Any::toString) != listOf(CHAR_SEQUENCE)
    ) {
        refuse("$params->${build.name}, the text layout params' build, doesn't make a StaticLayout of a CharSequence")
    }
    val found = classesCalling(STATIC_LAYOUT, "<init>", CAPTION_LAYOUT, "V").flatMap { it.methods }.filter {
        FEED_MEDIA in it.parameterTypes.map(Any::toString) && (it.returnType == LAYOUT || it.returnType == STATIC_LAYOUT) &&
            it.readsPaintOf(params) && it.calls(CAPTION_INIT)
    }
    if (found.isEmpty()) refuse("no method taking a post builds a StaticLayout with the paint of $params, the text layout params")
    if (classDefByOrNull(EMOJI_FONTS)?.methods?.any {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == LAYOUT_TEXT &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } != true
    ) {
        refuse("the extension has no public static $LAYOUT_TEXT")
    }
    return found.map { layout ->
        val where = "${layout.definingClass}->${layout.name}"
        val code = layout.implementation?.instructions?.toList().orEmpty()
        val sites = code.indices.filter { (code[it] as? ReferenceInstruction)?.reference?.toString() == CAPTION_INIT }
        val at = sites.singleOrNull() ?: refuse("$where builds a StaticLayout ${sites.size} times, not once")
        val text = code[at].namedRegisters()[1]
        if (at in layout.jumpTargets()) refuse("a jump lands where $where builds its StaticLayout")
        if (text > 255) refuse("$where keeps its text in v$text, past what the hook can write")
        if (layout.readsAfter(at, text).isNotEmpty()) refuse("$where reads its text, v$text, after it builds its StaticLayout")
        val parameters = layout.parameterTypes.map(Any::toString)
        val method = mutableClassDefBy(layout.definingClass).methods.single {
            it.name == layout.name && it.parameterTypes.map(Any::toString) == parameters && it.returnType == layout.returnType
        }
        CaptionText(method, at, text)
    }
}

/** Whether this method reads a TextPaint field of [params]. */
private fun Method.readsPaintOf(params: String): Boolean = implementation?.instructions?.any {
    val field = (it as? ReferenceInstruction)?.reference as? FieldReference
    it.opcode == Opcode.IGET_OBJECT && field?.definingClass == params && field.type == TEXT_PAINT
} == true

/**
 * Right before each caption's StaticLayout is built, the text goes to the extension and the layout
 * is built from its answer: the text itself, or a copy that draws each emoji in the chosen pack or
 * file, measured with the line so the caption keeps its line height (#946).
 */
internal fun layCaptionEmoji(found: List<CaptionText>) {
    for (caption in found) {
        val text = "v${caption.text}"
        caption.method.addInstructions(
            caption.at,
            """
                invoke-static/range { $text .. $text }, $LAYOUT_TEXT
                move-result-object $text
            """,
        )
    }
}

private fun Method.calls(reference: String): Boolean = implementation?.instructions?.any {
    (it as? ReferenceInstruction)?.reference?.toString() == reference
} == true

private val MOVES = setOf(Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16)
private val EQUALITY = setOf(Opcode.IF_EQ, Opcode.IF_NE)

private fun Method.holds(string: String): Boolean = implementation?.instructions?.any {
    (it.opcode == Opcode.CONST_STRING || it.opcode == Opcode.CONST_STRING_JUMBO) &&
        ((it as ReferenceInstruction).reference as StringReference).string == string
} == true
