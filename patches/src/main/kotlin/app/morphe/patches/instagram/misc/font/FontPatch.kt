/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.font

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
import app.morphe.patches.instagram.misc.extension.classesCallingInto
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.stories.sharedpost.MEDIA_WIDTH_ERROR
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Font"

internal const val FONTS = "$EXTENSION_PACKAGE/misc/Fonts;"
internal const val PRISM_TYPEFACE = "$FONTS->prismTypeface(Landroid/graphics/Typeface;)Landroid/graphics/Typeface;"
internal const val PRISM_ANSWER = "$FONTS->prismAnswer(Landroid/graphics/Typeface;Landroid/graphics/Typeface;)Landroid/graphics/Typeface;"
internal const val TEXT_VIEW = "$FONTS->textView(Landroid/widget/TextView;)V"
internal const val RESOURCE_FONT = "$FONTS->resourceFont(Landroid/content/Context;I)Landroid/graphics/Typeface;"
internal const val EMOJI_TYPEFACE = "$FONTS->emojiTypeface(Landroid/graphics/Typeface;)Landroid/graphics/Typeface;"
internal const val EMOJI_NAME = "$FONTS->emojiName(Ljava/lang/String;)Ljava/lang/String;"
internal const val PRISM_PAINT = "$FONTS->prismPaint(Landroid/graphics/Paint;)V"
internal const val COMPOSE_TYPEFACE = "$FONTS->composeTypeface(Ljava/lang/Object;)Ljava/lang/Object;"
internal const val CARD_PAINT = "$FONTS->cardPaint(Landroid/graphics/Paint;)V"
internal const val CARD_TEXT = "$FONTS->cardText(Ljava/lang/Object;)V"
internal const val LAYOUT_TYPEFACE = "$FONTS->layoutTypeface(Landroid/graphics/Typeface;)Landroid/graphics/Typeface;"

/** What Litho's TextLayoutBuilder logs when a phone's font breaks Paint.setTypeface, held only in its setTypeface. */
internal const val LAYOUT_MARKER = "Hit OEM font NPE in Paint.setTypeface, keeping previous typeface"

/** What the sticker of a post shared to a story is built from, besides the context and drawables. */
internal val CARD_STICKER_PARAMETERS = listOf(
    "Lcom/instagram/common/typedurl/ImageUrl;",
    "Lcom/instagram/model/mediatype/MediaType;",
    "Lcom/instagram/model/mediatype/ProductType;",
)

/** Compose's font resolver, which AndroidX keeps by name. */
internal const val FONT_FAMILY_RESOLVER = "Landroidx/compose/ui/text/font/FontFamilyResolverImpl;"

/** What Compose's paragraph says when the Typeface it resolved is null, held only where it resolves one. */
internal const val TYPEFACE_CAST = "null cannot be cast to non-null type android.graphics.Typeface"

/** Instagram's emoji, a name its build keeps, and the image name it gives each emoji picture. */
internal const val IG_EMOJI = "Lcom/instagram/ui/emoji/Emoji;"
internal const val IMAGE_URL = "Lcom/instagram/common/typedurl/SimpleImageUrl;"
internal const val IMAGE_URL_INIT = "$IMAGE_URL-><init>(Ljava/lang/String;)V"

/** What starts the name of a sheet of emoji pictures. No other class loads it. */
internal const val EMOJI_SHEET_MARKER = "emoji-sprite-sheet-api"

/** The name Instagram's own emoji renderer gives the span it builds. No other class holds it. */
internal const val EMOJI_MARKER = "FacebookEmoji"

/** What AndroidX's ResourcesCompat says when a font resource won't load. No other class holds it. */
internal const val FONT_RESOURCE_MARKER = "Font resource ID #0x"

/** What Instagram's Prism font helper logs when a TextView won't take a text appearance. No other class holds it. */
internal const val PRISM_MARKER = "IgdsPrismFontHelper_setTextAppearance_UnsupportedOperationException"

/** Instagram's own TextView, a name its build keeps, and the static that sets each one up. */
internal const val IG_TEXT_VIEW = "Lcom/instagram/common/ui/base/IgTextView;"
internal const val INITIALIZE =
    "Lcom/instagram/common/ui/base/IgTextViewUtils;->initialize(Landroid/widget/TextView;Landroid/content/Context;Landroid/util/AttributeSet;)V"

internal const val TEXT_SIZE = "$EXTENSION_PACKAGE/misc/TextSize;"
internal const val SIZED = "$TEXT_SIZE->sized(Landroid/content/res/Configuration;)Landroid/content/res/Configuration;"

/** Instagram's base screen, a name its build keeps. It keeps the screen's resources, which are Instagram's own. */
internal const val IG_ACTIVITY = "Lcom/instagram/base/activity/IgActivity;"

/** How Instagram's own resources take a configuration: Resources' own, which they override. */
internal const val RESOURCES_UPDATE =
    "Landroid/content/res/Resources;->updateConfiguration(Landroid/content/res/Configuration;Landroid/util/DisplayMetrics;)V"

/** What Instagram's own resources call as they take a configuration, emptying what they kept from the last. */
internal const val EVICT_ALL = "Landroid/util/LruCache;->evictAll()V"

private const val TYPEFACE = "Landroid/graphics/Typeface;"
private const val TYPEFACE_REPOSITORY = "Lcom/instagram/common/util/typeface/TypefaceRepository;"
private const val CONTEXT = "Landroid/content/Context;"
private const val STRING = "Ljava/lang/String;"
private const val INTEGER = "Ljava/lang/Integer;"

/**
 * How [helper] names a font's weight: the type its one static (Typeface, boolean) method answers, an
 * Integer up to 459 and its own enum on 460 (`LX/08Tm;` on 386614099).
 */
internal fun fontWeight(helper: ClassDef): String = helper.methods.filter {
    AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(Any::toString) == listOf(TYPEFACE, "Z")
}.map { it.returnType }.distinct().singleOrNull { it.startsWith("L") } ?: INTEGER
private const val RESOURCES = "Landroid/content/res/Resources;"
private const val CONFIGURATION = "Landroid/content/res/Configuration;"
private const val DISPLAY_METRICS = "Landroid/util/DisplayMetrics;"
private const val PAINT = "Landroid/graphics/Paint;"
private const val OBJECT = "Ljava/lang/Object;"
private const val SET_TYPEFACE = "$PAINT->setTypeface($TYPEFACE)$TYPEFACE"
private const val TEXT_PAINT = "Landroid/text/TextPaint;"
private const val DRAWABLE = "Landroid/graphics/drawable/Drawable;"

