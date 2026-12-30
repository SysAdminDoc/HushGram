/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.font

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.stories.sharedpost.MEDIA_WIDTH_ERROR
import app.morphe.patches.instagram.stories.sharedpost.findSharedPostSites
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Font: each Prism Sans Typeface Instagram's font helper keeps goes through Fonts.prismTypeface
 * before it's kept, every IgTextView goes to Fonts.textView right after Instagram sets it up, and
 * anything the patch can't find exactly fails it before a change.
 */
class FontHookTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(FONTS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$PRISM_TYPEFACE is not in the extension: $declared", PRISM_TYPEFACE in declared)
        assertTrue("$PRISM_ANSWER is not in the extension: $declared", PRISM_ANSWER in declared)
        assertTrue("$TEXT_VIEW is not in the extension: $declared", TEXT_VIEW in declared)
        assertTrue("$RESOURCE_FONT is not in the extension: $declared", RESOURCE_FONT in declared)
        assertTrue("$EMOJI_TYPEFACE is not in the extension: $declared", EMOJI_TYPEFACE in declared)
        assertTrue("$EMOJI_NAME is not in the extension: $declared", EMOJI_NAME in declared)
        assertTrue("$PRISM_PAINT is not in the extension: $declared", PRISM_PAINT in declared)
        assertTrue("$COMPOSE_TYPEFACE is not in the extension: $declared", COMPOSE_TYPEFACE in declared)
        assertTrue("$CARD_PAINT is not in the extension: $declared", CARD_PAINT in declared)
        assertTrue("$CARD_TEXT is not in the extension: $declared", CARD_TEXT in declared)
        assertTrue("$LAYOUT_TYPEFACE is not in the extension: $declared", LAYOUT_TYPEFACE in declared)
    }

    @Test
    fun everyKeptTypefaceAndEveryTextViewGoThroughTheExtension() {
        val context = PatchContexts.of(listOf(helper(), textView(), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()))
        val found = findFontSites()
        assertEquals(6, found.writes.size)
        assertEquals(2, found.answers.size)
        assertEquals(3, found.emojiCalls.size)
        swapFonts()

        assertWritesSwapped("stand-in", context.mutableClassDefBy(HELPER), 6)
        assertAnswersSwapped("stand-in", context.mutableClassDefBy(HELPER).methods.single { it.name == "A0A" }, 2)
        assertTextViewHandedOn("stand-in", context.mutableClassDefBy(IG_TEXT_VIEW).methods.toList())
        assertGetFontAsksFirst("stand-in", context.mutableClassDefBy(COMPAT).methods.single { it.name == "getFont" })
        assertEmojiAnswersSwapped("stand-in", context.mutableClassDefBy(CALLER).methods.toList(),
            setOf("$EMOJI->CED($STRING)$TYPEFACE", "$EMOJI_FONTS->CED($STRING)$TYPEFACE"), 3)
        assertEquals("the lookup itself is left alone", 2, context.mutableClassDefBy(EMOJI_IMPL).methods.single { it.name == "CED" }.code().size)
        val emoji = context.mutableClassDefBy(IG_EMOJI).methods
        assertEmojiNameMarked("stand-in", emoji.single { it.parameterTypes.size == 2 })
        assertEmojiNameMarked("stand-in sheet", context.mutableClassDefBy(SHEETS).methods.single { it.returnType == IMAGE_URL })
        assertEquals("the other one left alone", 2, emoji.single { it.parameterTypes.size == 1 }.code().size)
    }

    /** 460 copies the getters into other methods of the helper (A0B and A0I on 386614099), and those writes go through the extension too. */
    @Test
    fun aCopyOfAGetterIsSwappedToo() {
        val context = PatchContexts.of(listOf(helper(copyLoads = 0), textView(), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()))
        assertEquals(7, findFontSites().writes.size)
        swapFonts()

        assertWritesSwapped("stand-in with a copy", context.mutableClassDefBy(HELPER), 7)
    }

    @Test
    fun anythingItCantFindExactlyFailsThePatch() {
        for ((case, classes) in listOf(
            "no helper" to listOf(textView(), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "no weight of its own" to listOf(helper(weighs = false), textView(), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "two helpers" to listOf(helper(), helper(type = "Lfixture/OtherPrism;"), textView(), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "two weights" to listOf(helper(fields = 2), textView(), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "a weight its getter never loads" to listOf(helper(getters = 2), textView(), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "a weight written a third time" to listOf(helper(extraWrite = true), textView(), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "a getter's copy loading another font" to listOf(helper(copyLoads = 1), textView(), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "no lookup by weight" to listOf(helper(weightLookups = 0), textView(), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "two lookups by weight" to listOf(helper(weightLookups = 2), textView(), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "a lookup writing over its fallback" to listOf(helper(spoilFallback = true), textView(), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "no IgTextView" to listOf(helper(), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "an IgTextView set up twice" to listOf(helper(), textView(calls = 2), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "a jump past the set-up" to listOf(helper(), textView(jumpAfter = true), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "a set-up called as a static" to listOf(helper(), textView(static = true), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "no ResourcesCompat" to listOf(helper(), textView(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "two font getters" to listOf(helper(), textView(), compat(getters = 2), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "a font getter with no register free" to listOf(helper(), textView(), compat(registers = 2), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()),
            "no emoji renderer" to listOf(helper(), textView(), compat(), emojiCaller(), igEmoji(), sheets(), extension()),
            "two emoji renderers" to listOf(helper(), textView(), compat(), *emoji(), *emoji(type = "Lfixture/OtherEmoji;"), emojiCaller(), igEmoji(), sheets(), extension()),
            "two emoji lookups" to listOf(helper(), textView(), compat(), *emoji(lookups = 2), emojiCaller(), igEmoji(), sheets(), extension()),
            "nothing calling the emoji lookup" to listOf(helper(), textView(), compat(), *emoji(), igEmoji(), sheets(), extension()),
            "an emoji lookup's answer dropped" to listOf(helper(), textView(), compat(), *emoji(), emojiCaller(kept = false), igEmoji(), sheets(), extension()),
            "no Emoji" to listOf(helper(), textView(), compat(), *emoji(), emojiCaller(), sheets(), extension()),
            "two emoji picture names" to listOf(helper(), textView(), compat(), *emoji(), emojiCaller(), igEmoji(namers = 2), sheets(), extension()),
            "an emoji picture named twice" to listOf(helper(), textView(), compat(), *emoji(), emojiCaller(), igEmoji(made = 2), sheets(), extension()),
            "no sheet of emoji" to listOf(helper(), textView(), compat(), *emoji(), emojiCaller(), igEmoji(), extension()),
            "a jump to where a sheet is named" to listOf(helper(), textView(), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(jump = true), extension()),
            "no hook in the extension" to listOf(helper(), textView(), compat(), *emoji(), emojiCaller(), igEmoji(), sheets()),
        )) {
            val failure = assertThrows(case, PatchException::class.java) { PatchContexts.of(classes).let { _ -> findFontSites() } }
            assertTrue("$case: ${failure.message}", failure.message!!.startsWith("Font:"))
        }
    }

    /** A refusal comes before any change: the helper keeps every instruction it had. */
    @Test
    fun aRefusalChangesNothing() {
        val stub = helper()
        val context = PatchContexts.of(listOf(stub, textView(calls = 2), compat(), *emoji(), emojiCaller(), igEmoji(), sheets(), extension()))
        val before = stub.methods.associate { it.name to it.code().map { instruction -> instruction.opcode } }
        assertThrows(PatchException::class.java) { swapFonts() }
        assertEquals(before, context.classDefBy(HELPER).methods.associate { it.name to it.code().map { instruction -> instruction.opcode } })
    }

    /**
     * The helper's styling of a Paint hands the paint on before each return, and each Typeface
     * Compose resolves for a paragraph goes through the extension before it's answered, each where
     * the branches to that return land (#1042).
     */
    @Test
    fun styledPaintsAndComposeTypefacesGoThroughTheExtension() {
        val context = PatchContexts.of(listOf(paintStyler(), resolver(), extension()))
        val found = findTextFontSites()
        assertEquals(listOf(2, 3), found.stylerReturns)
        assertEquals("the paint's register", 4, found.stylerPaint)
        assertEquals(listOf(4 to 1, 8 to 1), found.resolved.map { it.at to it.register })
        hookTextFonts(found)

        val styler = context.mutableClassDefBy(STYLES).methods.single { it.name == "A0C" }
        assertHandedOnBeforeReturns("stand-in", styler, PRISM_PAINT, 4, 2)
        assertEquals("no Typeface handed lands on the hook", 4, (styler.code()[0] as BuilderOffsetInstruction).target.location.index)
        val resolver = context.mutableClassDefBy(RESOLVE).methods.single { it.name == "invoke" }
        assertAnsweredThrough("stand-in", resolver, COMPOSE_TYPEFACE, 2)
        val code = resolver.code()
        assertEquals("a resolved Typeface lands on the hook", 4, (code[8] as BuilderOffsetInstruction).target.location.index)
        assertEquals("the other branch is left alone", Opcode.CONST_STRING, code[(code[2] as BuilderOffsetInstruction).target.location.index].opcode)
    }

    @Test
    fun anythingTheTextHooksCantFindExactlyFailsThePatch() {
        for ((case, classes) in listOf(
            "no helper" to listOf(resolver(), extension()),
            "two helpers" to listOf(paintStyler(), paintStyler(type = "Lfixture/OtherStyles;"), resolver(), extension()),
            "no paint styling" to listOf(paintStyler(stylers = 0), resolver(), extension()),
            "two paint stylings" to listOf(paintStyler(stylers = 2), resolver(), extension()),
            "a styling that never sets a Typeface" to listOf(paintStyler(setsTypeface = false), resolver(), extension()),
            "a styling writing over its paint" to listOf(paintStyler(spoilPaint = true), resolver(), extension()),
            "no Compose lambda" to listOf(paintStyler(), extension()),
            "two Compose lambdas" to listOf(paintStyler(), resolver(), resolver(type = "Lfixture/OtherResolve;"), extension()),
            "a lambda without the cast message" to listOf(paintStyler(), resolver(holdsCast = false), extension()),
            "no hook in the extension" to listOf(paintStyler(), resolver()),
        )) {
            val failure = assertThrows(case, PatchException::class.java) { PatchContexts.of(classes).let { _ -> findTextFontSites() } }
            assertTrue("$case: ${failure.message}", failure.message!!.startsWith("Font:"))
        }
    }

    /**
     * Every build of the declared version: the helper's paint styling hands its paint on before each
     * return, and Compose's resolveTypeface lambda answers through the extension (#1042).
     */
    @Test
    fun everyBuildHandsOnStyledPaintsAndComposeTypefaces() {
        val bundles = declaredBundles() + Fixtures.otherBuilds()
        for (bundle in bundles) {
            val label = if (bundle.name == "base.apk") bundle.parentFile.name else bundle.name
            val helpers = FixtureDex.classesHolding(bundle, PRISM_MARKER)
            assertEquals("$label: classes holding the marker", 1, helpers.size)
            val lambdas = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, TYPEFACE_CAST))
            val context = PatchContexts.of((helpers + lambdas).distinctBy { it.type } + extension())
            val weight = fontWeight(helpers.single())
            val styler = helpers.single().methods.single {
                !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
                    it.parameterTypes.map(Any::toString) == listOf(CONTEXT, PAINT, TYPEFACE, weight)
            }
            val stockReturns = styler.code().count { it.opcode == Opcode.RETURN_VOID }
            val paint = styler.implementation!!.registerCount - 5 + 2
            val found = findTextFontSites()
            assertEquals("$label: the styling's returns", stockReturns, found.stylerReturns.size)
            assertEquals("$label: the paint's register", paint, found.stylerPaint)
            val resolver = found.resolver
            assertTrue("$label: Compose's lambda asks the resolver", resolver.code().any {
                it.opcode == Opcode.INVOKE_STATIC && it.methodCalled()?.startsWith("$FONT_FAMILY_RESOLVER->") == true
            })
            val stockAnswers = resolver.code().count { it.opcode == Opcode.RETURN_OBJECT }
            hookTextFonts(found)

            assertHandedOnBeforeReturns(label, context.mutableClassDefBy(styler.definingClass).methods.single {
                it.name == styler.name && it.parameterTypes.map(Any::toString) == listOf(CONTEXT, PAINT, TYPEFACE, weight)
            }, PRISM_PAINT, paint, stockReturns)
            assertAnsweredThrough(label, context.mutableClassDefBy(resolver.definingClass).methods.single {
                it.name == resolver.name && it.parameterTypes.size == 4
            }, COMPOSE_TYPEFACE, stockAnswers)
        }
        assertEquals("every build", Fixtures.BUILDS, bundles.size)
    }

    /** The Typeface Litho's TextLayoutBuilder is handed goes through the extension before it's read (#1042). */
    @Test
    fun theLayoutBuildersTypefaceGoesThroughTheExtensionFirst() {
        val context = PatchContexts.of(listOf(layoutBuilder(), extension()))
        hookLayoutTypeface(findLayoutTypefaceSite())

        assertTypefaceSwappedFirst("stand-in", context.mutableClassDefBy(LAYOUT).methods.single { it.name == "A08" }, 3)
        assertEquals("the stock code follows", Opcode.CONST_4, context.mutableClassDefBy(LAYOUT).methods.single { it.name == "A08" }.code()[2].opcode)
    }

    @Test
    fun anythingTheLayoutHookCantFindExactlyFailsThePatch() {
        for ((case, classes) in listOf(
            "no builder" to listOf(extension()),
            "two builders" to listOf(layoutBuilder(), layoutBuilder(type = "Lfixture/OtherLayout;"), extension()),
            "no setTypeface" to listOf(layoutBuilder(setters = 0), extension()),
            "two setTypefaces" to listOf(layoutBuilder(setters = 2), extension()),
            "a setTypeface that never sets a Paint's" to listOf(layoutBuilder(setsTypeface = false), extension()),
            "a jump to its start" to listOf(layoutBuilder(jumpToStart = true), extension()),
            "no hook in the extension" to listOf(layoutBuilder()),
        )) {
            val failure = assertThrows(case, PatchException::class.java) { PatchContexts.of(classes).let { _ -> findLayoutTypefaceSite() } }
            assertTrue("$case: ${failure.message}", failure.message!!.startsWith("Font:"))
        }
    }

    /** Every fixture build: TextLayoutBuilder's setTypeface hands its Typeface to the extension first thing (#1042). */
    @Test
    fun everyBuildSwapsTheLayoutBuildersTypeface() {
        val bundles = declaredBundles() + Fixtures.otherBuilds()
        for (bundle in bundles) {
            val label = if (bundle.name == "base.apk") bundle.parentFile.name else bundle.name
            val builders = FixtureDex.classesHolding(bundle, LAYOUT_MARKER)
            assertEquals("$label: classes holding the marker", 1, builders.size)
            val context = PatchContexts.of(builders + extension())
            val setter = findLayoutTypefaceSite()
            val stock = setter.code().size
            hookLayoutTypeface(setter)

            val hooked = context.mutableClassDefBy(setter.definingClass).methods.single {
                it.name == setter.name && it.parameterTypes.map(Any::toString) == listOf(TYPEFACE)
            }
            assertTypefaceSwappedFirst(label, hooked, setter.implementation!!.registerCount - 1)
            assertEquals("$label: the stock code follows", stock + 2, hooked.code().size)
        }
        assertEquals("every build", Fixtures.BUILDS, bundles.size)
    }

    /** [method] starts by handing [register] alone to the layout hook and taking its answer back there, once. */
    private fun assertTypefaceSwappedFirst(what: String, method: MutableMethod, register: Int) {
        val code = method.code()
        assertTrue("$what: the hook first", code[0].isHook(LAYOUT_TYPEFACE))
        assertEquals("$what: handed the Typeface", register, (code[0] as RegisterRangeInstruction).startRegister)
        assertEquals("$what: alone", 1, (code[0] as RegisterRangeInstruction).registerCount)
        assertEquals("$what: its answer", Opcode.MOVE_RESULT_OBJECT, code[1].opcode)
        assertEquals("$what: kept as the Typeface", register, (code[1] as OneRegisterInstruction).registerA)
        assertEquals("$what: hooks", 1, code.count { it.isHook(LAYOUT_TYPEFACE) })
    }

    /**
     * The card of a post shared to a story: the composer's caption paint, the sticker's paints and
     * its text drawables, its superclass's TextPaint counted, each go to the extension right after
     * they're taken in (#1032). A paint made and dropped is left alone.
     */
    @Test
    fun aSharedPostsCardHandsOnItsPaintsAndTextDrawables() {
        val context = PatchContexts.of(
            listOf(composer(), sticker(), textDrawable(paints = 0, superclass = TEXT_BASE), textDrawable(type = TEXT_BASE), extension()),
        )
        val found = findCardTextSites()
        assertEquals(listOf("<init>@3 v1", "<init>@5 v1", "A00@3 v1"), found.paints.map { "${it.method.name}@${it.at} v${it.register}" }.sorted())
        assertEquals(listOf("<init>@11 v2", "<init>@14 v2", "<init>@8 v2", "A01@2 v1"), found.texts.map { "${it.method.name}@${it.at} v${it.register}" }.sorted())
        hookCardText(found)

        assertHandedOnAfterMade("the composer", context.mutableClassDefBy(COMPOSER).methods.single { it.name == "A00" }, CARD_PAINT, 1)
        val sticker = context.mutableClassDefBy(STICKER).methods
        val build = sticker.single { it.name == "<init>" }
        assertHandedOnAfterMade("the sticker's paints", build, CARD_PAINT, 2)
        assertHandedOnAfterMade("the sticker's texts", build, CARD_TEXT, 3)
        assertHandedOnAfterMade("the sticker's helper", sticker.single { it.name == "A01" }, CARD_TEXT, 1)
        assertEquals("the sizer is left alone", 2, context.mutableClassDefBy(COMPOSER).methods.single { it.name == "A01" }.code().size)
    }

    /**
     * 460's x86 composer makes the caption's paint with a static taking nothing (0BUB.A0V on
     * 386614100). One handing back a paint it kept makes none, so the patch refuses.
     */
    @Test
    fun aCaptionPaintMadeByAStaticTakingNothingIsHandedOnToo() {
        val classes = { builds: Boolean -> listOf(composer(fixedMaker = true), fixedPaints(builds), sticker(), textDrawable(), extension()) }
        val context = PatchContexts.of(classes(true))
        val found = findCardTextSites()
        assertEquals(listOf("A00@3 v1"), found.paints.filter { it.method.definingClass == COMPOSER }.map { "${it.method.name}@${it.at} v${it.register}" })
        hookCardText(found)
        assertHandedOnAfterMade("the composer", context.mutableClassDefBy(COMPOSER).methods.single { it.name == "A00" }, CARD_PAINT, 1)

        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(classes(false)).let { _ -> findCardTextSites() } }
        assertTrue(failure.message, failure.message!!.contains("found 0 TextPaints made where the composer builds"))
    }

    @Test
    fun anythingTheCardHooksCantFindExactlyFailsThePatch() {
        for ((case, classes) in listOf(
            "no composer" to listOf(sticker(), textDrawable(), extension()),
            "two sticker constructors" to listOf(composer(stickers = 2), sticker(), textDrawable(), extension()),
            "no caption paint" to listOf(composer(captions = 0), sticker(), textDrawable(), extension()),
            "two caption paints" to listOf(composer(captions = 2), sticker(), textDrawable(), extension()),
            "a sticker that isn't a Drawable" to listOf(composer(), sticker(drawable = false), textDrawable(), extension()),
            "a sticker making no paint" to listOf(composer(), sticker(paints = 0), textDrawable(), extension()),
            "a text drawable with two TextPaints" to listOf(composer(), sticker(), textDrawable(paints = 2), extension()),
            "text made that isn't a Drawable" to listOf(composer(), sticker(), textDrawable(superclass = OBJECT), extension()),
            "a jump right after a text drawable is taken in" to listOf(composer(), sticker(jumpAfter = true), textDrawable(), extension()),
            "no hook in the extension" to listOf(composer(), sticker(), textDrawable()),
        )) {
            val failure = assertThrows(case, PatchException::class.java) { PatchContexts.of(classes).let { _ -> findCardTextSites() } }
            assertTrue("$case: ${failure.message}", failure.message!!.startsWith("Font:"))
        }
    }

    /**
     * Every build of the declared version: the composer's caption paint and the card's paints and
     * text drawables go to the extension right after they're made (#1032), as many in each method as
     * scripts/injected-mutation-contracts.txt holds, each rule's shape picking that method alone, and
     * the shared post look still finds its places after.
     */
    @Test
    fun everyBuildHandsOnTheSharedPostCardsText() {
        val bundles = declaredBundles() + Fixtures.otherBuilds()
        for (bundle in bundles) {
            val label = if (bundle.name == "base.apk") bundle.parentFile.name else bundle.name
            val composers = FixtureDex.classesLoading(bundle, MEDIA_WIDTH_ERROR)
            val stickerTypes = composers.flatMap { c -> c.methods.flatMap { it.code() } }.mapNotNull { it.reference() }
                .filter { it.name == "<init>" && it.parameterTypes.map(Any::toString).containsAll(CARD_STICKER_PARAMETERS) }
                .map { it.definingClass }.toSet()
            assertEquals("$label: the sticker", 1, stickerTypes.size)
            val stickers = withSupers(bundle, stickerTypes)
            val sticker = stickers.single { it.type == stickerTypes.single() }
            val textTypes = sticker.methods.flatMap { it.code() }.mapNotNull { it.reference() }
                .filter { it.parameterTypes.map(Any::toString) == listOf(CONTEXT, "I") && it.returnType.startsWith("LX/") }
                .map { it.returnType }.toSet()
            // 460's x86 composer makes its paint with a static taking nothing, whose body the patch reads.
            val makers = FixtureDex.classes(
                bundle,
                (composers + sticker).flatMap { it.methods }.flatMap { it.code() }.mapNotNull { it.reference() }
                    .filter { it.returnType == TEXT_PAINT && it.parameterTypes.isEmpty() }.map { it.definingClass }.toSet(),
            ).values
            val classes = FixtureDex.withStringPools(bundle, (composers + stickers + withSupers(bundle, textTypes) + makers).distinctBy { it.type })
            val context = PatchContexts.of(classes + extension())
            val found = findCardTextSites()

            val composerTypes = composers.mapTo(HashSet()) { it.type }
            val media = FixtureDex.models(bundle).media
            fun role(method: Method): String = when {
                method.definingClass in composerTypes && method.isComposerBuild(media) -> "the composer's build"
                method.definingClass == sticker.type && method.name == "<init>" -> "the sticker's constructor"
                method.definingClass == sticker.type && method.isTextHelper() -> "the sticker's text helper"
                else -> "${method.definingClass}->${method.name}"
            }
            val hooked = (found.paints.map { role(it.method) + " cardPaint" } + found.texts.map { role(it.method) + " cardText" })
                .groupingBy { it }.eachCount()
            assertEquals(
                "$label: hooks by method, as the contracts hold them",
                mapOf(
                    "the composer's build cardPaint" to 1,
                    "the sticker's constructor cardPaint" to 2,
                    "the sticker's constructor cardText" to 3,
                    "the sticker's text helper cardText" to 1,
                ),
                hooked,
            )
            // The composer rule's shape (static, Context, Drawable, UserSession, a Redex class and a
            // Media first, among the classes holding the width error) picks its method alone, and the
            // helper rule's (static (Redex class, String, int, int, boolean) answering a Redex class,
            // among the classes holding profilePicBitmap) picks the sticker's alone.
            val builds = composers.flatMap { c -> c.methods.filter { it.isComposerBuild(media) } }.map { "${it.definingClass}->${it.name}" }
            assertEquals("$label: the composer rule's method", found.paints.filter { role(it.method) == "the composer's build" }
                .map { "${it.method.definingClass}->${it.method.name}" }, builds)
            val holders = FixtureDex.classesLoading(bundle, PROFILE_PICTURE)
            val helpers = holders.flatMap { c -> c.methods.filter { it.isTextHelper() } }.map { "${it.definingClass}->${it.name}" }
            assertEquals("$label: the text helper rule's method", found.texts.filter { role(it.method) == "the sticker's text helper" }
                .map { "${it.method.definingClass}->${it.method.name}" }, helpers)

            PatchContexts.on(context) { hookCardText(found) }
            val methods = (found.paints + found.texts).map { it.method }.distinctBy { it.sig() }
            for (method in methods) {
                val patched = context.mutableClassDefBy(method.definingClass).methods.single {
                    it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
                }
                assertHandedOnAfterMade("$label ${role(method)}", patched, CARD_PAINT, found.paints.count { it.method.sig() == method.sig() })
                assertHandedOnAfterMade("$label ${role(method)}", patched, CARD_TEXT, found.texts.count { it.method.sig() == method.sig() })
            }
            PatchContexts.on(context) { findSharedPostSites() }
        }
        assertEquals("every build", Fixtures.BUILDS, bundles.size)
    }

    /**
     * #1088: the stickers a video post and a reel shared to a story are drawn as, besides the card,
     * hand every paint and text drawable they make to the extension, and each one again after they
     * set a Typeface on it, on every build, one hook alone on its register per place.
     */
    @Test
    fun everyBuildHandsOnTheVideoAndReelStickersText() {
        val bundles = declaredBundles() + Fixtures.otherBuilds()
        for (bundle in bundles) {
            val label = if (bundle.name == "base.apk") bundle.parentFile.name else bundle.name
            val stickers = SHARED_MEDIA_STICKER_IDS.flatMap { FixtureDex.classesLoading(bundle, it) }.distinctBy { it.type }
            val made = stickers.flatMap { c -> c.methods.flatMap { it.code() } }
                .mapNotNull { ((it as? ReferenceInstruction)?.reference as? TypeReference)?.type }.filter { it.startsWith("LX/") }.toSet()
            val rows = withSupers(bundle, made)
            val textTypes = (stickers + rows).flatMap { c -> c.methods.flatMap { it.code() } }.mapNotNull { it.reference() }
                .filter { it.parameterTypes.map(Any::toString) == listOf(CONTEXT, "I") && it.returnType.startsWith("LX/") }
                .map { it.returnType }.toSet()
            // 460's x86 video sticker makes its paint with a static taking nothing, whose body the patch reads.
            val makers = FixtureDex.classes(
                bundle,
                (stickers + rows).flatMap { it.methods }.flatMap { it.code() }.mapNotNull { it.reference() }
                    .filter { it.returnType == TEXT_PAINT && it.parameterTypes.isEmpty() }.map { it.definingClass }.toSet(),
            ).values
            val loaded = withSupers(bundle, stickers.mapTo(HashSet()) { it.type }) + rows + withSupers(bundle, textTypes) + makers
            val context = PatchContexts.of(FixtureDex.withStringPools(bundle, loaded.distinctBy { it.type }) + extension())
            val card = stickers.single { sticker ->
                sticker.methods.any { it.name == "<init>" && it.parameterTypes.map(Any::toString).containsAll(CARD_STICKER_PARAMETERS) }
            }.type
            val found = findSharedMediaTextSites(setOf(card)) ?: throw AssertionError("$label: no video or reel sticker text found")
            val owners = (found.paints + found.texts).map { it.method.definingClass }.toSet()
            assertTrue("$label: never the card's own: $owners", card !in owners)
            val faces = found.texts.filter { site -> site.method.code()[site.at].reference()?.parameterTypes?.map(Any::toString) == listOf(TYPEFACE) }
            assertTrue("$label: a Typeface set on a text drawable is handed on, of ${found.texts.size}", faces.isNotEmpty())

            // As scripts/injected-mutation-contracts.txt holds them: each class-holding rule's shape
            // picks its method alone among the classes holding its sticker's name.
            val video = FixtureDex.classesLoading(bundle, SHARED_MEDIA_STICKER_IDS[0])
            val reel = FixtureDex.classesLoading(bundle, SHARED_MEDIA_STICKER_IDS[1])
            val shapes = mapOf<String, (Method) -> Boolean>(
                "the video sticker's constructor" to { m: Method -> m.isInstance() && m.takes(CONTEXT, "LX/", "Z") && m.returnType == "V" },
                "the reel sticker's constructor" to { m: Method -> m.isInstance() && m.takes(CONTEXT, USER_SESSION, "LX/") && m.returnType == "V" },
                "the reel sticker's text maker" to { m: Method ->
                    m.isInstance() && m.parameterTypes.isEmpty() && m.returnType == "V" && m.code().any { i ->
                        i.opcode == Opcode.INVOKE_STATIC && i.reference()?.let { it.parameterTypes.map(Any::toString) == listOf(CONTEXT, "I") && it.returnType.startsWith("LX/") } == true
                    }
                },
                "the reel sticker's face setter" to { m: Method -> !m.isInstance() && m.takes("LX/", "LX/") && m.returnType == "V" },
            )
            val holders = mapOf(
                "the video sticker's constructor" to video, "the reel sticker's constructor" to reel,
                "the reel sticker's text maker" to reel, "the reel sticker's face setter" to reel,
            )
            val picked = shapes.mapValues { (role, shape) -> holders.getValue(role).flatMap { c -> c.methods.filter(shape) }.map { it.sig() } }
            for ((role, methods) in picked) assertEquals("$label: $role rule's method", 1, methods.size)
            fun role(method: Method): String = picked.entries.firstOrNull { method.sig() in it.value }?.key
                ?: if (method.name == "<init>" && method.takes(CONTEXT, "Ljava/lang/String;", "I")) "the row's constructor" else method.sig()
            val hooked = (found.paints.map { role(it.method) + " cardPaint" } + found.texts.map { role(it.method) + " cardText" }).groupingBy { it }.eachCount()
            assertEquals(
                "$label: hooks by method, as the contracts hold them",
                mapOf(
                    "the video sticker's constructor cardPaint" to 2,
                    "the video sticker's constructor cardText" to 3,
                    "the reel sticker's constructor cardText" to 4,
                    "the reel sticker's text maker cardText" to 1,
                    "the reel sticker's face setter cardText" to 1,
                    "the row's constructor cardText" to 2,
                ),
                hooked,
            )
            PatchContexts.on(context) { hookCardText(found) }
            for (method in (found.paints + found.texts).map { it.method }.distinctBy { it.sig() }) {
                val patched = context.mutableClassDefBy(method.definingClass).methods.single {
                    it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
                }
                val code = patched.code()
                for ((hook, sites) in listOf(CARD_PAINT to found.paints, CARD_TEXT to found.texts)) {
                    val calls = code.indices.filter { code[it].isHook(hook) }
                    assertEquals("$label ${method.sig()}: $hook calls", sites.count { it.method.sig() == method.sig() }, calls.size)
                    for (at in calls) assertEquals("$label ${method.sig()}@$at: alone", 1, (code[at] as RegisterRangeInstruction).registerCount)
                }
            }
        }
        assertEquals("every build", Fixtures.BUILDS, bundles.size)
    }

    /** [types] and the superclasses the bundle carries for them, so the patch can see what they extend. */
    private fun withSupers(bundle: java.io.File, types: Set<String>): List<ClassDef> {
        val found = LinkedHashMap<String, ClassDef>()
        var next = types
        repeat(4) {
            val wanted = next - found.keys
            if (wanted.isEmpty()) return found.values.toList()
            val classes = FixtureDex.classes(bundle, wanted)
            found.putAll(classes)
            next = classes.values.mapNotNull { it.superclass }.filter { !it.startsWith("Landroid/") && !it.startsWith("Ljava/") }.toSet()
        }
        return found.values.toList()
    }

    /** The shape the composer rule picks its method by. */
    private fun Method.isComposerBuild(media: String): Boolean {
        val parameters = parameterTypes.map(Any::toString)
        return AccessFlags.STATIC.isSet(accessFlags) && returnType.startsWith("LX/") && parameters.size >= 5 &&
            parameters.take(3) == listOf(CONTEXT, DRAWABLE, "Lcom/instagram/common/session/UserSession;") &&
            parameters[3].startsWith("LX/") && parameters[4] == media
    }

    /** The shape the text helper rule picks its method by. */
    private fun Method.isTextHelper(): Boolean {
        val parameters = parameterTypes.map(Any::toString)
        return AccessFlags.STATIC.isSet(accessFlags) && returnType.startsWith("LX/") && parameters.size == 5 &&
            parameters[0].startsWith("LX/") && parameters.drop(1) == listOf(STRING, "I", "I", "Z")
    }

    /**
     * [count] calls of [hook] in [method], each handed alone the register the move-result right
     * before it took in from a static call. A card paint may instead sit right after TextPaint's
     * own (int) constructor, where a build (386314340) inlines the maker, handed the paint it built.
     */
    private fun assertHandedOnAfterMade(what: String, method: MutableMethod, hook: String, count: Int) {
        val code = method.code()
        val hooks = code.indices.filter { code[it].isHook(hook) }
        assertEquals("$what: $hook calls", count, hooks.size)
        for (at in hooks) {
            val built = code[at - 1].reference()
            if (hook == CARD_PAINT && built != null && built.definingClass == TEXT_PAINT && built.name == "<init>") {
                assertEquals("$what ${method.name}@$at: TextPaint's (int) constructor", listOf("I"), built.parameterTypes.map(Any::toString))
                val constructor = code[at - 1]
                val paint = (constructor as? FiveRegisterInstruction)?.registerC ?: (constructor as RegisterRangeInstruction).startRegister
                val call = code[at] as RegisterRangeInstruction
                assertEquals("$what ${method.name}@$at: handed the paint it built", paint, call.startRegister)
                assertEquals("$what ${method.name}@$at: alone", 1, call.registerCount)
                continue
            }
            val moved = code[at - 1]
            assertEquals("$what ${method.name}@$at: right after a move-result", Opcode.MOVE_RESULT_OBJECT, moved.opcode)
            assertTrue("$what ${method.name}@$at: of a static call", code[at - 2].opcode in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE))
            val call = code[at] as RegisterRangeInstruction
            assertEquals("$what ${method.name}@$at: handed what was made", (moved as OneRegisterInstruction).registerA, call.startRegister)
            assertEquals("$what ${method.name}@$at: alone", 1, call.registerCount)
        }
    }

    private fun Instruction.reference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Method.sig(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

    private fun declaredBundles(): List<java.io.File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        return versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
    }

    /** [count] returns in [method], each right after [hook] handed [register] alone, none jumped past. */
    private fun assertHandedOnBeforeReturns(what: String, method: MutableMethod, hook: String, register: Int, count: Int) {
        val code = method.code()
        val targets = method.jumpTargets()
        val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_VOID }
        assertEquals("$what: returns", count, returns.size)
        for (at in returns) {
            val call = code[at - 1]
            assertTrue("$what ${method.name}@$at: the hook", call.isHook(hook))
            assertEquals("$what ${method.name}@$at: handed the paint", register, (call as RegisterRangeInstruction).startRegister)
            assertEquals("$what ${method.name}@$at: alone", 1, call.registerCount)
            assertFalse("$what ${method.name}@$at: a jump lands past the hook", at in targets)
        }
        assertEquals("$what: hooks", count, code.count { it.isHook(hook) })
    }

    /** [count] answers of [method], each right after [hook] handed the answer and its answer moved back, none jumped past. */
    private fun assertAnsweredThrough(what: String, method: MutableMethod, hook: String, count: Int) {
        val code = method.code()
        val targets = method.jumpTargets()
        val answers = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
        assertEquals("$what: answers", count, answers.size)
        for (at in answers) {
            val answer = (code[at] as OneRegisterInstruction).registerA
            val call = code[at - 2]
            assertTrue("$what ${method.name}@$at: the hook", call.isHook(hook))
            assertEquals("$what ${method.name}@$at: handed the answer", answer, (call as RegisterRangeInstruction).startRegister)
            assertEquals("$what ${method.name}@$at: alone", 1, call.registerCount)
            assertEquals("$what ${method.name}@$at: its answer", Opcode.MOVE_RESULT_OBJECT, code[at - 1].opcode)
            assertEquals("$what ${method.name}@$at: answered", answer, (code[at - 1] as OneRegisterInstruction).registerA)
            assertFalse("$what ${method.name}@$at: a jump lands past the hook", at in targets || at - 1 in targets)
        }
        assertEquals("$what: hooks", count, code.count { it.isHook(hook) })
    }

    /** The declared build: every write of Prism Sans and IgTextView's set-up go through the extension. */
    @Test
    fun theDeclaredBuildSwapsEveryKeptFont() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                checkBuild(bundle.name, bundle)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /** The same in 460's other builds (#77, #95), where the helper moves class from build to build. */
    @Test
    fun everyOtherBuildSwapsEveryKeptFont() {
        val checked = Fixtures.otherBuilds().map { bundle ->
            checkBuild(bundle.parentFile.name, bundle)
            bundle.parentFile.name
        }
        assertEquals("the other builds: $checked", Fixtures.OTHER_BUILDS, checked.size)
    }

    /**
     * Patches the slice of [bundle] the finder reads and checks each change. Before the change,
     * each write keeps the Typeface a call returned just before it, so each hook
     * stands between Instagram's font loader and the field, and the helper's three fixed fonts
     * ("sans-serif" and "sans-serif-medium", which aren't Prism Sans) are left alone.
     */
    private fun checkBuild(label: String, bundle: java.io.File) {
        val holders = FixtureDex.classesHolding(bundle, PRISM_MARKER)
        assertEquals("$label: classes holding the marker", 1, holders.size)
        val views = FixtureDex.classes(bundle, setOf(IG_TEXT_VIEW)).values
        assertEquals("$label: IgTextView", 1, views.size)
        val compats = FixtureDex.classesHolding(bundle, FONT_RESOURCE_MARKER)
        assertEquals("$label: classes holding the font resource marker", 1, compats.size)
        val renderers = FixtureDex.classesHolding(bundle, EMOJI_MARKER)
        assertEquals("$label: classes holding the emoji marker", 1, renderers.size)
        val renderer = renderers.single()
        val subclasses = FixtureDex.subclasses(bundle, setOf(renderer.type))
        val family = listOf(renderer) + subclasses
        val lookupName = family.flatMap { it.methods }.single {
            !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == TYPEFACE && it.parameterTypes.map(Any::toString) == listOf(STRING)
        }.name
        val lookups = family.flatMap { listOf(it.type) + it.interfaces }.map { "$it->$lookupName($STRING)$TYPEFACE" }.toSet()
        val callerTypes = FixtureDex.methodsWhere(bundle, { dex -> dex.methodSection.any { it.toString() in lookups } }) { method ->
            method.code().any { it.methodCalled() in lookups }
        }.map { it.definingClass }.toSet()
        val callers = FixtureDex.classes(bundle, callerTypes).values
        val lookupCalls = callers.sumOf { caller -> caller.methods.sumOf { method -> method.code().count { it.methodCalled() in lookups } } }
        assertTrue("$label: calls to the emoji lookup", lookupCalls > 0)
        val emoji = FixtureDex.classes(bundle, setOf(IG_EMOJI)).values
        assertEquals("$label: Instagram's Emoji", 1, emoji.size)
        val sheets = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, EMOJI_SHEET_MARKER))
        val context = PatchContexts.of((holders + views + compats + renderers + subclasses + callers + emoji + sheets).distinctBy { it.type } + extension())

        // Two writes per weight, and the copies Redex makes of the getters in the helper's other
        // methods (`LX/00SM;->A0B` and `A0I` on 386614099, three and two).
        val helperClass = holders.single()
        val changeable = helperClass.staticFields.filter { it.type == TYPEFACE && !AccessFlags.FINAL.isSet(it.accessFlags) }.map { it.name }.toSet()
        val stockWrites = helperClass.methods.sumOf { method ->
            method.code().count { it.opcode == Opcode.SPUT_OBJECT && it.field().definingClass == helperClass.type && it.field().name in changeable }
        }
        assertTrue("$label: at least two writes per weight, found $stockWrites", stockWrites >= 6)
        val found = findFontSites()
        assertEquals("$label: writes", stockWrites, found.writes.size)
        assertEquals("$label: emoji lookup calls", lookupCalls, found.emojiCalls.size)
        for (write in found.writes) {
            val code = write.method.code()
            val loaded = code[write.at - 1]
            assertEquals("$label ${write.method.name}@${write.at}: a loaded font is kept", Opcode.MOVE_RESULT_OBJECT, loaded.opcode)
            assertEquals("$label ${write.method.name}@${write.at}: the loaded font is the one kept", write.register,
                (loaded as OneRegisterInstruction).registerA)
            val load = (code[write.at - 2] as ReferenceInstruction).reference as MethodReference
            assertEquals("$label ${write.method.name}@${write.at}: loaded by a call answering a Typeface", TYPEFACE, load.returnType)
        }
        // 460 reads IgTextViewUtils' one instance right before the call.
        val setUp = found.textViewInit.code()
        assertEquals("$label: the set-up's instance read first", Opcode.SGET_OBJECT, setUp.first().opcode)
        assertEquals("$label: the set-up hands on the view first", 1, found.initializeAt)
        assertEquals("$label: the view is the set-up's own", found.textViewInit.implementation!!.registerCount - 5, found.view)
        // The lookup by weight (`LX/00xE;->A09` on 386314341): a field's answer, and the fallback it's handed (#965).
        val weight = fontWeight(helperClass)
        val lookup = helperClass.methods.single {
            !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == TYPEFACE && it.parameterTypes.map(Any::toString) == listOf(CONTEXT, TYPEFACE, weight)
        }
        val fallback = lookup.implementation!!.registerCount - 4 + 2
        val stockAnswers = lookup.code().filter { it.opcode == Opcode.RETURN_OBJECT }.map { (it as OneRegisterInstruction).registerA }
        assertTrue("$label: the lookup answers its fallback", fallback in stockAnswers)
        assertTrue("$label: and a weight it keeps", stockAnswers.any { it != fallback })
        assertEquals("$label: answers", stockAnswers.size, found.answers.size)
        assertEquals("$label: the fallback's register", fallback, found.fallback)
        val helperType = holders.single().type
        swapFonts()

        val helper = context.mutableClassDefBy(helperType)
        assertWritesSwapped(label, helper, stockWrites)
        assertAnswersSwapped(label, helper.methods.single {
            it.name == lookup.name && it.parameterTypes.map(Any::toString) == listOf(CONTEXT, TYPEFACE, weight)
        }, stockAnswers.size)
        val fixed = helper.staticFields.filter { it.type == TYPEFACE && AccessFlags.FINAL.isSet(it.accessFlags) }.map { it.name }.toSet()
        assertEquals("$label: the fixed fonts", 3, fixed.size)
        for (method in helper.methods) {
            val code = method.code()
            for (at in code.indices) {
                if (code[at].opcode != Opcode.SPUT_OBJECT || code[at].field().name !in fixed) continue
                assertFalse("$label ${method.name}@$at: a fixed font goes through the hook", at >= 2 && code[at - 2].isHook(PRISM_TYPEFACE))
            }
        }
        assertTextViewHandedOn(label, context.mutableClassDefBy(IG_TEXT_VIEW).methods.toList())
        val getFont = found.getFont
        assertGetFontAsksFirst(label, context.mutableClassDefBy(getFont.definingClass).methods.single {
            it.name == getFont.name && it.parameterTypes.map(Any::toString) == listOf(CONTEXT, "I")
        })
        assertEmojiAnswersSwapped(label, callerTypes.flatMap { context.mutableClassDefBy(it).methods }, lookups, lookupCalls)
        assertEquals("$label: emoji picture names", 2, found.emojiNames.size)
        val (single, sheet) = found.emojiNames.map { it.method }
        assertEquals("$label: a single emoji's name is Emoji's", IG_EMOJI, single.definingClass)
        assertTrue("$label: a single emoji's name starts with \"emoji:/\"", single.code().any { it.loads("emoji:/") })
        assertTrue("$label: the sheet's name is built from Emoji", IG_EMOJI in sheet.parameterTypes.map(Any::toString))
        for (namer in listOf(single, sheet)) {
            assertEmojiNameMarked("$label ${namer.definingClass}->${namer.name}", context.mutableClassDefBy(namer.definingClass).methods.single {
                it.name == namer.name && it.parameterTypes.map(Any::toString) == namer.parameterTypes.map(Any::toString)
            })
        }
    }

    /** The one image name the method makes takes its String from the hook, which was handed that String. */
    private fun assertEmojiNameMarked(what: String, namer: MutableMethod) {
        val code = namer.code()
        val made = code.indices.filter { code[it].methodCalled() == IMAGE_URL_INIT }
        assertEquals("$what: image names made", 1, made.size)
        val at = made.single()
        val name = (code[at] as FiveRegisterInstruction).registerD
        assertTrue("$what: the hook right before", code[at - 2].isHook(EMOJI_NAME))
        assertEquals("$what: handed the name", name, (code[at - 2] as RegisterRangeInstruction).startRegister)
        assertEquals("$what: alone", 1, (code[at - 2] as RegisterRangeInstruction).registerCount)
        assertEquals("$what: its answer", Opcode.MOVE_RESULT_OBJECT, code[at - 1].opcode)
        assertEquals("$what: in the name's place", name, (code[at - 1] as OneRegisterInstruction).registerA)
        assertEquals("$what: one hook", 1, code.count { it.isHook(EMOJI_NAME) })
    }

    private fun Instruction.loads(string: String): Boolean =
        (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) &&
            ((this as ReferenceInstruction).reference as StringReference).string == string

    /**
     * Each of the [count] calls to the emoji lookup moves its answer into a register, which goes
     * through the hook right away and takes the hook's answer in its place.
     */
    private fun assertEmojiAnswersSwapped(what: String, methods: List<Method>, lookups: Set<String>, count: Int) {
        var calls = 0
        for (method in methods) {
            val code = method.code()
            for (at in code.indices) {
                if (code[at].methodCalled() !in lookups) continue
                calls++
                val where = "$what ${method.name}@$at"
                assertEquals("$where: the answer is kept", Opcode.MOVE_RESULT_OBJECT, code[at + 1].opcode)
                val register = (code[at + 1] as OneRegisterInstruction).registerA
                val hook = code[at + 2]
                assertTrue("$where: and goes through the hook", hook.isHook(EMOJI_TYPEFACE))
                assertEquals("$where: the answer passed", register, (hook as RegisterRangeInstruction).startRegister)
                assertEquals("$where: the answer alone", 1, hook.registerCount)
                assertEquals("$where: the hook's answer", Opcode.MOVE_RESULT_OBJECT, code[at + 3].opcode)
                assertEquals("$where: kept in its place", register, (code[at + 3] as OneRegisterInstruction).registerA)
            }
        }
        assertEquals("$what: emoji lookup calls", count, calls)
        assertEquals("$what: emoji hooks", count, methods.sumOf { method -> method.code().count { it.isHook(EMOJI_TYPEFACE) } })
    }

    /**
     * ResourcesCompat.getFont hands its Context and resource id to the extension first, answers what
     * comes back when it isn't null, and otherwise jumps to what it did before.
     */
    private fun assertGetFontAsksFirst(what: String, getFont: MutableMethod) {
        val code = getFont.code()
        val parameters = getFont.implementation!!.registerCount - 2
        val ask = code[0]
        assertEquals("$what: the extension is asked first", Opcode.INVOKE_STATIC, ask.opcode)
        assertEquals("$what: the hook", RESOURCE_FONT, (ask as ReferenceInstruction).reference.toString())
        assertEquals("$what: handed the Context", parameters, (ask as FiveRegisterInstruction).registerC)
        assertEquals("$what: and the id", parameters + 1, ask.registerD)
        assertEquals("$what: its answer", Opcode.MOVE_RESULT_OBJECT, code[1].opcode)
        val answer = (code[1] as OneRegisterInstruction).registerA
        assertEquals("$what: null goes on", Opcode.IF_EQZ, code[2].opcode)
        assertEquals("$what: to what getFont did before", 4, (code[2] as BuilderOffsetInstruction).target.location.index)
        assertEquals("$what: a font is answered", Opcode.RETURN_OBJECT, code[3].opcode)
        assertEquals("$what: the extension's", answer, (code[3] as OneRegisterInstruction).registerA)
        assertTrue("$what: the answer's register is no parameter", answer < parameters)
    }

    /**
     * [count] answers of the lookup by weight, each right after the hook handed the answer and the
     * fallback, which answers in the answer's place, none jumped past.
     */
    private fun assertAnswersSwapped(what: String, lookup: MutableMethod, count: Int) {
        val code = lookup.code()
        val fallback = lookup.implementation!!.registerCount - 4 + 2
        val targets = lookup.jumpTargets()
        val answers = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
        assertEquals("$what: answers", count, answers.size)
        for (at in answers) {
            val answer = (code[at] as OneRegisterInstruction).registerA
            val hook = code[at - 2]
            assertEquals("$what ${lookup.name}@$at: the hook", PRISM_ANSWER, hook.methodCalled())
            assertEquals("$what ${lookup.name}@$at: handed the answer", answer, (hook as FiveRegisterInstruction).registerC)
            assertEquals("$what ${lookup.name}@$at: and the fallback", fallback, hook.registerD)
            assertEquals("$what ${lookup.name}@$at: its answer", Opcode.MOVE_RESULT_OBJECT, code[at - 1].opcode)
            assertEquals("$what ${lookup.name}@$at: answered", answer, (code[at - 1] as OneRegisterInstruction).registerA)
            assertFalse("$what ${lookup.name}@$at: a jump lands past the hook", at in targets || at - 1 in targets)
        }
        assertEquals("$what: hooks", count, code.count { it.methodCalled() == PRISM_ANSWER })
    }

    /** [count] writes of a Typeface field that can change, each right after the hook on its own register, none jumped past. */
    private fun assertWritesSwapped(what: String, helper: ClassDef, count: Int) {
        val changeable = helper.staticFields.filter { it.type == TYPEFACE && !AccessFlags.FINAL.isSet(it.accessFlags) }
            .map { it.name }.toSet()
        val methods = helper.methods.map { it as MutableMethod }
        var writes = 0
        for (method in methods) {
            val code = method.code()
            val targets = method.jumpTargets()
            for (at in code.indices) {
                val write = code[at]
                if (write.opcode != Opcode.SPUT_OBJECT) continue
                if (write.field().definingClass != helper.type || write.field().name !in changeable) continue
                writes++
                val register = (write as OneRegisterInstruction).registerA
                val call = code[at - 2]
                assertTrue("$what ${method.name}@$at: the hook", call.isHook(PRISM_TYPEFACE))
                assertEquals("$what ${method.name}@$at: the font passed", register, (call as RegisterRangeInstruction).startRegister)
                assertEquals("$what ${method.name}@$at: the font alone", 1, call.registerCount)
                assertEquals("$what ${method.name}@$at: the answer", Opcode.MOVE_RESULT_OBJECT, code[at - 1].opcode)
                assertEquals("$what ${method.name}@$at: the answer is kept", register, (code[at - 1] as OneRegisterInstruction).registerA)
                assertFalse("$what ${method.name}@$at: a jump lands past the hook", at in targets || at - 1 in targets)
            }
        }
        assertEquals("$what: writes", count, writes)
        assertEquals("$what: hooks", count, methods.sumOf { method -> method.code().count { it.isHook(PRISM_TYPEFACE) } })
    }

    /** One hook right after the one call to IgTextViewUtils.initialize, handed the view that call was given. */
    private fun assertTextViewHandedOn(what: String, methods: List<MutableMethod>) {
        val hooks = methods.flatMap { method -> method.code().withIndex().filter { it.value.isHook(TEXT_VIEW) }.map { method to it.index } }
        assertEquals("$what: text view hooks", 1, hooks.size)
        val (method, at) = hooks.single()
        val code = method.code()
        val initialize = code[at - 1]
        assertEquals("$what: right after the set-up", INITIALIZE, (initialize as ReferenceInstruction).reference.toString())
        val given = (initialize as FiveRegisterInstruction).run { if (opcode == Opcode.INVOKE_VIRTUAL) registerD else registerC }
        assertEquals("$what: the view the set-up was given", given, (code[at] as RegisterRangeInstruction).startRegister)
        assertEquals("$what: the view alone", 1, (code[at] as RegisterRangeInstruction).registerCount)
        assertFalse("$what: a jump lands past the hook", at + 1 in method.jumpTargets())
    }

    private fun Instruction.isHook(hook: String) =
        opcode == Opcode.INVOKE_STATIC_RANGE && (this as ReferenceInstruction).reference.toString() == hook

    private fun Instruction.field(): FieldReference = (this as ReferenceInstruction).reference as FieldReference

    private fun Instruction.methodCalled(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.toString()

    private fun MutableMethod.jumpTargets(): Set<Int> =
        implementation!!.instructions.filterIsInstance<BuilderOffsetInstruction>().map { it.target.location.index }.toSet()

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Method.isInstance(): Boolean = !AccessFlags.STATIC.isSet(accessFlags)

    /** Whether [this] takes exactly [types], each written in full or as a prefix ending in `/` (`LX/` for any Redex class). */
    private fun Method.takes(vararg types: String): Boolean {
        val taken = parameterTypes.map(Any::toString)
        return taken.size == types.size && taken.zip(types).all { (type, want) -> if (want.endsWith("/")) type.startsWith(want) else type == want }
    }

    private companion object {
        const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
        const val HELPER = "Lfixture/PrismFonts;"
        const val REPOSITORY = "Lfixture/Typefaces;"
        const val TYPEFACE = "Landroid/graphics/Typeface;"
        const val CONTEXT = "Landroid/content/Context;"
        const val WEIGHT = "Lfixture/FontWeight;"
        val WEIGHTS = listOf("A00", "A01", "A02")

        /** The static (Typeface, boolean) answering the enum [type] names a font's weight with, as 460's helpers have. */
        fun weightOf(type: String): Method = method(
            type, "A0Z", listOf(TYPEFACE, "Z"), WEIGHT, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, 3,
            """
                const/4 v0, 0x0
                return-object v0
            """,
        )

        const val COMPAT = "Lfixture/ResourcesCompat;"
        const val EMOJI = "Lfixture/FacebookEmoji;"
        const val EMOJI_IMPL = "Lfixture/FacebookEmojiImpl;"
        const val EMOJI_FONTS = "Lfixture/EmojiFonts;"
        const val CALLER = "Lfixture/EmojiBitmaps;"
        const val SHEETS = "Lfixture/EmojiSheets;"
        const val STRING = "Ljava/lang/String;"

        fun extension(): ClassDef = ExtensionDex.classDef(FONTS)

        const val STYLES = "Lfixture/PrismStyles;"
        const val RESOLVE = "Lfixture/ResolveTypeface;"
        const val PAINT = "Landroid/graphics/Paint;"
        const val OBJECT = "Ljava/lang/Object;"

        /**
         * A stand-in shaped like 460's font helper as its paint styling has it (`LX/00SM;->A0F` on
         * 386614099): the marker, its weight's enum, and [stylers] instance (Context, Paint, Typeface,
         * weight) voids that set the paint's Typeface when they're handed one, or only read it when
         * [setsTypeface] is false, and return with nothing set when they aren't, that path jumping to
         * the last return.
         */
        fun paintStyler(type: String = STYLES, stylers: Int = 1, setsTypeface: Boolean = true, spoilPaint: Boolean = false): ClassDef {
            val methods = mutableListOf(
                method(
                    type, "A04", listOf("Landroid/widget/TextView;"), "V", AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, 2,
                    """
                        const-string v0, "$PRISM_MARKER"
                        return-void
                    """,
                ),
                weightOf(type),
            )
            repeat(stylers) { i ->
                methods += method(
                    type, "A0" + ('C' + i), listOf(CONTEXT, PAINT, TYPEFACE, WEIGHT), "V",
                    AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, 7,
                    buildString {
                        if (spoilPaint) appendLine("const/4 p2, 0x0")
                        appendLine("if-eqz p3, :done")
                        if (setsTypeface) {
                            appendLine("invoke-virtual { p2, p3 }, $PAINT->setTypeface($TYPEFACE)$TYPEFACE")
                        } else {
                            appendLine("invoke-virtual { p2 }, $PAINT->getTypeface()$TYPEFACE")
                        }
                        appendLine("return-void")
                        appendLine(":done")
                        appendLine("return-void")
                    },
                )
            }
            return ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, OBJECT, null, null, null, null, methods)
        }

        /**
         * A stand-in shaped like 460's Compose resolveTypeface lambda (`LX/08iJ;->invoke` on 386614099): it asks
         * FontFamilyResolverImpl for the Typeface and answers it from v1, once where a branch lands
         * and once at the end, holding the cast message, or another string when [holdsCast] is false.
         */
        fun resolver(type: String = RESOLVE, holdsCast: Boolean = true): ClassDef {
            val cast = if (holdsCast) TYPEFACE_CAST else "something else"
            return ImmutableClassDef(
                type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, OBJECT, null, null, null, null,
                listOf(
                    method(
                        type, "invoke", List(4) { OBJECT }, OBJECT, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, 15,
                        """
                            invoke-static { p1, p2 }, $FONT_FAMILY_RESOLVER->A00(${FONT_FAMILY_RESOLVER}Lfixture/Request;)Lfixture/Resolved;
                            move-result-object v1
                            if-eqz p3, :ready
                            const-string v0, "$cast"
                            :answer
                            return-object v1
                            :ready
                            const-string v0, "$cast"
                            if-nez v1, :answer
                            const/4 v1, 0x0
                            return-object v1
                        """,
                    ),
                ),
            )
        }

        const val LAYOUT = "Lfixture/TextLayoutBuilder;"

        /**
         * A stand-in shaped like 460's TextLayoutBuilder (`LX/08dV;`): the marker in a void of its own,
         * and [setters] instance (Typeface) voids that set a Paint's Typeface, or only read it when
         * [setsTypeface] is false, with a jump back to the first instruction when [jumpToStart] is.
         */
        fun layoutBuilder(type: String = LAYOUT, setters: Int = 1, setsTypeface: Boolean = true, jumpToStart: Boolean = false): ClassDef {
            val methods = mutableListOf(
                method(
                    type, "A00", emptyList(), "V", AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, 2,
                    """
                        const-string v0, "$LAYOUT_MARKER"
                        return-void
                    """,
                ),
            )
            repeat(setters) { i ->
                methods += method(
                    type, "A0" + ('8' + i), listOf(TYPEFACE), "V", AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, 4,
                    buildString {
                        appendLine(":start")
                        appendLine("const/4 v0, 0x0")
                        if (setsTypeface) {
                            appendLine("invoke-virtual { v0, p1 }, $PAINT->setTypeface($TYPEFACE)$TYPEFACE")
                        } else {
                            appendLine("invoke-virtual { v0 }, $PAINT->getTypeface()$TYPEFACE")
                        }
                        appendLine("const-string v1, \"$LAYOUT_MARKER\"")
                        if (jumpToStart) appendLine("if-eqz p1, :start")
                        appendLine("return-void")
                    },
                )
            }
            return ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, OBJECT, null, null, null, null, methods)
        }

        const val COMPOSER = "Lfixture/StoryComposer;"
        const val STICKER = "Lfixture/SharedPostSticker;"
        const val TEXT_DRAWABLE = "Lfixture/TextDrawable;"
        const val TEXT_BASE = "Lfixture/TextBase;"
        const val MAKERS = "Lfixture/Paints;"
        const val FIXED_MAKERS = "Lfixture/FixedPaints;"
        const val DRAWABLE = "Landroid/graphics/drawable/Drawable;"
        const val TEXT_PAINT = "Landroid/text/TextPaint;"
        const val PROFILE_PICTURE = "profilePicBitmap"

        /**
         * A stand-in shaped like 460's story composer (`LX/0RIH;` on 386614099): a method holding the width error,
         * and one building the sticker through [stickers] constructors taking a post's ImageUrl and
         * types, after making [captions] TextPaints with a static (int) call, or one taking nothing
         * when [fixedMaker].
         */
        fun composer(captions: Int = 1, stickers: Int = 1, fixedMaker: Boolean = false): ClassDef = ImmutableClassDef(
            COMPOSER, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, OBJECT, null, null, null, null,
            listOf(
                method(
                    COMPOSER, "A01", listOf(CONTEXT, "F"), "F", AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, 3,
                    """
                        const-string v0, "$MEDIA_WIDTH_ERROR"
                        return p1
                    """,
                ),
                method(
                    COMPOSER, "A00", listOf(CONTEXT), OBJECT, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, 5,
                    buildString {
                        appendLine("const/4 v3, 0x0")
                        appendLine("const/16 v0, 0x10")
                        repeat(captions) {
                            appendLine(if (fixedMaker) "invoke-static { }, $FIXED_MAKERS->A0V()$TEXT_PAINT" else "invoke-static { v0 }, $MAKERS->A0p(I)$TEXT_PAINT")
                            appendLine("move-result-object v1")
                        }
                        appendLine("new-instance v2, $STICKER")
                        repeat(stickers) { i ->
                            val type = if (i == 0) STICKER else "Lfixture/OtherSticker$i;"
                            appendLine("invoke-direct { v2, p0, v3, v3, v3 }, $type-><init>($CONTEXT${CARD_STICKER_PARAMETERS.joinToString("")})V")
                        }
                        appendLine("return-object v2")
                    },
                ),
            ),
        )

        /** A static taking nothing that builds an antialiased TextPaint, or hands back one it kept unless it [builds]. */
        fun fixedPaints(builds: Boolean): ClassDef = ImmutableClassDef(
            FIXED_MAKERS, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, OBJECT, null, null, null, null,
            listOf(
                method(
                    FIXED_MAKERS, "A0V", emptyList(), TEXT_PAINT, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, 2,
                    if (builds) """
                        const/4 v1, 0x1
                        new-instance v0, $TEXT_PAINT
                        invoke-direct { v0, v1 }, $TEXT_PAINT-><init>(I)V
                        return-object v0
                    """ else """
                        sget-object v0, $FIXED_MAKERS->kept:$TEXT_PAINT
                        return-object v0
                    """,
                ),
            ),
        )

        /**
         * A stand-in shaped like 460's shared post sticker (`LX/0CXh;` on 386614099): a Drawable, or not when
         * [drawable] is false, whose constructor makes [paints] TextPaints it keeps and one it drops,
         * then three text drawables of [textType] with a static (Context, int) call, a jump landing
         * right after the first when [jumpAfter], and a static helper making one more.
         */
        fun sticker(drawable: Boolean = true, paints: Int = 2, textType: String = TEXT_DRAWABLE, jumpAfter: Boolean = false): ClassDef {
            val superclass = if (drawable) DRAWABLE else OBJECT
            val text = "$MAKERS->A15(${CONTEXT}I)$textType"
            return ImmutableClassDef(
                STICKER, AccessFlags.PUBLIC.value, superclass, null, null, null, null,
                listOf(
                    method(
                        STICKER, "<init>", listOf(CONTEXT) + CARD_STICKER_PARAMETERS, "V",
                        AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value, 9,
                        buildString {
                            appendLine("invoke-direct { p0 }, $superclass-><init>()V")
                            appendLine("const/16 v0, 0x10")
                            repeat(paints) {
                                appendLine("invoke-static { v0 }, $MAKERS->A0p(I)$TEXT_PAINT")
                                appendLine("move-result-object v1")
                            }
                            appendLine("invoke-static { v0 }, $MAKERS->A0p(I)$TEXT_PAINT")
                            if (jumpAfter) appendLine("if-eqz p2, :made")
                            repeat(3) { i ->
                                appendLine("invoke-static { p1, v0 }, $text")
                                appendLine("move-result-object v2")
                                if (i == 0 && jumpAfter) appendLine(":made")
                                appendLine("iput-object v2, p0, $STICKER->A0$i:$textType")
                            }
                            appendLine("return-void")
                        },
                    ),
                    method(
                        STICKER, "A01", listOf(STICKER, STRING, "I", "I", "Z"), textType,
                        AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value, 7,
                        """
                            iget-object v0, p0, $STICKER->A0Z:$CONTEXT
                            invoke-static { v0, p2 }, $text
                            move-result-object v1
                            return-object v1
                        """,
                    ),
                ),
            )
        }

        /** A text drawable keeping [paints] TextPaints of its own, besides a static one, under [superclass]. */
        fun textDrawable(type: String = TEXT_DRAWABLE, paints: Int = 1, superclass: String = DRAWABLE): ClassDef = ImmutableClassDef(
            type, AccessFlags.PUBLIC.value, superclass, null, null, null,
            List(paints) { ImmutableField(type, "A0m$it", TEXT_PAINT, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null) } +
                ImmutableField(type, "A0s", TEXT_PAINT, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value, null, null, null),
            null,
        )

        /**
         * A stand-in shaped like 460's emoji renderer (`LX/08Ca;` and `LX/01RA;` on 386614099): an
         * abstract base holding the marker in the span it builds, and its one subclass with [lookups]
         * instance (String) Typeface lookups, which belong to the interface the base shares with the
         * class that answers nothing.
         */
        fun emoji(type: String = EMOJI, lookups: Int = 1): Array<ClassDef> {
            val flags = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
            val base = ImmutableClassDef(
                type, AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, "Ljava/lang/Object;", listOf(EMOJI_FONTS), null, null, null,
                listOf(
                    method(
                        type, "A02", emptyList(), "Landroid/text/style/TypefaceSpan;", flags, 3,
                        """
                            new-instance v0, Landroid/text/style/TypefaceSpan;
                            const-string v1, "$EMOJI_MARKER"
                            invoke-direct { v0, v1 }, Landroid/text/style/TypefaceSpan;-><init>($STRING)V
                            return-object v0
                        """,
                    ),
                ),
            )
            val subclass = type.removeSuffix(";") + "Impl;"
            val methods = List(lookups) { i ->
                method(
                    subclass, if (i == 0) "CED" else "CED$i", listOf(STRING), TYPEFACE, flags, 3,
                    """
                        const/4 v0, 0x0
                        return-object v0
                    """,
                )
            }
            return arrayOf(base, ImmutableClassDef(subclass, flags, type, null, null, null, null, methods))
        }

        /**
         * A stand-in for Instagram's Emoji: [namers] static (String, String) image names, each making
         * its image name [made] times, and one (String) one that hands its emoji to the first.
         */
        fun igEmoji(namers: Int = 1, made: Int = 1): ClassDef {
            val flags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value
            val methods = mutableListOf(
                method(
                    IG_EMOJI, "A00", listOf(STRING), IMAGE_URL, flags, 2,
                    """
                        const/4 v0, 0x0
                        return-object v0
                    """,
                ),
            )
            repeat(namers) { i ->
                methods += method(
                    IG_EMOJI, "A0${i + 1}", listOf(STRING, STRING), IMAGE_URL, flags, 4,
                    buildString {
                        appendLine("const-string v1, \"emoji:/\"")
                        repeat(made) {
                            appendLine("new-instance v0, $IMAGE_URL")
                            appendLine("invoke-direct { v0, v1 }, $IMAGE_URL_INIT")
                        }
                        appendLine("return-object v0")
                    },
                )
            }
            return ImmutableClassDef(IG_EMOJI, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, methods)
        }

        /**
         * A stand-in for the class naming a sheet of six emoji pictures: the marker, then one image
         * name made from a String, and a jump to that call if asked.
         */
        fun sheets(jump: Boolean = false): ClassDef {
            val flags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value
            val body = buildString {
                appendLine("const-string v1, \"$EMOJI_SHEET_MARKER\"")
                appendLine("new-instance v0, $IMAGE_URL")
                if (jump) appendLine("if-eqz p3, :make")
                appendLine(":make")
                appendLine("invoke-direct { v0, v1 }, $IMAGE_URL_INIT")
                appendLine("return-object v0")
            }
            return ImmutableClassDef(
                SHEETS, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null,
                listOf(
                    method(
                        SHEETS, "A00", listOf("Lcom/instagram/common/session/UserSession;", IG_EMOJI, "[$IG_EMOJI", "I"), IMAGE_URL,
                        flags, 6, body,
                    ),
                ),
            )
        }

        /**
         * A stand-in for the code that draws Instagram's emoji: two calls to the lookup through its
         * interface, by range from registers past 15, and one by the renderer's own name. Each moves
         * its answer into a register, but for the second when [kept] is false.
         */
        fun emojiCaller(kept: Boolean = true): ClassDef {
            val lookup = "$EMOJI_FONTS->CED($STRING)$TYPEFACE"
            val flags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value
            return ImmutableClassDef(
                CALLER, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null,
                listOf(
                    method(
                        CALLER, "draw", listOf(EMOJI_FONTS, STRING), TYPEFACE, flags, 20,
                        """
                            invoke-interface/range { p0 .. p1 }, $lookup
                            move-result-object v16
                            invoke-interface/range { p0 .. p1 }, $lookup
                            ${if (kept) "move-result-object v3" else "const/4 v3, 0x0"}
                            return-object v16
                        """,
                    ),
                    method(
                        CALLER, "drawDirect", listOf(EMOJI, STRING), TYPEFACE, flags, 3,
                        """
                            invoke-virtual { p0, p1 }, $EMOJI->CED($STRING)$TYPEFACE
                            move-result-object v0
                            return-object v0
                        """,
                    ),
                ),
            )
        }

        /**
         * A stand-in for AndroidX's ResourcesCompat: the marker in its loader, and [getters] static
         * (Context, int) Typeface getters with [registers] registers, two of them the parameters.
         */
        fun compat(getters: Int = 1, registers: Int = 8): ClassDef {
            val flags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value
            val methods = mutableListOf(
                method(
                    COMPAT, "loadFont", listOf(CONTEXT, "I"), "V", flags, 3,
                    """
                        const-string v0, "$FONT_RESOURCE_MARKER"
                        return-void
                    """,
                ),
            )
            repeat(getters) { i ->
                methods += method(
                    COMPAT, if (i == 0) "getFont" else "getFont$i", listOf(CONTEXT, "I"), TYPEFACE, flags, registers,
                    if (registers > 2) {
                        """
                            move-object v1, p0
                            const/4 v0, 0x0
                            return-object v0
                        """
                    } else {
                        """
                            const/4 p0, 0x0
                            return-object p0
                        """
                    },
                )
            }
            return ImmutableClassDef(COMPAT, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, methods)
        }

        /**
         * A stand-in shaped like 460's helper (`LX/00SM;` on 386614099): it holds the marker, names a
         * weight with an enum of its own unless [weighs] is false, keeps [fields] weights in static
         * fields that can change and one fixed font in a final one, loads each weight as it starts
         * (with the empty path jumping to the write with null) and again in a getter of its own for
         * the first [getters] of them.
         */
        fun helper(
            type: String = HELPER,
            fields: Int = 3,
            getters: Int = 3,
            extraWrite: Boolean = false,
            copyLoads: Int? = null,
            weightLookups: Int = 1,
            spoilFallback: Boolean = false,
            weighs: Boolean = true,
        ): ClassDef {
            val weights = WEIGHTS.take(fields)
            val start = buildString {
                appendLine("const-string v1, \"sans-serif\"")
                appendLine("const/4 v0, 0x0")
                appendLine("invoke-static { v1, v0 }, $TYPEFACE->create(Ljava/lang/String;I)$TYPEFACE")
                appendLine("move-result-object v0")
                appendLine("sput-object v0, $type->A07:$TYPEFACE")
                weights.forEachIndexed { i, weight ->
                    appendLine("sget-object v0, $REPOSITORY->A04:$REPOSITORY")
                    appendLine("if-eqz v0, :empty$i")
                    appendLine("invoke-virtual { v0 }, $REPOSITORY->load$i()$TYPEFACE")
                    appendLine("move-result-object v0")
                    appendLine(":write$i")
                    appendLine("sput-object v0, $type->$weight:$TYPEFACE")
                }
                if (extraWrite) appendLine("sput-object v0, $type->A00:$TYPEFACE")
                appendLine("return-void")
                weights.indices.forEach { i ->
                    appendLine(":empty$i")
                    appendLine("const/4 v0, 0x0")
                    appendLine("goto :write$i")
                }
            }
            val methods = mutableListOf(
                method(type, "<clinit>", emptyList(), "V", AccessFlags.STATIC.value or AccessFlags.CONSTRUCTOR.value, 2, start),
                method(
                    type, "A04", listOf("Landroid/widget/TextView;"), "V", AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, 2,
                    """
                        const-string v0, "$PRISM_MARKER"
                        return-void
                    """,
                ),
            )
            weights.take(getters).forEachIndexed { i, weight ->
                methods += method(
                    type, "A0${5 + i}", listOf(CONTEXT), TYPEFACE, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, 3,
                    """
                        sget-object v0, $type->$weight:$TYPEFACE
                        if-nez v0, :done
                        invoke-static { p1 }, $REPOSITORY->get$i($CONTEXT)$TYPEFACE
                        move-result-object v0
                        sput-object v0, $type->$weight:$TYPEFACE
                        :done
                        return-object v0
                    """,
                )
            }
            if (weighs) methods += weightOf(type)
            // 460 copies a getter into the helper's other methods; this copies the first weight's, [copyLoads] the getter's loader it asks.
            if (copyLoads != null) {
                methods += method(
                    type, "A09", listOf(CONTEXT), "V", AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, 2,
                    """
                        invoke-static { p0 }, $REPOSITORY->get$copyLoads($CONTEXT)$TYPEFACE
                        move-result-object v0
                        sput-object v0, $type->${weights.first()}:$TYPEFACE
                        return-void
                    """,
                )
            }
            // The lookup by weight: the kept weight when there is one, else the fallback it's handed.
            repeat(weightLookups) { i ->
                methods += method(
                    type, "A0" + ('A' + i), listOf(CONTEXT, TYPEFACE, WEIGHT), TYPEFACE, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, 5,
                    buildString {
                        appendLine("sget-object v0, $type->${weights.last()}:$TYPEFACE")
                        if (spoilFallback) appendLine("const/4 p2, 0x0")
                        appendLine("if-eqz v0, :fallback")
                        appendLine("return-object v0")
                        appendLine(":fallback")
                        appendLine("return-object p2")
                    },
                )
            }
            val flags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value
            val staticFields = weights.map { ImmutableField(type, it, TYPEFACE, flags, null, null, null) } +
                ImmutableField(type, "A07", TYPEFACE, flags or AccessFlags.FINAL.value, null, null, null)
            return ImmutableClassDef(
                type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;",
                null, null, null, staticFields, methods,
            )
        }

        /**
         * IgTextView with its set-up called first in init on IgTextViewUtils' one instance, as 460
         * calls it (IgTextView.init on 386614099), [calls] times, and a jump to just after it if
         * asked. With [static] it's called as a static, which no 460 build does.
         */
        fun textView(calls: Int = 1, jumpAfter: Boolean = false, static: Boolean = false): ClassDef {
            val utils = INITIALIZE.substringBefore("->")
            val body = buildString {
                repeat(calls) {
                    if (!static) appendLine("sget-object v0, $utils->INSTANCE:$utils")
                    appendLine(if (static) "invoke-static { p0, p1, p2 }, $INITIALIZE" else "invoke-virtual { v0, p0, p1, p2 }, $INITIALIZE")
                }
                appendLine(":after")
                appendLine("const/4 v0, 0x0")
                if (jumpAfter) appendLine("if-eqz p3, :after")
                appendLine("return-void")
            }
            return ImmutableClassDef(
                IG_TEXT_VIEW, AccessFlags.PUBLIC.value, "Landroid/widget/TextView;", null, null, null, null,
                listOf(
                    method(
                        IG_TEXT_VIEW, "init", listOf(CONTEXT, "Landroid/util/AttributeSet;", "I", "I"), "V",
                        AccessFlags.PRIVATE.value or AccessFlags.FINAL.value, 6, body,
                    ),
                ),
            )
        }

        fun method(type: String, name: String, parameters: List<String>, returns: String, flags: Int, registers: Int, body: String): Method =
            ImmutableMethod.of(
                MutableMethod(
                    ImmutableMethod(
                        type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                        ImmutableMethodImplementation(registers, emptyList(), null, null),
                    ),
                ).apply { addInstructions(0, body.trimIndent().lines().filter { it.isNotBlank() }.joinToString("\n")) },
            )
    }
}
