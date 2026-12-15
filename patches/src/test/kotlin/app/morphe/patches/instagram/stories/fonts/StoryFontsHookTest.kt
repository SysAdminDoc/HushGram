/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.fonts

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StoryFontsHookTest {
    private val format = "Lfixture/Format;"
    private val formats = "Lfixture/Formats;"
    private val kindType = "Lfixture/FileKind;"
    private val controller = "Lfixture/Controller;"
    private val applier = "Lfixture/Apply;"
    private val string = "Ljava/lang/String;"
    private val named = "$formats->named($string$string)$format"
    private val copy = "$format->copy(Lfixture/Look;Lfixture/Kind;$format$string$string$string$string${string}I)$format"
    private val kind = "$kindType->A00:$kindType"
    private val rowOf = "$controller->rowOf($format$controller)I"
    private val apply = "$applier->apply(Landroid/widget/EditText;$format)V"
    private val textDrawable = "Lfixture/TextDrawable;"
    private val lineDrawable = "Lfixture/LineDrawable;"
    private val chars = "Ljava/lang/CharSequence;"
    private val layout = "$textDrawable->layout(${chars}Z)Landroid/text/StaticLayout;"
    private val measure = "$lineDrawable->measure($lineDrawable$chars)Ljava/lang/Object;"
    private val list = "$controller->formats()Ljava/util/ArrayList;"
    private val mask = 0x7ffff7f
    private val labelId = "$format->labelId:Ljava/lang/Integer;"
    private val descriptionId = "$format->descriptionId:Ljava/lang/Integer;"
    private val labelText = "$format->labelText:$string"
    private val descriptionText = "$format->descriptionText:$string"
    private val premiumName = "$format->name:$string"
    private val premiumCheck = "$formats->premium($string)Z"
    private val textSticker = "Lfixture/TextSticker;"
    private val stickerSet = "Lfixture/StickerSet;"
    private val pill = "Lfixture/Pill;"
    private val builder = "Lfixture/Builder;"
    private val build = "$builder->build()$textSticker"
    private val styler = "Lfixture/Styler;->style(Landroid/content/Context;${textSticker}F)V"
    private val mentionMaker = "Lfixture/Mention;->make(Landroid/content/Context;)$stickerSet"
    private val hashtagMaker = "Lfixture/Hashtag;->make(Landroid/content/Context;)$stickerSet"
    private val locationMaker = "Lfixture/Location;->make(Landroid/content/Context;Landroid/graphics/Typeface;)$stickerSet"
    private val catalog = "Lfixture/Catalog;->looks(Landroid/content/Context;)V"
    private val pillMade = "$pill-><init>(Landroid/content/Context;Landroid/graphics/Typeface;)V"
    private val setTypeface = "Landroid/graphics/Paint;->setTypeface(Landroid/graphics/Typeface;)Landroid/graphics/Typeface;"

    /** The hooks the patch writes and the stub it fills are in the StoryFonts the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(STORY_FONTS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(FORMATS, ROW, "$STORY_FONTS->$IMPORTED_FONT(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
            "$STORY_FONTS->$NATIVE_PREMIUM(Ljava/lang/Object;)I", STICKER_TEXT, STICKER_FACE)) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
        val emoji = ExtensionDex.classDef(STORY_EMOJI).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(EMOJI_APPLIED, EMOJI_DRAWING)) {
            assertTrue("$hook is not in the extension: $emoji", hook.substringAfter("->") in emoji)
        }
    }

    /**
     * The stub makes a format the way the import does and names it after the file, every return of
     * the editor's list hands it over first, the editor's row lookup asks first, the apply says
     * which text box, and the sticker's layout and its line measure hand over their text first and
     * lay out what comes back.
     */
    @Test
    fun theStubAndTheHooksGoIn() {
        val context = PatchContexts.of(classes())
        val originalBoundary = context.method("$controller->rows()V").code().map { it.opcode to it.referenceText() }
        val originalPredicate = context.method(premiumCheck).code().map { it.opcode to it.referenceText() }

        context.addStoryFonts()

        val stub = context.mutableClassDefBy(STORY_FONTS).methods.single { it.name == IMPORTED_FONT }.code()
        assertEquals(listOf(named, copy), stub.mapNotNull { it.call()?.toString() })
        assertEquals(kind, stub.firstNotNullOf { it.field() }.toString())
        assertEquals(IMPORT_FONT, stub[1].referenceText())
        assertEquals(mask, stub.filterIsInstance<NarrowLiteralInstruction>().last().narrowLiteral)
        assertEquals(Opcode.RETURN_OBJECT, stub.last().opcode)
        assertNamesTheFile(context, stub, listOf(labelId, descriptionId, labelText, descriptionText), "the stub")
        assertPremiumReader(context, premiumName, premiumCheck)
        assertEquals("the native boundary is not changed", originalBoundary,
            context.method("$controller->rows()V").code().map { it.opcode to it.referenceText() })
        assertEquals("the native predicate is not changed", originalPredicate,
            context.method(premiumCheck).code().map { it.opcode to it.referenceText() })

        val listed = context.method(list).code()
        val returns = listed.indices.filter { listed[it].opcode == Opcode.RETURN_OBJECT }
        assertEquals(2, returns.size)
        for (at in returns) {
            assertEquals(FORMATS, listed[at - 1].referenceText())
            assertEquals((listed[at] as OneRegisterInstruction).registerA, (listed[at - 1] as RegisterRangeInstruction).startRegister)
        }
        assertEquals("the branch to the second return goes through the hook", returns[1] - 1, listed.targetOf(2))

        val lookup = context.method(rowOf).code()
        assertEquals("the format it's handed", 3, (lookup[0] as TwoRegisterInstruction).registerB)
        assertEquals("the controller it's handed", 4, (lookup[1] as TwoRegisterInstruction).registerB)
        assertEquals(list, lookup[2].referenceText())
        assertEquals(ROW, lookup[4].referenceText())
        assertEquals(Opcode.IF_LTZ, lookup[6].opcode)
        assertEquals(Opcode.RETURN, lookup[7].opcode)
        assertEquals("Instagram's own body follows", Opcode.INVOKE_DIRECT, lookup[8].opcode)

        val applied = context.method(apply).code()
        assertEquals(EMOJI_APPLIED, applied[0].referenceText())
        assertEquals("the text box it's handed", 1, (applied[0] as RegisterRangeInstruction).startRegister)
        assertEquals(3, applied.size)

        val laidOut = context.method(layout).code()
        assertEquals(EMOJI_DRAWING, laidOut[0].referenceText())
        assertEquals("the text it's handed", 4, (laidOut[0] as RegisterRangeInstruction).startRegister)
        assertEquals(Opcode.MOVE_RESULT_OBJECT, laidOut[1].opcode)
        assertEquals("the text laid out is what comes back", 4, (laidOut[1] as OneRegisterInstruction).registerA)
        assertEquals("Instagram's own body follows", Opcode.CONST_4, laidOut[2].opcode)

        val measured = context.method(measure).code()
        assertEquals("the sticker's change to the line comes first", Opcode.INVOKE_VIRTUAL, measured[0].opcode)
        assertEquals(EMOJI_DRAWING, measured[2].referenceText())
        assertEquals("the changed line", 0, (measured[2] as RegisterRangeInstruction).startRegister)
        assertEquals("the line measured is what comes back", 0, (measured[3] as OneRegisterInstruction).registerA)
        assertEquals(LAYOUT_BUILDER, measured[7].referenceText())
    }

    /** A build the patch can't read fails at patch time, saying what it found, before anything is written. */
    @Test
    fun aBuildThePatchCantReadFailsBeforeAnythingChanges() {
        val cases = listOf(
            classes(importLoads = "OTHER_FONT") to "expected Instagram's one font import making an $IMPORT_FONT format, found 0",
            classes(imports = 2) to "expected Instagram's one font import making an $IMPORT_FONT format, found 2",
            classes(logs = "TextController") to "expected one story text editor reading its formats and logging \"$TEXT_FORMAT_CONTROLLER\", found 0",
            classes(listPrivate = false) to "$list is not the editor's own private list of formats",
            classes(rows = 0) to "expected the editor to find a format's row in one place, found 0",
            classes(rows = 2) to "expected the editor to find a format's row in one place, found 2",
            classes(applies = 0) to "expected the editor to apply a format to its text through one call, found 0",
            classes(applies = 2) to "expected the editor to apply a format to its text through one call, found 2",
            classes(stickers = 0) to "expected one story text sticker laying out its text with StaticLayout.Builder, found 0",
            classes(stickers = 2) to "expected one story text sticker laying out its text with StaticLayout.Builder, found 2",
            classes(drawable = false) to "expected one story text sticker laying out its text with StaticLayout.Builder, found 0",
            classes(changes = 2) to "expected $textDrawable to change its text before a layout in one method, found 2",
            classes(lineChanged = false) to "expected $textDrawable and its subclasses to lay out a line of its text with StaticLayout.Builder, found 0",
            classes(copyPublic = false) to "$copy is not public and static",
            classes(kindPublic = false) to "$kind is not a public static field",
            classes(labels = false) to "expected the editor to show the current font's name from one string id, found 0",
            classes(labelTexts = 2) to "expected the editor to show the current font's name from one text, found 2",
            classes(descriptions = false) to "expected the editor's fonts to read one more string id for a screen reader, found 0",
            classes(paidChecks = false) to "expected one native paid-font predicate and list boundary, found 0",
            classes(premiumPublic = false) to "the native paid-font name and predicate are not public",
            classes(premiumNamePublic = false) to "the native paid-font name and predicate are not public",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(expected, PatchException::class.java) { context.addStoryFonts() }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            val written = classes.map { it.type }.distinct().filter { it != STORY_FONTS }.flatMap { type -> context.mutableClassDefBy(type).methods }
                .filter { method -> method.code().any { it.referenceText() in setOf(FORMATS, ROW, EMOJI_APPLIED, EMOJI_DRAWING) } }
            assertTrue("$expected: something was written to $written", written.isEmpty())
            val stub = context.mutableClassDefBy(STORY_FONTS).methods.single { it.name == IMPORTED_FONT }.code()
            assertEquals("$expected: the stub was filled", listOf(Opcode.CONST_4, Opcode.RETURN_OBJECT), stub.map { it.opcode })
        }
    }

    /**
     * In each declared build Instagram's one font import, the editor's list, its row lookup and its
     * apply are found, and the mask the import copies with changes the kind and nothing else.
     */
    @Test
    fun eachDeclaredBuildTakesTheFonts() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildTakesTheFontsToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    /**
     * The mention maker's text drawable gets the font right after Instagram styles it, the hashtag
     * maker's right after its builder hands it back, and the location pill's Typeface is swapped in
     * front of its setTypeface, a branch onto it included. A method loading a look that answers no
     * drawable, the sticker set and the text drawables' own constructors are left alone.
     */
    @Test
    fun theStickerHooksGoIn() {
        val context = PatchContexts.of(stickerClasses())
        val found = context.findStickerFonts()
        assertEquals(2, found.texts.size)
        assertEquals(1, found.faces.size)

        context.addStickerFonts(found)

        val mention = context.method(mentionMaker).code()
        assertEquals(styler, mention[4].referenceText())
        assertEquals(STICKER_TEXT, mention[5].referenceText())
        assertEquals("the text drawable Instagram styled", 1, (mention[5] as RegisterRangeInstruction).startRegister)
        assertEquals("Instagram's own body follows", Opcode.NEW_INSTANCE, mention[6].opcode)

        val hashtag = context.method(hashtagMaker).code()
        assertEquals(build, hashtag[3].referenceText())
        assertEquals(Opcode.MOVE_RESULT_OBJECT, hashtag[4].opcode)
        assertEquals(STICKER_TEXT, hashtag[5].referenceText())
        assertEquals("the text drawable the builder handed back", (hashtag[4] as OneRegisterInstruction).registerA,
            (hashtag[5] as RegisterRangeInstruction).startRegister)

        val made = context.method(pillMade).code()
        assertEquals(STICKER_FACE, made[5].referenceText())
        assertEquals("the Typeface handed in", 3, (made[5] as RegisterRangeInstruction).startRegister)
        assertEquals(Opcode.MOVE_RESULT_OBJECT, made[6].opcode)
        assertEquals("the paint takes what comes back", 3, (made[6] as OneRegisterInstruction).registerA)
        assertEquals(setTypeface, made[7].referenceText())
        assertEquals("the branch onto the setTypeface goes through the swap", 5, made.targetOf(3))

        val untouched = listOf(catalog, "$textSticker-><init>()V", "$stickerSet-><init>()V", locationMaker)
        for (reference in untouched) {
            assertTrue("$reference was hooked", context.method(reference).code().none { it.referenceText() in setOf(STICKER_TEXT, STICKER_FACE) })
        }
    }

    /** A build whose stickers the patch can't read fails at patch time, saying what it found, before anything is written. */
    @Test
    fun aBuildWhoseStickersThePatchCantReadFailsBeforeAnythingChanges() {
        val cases = listOf(
            stickerClasses(locationLook = "location_sticker_other") to
                "expected a location sticker maker loading location_sticker_redesign_default, found 0",
            stickerClasses(mentionLooks = false) to
                "expected a mention sticker maker loading mention_sticker_gradient or mention_sticker_refresh_default, found 0",
            stickerClasses(hashtagBuilds = false) to
                "expected the hashtag sticker's text to get its font from a call or a Typeface its maker sets, found 0",
            stickerClasses(pillSetsTypeface = false) to
                "expected the location sticker's text to get its font from a call or a Typeface its maker sets, found 0",
            stickerClasses(jumpOntoText = true) to "$mentionMaker at 6, where its mention sticker's text gets its font",
            stickerClasses(wideTypeface = true) to "$pillMade sets its Typeface from v299, past what a move-result can write",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(expected, PatchException::class.java) { context.addStickerFonts(context.findStickerFonts()) }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            val written = classes.map { it.type }.distinct().filter { it != STORY_FONTS }.flatMap { type -> context.mutableClassDefBy(type).methods }
                .filter { method -> method.code().any { it.referenceText() in setOf(STICKER_TEXT, STICKER_FACE) } }
            assertTrue("$expected: something was written to $written", written.isEmpty())
        }
    }

    /**
     * In each build the patch covers, the hooks land where the contracts say: four mention texts the
     * older maker styles, two the newer one's builder hands back, six hashtag texts (four styled, two
     * built), the location pill's one Typeface and the newer mention styles' two. What the contracts
     * pick each Typeface's constructor by is that constructor's alone in the whole build: the highlight
     * sticker (0H7U on 386314341) has the pill's shape, setTypeface and PorterDuffXfermode, but not the
     * Locale the pill reads, and isn't hooked.
     */
    @Test
    fun eachBuildPutsThePickedFontOnStickers() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
            .map { it to it.name } + Fixtures.otherBuilds().map { it to it.parentFile.name }
        assertTrue("no build to check", bundles.isNotEmpty())
        for ((bundle, label) in bundles) stickers(bundle, label)
    }

    private fun stickers(bundle: File, label: String) {
        val holders = STICKER_LOOKS.values.flatten().flatMap { FixtureDex.classesLoading(bundle, it) }.distinctBy { it.type }
        val drawables = mutableListOf<ClassDef>()
        val seen = HashSet<String>()
        var newest = setOf(DRAWABLE)
        while (newest.isNotEmpty()) {
            val more = FixtureDex.subclasses(bundle, newest).filter { seen.add(it.type) }
            drawables += more
            newest = more.map { it.type }.toSet()
        }
        val classes = FixtureDex.withStringPools(bundle, (holders + drawables).distinctBy { it.type })
        val context = PatchContexts.of(classes + ExtensionDex.classDef(STORY_FONTS))

        val found = context.findStickerFonts()
        context.addStickerFonts(found)

        val redex = Regex("LX/[^;]+;")
        val hooked = (found.texts + found.faces).map { it.method.toString() }.distinct().associate { reference ->
            val code = context.method(reference).code()
            val texts = code.indices.filter { code[it].referenceText() == STICKER_TEXT }
            val faces = code.indices.filter { code[it].referenceText() == STICKER_FACE }
            for (at in texts) {
                val register = (code[at] as RegisterRangeInstruction).startRegister
                val before = code[at - 1]
                val handed = if (before.opcode == Opcode.MOVE_RESULT_OBJECT) (before as OneRegisterInstruction).registerA else before.arguments()[1]
                assertEquals("$label: $reference at $at hands over the text drawable", handed, register)
            }
            for (at in faces) {
                val register = (code[at] as RegisterRangeInstruction).startRegister
                assertEquals("$label: $reference at $at takes the answer back", register, (code[at + 1] as OneRegisterInstruction).registerA)
                assertEquals("$label: $reference at $at sets it", setTypeface, code[at + 2].referenceText())
                assertEquals("$label: $reference at $at sets the answer", register, code[at + 2].arguments()[1])
            }
            val name = reference.substringAfter("->").substringBefore("(").takeIf { it == "<init>" }.orEmpty()
            val hook = if (texts.isNotEmpty()) "stickerText" else "stickerFace"
            "$hook in $name(${reference.substringAfter("(")}".replace(redex, "LX/*;") to texts.size + faces.size
        }
        val session = "Lcom/instagram/common/session/UserSession;"
        val context0 = "Landroid/content/Context;"
        // The build's User: com.instagram.user.model.User up to 457, LX/05lX; on 458.
        val user = FixtureDex.models(bundle).user
        assertEquals(label, mapOf(
            "stickerText in ($context0${session}LX/*;)LX/*;" to 4,
            "stickerText in ($context0${session}LX/*;$string)LX/*;" to 2,
            // 459's hashtag maker takes one more switch, which it hands its builder (LX/0uqP;->A01 on 386513489).
            "stickerText in ($context0$session$string${string}FIZ)LX/*;" to 6,
            "stickerFace in <init>($context0${session}LX/*;[IIIII)V" to 1,
            "stickerFace in <init>(${context0}${user}Ljava/lang/Integer;$string${string}I)V".replace(redex, "LX/*;") to 2,
        ), hooked)

        val faced = found.faces.map { it.method.toString() }.distinct()
        val xfermode = "Landroid/graphics/PorterDuffXfermode;-><init>(Landroid/graphics/PorterDuff\$Mode;)V"
        val locale = "Landroid/content/res/Configuration;->locale:Ljava/util/Locale;"
        val sweep = "Landroid/graphics/SweepGradient;-><init>(FF[I[F)V"
        val rules = listOf(
            Regex(Regex.escape("$context0$session") + "LX/[^;]+;" + Regex.escape("[IIIII")) to listOf(setTypeface, xfermode, locale),
            Regex(Regex.escape("${context0}${user}Ljava/lang/Integer;$string${string}I")) to listOf(setTypeface, sweep),
        )
        for ((shape, holding) in rules) {
            val type = holding[1].substringBefore("->")
            val picked = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it == type } }) { method ->
                method.name == "<init>" && !AccessFlags.STATIC.isSet(method.accessFlags) &&
                    shape.matches(method.parameterTypes.joinToString("")) &&
                    holding.all { held -> method.code().any { it.referenceText() == held } }
            }.map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
            val hookedHere = faced.filter { shape.matches(it.substringAfter("(").substringBefore(")")) }
            assertEquals("$label: the rule holding ${holding.joinToString(" ")} picks the hooked constructor alone", hookedHere, picked)
        }
    }

    private fun builds(bundle: File, label: String) {
        val holders = (FixtureDex.classesLoading(bundle, IMPORT_FONT) + FixtureDex.classesLoading(bundle, TEXT_FORMAT_CONTROLLER))
            .distinctBy { it.type }
        val have = holders.mapTo(HashSet()) { it.type }
        val referenced = holders.asSequence().flatMap { it.methods.asSequence() }.flatMap { it.code().asSequence() }
            .flatMap { instruction ->
                when {
                    instruction.opcode == Opcode.INVOKE_STATIC || instruction.opcode == Opcode.INVOKE_STATIC_RANGE ->
                        listOfNotNull(instruction.call()?.definingClass)
                    instruction.opcode == Opcode.SGET_OBJECT -> listOfNotNull(instruction.field()?.definingClass, instruction.field()?.type)
                    else -> emptyList()
                }
            }.filter { it.startsWith("LX/") && it !in have }.toSet()
        val first = FixtureDex.classes(bundle, referenced).values
        // The sticker is one of the drawables, and its lines are measured in its subclasses.
        val drawables = FixtureDex.subclasses(bundle, setOf(DRAWABLE))
        val family = drawables.filter { owner ->
            owner.methods.any { it.parameterTypes.map(CharSequence::toString) == listOf(chars, "Z") && it.returnType == "Landroid/text/StaticLayout;" }
        }.toMutableList()
        var newest = family.map { it.type }.toSet()
        while (newest.isNotEmpty()) {
            val more = FixtureDex.subclasses(bundle, newest)
            family += more
            newest = more.map { it.type }.toSet()
        }
        val classes = FixtureDex.withStringPools(bundle, (holders + first + drawables + family).distinctBy { it.type })
        val context = PatchContexts.of(classes + ExtensionDex.classDef(STORY_FONTS))

        val found = context.findStoryFontTargets()
        val kept = found.mask.inv() and (Integer.highestOneBit(found.mask) * 2 - 1)
        assertEquals("$label: the import's copy changes one field: ${found.mask}", 1, Integer.bitCount(kept))

        context.addStoryFonts()

        val stub = context.mutableClassDefBy(STORY_FONTS).methods.single { it.name == IMPORTED_FONT }.code()
        assertEquals("$label: the stub", listOf(found.named.toString(), found.copy.toString()), stub.mapNotNull { it.call()?.toString() })
        assertNamesTheFile(context, stub, found.labels.map { it.toString() }, label)
        assertPremiumReader(context, found.premium.name.toString(), found.premium.check.toString())
        val listed = context.method(found.list.toString()).code()
        val returns = listed.indices.filter { listed[it].opcode == Opcode.RETURN_OBJECT }
        assertTrue("$label: the list returns", returns.isNotEmpty())
        for (at in returns) assertEquals("$label: before the list's return", FORMATS, listed[at - 1].referenceText())
        val lookup = context.method(found.row.toString())
        val looked = lookup.code()
        assertEquals("$label: the row's format", lookup.parameterRegisterNumber(0), (looked[0] as TwoRegisterInstruction).registerB)
        assertEquals("$label: the row's controller", lookup.parameterRegisterNumber(1), (looked[1] as TwoRegisterInstruction).registerB)
        assertEquals("$label: the row's list", found.list.toString(), looked[2].referenceText())
        assertEquals("$label: the row hook", ROW, looked[4].referenceText())
        val applied = context.method(found.apply.toString()).code()
        assertEquals("$label: the apply's text box", EMOJI_APPLIED, applied[0].referenceText())
        assertEquals("$label: the text box is the first parameter", context.method(found.apply.toString()).parameterRegisterNumber(0),
            (applied[0] as RegisterRangeInstruction).startRegister)
        val layoutMethod = context.method(found.layout.toString())
        val laidOut = layoutMethod.code()
        assertEquals("$label: the sticker's layout", EMOJI_DRAWING, laidOut[0].referenceText())
        assertEquals("$label: the text is the layout's first parameter", layoutMethod.parameterRegisterNumber(0),
            (laidOut[0] as RegisterRangeInstruction).startRegister)
        assertEquals("$label: the layout lays out what comes back", layoutMethod.parameterRegisterNumber(0),
            (laidOut[1] as OneRegisterInstruction).registerA)
        assertTrue("$label: the sticker measures its lines", found.lines.isNotEmpty())
        for (line in found.lines) {
            val measured = context.method(line.method.toString()).code()
            // Each hook put in further up the same method moves this one down by its two instructions.
            val at = line.at + 2 * found.lines.count { it.method.toString() == line.method.toString() && it.at < line.at }
            val changed = (measured[at] as OneRegisterInstruction).registerA
            assertEquals("$label: ${line.method} hands over the changed line", EMOJI_DRAWING, measured[at + 1].referenceText())
            assertEquals("$label: ${line.method}'s changed line", changed, (measured[at + 1] as RegisterRangeInstruction).startRegister)
            assertEquals("$label: ${line.method} measures what comes back", changed, (measured[at + 2] as OneRegisterInstruction).registerA)
        }
    }

    private fun assertPremiumReader(context: BytecodePatchContext, name: String, check: String) {
        val code = context.mutableClassDefBy(STORY_FONTS).methods.single { it.name == NATIVE_PREMIUM }.code()
        assertEquals("only reads Instagram's existing paid-font decision", listOf(check), code.mapNotNull { it.call()?.toString() })
        assertEquals(name, code.single { it.opcode == Opcode.IGET_OBJECT }.field().toString())
        assertEquals(Opcode.INSTANCE_OF, code.first().opcode)
        assertEquals("unrecognized models remain unknown", -1, code.filterIsInstance<NarrowLiteralInstruction>().single().narrowLiteral)
        assertTrue("no native format field is written", code.none { it.opcode.name.startsWith("iput") })
    }

    /**
     * After the copy the stub clears both string ids and writes the name it's handed to both texts,
     * and those four fields can be written from the extension. The name is the stub's second
     * parameter, whose register follows the copy's parameter count (v10 up to 457, v11 on 458).
     */
    private fun assertNamesTheFile(context: BytecodePatchContext, stub: List<Instruction>, labels: List<String>, label: String) {
        val writes = stub.filter { it.opcode == Opcode.IPUT_OBJECT }
        assertEquals("$label: the label fields written", labels, writes.map { it.field().toString() })
        val written = writes.map { (it as TwoRegisterInstruction).registerA }
        val name = context.mutableClassDefBy(STORY_FONTS).methods.single { it.name == IMPORTED_FONT }.parameterRegisterNumber(1)
        assertEquals("$label: null ids, the name handed in for both texts", listOf(3, 3, name, name), written)
        val fields = context.mutableClassDefBy(labels.first().substringBefore("->")).fields
        for (field in labels) {
            val declared = fields.single { "${it.definingClass}->${it.name}:${it.type}" == field }
            assertTrue("$label: $field is public", AccessFlags.PUBLIC.isSet(declared.accessFlags))
            assertTrue("$label: $field is not final or private", !AccessFlags.FINAL.isSet(declared.accessFlags) &&
                !AccessFlags.PRIVATE.isSet(declared.accessFlags))
        }
    }

    /**
     * Instagram 452's shape in small: an import that loads [IMPORT_FONT], names a format for a path
     * and copies it with a file font's kind; an editor whose current format read logs
     * "TextFormatController", reads a private list of formats, finds a format's row in that list,
     * applies one to its text, labels the current font from a string id or a text, and
     * reads one more of each for a screen reader in its row of fonts; and a text drawable that lays
     * out its text with StaticLayout.Builder, changes its text in one method, and has a subclass that
     * measures a line by laying out that change's result.
     */
    private fun classes(
        importLoads: String = IMPORT_FONT,
        imports: Int = 1,
        logs: String = TEXT_FORMAT_CONTROLLER,
        listPrivate: Boolean = true,
        rows: Int = 1,
        applies: Int = 1,
        copyPublic: Boolean = true,
        kindPublic: Boolean = true,
        labels: Boolean = true,
        labelTexts: Int = 1,
        descriptions: Boolean = true,
        stickers: Int = 1,
        drawable: Boolean = true,
        changes: Int = 1,
        lineChanged: Boolean = true,
        paidChecks: Boolean = true,
        premiumPublic: Boolean = true,
        premiumNamePublic: Boolean = true,
    ): List<ClassDef> {
        val public = AccessFlags.PUBLIC.value
        val static = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value
        val copyFlags = if (copyPublic) static else AccessFlags.STATIC.value
        val importBody = """
            const/4 v3, 0x0
            const-string v0, "$importLoads"
            invoke-static {v0, v12}, $named
            move-result-object v5
            sget-object v4, $kind
            const v11, $mask
            move-object v6, v3
            move-object v7, v3
            move-object v8, v3
            move-object v9, v3
            move-object v10, v3
            invoke-static/range {v3 .. v11}, $copy
            move-result-object v0
            return-void
        """
        val importers = List(imports) { n ->
            classDef("Lfixture/Import$n;", listOf(method("Lfixture/Import$n;", "run", listOf(string), "V", 12, static, importBody)))
        }
        val hidden = AccessFlags.PRIVATE.value or AccessFlags.FINAL.value
        val formatFields = listOf("name" to string, "labelId" to "Ljava/lang/Integer;", "descriptionId" to "Ljava/lang/Integer;",
            "labelText" to string, "descriptionText" to string, "other" to string)
            .map { (name, type) -> ImmutableField(format, name, type,
                if (name == "name" && premiumNamePublic) public or AccessFlags.FINAL.value else hidden, null, null, null) }
        val formatClass = ImmutableClassDef(format, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null,
            formatFields, listOf(
                method(format, "copy", listOf("Lfixture/Look;", "Lfixture/Kind;", format, string, string, string, string, string, "I"), format, 1, copyFlags,
                    "const/4 v0, 0x0\nreturn-object v0"),
            ))
        val formatsClass = classDef(formats, listOf(
            method(formats, "named", listOf(string, string), format, 1, static, "const/4 v0, 0x0\nreturn-object v0"),
            method(formats, "premium", listOf(string), "Z", 1, if (premiumPublic) static else AccessFlags.STATIC.value,
                "const/4 v0, 0x0\nreturn v0"),
        ))
        val kindClass = ImmutableClassDef(kindType, public, "Ljava/lang/Object;", listOf("Lfixture/Kind;"), null, null,
            listOf(ImmutableField(kindType, "A00", kindType, if (kindPublic) static else AccessFlags.STATIC.value, null, null, null)), emptyList())
        val listFlags = if (listPrivate) AccessFlags.PRIVATE.value or AccessFlags.FINAL.value else AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
        val controllerMethods = listOf(
            method(controller, "rows", emptyList(), "V", 4, public, if (paidChecks) """
                invoke-direct {p0}, $list
                move-result-object v0
                invoke-interface {v0}, Ljava/util/List;->iterator()Ljava/util/Iterator;
                move-result-object v1
                const/4 v2, 0x0
                :loop
                invoke-interface {v1}, Ljava/util/Iterator;->hasNext()Z
                move-result v0
                if-eqz v0, :none
                invoke-interface {v1}, Ljava/util/Iterator;->next()Ljava/lang/Object;
                move-result-object v3
                check-cast v3, $format
                iget-object v0, v3, $premiumName
                invoke-static {v0}, $premiumCheck
                move-result v0
                if-eqz v0, :boundary
                nop
                :boundary
                iget-object v0, v3, $premiumName
                invoke-static {v0}, $premiumCheck
                move-result v0
                if-nez v0, :found
                add-int/lit8 v2, v2, 0x1
                goto :loop
                :none
                const/4 v2, -0x1
                :found
                invoke-static {v2}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
                move-result-object v0
                iput-object v0, p0, $controller->paidStart:Ljava/lang/Integer;
                return-void
            """ else "return-void"),
            method(controller, "current", emptyList(), format, 2, public, """
                invoke-direct {v2}, $list
                move-result-object v0
                const-string v1, "$logs"
                const/4 v0, 0x0
                return-object v0
            """),
            method(controller, "formats", emptyList(), "Ljava/util/ArrayList;", 1, listFlags, """
                new-instance v0, Ljava/util/ArrayList;
                invoke-direct {v0}, Ljava/util/ArrayList;-><init>()V
                if-eqz v0, :other
                return-object v0
                :other
                return-object v0
            """),
        ) + List(rows) { n ->
            method(controller, if (n == 0) "rowOf" else "rowOf$n", listOf(format, controller), "I", 3, static, """
                invoke-direct {p1}, $list
                move-result-object v0
                const/4 v1, 0x0
                invoke-virtual {v0, v1}, Ljava/util/ArrayList;->indexOf(Ljava/lang/Object;)I
                move-result v0
                return v0
            """)
        } + method(controller, "notARow", listOf(format, controller), "I", 1, static, "const/4 v0, 0x0\nreturn v0") + listOfNotNull(
            method(controller, "showFont", listOf(format, "Landroid/widget/TextView;"), "V", 1, public, """
                iget-object v0, p1, $labelId
                if-eqz v0, :text
                invoke-virtual {v0}, Ljava/lang/Integer;->intValue()I
                move-result v0
                invoke-virtual {p2, v0}, Landroid/widget/TextView;->setText(I)V
                return-void
                :text
                iget-object v0, p1, ${if (labelTexts == 1) labelText else "$format->other:$string"}
                invoke-virtual {p2, v0}, Landroid/widget/TextView;->setText(Ljava/lang/CharSequence;)V
                return-void
            """).takeIf { labels },
            method(controller, "showOther", listOf(format, "Landroid/widget/TextView;"), "V", 1, public, """
                iget-object v0, p1, $labelText
                invoke-virtual {p2, v0}, Landroid/widget/TextView;->setText(Ljava/lang/CharSequence;)V
                return-void
            """).takeIf { labelTexts == 2 },
            method(controller, "row", listOf(format), "V", 1, public, """
                iget-object v0, p1, $format->name:$string
                iget-object v0, p1, $labelId
                iget-object v0, p1, $labelText
                invoke-virtual {v0}, $string->length()I
                ${if (descriptions) "iget-object v0, p1, $descriptionId" else "nop"}
                iget-object v0, p1, $descriptionText
                invoke-virtual {v0}, $string->length()I
                return-void
            """),
        ) + List(applies) { n ->
            method(controller, "apply$n", emptyList(), "V", 2, public, """
                const/4 v0, 0x0
                const/4 v1, 0x0
                invoke-static {v0, v1}, ${if (n == 0) apply else "$applier->apply2(Landroid/widget/EditText;$format)V"}
                return-void
            """)
        }
        val applyClass = classDef(applier, listOf(
            method(applier, "apply", listOf("Landroid/widget/EditText;", format), "V", 1, static, "const/4 v0, 0x0\nreturn-void"),
            method(applier, "apply2", listOf("Landroid/widget/EditText;", format), "V", 1, static, "const/4 v0, 0x0\nreturn-void"),
        ))
        val stickerClasses = List(stickers) { n ->
            val type = if (n == 0) textDrawable else "Lfixture/OtherDrawable;"
            val layoutBody = """
                const/4 v0, 0x0
                const/4 v1, 0x0
                invoke-interface {p1}, $chars->length()I
                move-result v2
                invoke-static {p1, v0, v2, v1, v0}, $LAYOUT_BUILDER
                move-result-object v1
                const/4 v1, 0x0
                return-object v1
            """
            val methods = listOf(
                method(type, "layout", listOf(chars, "Z"), "Landroid/text/StaticLayout;", 3, AccessFlags.PRIVATE.value or AccessFlags.FINAL.value, layoutBody),
            ) + List(changes) { c -> method(type, "change${if (c == 0) "" else "$c"}", listOf(chars), chars, 0, public, "return-object p1") }
            ImmutableClassDef(type, public, if (drawable) DRAWABLE else "Ljava/lang/Object;", null, null, null, null, methods)
        }
        val lineClass = ImmutableClassDef(lineDrawable, public, textDrawable, null, null, null, null, listOf(
            method(lineDrawable, "measure", listOf(lineDrawable, chars), "Ljava/lang/Object;", 3, static, """
                invoke-virtual {p0, p1}, $lineDrawable->change($chars)$chars
                move-result-object v0
                invoke-interface {v0}, $chars->length()I
                move-result v1
                const/4 v2, 0x0
                invoke-static {${if (lineChanged) "v0" else "p1"}, v2, v1, v2, v2}, $LAYOUT_BUILDER
                move-result-object v0
                return-object v0
            """),
        ))
        val controllerClass = ImmutableClassDef(controller, public or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null,
            listOf(ImmutableField(controller, "paidStart", "Ljava/lang/Integer;", AccessFlags.PRIVATE.value, null, null, null)), controllerMethods)
        return importers + listOf(formatClass, formatsClass, kindClass, controllerClass, applyClass) +
            stickerClasses + lineClass + ExtensionDex.classDef(STORY_FONTS)
    }

    /**
     * Instagram 457's stickers in small: a mention maker that styles a text drawable through a static
     * `(Context, text drawable, F)V`, a hashtag maker whose builder hands one back, and a location
     * maker that builds a pill keeping two TextPaints, whose constructor sets one's Typeface with a
     * branch onto that call. Each answers a sticker set, a drawable with no TextPaint. A catalog
     * loads the mention look too and answers nothing.
     */
    private fun stickerClasses(
        mentionLooks: Boolean = true,
        locationLook: String = "location_sticker_redesign_default",
        hashtagBuilds: Boolean = true,
        pillSetsTypeface: Boolean = true,
        jumpOntoText: Boolean = false,
        wideTypeface: Boolean = false,
    ): List<ClassDef> {
        val public = AccessFlags.PUBLIC.value
        val constructor = AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value
        val static = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value
        val context = "Landroid/content/Context;"
        val typeface = "Landroid/graphics/Typeface;"
        val textPaint = "Landroid/text/TextPaint;"
        fun paint(owner: String, name: String) = ImmutableField(owner, name, textPaint, AccessFlags.PUBLIC.value, null, null, null)
        val setsItsOwn = """
            new-instance v0, $textPaint
            invoke-direct {v0}, $textPaint-><init>()V
            const/4 v1, 0x0
            invoke-virtual {v0, v1}, $setTypeface
            return-void
        """
        val textClass = ImmutableClassDef(textSticker, public, DRAWABLE, null, null, null, listOf(paint(textSticker, "paint")),
            listOf(method(textSticker, "<init>", emptyList(), "V", 2, constructor, setsItsOwn)))
        val setClass = ImmutableClassDef(stickerSet, public, DRAWABLE, null, null, null, null,
            listOf(method(stickerSet, "<init>", emptyList(), "V", 2, constructor, setsItsOwn)))
        val pillBody = when {
            wideTypeface -> """
                new-instance v0, $textPaint
                invoke-direct {v0}, $textPaint-><init>()V
                move-object/16 v298, v0
                move-object/16 v299, p2
                invoke-virtual/range {v298 .. v299}, $setTypeface
                return-void
            """
            pillSetsTypeface -> """
                invoke-direct {p0}, $DRAWABLE-><init>()V
                new-instance v0, $textPaint
                invoke-direct {v0}, $textPaint-><init>()V
                if-eqz p2, :set
                nop
                :set
                invoke-virtual {v0, p2}, $setTypeface
                return-void
            """
            else -> "return-void"
        }
        val pillClass = ImmutableClassDef(pill, public, DRAWABLE, null, null, null, listOf(paint(pill, "name"), paint(pill, "handle")),
            listOf(method(pill, "<init>", listOf(context, typeface), "V", if (wideTypeface) 300 else 1, constructor, pillBody)))
        val stylerClass = classDef(styler.substringBefore("->"), listOf(
            method(styler.substringBefore("->"), "style", listOf(context, textSticker, "F"), "V", 1, static, "return-void"),
        ))
        val builderClass = classDef(builder, listOf(
            method(builder, "build", emptyList(), textSticker, 1, public, "const/4 v0, 0x0\nreturn-object v0"),
            method(builder, "name", emptyList(), string, 1, public, "const/4 v0, 0x0\nreturn-object v0"),
        ))
        val answer = """
            new-instance v0, $stickerSet
            invoke-direct {v0}, $stickerSet-><init>()V
            return-object v0
        """
        val mentionClass = classDef("Lfixture/Mention;", listOf(method("Lfixture/Mention;", "make", listOf(context), stickerSet, 2, public, """
            const-string v0, "${if (mentionLooks) "mention_sticker_gradient" else "mention_sticker_other"}"
            ${if (jumpOntoText) "if-eqz p1, :styled" else ""}
            new-instance v1, $textSticker
            invoke-direct {v1}, $textSticker-><init>()V
            const/4 v0, 0x0
            invoke-static {p1, v1, v0}, $styler
            ${if (jumpOntoText) ":styled" else ""}
        """ + answer)))
        val hashtagClass = classDef("Lfixture/Hashtag;", listOf(method("Lfixture/Hashtag;", "make", listOf(context), stickerSet, 2, public, """
            const-string v0, "hashtag_sticker_subtle"
            new-instance v0, $builder
            invoke-direct {v0}, $builder-><init>()V
            invoke-virtual {v0}, ${if (hashtagBuilds) build else "$builder->name()$string"}
            move-result-object v1
        """ + answer)))
        val locationClass = classDef("Lfixture/Location;", listOf(method("Lfixture/Location;", "make", listOf(context, typeface), stickerSet, 1, public, """
            const-string v0, "$locationLook"
            new-instance v0, $pill
            invoke-direct {v0, p1, p2}, $pillMade
        """ + answer)))
        val catalogClass = classDef("Lfixture/Catalog;", listOf(method("Lfixture/Catalog;", "looks", listOf(context), "V", 2, static, """
            const-string v0, "mention_sticker_gradient"
            new-instance v1, $textSticker
            invoke-direct {v1}, $textSticker-><init>()V
            const/4 v0, 0x0
            invoke-static {p0, v1, v0}, $styler
            return-void
        """)))
        return listOf(textClass, setClass, pillClass, stylerClass, builderClass, mentionClass, hashtagClass, locationClass, catalogClass,
            ExtensionDex.classDef(STORY_FONTS))
    }

    private fun method(owner: String, name: String, parameters: List<String>, returns: String, registers: Int, flags: Int, body: String): Method {
        val self = if (AccessFlags.STATIC.isSet(flags)) 0 else 1
        val total = registers + self + parameters.size
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(total, emptyList(), null, null),
            ),
        )
        mutable.addInstructionsWithLabels(0, body.lines().filter { it.isNotBlank() }.joinToString("\n") { it.trim() })
        return ImmutableMethod.of(mutable)
    }

    private fun classDef(type: String, methods: List<Method>): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, null, methods)

    private fun BytecodePatchContext.method(reference: String): MutableMethod {
        val type = reference.substringBefore("->")
        val signature = reference.substringAfter("->")
        return mutableClassDefBy(type).methods.single { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == signature }
    }

    /** The index the branch at [at] jumps to. */
    private fun List<Instruction>.targetOf(at: Int): Int {
        val address = IntArray(size + 1)
        forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
        return address.indexOf(address[at] + (this[at] as OffsetInstruction).codeOffset)
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()
    private fun Instruction.call() = (this as? ReferenceInstruction)?.reference as? MethodReference
    private fun Instruction.field() = (this as? ReferenceInstruction)?.reference as? FieldReference
    private fun Instruction.arguments(): List<Int> = when (this) {
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        else -> emptyList()
    }
    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.let {
        (it as? com.android.tools.smali.dexlib2.iface.reference.StringReference)?.string ?: it.toString()
    }
}