/**
 * Instagram's text draws in the phone's font or a font file picked in HushGram settings. Included
 * in the default selection with Instagram's font chosen, which changes nothing (#166, #5).
 *
 * Instagram's newer design draws its text in Prism Sans. Its font helper loads the regular,
 * semibold and bold weights once each, as it's first used or later on first ask, and keeps them in
 * three static fields that every Prism text reads. The patch hands each Typeface to the extension
 * before it's kept, and it answers the chosen font at the same weight and slant. The helper's
 * lookup by weight, which the Litho text of the comments sheet asks (a comment's body and time
 * among it), answers the fallback it's handed, the phone's sans, when Prism Sans is off or a
 * weight won't load, so each of its answers goes through the extension too (#965). Each IgTextView,
 * Instagram's own TextView, also goes to the extension right after Instagram sets it up, so text
 * outside Prism takes the chosen font too.
 *
 * Compose text, a profile's bio on 451 among it (#166), loads Prism Sans by itself, from the font
 * resources through AndroidX's ResourcesCompat.getFont(Context, int). The extension answers that
 * call first, with the chosen font for a Prism Sans resource and nothing for any other, which
 * then loads as before.
 *
 * Instagram draws some emoji as pictures rather than text: the row above the comment box, reactions
 * and the like (#166). It draws each in the Typeface its own emoji lookup answers, null on current
 * Android, which means the phone's emoji. Each answer goes through the extension, which gives a
 * picked font file instead, so an emoji font picked as the Font reaches those too. Instagram picks
 * the lookup's class when it starts (its emoji renderer or one that answers nothing), so the patch
 * changes the calls, not either class. Instagram keeps those pictures across restarts by the start of
 * their names, single emoji and sheets of six alike, so each name also goes through the extension
 * before it's used, which adds the picked file's mark there.
 *
 * Text size, which ships with this patch, sets the font scale in the resources the application and
 * each screen hand out. Those are Instagram's own, which keep a configuration of their own, and a
 * change of the phone's settings (turning the phone among them) has Instagram copy the phone's
 * configuration into them, so captions came back at the phone's size (#782). Each configuration they
 * take goes through the extension first, which answers it at the saved size.
 *
 * With Prism Sans off for the session, the helper's styling of a Paint sets nothing when it's
 * handed no Typeface, and the feed lays its captions out with such a paint, so they drew in the
 * phone's font under a picked file (#1042). The paint goes to the extension as the styling
 * returns. Compose text gets no font family of Instagram's then either, so Compose answers the
 * phone's sans for the Messages chat's bubbles; each Typeface Compose resolves for a paragraph
 * goes through the extension before it's used.
 *
 * Litho and Bloks text, a post's author and its comment rows among it, lays itself out through
 * Litho's TextLayoutBuilder, which sets the Typeface it's handed on its paint, the phone's sans at
 * the text's style when the text names none. None of the hooks above reach it, so that text drew
 * in the phone's font under a picked file (#1042). The Typeface goes through the extension as the
 * builder's setTypeface starts.
 *
 * A post shared to a story is drawn as a sticker whose text Instagram gives no Typeface: the
 * composer's paint for the caption and the sticker's own paints and text drawables, the account's
 * name among them, so they drew in the phone's font under a picked file (#1032). Each goes to the
 * extension right after it's made, before any text is laid out with it. A video post or a reel
 * shared to a story is drawn as another sticker, which also sets Instagram's sans serif medium on
 * its text after making it (#1088): its paints and text drawables go to the extension as they're
 * made and again after each Typeface is set on them.
 */
@Suppress("unused")
val fontPatch = bytecodePatch(
    name = "Font",
    description = "Lets you pick the font Instagram's text uses: Instagram's own, your phone's, or a .ttf or .otf " +
        "file. Restart Instagram to see a change. Starts on Instagram's font. Pick one in HushGram settings > Layout.",
    default = true,
) {
    category("Interface")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("font")
        val textScale = findTextScaleSite()
        val text = findTextFontSites()
        val layout = findLayoutTypefaceSite()
        val cards = findCardTextSites()
        val media = findSharedMediaTextSites((cards.paints + cards.texts).mapTo(HashSet()) { it.method.definingClass })
        // The card's places first: swapFonts finds its own places as it writes, so they stay right.
        hookCardText(cards)
        media?.let { hookCardText(it) }
        swapFonts()
        keepTextScale(textScale)
        hookTextFonts(text)
        hookLayoutTypeface(layout)
        enableStatus("font")
    }
}

private fun refuse(why: String): Nothing = throw PatchException("$PATCH: $why")

/** One write of a Prism Sans Typeface into the helper's fields: where it is and the register written. */
internal class PrismWrite(val method: Method, val at: Int, val register: Int)

/** One answer of the helper's lookup by weight: the return-object and the register it returns. */
internal class PrismAnswer(val at: Int, val register: Int)

/** One call to the emoji lookup: where it is and the register its answer is moved into, the next instruction. */
internal class EmojiCall(val method: Method, val at: Int, val register: Int)

/** Where an emoji picture's name becomes its image name: the constructor call and the register holding the name. */
internal class EmojiNaming(val method: Method, val at: Int, val register: Int)

/** Every method the patch changes, found and checked before anything changes. */
internal class FontSites(
    val writes: List<PrismWrite>,
    val weightLookup: Method,
    val answers: List<PrismAnswer>,
    val fallback: Int,
    val textViewInit: Method,
    val initializeAt: Int,
    val view: Int,
    val getFont: Method,
    val emojiCalls: List<EmojiCall>,
    val emojiNames: List<EmojiNaming>,
)

/**
 * Finds the helper and IgTextView's set-up and checks the extension.
 *
 * The helper is the one class holding [PRISM_MARKER]. Its three static Typeface fields that
 * aren't final are where it keeps Prism Sans, one per weight. Each is written once in its static
 * initializer and once in the instance (Context) Typeface getter that loads it when it's still
 * empty, with the answer of a load the move-result right before the write takes in. 454 also
 * inlines that getter into other methods of the helper (`LX/01zB;->A09` and `A0E` on 386014758),
 * so a write elsewhere counts when it keeps the answer of the same load the getter makes. Any
 * other write means a build this wasn't written for.
 *
 * The helper's lookup by weight is its one instance (Context, Typeface, Integer) Typeface method
 * (`LX/00xE;->A09` on 386314341). It answers the field for the weight asked, or the Typeface it was
 * handed when Prism Sans is off for the session or the weight won't load. That Typeface has to
 * still be in its parameter's register at each answer, and every register the hook reads has to
 * fit a call's four bits.
 *
 * IgTextView's set-up is the one call in [IG_TEXT_VIEW] to [INITIALIZE], from an instance method,
 * with an instruction after it that nothing jumps to, so whatever runs next has the view in the
 * register the call was given. It was a static until 460, which calls it on the helper's one
 * instance, so the view comes second there (IgTextView.init on 386614099).
 *
 * ResourcesCompat is the one class holding [FONT_RESOURCE_MARKER], and getFont(Context, int) its one
 * static (Context, int) Typeface method. It needs a register of its own for the extension's answer.
 *
 * Instagram's emoji renderer is the one class holding [EMOJI_MARKER] (an abstract base on 452, with the
 * lookup in its one subclass), and its emoji lookup the one instance (String) Typeface method in that
 * class or its subclasses. Instagram calls the lookup through the interface the renderer shares with
 * the class that answers nothing, so the calls found are those to the lookup by the name of any
 * class of that family or any of their interfaces, each with its answer moved into a register
 * by the next instruction. There has to be at least one.
 *
 * A single emoji picture's name comes from the one static (String, String) method of [IG_EMOJI]
 * that answers an [IMAGE_URL], and a sheet's from the one static method answering an [IMAGE_URL]
 * from an [IG_EMOJI] in the classes loading [EMOJI_SHEET_MARKER]. Each makes its [IMAGE_URL] once,
 * from a String in a register, with nothing jumping to that call.
 */
internal fun BytecodePatchContext.findFontSites(): FontSites {
    val helpers = classesHolding(PRISM_MARKER)
    val helper = helpers.singleOrNull() ?: refuse("expected one class holding \"$PRISM_MARKER\", found ${helpers.size}")
    val fields = helper.staticFields.filter { it.type == TYPEFACE && !AccessFlags.FINAL.isSet(it.accessFlags) }
        .map { it.name }.toSet()
    if (fields.size != 3) refuse("${helper.type} keeps ${fields.size} Typefaces that can change, not one per weight")

    val writes = helper.methods.flatMap { method ->
        method.code().withIndex().filter { (_, instruction) -> instruction.writes(helper.type, fields) }
            .map { (at, instruction) -> PrismWrite(method, at, (instruction as OneRegisterInstruction).registerA) }
    }
    for (field in fields) {
        val into = writes.filter { (it.method.code()[it.at] as ReferenceInstruction).field().name == field }
        val inStatic = into.filter { it.method.name == "<clinit>" }
        val inGetter = into.filter { it.method.isTypefaceGetter() }
        val load = inGetter.singleOrNull()?.loader()
        val inlined = into - inStatic.toSet() - inGetter.toSet()
        if (inStatic.size != 1 || inGetter.size != 1 || load == null || inlined.any { it.loader() != load }) {
            refuse("${helper.type}->$field is written ${into.size} times, not once as it starts and once by its getter and its copies")
        }
    }

    val byWeight = helper.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == TYPEFACE &&
            it.parameterTypes.map(Any::toString) == listOf(CONTEXT, TYPEFACE, fontWeight(helper))
    }
    val weightLookup = byWeight.singleOrNull()
        ?: refuse("expected one instance (Context, Typeface, weight) Typeface in ${helper.type}, found ${byWeight.size}")
    val lookupAt = "${helper.type}->${weightLookup.name}"
    val answers = weightLookup.code().withIndex().filter { (_, instruction) -> instruction.opcode == Opcode.RETURN_OBJECT }
        .map { (at, instruction) -> PrismAnswer(at, (instruction as OneRegisterInstruction).registerA) }
    if (answers.isEmpty()) refuse("$lookupAt answers nothing")
    weightLookup.requireParameterIntact(PATCH, 1, answers.map { it.at })
    val fallback = weightLookup.parameterRegisterNumber(1)
    if (fallback > 15 || answers.any { it.register > 15 }) refuse("$lookupAt keeps its answer or fallback past v15")

    val textView = classDefByOrNull(IG_TEXT_VIEW) ?: refuse("this build has no $IG_TEXT_VIEW")
    val calls = textView.methods.flatMap { method ->
        method.code().withIndex().filter { (_, instruction) -> instruction.calls(INITIALIZE) }.map { (at, _) -> method to at }
    }
    val (init, at) = calls.singleOrNull()
        ?: refuse("expected one call to $INITIALIZE in $IG_TEXT_VIEW, found ${calls.size}")
    val where = "${init.definingClass}->${init.name}"
    if (AccessFlags.STATIC.isSet(init.accessFlags)) refuse("$where, which sets up the view, is static")
    val call = init.code()[at]
    val handed = (call as? FiveRegisterInstruction)?.run { listOf(registerC, registerD, registerE, registerF).take(registerCount) }
    val view = when {
        call.opcode == Opcode.INVOKE_STATIC && handed?.size == 3 -> handed[0]
        call.opcode == Opcode.INVOKE_VIRTUAL && handed?.size == 4 -> handed[1]
        else -> refuse("$where doesn't hand $INITIALIZE the view, its Context and its attributes")
    }
    if (at + 1 >= init.code().size || at + 1 in init.jumpTargets()) {
        refuse("$where has no instruction after $INITIALIZE that only it leads to")
    }

    val compats = classesHolding(FONT_RESOURCE_MARKER)
    val compat = compats.singleOrNull() ?: refuse("expected one class holding \"$FONT_RESOURCE_MARKER\", found ${compats.size}")
    val getters = compat.methods.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == TYPEFACE &&
            it.parameterTypes.map(Any::toString) == listOf(CONTEXT, "I")
    }
    val getFont = getters.singleOrNull()
        ?: refuse("expected one static (Context, int) Typeface in ${compat.type}, found ${getters.size}")
    if (getFont.code().isEmpty() || getFont.localRegisterCount() < 1) {
        refuse("${compat.type}->${getFont.name} has no register free for the extension's answer")
    }

    val renderers = classesHolding(EMOJI_MARKER)
    val renderer = renderers.singleOrNull() ?: refuse("expected one class holding \"$EMOJI_MARKER\", found ${renderers.size}")
    val family = withSubclasses(renderer)
    val lookups = family.flatMap { it.methods }.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == TYPEFACE &&
            it.parameterTypes.map(Any::toString) == listOf(STRING)
    }
    val emojiLookup = lookups.singleOrNull()
        ?: refuse("expected one (String) Typeface in ${renderer.type} or its subclasses, found ${lookups.size}")
    val emojiCalls = family.flatMap { listOf(it.type) + it.interfaces.map(Any::toString) }.distinct().flatMap { contract ->
        val lookup = "$contract->${emojiLookup.name}($STRING)$TYPEFACE"
        classesCalling(contract, emojiLookup.name).flatMap { caller ->
            caller.methods.flatMap { method ->
                val code = method.code()
                code.withIndex().filter { (_, instruction) -> instruction.calls(lookup) }.map { (at, _) ->
                    val moved = code.getOrNull(at + 1)
                    if (moved?.opcode != Opcode.MOVE_RESULT_OBJECT) {
                        refuse("${method.definingClass}->${method.name} doesn't keep the emoji lookup's answer at $at")
                    }
                    EmojiCall(method, at, (moved as OneRegisterInstruction).registerA)
                }
            }
        }
    }
    if (emojiCalls.isEmpty()) refuse("nothing calls ${renderer.type}->${emojiLookup.name}, by itself or its interfaces")

    val emoji = classDefByOrNull(IG_EMOJI) ?: refuse("this build has no $IG_EMOJI")
    val singles = emoji.methods.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == IMAGE_URL &&
            it.parameterTypes.map(Any::toString) == listOf(STRING, STRING)
    }
    val single = singles.singleOrNull()
        ?: refuse("expected one static (String, String) image name in $IG_EMOJI, found ${singles.size}")
    val sheets = classesLoadingString(EMOJI_SHEET_MARKER).flatMap { it.methods }.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == IMAGE_URL && IG_EMOJI in it.parameterTypes.map(Any::toString)
    }
    val sheet = sheets.singleOrNull()
        ?: refuse("expected one static image name for a sheet of emoji, found ${sheets.size}")
    val emojiNames = listOf(single, sheet).map { namer ->
        val where = "${namer.definingClass}->${namer.name}"
        val made = namer.code().withIndex().filter { (_, instruction) -> instruction.calls(IMAGE_URL_INIT) }
        val (at, call) = made.singleOrNull() ?: refuse("$where makes ${made.size} image names, not one")
        if (call.opcode != Opcode.INVOKE_DIRECT || call !is FiveRegisterInstruction || call.registerCount != 2) {
            refuse("$where doesn't make its image name from one register")
        }
        if (at in namer.jumpTargets()) refuse("$where has a jump to where it makes its image name")
        EmojiNaming(namer, at, call.registerD)
    }

    requireHooks(PRISM_TYPEFACE, PRISM_ANSWER, TEXT_VIEW, RESOURCE_FONT, EMOJI_TYPEFACE, EMOJI_NAME)
    return FontSites(writes, weightLookup, answers, fallback, init, at, view, getFont, emojiCalls, emojiNames)
}

/**
 * Each Typeface the helper keeps goes through Fonts.prismTypeface first, at the write's own label,
 * since the helper's empty path jumps straight to the write with null. The latest write in each
 * method goes in first, so the earlier ones keep their places. Each answer of the lookup by weight
 * goes through Fonts.prismAnswer with the fallback it was handed, also at its own label, since the
 * empty path jumps to the answer; its writes and answers go in together, latest first. Then
 * Fonts.textView gets each IgTextView right after Instagram sets it up. The range form takes any
 * register. Last,
 * ResourcesCompat.getFont answers the extension's Typeface when there is one, and loads the
 * resource as before when it answers null. Each answer of Instagram's emoji lookup goes through
 * Fonts.emojiTypeface right after it's moved into its register, the latest call in each method first,
 * and each emoji picture's name goes through Fonts.emojiName right before it becomes an image name.
 */
internal fun BytecodePatchContext.swapFonts() {
    val found = findFontSites()
    val swaps = found.writes.map { write ->
        Triple(
            mutable(write.method), write.at,
            """
                invoke-static/range { v${write.register} .. v${write.register} }, $PRISM_TYPEFACE
                move-result-object v${write.register}
            """,
        )
    } + found.answers.map { answer ->
        Triple(
            mutable(found.weightLookup), answer.at,
            """
                invoke-static { v${answer.register}, v${found.fallback} }, $PRISM_ANSWER
                move-result-object v${answer.register}
            """,
        )
    }
    for ((method, here) in swaps.groupBy { it.first }) {
        for ((_, at, code) in here.sortedByDescending { it.second }) method.addInstructionsAtControlFlowLabel(at, code)
    }
    mutable(found.textViewInit).addInstructions(
        found.initializeAt + 1,
        "invoke-static/range { v${found.view} .. v${found.view} }, $TEXT_VIEW",
    )
    val getFont = mutable(found.getFont)
    getFont.addInstructionsWithLabels(
        0,
        """
            invoke-static { p0, p1 }, $RESOURCE_FONT
            move-result-object v0
            if-eqz v0, :resource
            return-object v0
        """,
        ExternalLabel("resource", getFont.getInstruction(0)),
    )
    for ((method, calls) in found.emojiCalls.groupBy { it.method }) {
        val mutable = mutable(method)
        for (call in calls.sortedByDescending { it.at }) {
            mutable.addInstructions(
                call.at + 2,
                """
                    invoke-static/range { v${call.register} .. v${call.register} }, $EMOJI_TYPEFACE
                    move-result-object v${call.register}
                """,
            )
        }
    }
    for (naming in found.emojiNames) {
        mutable(naming.method).addInstructions(
            naming.at,
            """
                invoke-static/range { v${naming.register} .. v${naming.register} }, $EMOJI_NAME
                move-result-object v${naming.register}
            """,
        )
    }
}

/**
 * Finds where Instagram's own resources take a configuration and checks the extension (#782).
 *
 * [IG_ACTIVITY] keeps its screen's resources in one instance field of Instagram's own Resources
 * class (`07Aw` on 386214574, `07p2` on 386214562, `07Cb` on 386214575). Its class or one above it
 * extends Resources itself (`07B0`, `07p3`, `07Cc`) and keeps the configuration: its instance
 * (Configuration, DisplayMetrics) updateConfiguration empties the caches it drew with
 * ([EVICT_ALL]) and hands the configuration on to [RESOURCES_UPDATE]. The application's resources
 * are a class below the same one. Nothing may jump to its first instruction, where the hook goes.
 */
internal fun BytecodePatchContext.findTextScaleSite(): Method {
    val activity = classDefByOrNull(IG_ACTIVITY) ?: refuse("this build has no $IG_ACTIVITY")
    val kept = activity.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }
        .mapNotNull { resourcesAbove(it.type) }.distinctBy { it.type }
    val resources = kept.singleOrNull()
        ?: refuse("expected $IG_ACTIVITY to keep one kind of Instagram's own resources, found ${kept.size}")
    val updates = resources.methods.filter {
        it.name == "updateConfiguration" && !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
            it.parameterTypes.map(Any::toString) == listOf(CONFIGURATION, DISPLAY_METRICS)
    }
    val update = updates.singleOrNull() ?: refuse("${resources.type} doesn't take a configuration itself")
    val where = "${resources.type}->updateConfiguration"
    val code = update.code()
    if (code.none { it.calls(EVICT_ALL) }) refuse("$where doesn't empty its caches, so it isn't the one that keeps a configuration")
    if (code.none { (it.opcode == Opcode.INVOKE_SUPER || it.opcode == Opcode.INVOKE_SUPER_RANGE) && it.calls(RESOURCES_UPDATE) }) {
        refuse("$where doesn't hand the configuration on to Resources")
    }
    if (0 in update.jumpTargets()) refuse("$where has a jump to its first instruction")
    // p1, the configuration, is moved into, which takes a register below 256.
    if (update.implementation!!.registerCount - 2 > 255) refuse("$where has too many registers to take the answer back")
    if (classDefByOrNull(TEXT_SIZE)?.methods?.any {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == SIZED &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } != true
    ) {
        refuse("the extension has no public static $SIZED")
    }
    return update
}

/** Each configuration Instagram's own resources take goes through TextSize.sized first, and they keep its answer. */
internal fun BytecodePatchContext.keepTextScale(update: Method) {
    mutable(update).addInstructions(
        0,
        """
            invoke-static/range { p1 .. p1 }, $SIZED
            move-result-object p1
        """,
    )
}

/** A return a hook goes in front of, at its own label, and the register it answers. */
internal class TextReturn(val at: Int, val register: Int)

/**
 * Text the Prism Sans hooks never reach: the helper's styling of a Paint [styler], with the paint in
 * [stylerPaint] at each of [stylerReturns], and Compose's resolving of a paragraph's Typeface
 * [resolver], answered at each of [resolved].
 */
internal class TextFontSites(
    val styler: Method,
    val stylerReturns: List<Int>,
    val stylerPaint: Int,
    val resolver: Method,
    val resolved: List<TextReturn>,
)

/**
 * Finds the text the Prism Sans hooks don't reach and checks the extension, reading only (#1042).
 *
 * The helper's styling of a Paint is its one instance (Context, Paint, Typeface, weight) void
 * method (`LX/00xE;->A0C` on 386314341), which sets the paint's Typeface. With Prism Sans off for
 * the session and no Typeface handed to it, as for the feed's caption paint, it returns with nothing
 * set. The paint has to still be in its parameter's register at each return.
 *
 * Compose's resolving of a paragraph's Typeface is the one instance invoke of four Objects
 * answering an Object (`LX/04n2;->invoke` on 386314341, AndroidParagraphIntrinsics' resolveTypeface
 * lambda) that calls a static method of [FONT_FAMILY_RESOLVER] and loads [TYPEFACE_CAST]. Each of its
 * answers takes the hook's answer back, which needs a register below 256.
 */
internal fun BytecodePatchContext.findTextFontSites(): TextFontSites {
    val helpers = classesHolding(PRISM_MARKER)
    val helper = helpers.singleOrNull() ?: refuse("expected one class holding \"$PRISM_MARKER\", found ${helpers.size}")
    val stylers = helper.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
            it.parameterTypes.map(Any::toString) == listOf(CONTEXT, PAINT, TYPEFACE, fontWeight(helper))
    }
    val styler = stylers.singleOrNull()
        ?: refuse("expected one instance (Context, Paint, Typeface, weight) void in ${helper.type}, found ${stylers.size}")
    val stylerAt = "${helper.type}->${styler.name}"
    val styling = styler.code()
    if (styling.none { it.calls(SET_TYPEFACE) }) refuse("$stylerAt never sets a Paint's Typeface")
    val stylerReturns = styling.indices.filter { styling[it].opcode == Opcode.RETURN_VOID }
    if (stylerReturns.isEmpty()) refuse("$stylerAt never returns")
    styler.requireParameterIntact(PATCH, 1, stylerReturns)

    val resolvers = classesCallingInto(FONT_FAMILY_RESOLVER).flatMap { it.methods }.filter { method ->
        method.name == "invoke" && !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == OBJECT &&
            method.parameterTypes.map(Any::toString) == List(4) { OBJECT } &&
            method.code().any { it.opcode == Opcode.INVOKE_STATIC && it.callee()?.definingClass == FONT_FAMILY_RESOLVER } &&
            loadsString(method, TYPEFACE_CAST)
    }
    val resolver = resolvers.singleOrNull()
        ?: refuse("expected one Compose lambda resolving a paragraph's Typeface, found ${resolvers.size}")
    val resolverAt = "${resolver.definingClass}->${resolver.name}"
    val resolved = resolver.code().withIndex().filter { (_, instruction) -> instruction.opcode == Opcode.RETURN_OBJECT }
        .map { (at, instruction) -> TextReturn(at, (instruction as OneRegisterInstruction).registerA) }
    if (resolved.isEmpty()) refuse("$resolverAt answers nothing")
    if (resolved.any { it.register > 255 }) refuse("$resolverAt answers from a register past v255")

    requireHooks(PRISM_PAINT, COMPOSE_TYPEFACE)
    return TextFontSites(styler, stylerReturns, styler.parameterRegisterNumber(1), resolver, resolved)
}

/**
 * The helper's paint goes to Fonts.prismPaint at each return of its styling, and each Typeface
 * Compose resolves for a paragraph goes through Fonts.composeTypeface before it's answered. Each
 * goes in at the return's own label, since a branch lands on it, the latest first, so the earlier
 * ones keep their places. The range form takes any register.
 */
internal fun BytecodePatchContext.hookTextFonts(sites: TextFontSites) {
    val styler = mutable(sites.styler)
    val paint = sites.stylerPaint
    for (at in sites.stylerReturns.sortedDescending()) {
        styler.addInstructionsAtControlFlowLabel(at, "invoke-static/range { v$paint .. v$paint }, $PRISM_PAINT")
    }
    val resolver = mutable(sites.resolver)
    for (answer in sites.resolved.sortedByDescending { it.at }) {
        resolver.addInstructionsAtControlFlowLabel(
            answer.at,
            """
                invoke-static/range { v${answer.register} .. v${answer.register} }, $COMPOSE_TYPEFACE
                move-result-object v${answer.register}
            """,
        )
    }
}

/**
 * Finds Litho's TextLayoutBuilder setTypeface and checks the extension, reading only (#1042): the
 * one instance (Typeface) void (`LX/08dV;->A08` on 386614099) of the one class holding
 * [LAYOUT_MARKER], which sets the Paint's Typeface. Nothing may jump to its first instruction,
 * where the hook goes.
 */
internal fun BytecodePatchContext.findLayoutTypefaceSite(): Method {
    val builders = classesHolding(LAYOUT_MARKER)
    val builder = builders.singleOrNull() ?: refuse("expected one class holding \"$LAYOUT_MARKER\", found ${builders.size}")
    val setters = builder.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
            it.parameterTypes.map(Any::toString) == listOf(TYPEFACE) && it.code().any { instruction -> instruction.calls(SET_TYPEFACE) }
    }
    val setter = setters.singleOrNull()
        ?: refuse("expected one instance (Typeface) void setting a Paint's Typeface in ${builder.type}, found ${setters.size}")
    if (0 in setter.jumpTargets()) refuse("${builder.type}->${setter.name} has a jump to its first instruction")
    if (setter.parameterRegisterNumber(0) > 255) refuse("${builder.type}->${setter.name} takes its Typeface past v255")
    requireHooks(LAYOUT_TYPEFACE)
    return setter
}

/** The Typeface TextLayoutBuilder is handed goes through Fonts.layoutTypeface before anything reads it. */
internal fun BytecodePatchContext.hookLayoutTypeface(setter: Method) {
    val typeface = setter.parameterRegisterNumber(0)
    mutable(setter).addInstructions(
        0,
        """
            invoke-static/range { v$typeface .. v$typeface }, $LAYOUT_TYPEFACE
            move-result-object v$typeface
        """,
    )
}

/**
 * Something made in [method] and held in [register] from right after [at]: the move-result taking in
 * what the call before it made, or a TextPaint's own constructor building it in place.
 */
internal class MadeText(val method: Method, val at: Int, val register: Int)

/** The paints ([paints]) and text drawables ([texts]) the card of a post shared to a story draws its text with. */
internal class CardTextSites(val paints: List<MadeText>, val texts: List<MadeText>)

/**
 * Finds the card a post shared to a story draws and every paint and text drawable it makes for its
 * text, reading only (#1032), and checks the extension.
 *
 * The story composer is the class loading [MEDIA_WIDTH_ERROR] (`LX/0TYA;` on 386314341), and the
 * card is the one sticker drawable it builds, through the one constructor taking a post's ImageUrl
 * and types (`LX/0H7a;`). Where the composer builds it, it makes the caption's TextPaint with the
 * one static (int) TextPaint call there, before laying the caption out. The sticker's own methods
 * make more paints with such calls, and its text drawables, the account's name among them, with
 * static (Context, int) calls answering a Drawable that keeps one TextPaint (`LX/08PP;`). Each is
 * taken in by a move-result, and nothing may jump right past that, where its hook goes. Some
 * builds make the paints in place instead (386314340 inlines the maker as `new TextPaint(int)`),
 * and those are read the same way, right after the constructor. 460's x86 build has the composer
 * call a maker taking nothing ([isFixedPaintMaker]).
 */
internal fun BytecodePatchContext.findCardTextSites(): CardTextSites {
    val composers = classesLoadingString(MEDIA_WIDTH_ERROR)
    if (composers.isEmpty()) refuse("no class loads \"$MEDIA_WIDTH_ERROR\"")
    val building = composers.flatMap { it.methods }.filter { method -> method.code().any { it.callee()?.isCardSticker() == true } }
    val constructors = building.flatMap { it.code() }.mapNotNull { it.callee()?.takeIf { call -> call.isCardSticker() } }
        .distinctBy { it.toString() }
    val constructor = constructors.singleOrNull()
        ?: refuse("found ${constructors.size} sticker constructors taking a post's ImageUrl and types, needs 1")
    val sticker = constructor.definingClass
    if (!isDrawable(sticker)) refuse("$sticker is not a Drawable")
    val stickerClass = classDefByOrNull(sticker) ?: refuse("this build has no $sticker")

    val captions = building.flatMap { method -> paintsMadeIn(method) }
    if (captions.size != 1) refuse("found ${captions.size} TextPaints made where the composer builds $sticker, needs 1")
    val made = stickerClass.methods.filter { it.implementation != null }
    val paints = made.flatMap { method -> paintsMadeIn(method) }
    if (paints.isEmpty()) refuse("$sticker makes no TextPaint of its own")
    val drawables = HashMap<String, Boolean>()
    val texts = made.flatMap { method ->
        madeIn(method) { call ->
            call.parameterTypes.map(Any::toString) == listOf(CONTEXT, "I") &&
                drawables.getOrPut(call.returnType) { isTextDrawable(call.returnType) }
        }
    }
    if (texts.isEmpty()) refuse("$sticker makes no text drawable")

    requireHooks(CARD_PAINT, CARD_TEXT)
    return CardTextSites(captions + paints, texts)
}

/**
 * Each paint goes to Fonts.cardPaint and each text drawable to Fonts.cardText right after the
 * move-result taking it in, the latest first in each method, so the earlier ones keep their places.
 * The range form takes any register.
 */
internal fun BytecodePatchContext.hookCardText(sites: CardTextSites) {
    val hooks = sites.paints.map { it to CARD_PAINT } + sites.texts.map { it to CARD_TEXT }
    for (inMethod in hooks.groupBy { (site, _) -> site.method.key() }.values) {
        val method = mutable(inMethod.first().first.method)
        for ((site, hook) in inMethod.sortedByDescending { (site, _) -> site.at }) {
            method.addInstructions(site.at + 1, "invoke-static/range { v${site.register} .. v${site.register} }, $hook")
        }
    }
}

/**
 * What the stickers a story draws a shared post or reel as name themselves, the card's among them:
 * `story-igtv-metadata-sticker-` for a video post (0CYC on 460's 386614099) and
 * `story-reels-metadata-sticker-` for the card and a reel shown full size (0CXh, 0J1D).
 */
internal val SHARED_MEDIA_STICKER_IDS = listOf("story-igtv-metadata-sticker-", "story-reels-metadata-sticker-")

/**
 * Finds the text of the stickers a story draws a video post or a reel as, the ones besides the card
 * and outside the classes [card] whose methods the card's own hooks go in (#1088), so no method is
 * hooked from places read before another pass moved them, reading only, or null after the patch log
 * says why, so the card keeps its hooks
 * without them. They're the Drawables naming themselves with one of [SHARED_MEDIA_STICKER_IDS], and
 * the rows they build whose constructor makes a text drawable (0CYZ, the account's name and the
 * line under it). Each paint and text drawable they make goes to the extension as the card's do,
 * and so does each one they set a Typeface on afterwards: the video post's sticker gives its text
 * Instagram's sans serif medium (0562.A0G, TypefaceRepository) after making it, which put the name
 * back in Instagram's font.
 */
internal fun BytecodePatchContext.findSharedMediaTextSites(card: Set<String>): CardTextSites? {
    return try {
        val stickers = SHARED_MEDIA_STICKER_IDS.flatMap { classesLoadingString(it) }.distinctBy { it.type }
            .filter { it.type !in card && isDrawable(it.type) }
        if (stickers.isEmpty()) refuse("no Drawable names itself ${SHARED_MEDIA_STICKER_IDS.joinToString(" or ")} besides $card")
        val drawables = HashMap<String, Boolean>()
        fun makesText(method: Method) = madeIn(method) { call ->
            call.parameterTypes.map(Any::toString) == listOf(CONTEXT, "I") && drawables.getOrPut(call.returnType) { isTextDrawable(call.returnType) }
        }
        val built = stickers.flatMap { it.methods }.flatMap { method -> method.code().filter { it.opcode == Opcode.NEW_INSTANCE } }
            .map { ((it as ReferenceInstruction).reference as TypeReference).type }.toSet()
        val rows = built.filter { it !in card && stickers.none { sticker -> sticker.type == it } }.mapNotNull { classDefByOrNull(it) }
            .filter { row -> row.methods.any { it.name == "<init>" && makesText(it).isNotEmpty() } }
        val made = (stickers + rows).flatMap { it.methods }.filter { it.implementation != null }
        val faces = made.associateWith { facesSetIn(it, drawables) }
        val paints = made.flatMap { paintsMadeIn(it) + faces.getValue(it).first }
        val texts = made.flatMap { makesText(it) + faces.getValue(it).second }
        if (texts.isEmpty()) refuse("the video and reel stickers make no text drawable")
        requireHooks(CARD_PAINT, CARD_TEXT)
        CardTextSites(paints, texts)
    } catch (changed: PatchException) {
        patchLog.warning("${changed.message}. A video post or reel shared to a story keeps Instagram's font on its name.")
        null
    }
}

/**
 * Each Typeface [method] sets on a paint (Paint.setTypeface, as [first]) or on a text drawable (its
 * one-Typeface setter answering nothing, or a static helper setting one on it, as [second]), read right after the call, or right after the
 * move-result taking in setTypeface's answer, with the paint's or drawable's register, refusing one
 * something jumps right past or whose move-result writes over that register.
 */
private fun BytecodePatchContext.facesSetIn(method: Method, drawables: HashMap<String, Boolean>): Pair<List<MadeText>, List<MadeText>> {
    val code = method.code()
    val paints = mutableListOf<MadeText>()
    val texts = mutableListOf<MadeText>()
    var targets: Set<Int>? = null
    for (at in code.indices) {
        if (code[at].opcode == Opcode.INVOKE_STATIC || code[at].opcode == Opcode.INVOKE_STATIC_RANGE) {
            val drawable = faceHelperDrawable(code[at], drawables) ?: continue
            if (at + 1 in (targets ?: method.jumpTargets().also { targets = it })) refuse("something jumps right past ${method.key()} setting a Typeface at $at")
            texts += MadeText(method, at, drawable)
            continue
        }
        if (code[at].opcode != Opcode.INVOKE_VIRTUAL && code[at].opcode != Opcode.INVOKE_VIRTUAL_RANGE) continue
        val call = code[at].callee() ?: continue
        if (call.parameterTypes.map(Any::toString) != listOf(TYPEFACE)) continue
        val paint = call.toString() == SET_TYPEFACE || (call.name == "setTypeface" && call.definingClass == TEXT_PAINT)
        val text = !paint && call.returnType == "V" && drawables.getOrPut(call.definingClass) { isTextDrawable(call.definingClass) }
        if (!paint && !text) continue
        val owner = (code[at] as? FiveRegisterInstruction)?.registerC ?: (code[at] as RegisterRangeInstruction).startRegister
        val after = if (code.getOrNull(at + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT) at + 1 else at
        if (after != at && (code[after] as OneRegisterInstruction).registerA == owner) refuse("${method.key()} writes over what it set a Typeface on at $after")
        if (after + 1 in (targets ?: method.jumpTargets().also { targets = it })) refuse("something jumps right past ${method.key()} setting a Typeface at $at")
        (if (paint) paints else texts) += MadeText(method, after, owner)
    }
    return paints to texts
}

/**
 * The register of the text drawable a static helper answering nothing sets a Typeface on, or null
 * for any other call: one taking a Typeface or a TypefaceRepository and exactly one text drawable,
 * as 460's x86 reel sticker hands its name to 0BUB.A1U (08Xa, TypefaceRepository, 0JoY) on 386614100,
 * where arm64 calls the drawable's own Typeface setter.
 */
private fun BytecodePatchContext.faceHelperDrawable(call: Instruction, drawables: HashMap<String, Boolean>): Int? {
    val helper = call.callee() ?: return null
    val parameters = helper.parameterTypes.map(Any::toString)
    if (helper.returnType != "V" || parameters.none { it == TYPEFACE || it == TYPEFACE_REPOSITORY }) return null
    val drawable = parameters.indices.filter { at ->
        parameters[at].startsWith("LX/") && drawables.getOrPut(parameters[at]) { isTextDrawable(parameters[at]) }
    }.singleOrNull() ?: return null
    val slot = parameters.take(drawable).sumOf { if (it == "J" || it == "D") 2 else 1 }
    return (call as? FiveRegisterInstruction)?.let { listOf(it.registerC, it.registerD, it.registerE, it.registerF, it.registerG)[slot] }
        ?: ((call as RegisterRangeInstruction).startRegister + slot)
}

/** Each static call [maker] accepts in [method] whose answer a move-result takes in, refusing one something jumps right past. */
private fun madeIn(method: Method, maker: (MethodReference) -> Boolean): List<MadeText> {
    val code = method.code()
    val made = (0 until code.size - 1).filter { at ->
        val call = code[at]
        (call.opcode == Opcode.INVOKE_STATIC || call.opcode == Opcode.INVOKE_STATIC_RANGE) &&
            call.callee()?.let(maker) == true && code[at + 1].opcode == Opcode.MOVE_RESULT_OBJECT
    }
    if (made.isEmpty()) return emptyList()
    val targets = method.jumpTargets()
    return made.map { at ->
        if (at + 2 in targets) refuse("something jumps right after ${method.key()} takes in what it made at ${at + 1}")
        MadeText(method, at + 1, (code[at + 1] as OneRegisterInstruction).registerA)
    }
}

/** A static (int) TextPaint maker, as Instagram's paint helpers are. */
private fun MethodReference.isPaintMaker() = returnType == TEXT_PAINT && parameterTypes.map(Any::toString) == listOf("I")

/**
 * Whether [call] is a paint maker that took its flags in: a static taking nothing whose own body
 * builds one TextPaint with `new TextPaint(int)`, as 460's x86 composer calls (0BUB.A0V on
 * 386614100, which always builds an antialiased one).
 */
private fun BytecodePatchContext.isFixedPaintMaker(call: MethodReference): Boolean =
    call.returnType == TEXT_PAINT && call.parameterTypes.isEmpty() &&
        classDefByOrNull(call.definingClass)?.methods?.singleOrNull {
            it.name == call.name && it.returnType == TEXT_PAINT && it.parameterTypes.isEmpty()
        }?.code()?.count { it.callee()?.isPaintConstructor() == true } == 1

/**
 * Each TextPaint [method] makes: through a static (int) TextPaint maker or one keeping its flags
 * to itself, or in place with `new TextPaint(int)` where Redex inlined that maker, read right after
 * its constructor (the register it built), refusing one something jumps right past.
 */
private fun BytecodePatchContext.paintsMadeIn(method: Method): List<MadeText> {
    val code = method.code()
    val built = code.indices.filter { at ->
        (code[at].opcode == Opcode.INVOKE_DIRECT || code[at].opcode == Opcode.INVOKE_DIRECT_RANGE) &&
            code[at].callee()?.isPaintConstructor() == true
    }
    val inPlace = if (built.isEmpty()) emptyList() else {
        val targets = method.jumpTargets()
        built.map { at ->
            if (at + 1 in targets) refuse("something jumps right after ${method.key()} builds a TextPaint at $at")
            val call = code[at]
            val paint = (call as? FiveRegisterInstruction)?.registerC ?: (call as RegisterRangeInstruction).startRegister
            MadeText(method, at, paint)
        }
    }
    return (madeIn(method) { it.isPaintMaker() || isFixedPaintMaker(it) } + inPlace).sortedBy { it.at }
}

/** TextPaint's own (int) constructor, which Instagram's paint makers call. */
private fun MethodReference.isPaintConstructor() =
    definingClass == TEXT_PAINT && name == "<init>" && parameterTypes.map(Any::toString) == listOf("I")

/** The constructor of the sticker drawable a post shared to a story is drawn as. */
private fun MethodReference.isCardSticker() =
    name == "<init>" && parameterTypes.map(Any::toString).containsAll(CARD_STICKER_PARAMETERS)

/** Whether [type] is a Drawable, its own class or one above it. */
private fun BytecodePatchContext.isDrawable(type: String): Boolean =
    DRAWABLE in generateSequence(type) { classDefByOrNull(it)?.superclass }.take(16)

/** Whether [type] is a Drawable keeping exactly one TextPaint in its instance fields, its superclasses' included. */
private fun BytecodePatchContext.isTextDrawable(type: String): Boolean {
    if (!type.startsWith("L") || !isDrawable(type)) return false
    val chain = generateSequence(classDefByOrNull(type)) { classDef -> classDef.superclass?.let { classDefByOrNull(it) } }.take(16)
    return chain.sumOf { classDef -> classDef.fields.count { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == TEXT_PAINT } } == 1
}

private fun Method.key(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

/** Throws unless each of [hooks] is a public static method of the extension's Fonts. */
private fun BytecodePatchContext.requireHooks(vararg hooks: String) {
    val declared = classDefByOrNull(FONTS)?.methods
        ?.filter { AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags) }
        ?.map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }.orEmpty()
    for (hook in hooks) if (hook !in declared) refuse("the extension has no public static $hook")
}

/** The class at or above [type] that extends Resources itself, when [type] is one of the app's below it. */
private fun BytecodePatchContext.resourcesAbove(type: String): ClassDef? {
    var at = type
    repeat(16) {
        val classDef = classDefByOrNull(at) ?: return null
        if (classDef.superclass == RESOURCES) return classDef
        at = classDef.superclass ?: return null
    }
    return null
}

/**
 * [root] and every class below it. Instagram 452 split the emoji renderer in two: the class
 * holding [EMOJI_MARKER] became an abstract base, and the emoji lookup moved to its one subclass.
 */
private fun BytecodePatchContext.withSubclasses(root: ClassDef): List<ClassDef> {
    val all = mutableListOf<ClassDef>()
    classDefForEach { all += it }
    val family = mutableListOf(root)
    while (true) {
        val seen = family.mapTo(HashSet()) { it.type }
        val more = all.filter { it.superclass in seen && it.type !in seen }
        if (more.isEmpty()) return family
        family += more
    }
}

private fun BytecodePatchContext.mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
            it.returnType == method.returnType
    }

/** An instance (Context) Typeface: how the helper loads one weight when its field is still empty. */
private fun Method.isTypefaceGetter(): Boolean = !AccessFlags.STATIC.isSet(accessFlags) && returnType == TYPEFACE &&
    parameterTypes.map(Any::toString) == listOf(CONTEXT)

/** The method whose answer this write keeps, taken in by the move-result right before it, or null. */
private fun PrismWrite.loader(): String? {
    val code = method.code()
    val moved = code.getOrNull(at - 1) ?: return null
    if (moved.opcode != Opcode.MOVE_RESULT_OBJECT || (moved as OneRegisterInstruction).registerA != register) return null
    return ((code.getOrNull(at - 2) as? ReferenceInstruction)?.reference as? MethodReference)?.toString()
}

private fun Instruction.writes(type: String, fields: Set<String>): Boolean =
    opcode == Opcode.SPUT_OBJECT && (this as ReferenceInstruction).field().let { it.definingClass == type && it.name in fields }

private fun ReferenceInstruction.field(): FieldReference = reference as FieldReference

private fun Instruction.calls(reference: String): Boolean =
    ((this as? ReferenceInstruction)?.reference as? MethodReference)?.toString() == reference

private fun Instruction.callee(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()
