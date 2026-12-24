/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.emoji

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import app.morphe.util.namedRegisters
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableExceptionHandler
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.ImmutableTryBlock
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA as FEED_MEDIA

/**
 * Emoji style: first thing in EmojiCompat's process, the strategy it was handed goes through
 * EmojiStyle.replaceStrategy and the answer replaces it, and a process the patch can't tell the
 * strategy of fails the patch before a change. In front of the typeface read in EmojiCompat's
 * span's draw, the span goes to EmojiFonts.drawn with the paint it draws with, and draw returns
 * when the extension drew the emoji (#166). First thing in the setText of Instagram's own text
 * views, the text goes through EmojiFonts.viewText and the answer is set; right before a caption's
 * StaticLayout is built, first thing in Litho's and rendercore's text layouts and right after
 * Compose's paragraph keeps its text, the text goes through the extension the same way (#946).
 */
class EmojiStyleHookTest {
    @Test
    fun theHooksAreInTheExtension() {
        for ((type, hook) in listOf(
            EMOJI_STYLE to REPLACE_STRATEGY, EMOJI_FONTS to SPAN_DRAWN, EMOJI_FONTS to VIEW_TEXT, EMOJI_FONTS to COMPOSE_TEXT,
            EMOJI_FONTS to LITHO_TEXT, EMOJI_FONTS to RENDERCORE_TEXT, EMOJI_FONTS to LAYOUT_TEXT,
        )) {
            val declared = ExtensionDex.classDef(type).methods
                .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
                .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
            assertTrue("$hook is not in the extension: $declared", hook in declared)
        }
    }

    @Test
    fun processAsksForTheStrategyFirst() {
        val context = PatchContexts.of(listOf(process(), extension()))

        val found = context.findEmojiProcess()
        assertEquals(PROCESS, found.method.definingClass)
        assertEquals("p4", found.strategy)
        context.askReplaceStrategy()

        assertAsks("stand-in", context.mutableClassDefBy(PROCESS).methods.single { it.name == "A04" }, 18)
    }

    @Test
    fun aProcessItCantTellTheStrategyOfFailsThePatch() {
        for ((case, classes) in listOf(
            "two methods holding the checks" to listOf(process(), process(type = "Lfixture/OtherCompat;"), extension()),
            "a static process" to listOf(process(static = true), extension()),
            "a most emoji count still taken" to listOf(process(counted = true), extension()),
            "the start not checked for being negative" to listOf(process(startChecked = false), extension()),
            "the strategy never compared" to listOf(process(compared = false), extension()),
            "a jump onto the start" to listOf(process(loop = true), extension()),
            "no hook in the extension" to listOf(process()),
        )) {
            val failure = assertThrows(case, PatchException::class.java) { PatchContexts.of(classes).findEmojiProcess() }
            assertTrue("$case: ${failure.message}", failure.message!!.startsWith("Emoji style:"))
        }
    }

    /** A refusal comes before any change: process keeps every instruction it had. */
    @Test
    fun aRefusalChangesNothing() {
        val stub = process(compared = false)
        val context = PatchContexts.of(listOf(stub, extension()))
        val before = stub.process().instructions().map { it.opcode }
        assertThrows(PatchException::class.java) { context.askReplaceStrategy() }
        assertEquals(before, context.classDefBy(PROCESS).process().instructions().map { it.opcode })
    }

    @Test
    fun theSpanDrawsThroughTheExtension() {
        val context = PatchContexts.of(listOf(process(), span(), extension(), fonts()))

        context.styleEmoji()

        assertAsks("stand-in", context.mutableClassDefBy(PROCESS).methods.single { it.name == "A04" }, 18)
        assertDraws("stand-in", context.mutableClassDefBy(SPAN).methods.single(), 3, 6)
    }

    @Test
    fun aSpanDrawItCantHookFailsThePatch() {
        for ((case, classes) in listOf(
            "no EmojiCompat get" to listOf(process(gets = 0), span(), extension(), fonts()),
            "two EmojiCompat gets" to listOf(process(gets = 2), span(), extension(), fonts()),
            "two span draws" to listOf(process(), span(), span(type = "Lfixture/OtherSpan;"), extension(), fonts()),
            "a static draw" to listOf(process(), span(static = true), extension(), fonts()),
            "the typeface read twice" to listOf(process(), span(readTwice = true), extension(), fonts()),
            "a jump onto the typeface read" to listOf(process(), span(jumpOnto = true), extension(), fonts()),
            "a branch after the read" to listOf(process(), span(branchAfter = true), extension(), fonts()),
            "the characters drawn before the read" to listOf(process(), span(drawnBefore = true), extension(), fonts()),
            "a try block over the draw" to listOf(process(), span(tried = true), extension(), fonts()),
            "the paint parameter used after the read" to listOf(process(), span(paintAfter = true), extension(), fonts()),
            "this written before the read" to listOf(process(), span(thisWritten = true), extension(), fonts()),
            "no hook in the extension" to listOf(process(), span(), extension()),
        )) {
            val failure = assertThrows(case, PatchException::class.java) {
                PatchContexts.of(classes).findEmojiSpanDraw(PROCESS)
            }
            assertTrue("$case: ${failure.message}", failure.message!!.startsWith("Emoji style:"))
        }
    }

    /** The draw is found before process changes, so a draw the patch can't hook leaves process as it was. */
    @Test
    fun aSpanRefusalChangesNothing() {
        val stub = process()
        val context = PatchContexts.of(listOf(stub, span(drawnBefore = true), extension(), fonts()))
        val before = stub.process().instructions().map { it.opcode }
        assertThrows(PatchException::class.java) { context.styleEmoji() }
        assertEquals(before, context.classDefBy(PROCESS).process().instructions().map { it.opcode })
    }

    /**
     * Instagram's own text views, which extend TextView and never reach EmojiCompat, hand their text
     * to the extension first thing in setText and set its answer (#946).
     */
    @Test
    fun textViewsHandTheirTextToTheExtensionFirst() {
        val context = PatchContexts.of(listOf(process(), span(), extension(), fonts(), view(IG_TEXT_VIEW, locals = 3), view(LINK_TEXT_VIEW)))

        context.styleEmoji()

        assertLays("IgTextView", context.mutableClassDefBy(IG_TEXT_VIEW).setText(), 4)
        assertLays("LinkTextView", context.mutableClassDefBy(LINK_TEXT_VIEW).setText(), 2)
        assertAsks("stand-in", context.mutableClassDefBy(PROCESS).methods.single { it.name == "A04" }, 18)
    }

    /** A view this build lacks, or one that doesn't declare its own setText, is left out. */
    @Test
    fun aViewWithoutItsOwnSetTextIsLeftOut() {
        val context = PatchContexts.of(listOf(process(), span(), extension(), fonts(), view(IG_TEXT_VIEW, declares = false)))
        assertEquals(emptyList<String>(), context.findViewTexts().map { it.definingClass })
        context.styleEmoji()
        assertEquals(listOf(Opcode.INVOKE_SUPER, Opcode.RETURN_VOID), context.classDefBy(IG_TEXT_VIEW).methods.single().instructions().map { it.opcode })
    }

    @Test
    fun aTextViewItCantHookFailsThePatch() {
        for ((case, classes) in listOf(
            "a jump onto the start of setText" to listOf(view(IG_TEXT_VIEW, jumpOnto = true), view(LINK_TEXT_VIEW), fonts()),
            "a static setText" to listOf(view(LINK_TEXT_VIEW, static = true), fonts()),
            "no hook in the extension" to listOf(view(IG_TEXT_VIEW), extension()),
        )) {
            val failure = assertThrows(case, PatchException::class.java) { PatchContexts.of(classes).findViewTexts() }
            assertTrue("$case: ${failure.message}", failure.message!!.startsWith("Emoji style:"))
        }
    }

    /** The views are checked before anything changes, so one the patch can't hook leaves process and the other view as they were. */
    @Test
    fun aTextViewRefusalChangesNothing() {
        val stub = process()
        val context = PatchContexts.of(listOf(stub, span(), extension(), fonts(), view(IG_TEXT_VIEW, jumpOnto = true), view(LINK_TEXT_VIEW)))
        val before = stub.process().instructions().map { it.opcode }
        assertThrows(PatchException::class.java) { context.styleEmoji() }
        assertEquals(before, context.classDefBy(PROCESS).process().instructions().map { it.opcode })
        assertEquals(listOf(Opcode.INVOKE_SUPER, Opcode.RETURN_VOID), context.classDefBy(LINK_TEXT_VIEW).setText().instructions().map { it.opcode })
    }

    /**
     * Compose's paragraph hands the text it kept to the extension right after keeping it, and keeps
     * and lays out the answer, whether or not EmojiCompat took the text (#946).
     */
    @Test
    fun composeParagraphsHandTheirTextToTheExtension() {
        val context = PatchContexts.of(listOf(process(), span(), extension(), fonts(), paragraph()))

        val found = context.findComposeParagraph(context.classDefBy(PROCESS).process())
        assertEquals(PARAGRAPH, found?.method?.definingClass)
        context.styleEmoji()

        assertComposes("stand-in", context.mutableClassDefBy(PARAGRAPH).paragraph(), 7, 1, 2, PARAGRAPH_TEXT)
        assertEquals("the stand-in's own layout follows", Opcode.NEW_INSTANCE,
            context.mutableClassDefBy(PARAGRAPH).paragraph().instructions()[11].opcode)
        assertAsks("stand-in", context.mutableClassDefBy(PROCESS).methods.single { it.name == "A04" }, 18)
    }

    /** A build without Compose's paragraph is left out, as a text view it lacks is. */
    @Test
    fun aBuildWithoutComposesParagraphIsLeftOut() {
        val context = PatchContexts.of(listOf(process(), span(), extension(), fonts()))
        assertEquals(null, context.findComposeParagraph(context.classDefBy(PROCESS).process()))
        context.styleEmoji()
        assertAsks("stand-in", context.mutableClassDefBy(PROCESS).methods.single { it.name == "A04" }, 18)
    }

    @Test
    fun aComposeParagraphItCantHookFailsThePatch() {
        for ((case, classes) in listOf(
            "two paragraphs" to listOf(process(), paragraph(), paragraph(type = "Lfixture/OtherParagraph;"), extension(), fonts()),
            "the text kept twice" to listOf(process(), paragraph(keptTwice = true), extension(), fonts()),
            "a jump right after the text is kept" to listOf(process(), paragraph(jumpAfter = true), extension(), fonts()),
            "a branch before the return" to listOf(process(), paragraph(branchAfter = true), extension(), fonts()),
            "the text never laid out" to listOf(process(), paragraph(laidOut = false), extension(), fonts()),
            "no hook in the extension" to listOf(process(), paragraph(), extension()),
        )) {
            val failure = assertThrows(case, PatchException::class.java) {
                val context = PatchContexts.of(classes)
                context.findComposeParagraph(context.classDefBy(PROCESS).process())
            }
            assertTrue("$case: ${failure.message}", failure.message!!.startsWith("Emoji style:"))
        }
    }

    /** The paragraph is checked before anything changes, so one the patch can't hook leaves process as it was. */
    @Test
    fun aComposeRefusalChangesNothing() {
        val stub = process()
        val context = PatchContexts.of(listOf(stub, span(), extension(), fonts(), paragraph(branchAfter = true)))
        val before = stub.process().instructions().map { it.opcode }
        assertThrows(PatchException::class.java) { context.styleEmoji() }
        assertEquals(before, context.classDefBy(PROCESS).process().instructions().map { it.opcode })
        assertEquals(paragraph(branchAfter = true).paragraph().instructions().map { it.opcode },
            context.classDefBy(PARAGRAPH).paragraph().instructions().map { it.opcode })
    }

    /**
     * Litho's text layout (a comment's body) and rendercore's (RCTextView, a comment's Reply line)
     * hand their text to the extension first thing and lay out its answer, though a branch lands on
     * their setText call (#946).
     */
    @Test
    fun builderTextsHandTheirTextToTheExtensionFirst() {
        val context = PatchContexts.of(listOf(process(), span(), extension(), fonts(), builder(), litho(), rendercore()))

        val found = context.findBuilderTexts()
        assertEquals(listOf(LITHO to LITHO_TEXT, RENDERCORE to RENDERCORE_TEXT), found.map { it.method.definingClass to it.hook })
        context.styleEmoji()

        for ((type, text, hook) in listOf(Triple(LITHO, 4, LITHO_TEXT), Triple(RENDERCORE, 5, RENDERCORE_TEXT))) {
            val laid = context.mutableClassDefBy(type).methods.single()
            assertLays(type, laid, text, hook)
            assertEquals("$type: its own start follows", Opcode.NEW_INSTANCE, laid.instructions()[2].opcode)
            val set = laid.instructions().indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString()?.startsWith("$BUILDER->A08") == true }
            val branch = laid.instructions().indexOfFirst { it.opcode == Opcode.IF_EQZ }
            assertTrue("$type: the branch still lands on setText", set in ControlFlow.of(laid).normal[branch])
        }
        assertAsks("stand-in", context.mutableClassDefBy(PROCESS).methods.single { it.name == "A04" }, 18)
    }

    /** A build without fbui's TextLayoutBuilder is left out, as a text view it lacks is. */
    @Test
    fun aBuildWithoutTheBuilderIsLeftOut() {
        val context = PatchContexts.of(listOf(process(), span(), extension(), fonts(), litho(), rendercore()))
        assertEquals(emptyList<BuilderText>(), context.findBuilderTexts())
        context.styleEmoji()
        assertEquals(Opcode.NEW_INSTANCE, context.classDefBy(LITHO).methods.single().instructions().first().opcode)
    }

    @Test
    fun aBuilderTextItCantHookFailsThePatch() {
        for ((case, classes) in listOf(
            "two setTexts checking for a null span" to listOf(builder(), builder(type = "Lfixture/OtherBuilder;"), litho(), rendercore(), fonts()),
            "a static setText" to listOf(builder(static = true), litho(), rendercore(), fonts()),
            "no Litho text layout" to listOf(builder(), rendercore(), fonts()),
            "two rendercore text layouts" to listOf(builder(), litho(), rendercore(), rendercore(type = "Lfixture/OtherText;"), fonts()),
            "a jump onto the start" to listOf(builder(), litho(jumpOnto = true), rendercore(), fonts()),
            "the text written before setText" to listOf(builder(), litho(), rendercore(textWritten = true), fonts()),
            "another register handed to setText" to listOf(builder(), litho(handsOther = true), rendercore(), fonts()),
            "no hook in the extension" to listOf(builder(), litho(), rendercore(), extension()),
        )) {
            val failure = assertThrows(case, PatchException::class.java) { PatchContexts.of(classes).findBuilderTexts() }
            assertTrue("$case: ${failure.message}", failure.message!!.startsWith("Emoji style:"))
        }
    }

    /** The text layouts are checked before anything changes, so one the patch can't hook leaves process and the other as they were. */
    @Test
    fun aBuilderRefusalChangesNothing() {
        val stub = process()
        val context = PatchContexts.of(listOf(stub, span(), extension(), fonts(), builder(), litho(), rendercore(textWritten = true)))
        val before = stub.process().instructions().map { it.opcode }
        assertThrows(PatchException::class.java) { context.styleEmoji() }
        assertEquals(before, context.classDefBy(PROCESS).process().instructions().map { it.opcode })
        assertEquals(litho().methods.single().instructions().map { it.opcode }, context.classDefBy(LITHO).methods.single().instructions().map { it.opcode })
    }

    /**
     * The caption layouts IgTextLayoutView draws hand their text to the extension right before they
     * build its StaticLayout, and build it from the answer; the branch over the text's copy still
     * lands on the paint read (#946).
     */
    @Test
    fun captionLayoutsHandTheirTextToTheExtensionBeforeTheyreBuilt() {
        val context = PatchContexts.of(listOf(process(), span(), extension(), fonts(), params(),
            caption(), caption(type = COMMENT_ROW, name = "A01", static = true, answers = "Landroid/text/Layout;")))

        val found = context.findCaptionTexts()
        assertEquals(listOf(CAPTION to "A03", COMMENT_ROW to "A01"), found.map { it.method.definingClass to it.method.name })
        assertEquals(listOf(12, 12), found.map { it.at })
        assertEquals(listOf(7, 7), found.map { it.text })
        context.styleEmoji()

        for (type in listOf(CAPTION, COMMENT_ROW)) {
            val built = context.mutableClassDefBy(type).methods.single()
            assertCaptions(type, built, 12, 7)
            assertEquals("$type: its own new StaticLayout comes before the hook", Opcode.NEW_INSTANCE, built.instructions()[11].opcode)
            assertEquals("$type: the branch still lands on the paint read", setOf(4, 5), ControlFlow.of(built).normal[3].toSet())
        }
        assertAsks("stand-in", context.mutableClassDefBy(PROCESS).methods.single { it.name == "A04" }, 18)
    }

    /** A build without the text layout params is left out, as a text view it lacks is. */
    @Test
    fun aBuildWithoutTheTextLayoutParamsIsLeftOut() {
        val context = PatchContexts.of(listOf(process(), span(), extension(), fonts(), caption()))
        assertEquals(emptyList<CaptionText>(), context.findCaptionTexts())
        context.styleEmoji()
        assertEquals(caption().methods.single().instructions().map { it.opcode }, context.classDefBy(CAPTION).methods.single().instructions().map { it.opcode })
    }

    @Test
    fun aCaptionLayoutItCantHookFailsThePatch() {
        for ((case, classes) in listOf(
            "two methods with the invalid layout message" to listOf(params(), params(type = "Lfixture/OtherParams;"), caption(), fonts()),
            "a static params build" to listOf(params(static = true), caption(), fonts()),
            "no caption layout" to listOf(params(), fonts()),
            "a layout taking no post" to listOf(params(), caption(post = false), fonts()),
            "a layout with another class's paint" to listOf(params(), caption(paintOf = "Lfixture/OtherParams;"), fonts()),
            "the StaticLayout built twice" to listOf(params(), caption(builtTwice = true), fonts()),
            "a jump onto the constructor" to listOf(params(), caption(jumpOnto = true), fonts()),
            "the text read after the constructor" to listOf(params(), caption(textReadAfter = true), fonts()),
            "no hook in the extension" to listOf(params(), caption(), extension()),
        )) {
            val failure = assertThrows(case, PatchException::class.java) { PatchContexts.of(classes).findCaptionTexts() }
            assertTrue("$case: ${failure.message}", failure.message!!.startsWith("Emoji style:"))
        }
    }

    /** The caption layouts are checked before anything changes, so one the patch can't hook leaves process and the other as they were. */
    @Test
    fun aCaptionRefusalChangesNothing() {
        val stub = process()
        val context = PatchContexts.of(listOf(stub, span(), extension(), fonts(), params(), caption(),
            caption(type = COMMENT_ROW, name = "A01", static = true, textReadAfter = true)))
        val before = stub.process().instructions().map { it.opcode }
        assertThrows(PatchException::class.java) { context.styleEmoji() }
        assertEquals(before, context.classDefBy(PROCESS).process().instructions().map { it.opcode })
        assertEquals(caption().methods.single().instructions().map { it.opcode }, context.classDefBy(CAPTION).methods.single().instructions().map { it.opcode })
    }

    /** In each declared build EmojiCompat's process is found, its strategy is its last number, and it asks first. */
    @Test
    fun eachDeclaredBuildAsksFirst() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name, declared = true)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    @Test
    fun eachOtherBuildAsksFirstToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name, declared = false)
    }

    private fun builds(bundle: File, label: String, declared: Boolean) {
        val holders = FixtureDex.classesHolding(bundle, RANGE_CHECK)
        // The span classes: those with a draw shaped like ReplacementSpan's, in a dex that draws characters.
        val draws = FixtureDex.methodsWhere(bundle, { dex -> dex.methodSection.any { it.toString() == DRAW_CHARACTERS } }) {
            it.name == "draw" && it.parameterTypes.map(Any::toString) == SPAN_DRAW
        }
        val spans = FixtureDex.classes(bundle, draws.map { it.definingClass }.toSet()).values
        val views = FixtureDex.classes(bundle, PLAIN_TEXT_VIEWS.toSet()).values
        // Compose's paragraph: the classes with a constructor asking EmojiCompat's process.
        val asked = holders.flatMap { it.methods }.single { it.holds(RANGE_CHECK) && it.holds(LENGTH_CHECK) }
            .let { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        val askers = FixtureDex.methodsWhere(bundle, { dex -> dex.methodSection.any { it.toString() == asked } }) { method ->
            method.name == "<init>" && method.instructions().any { (it as? ReferenceInstruction)?.reference?.toString() == asked }
        }
        val paragraphs = FixtureDex.classes(bundle, askers.map { it.definingClass }.toSet()).values
        // fbui's TextLayoutBuilder, the class loading its null span check, and the text layouts calling its setText.
        val builders = FixtureDex.classesLoading(bundle, NULL_SPAN)
        val loaded = builders.associateBy { it.type }
        val set = builders.flatMap { it.methods }.filter { FixtureDex.loads(it, NULL_SPAN, loaded) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertEquals("${label}: TextLayoutBuilder's setText", 1, set.size)
        val setters = FixtureDex.methodsWhere(bundle, { dex -> dex.methodSection.any { it.toString() in set } }) { method ->
            method.instructions().any { (it as? ReferenceInstruction)?.reference?.toString() in set }
        }
        val layouts = FixtureDex.classes(bundle, setters.map { it.definingClass }.toSet()).values
        // The text layout params, the class loading their invalid layout message, and every class building a StaticLayout as captions are.
        val layoutParams = FixtureDex.classesLoading(bundle, INVALID_LAYOUT)
        val staticLayouts = FixtureDex.methodsWhere(bundle, { dex -> dex.methodSection.any { it.toString() == CAPTION_INIT } }) { method ->
            method.instructions().any { (it as? ReferenceInstruction)?.reference?.toString() == CAPTION_INIT }
        }
        val captionLayouts = FixtureDex.classes(bundle, staticLayouts.map { it.definingClass }.toSet()).values
        val context = PatchContexts.of(
            (holders + spans + views + paragraphs + builders + layouts + layoutParams + captionLayouts).distinctBy { it.type } + extension() + fonts(),
        )
        val setTexts = context.findViewTexts().associate { it.definingClass to it.implementation!!.registerCount - 2 }
        val starts = setTexts.keys.associateWith { context.classDefBy(it).setText().instructions().first().opcode }
        val declaring = views.filter { view -> view.methods.any { it.isSetText() } }.map { it.type }
        assertEquals("${label}: the text views with their own setText", declaring.sorted(), setTexts.keys.sorted())
        if (declared) assertEquals("${label}: the text views", PLAIN_TEXT_VIEWS.sorted(), setTexts.keys.sorted())

        val found = context.findEmojiProcess()
        assertEquals("${label}: the strategy", "p4", found.strategy)
        val type = found.method.definingClass
        val name = found.method.name
        val register = found.method.implementation!!.registerCount - 1
        val first = found.method.instructions().first().opcode
        val draw = context.findEmojiSpanDraw(type)
        val span = draw.method.definingClass
        val read = draw.method.instructions()[draw.at].opcode
        val paragraph = context.findComposeParagraph(found.method)
        if (declared) assertTrue("${label}: Compose's paragraph", paragraph != null)
        val laidOut = paragraph?.method?.instructions()?.get(paragraph.at + 1)?.opcode
        val texts = context.findBuilderTexts()
        assertEquals("${label}: the builder's text layouts", listOf(LITHO_TEXT, RENDERCORE_TEXT), texts.map { it.hook })
        val textLayouts = texts.map { found ->
            val parameters = found.method.parameterTypes.map(Any::toString)
            Triple(found, found.method.parameterRegisterNumber(found.text), found.method.instructions().first().opcode) to parameters
        }
        val captions = context.findCaptionTexts()
        // Every method taking a post and answering a Layout that builds a caption's StaticLayout: three
        // up to 457, two on 458, which merged 457's two search caption layouts into one (02f5.A01).
        val media = FixtureDex.models(bundle).media
        val captionMethods = staticLayouts.filter { method ->
            media in method.parameterTypes.map(Any::toString) &&
                (method.returnType == "Landroid/text/Layout;" || method.returnType == "Landroid/text/StaticLayout;")
        }.map { "${it.definingClass}->${it.name}" }.sorted()
        assertTrue("${label}: no caption layout", captionMethods.isNotEmpty())
        assertEquals("${label}: the caption layouts", captionMethods, captions.map { "${it.method.definingClass}->${it.method.name}" }.sorted())
        val captionSites = captions.map { found ->
            Triple(found, found.method.parameterTypes.map(Any::toString), found.method.instructions()[found.at - 1].opcode)
        }
        context.styleEmoji()

        val method = context.mutableClassDefBy(type).methods.single { it.name == name && it.holds(RANGE_CHECK) }
        assertAsks("${label} $type->$name", method, register)
        assertEquals("${label}: process's own start follows", first, method.instructions()[2].opcode)
        val drawn = context.mutableClassDefBy(span).methods.single {
            it.name == "draw" && it.parameterTypes.map(Any::toString) == SPAN_DRAW
        }
        assertDraws("${label} $span->draw", drawn, draw.at, draw.paint)
        assertEquals("${label}: the typeface read follows", read, drawn.instructions()[draw.at + 5].opcode)
        for ((view, text) in setTexts) {
            val setText = context.mutableClassDefBy(view).setText()
            assertLays("${label} $view->setText", setText, text)
            assertEquals("${label}: $view's own start follows", starts.getValue(view), setText.instructions()[2].opcode)
        }
        if (paragraph != null) {
            val type = paragraph.method.definingClass
            val parameters = paragraph.method.parameterTypes.map(Any::toString)
            val built = context.mutableClassDefBy(type).methods.single { it.name == "<init>" && it.parameterTypes.map(Any::toString) == parameters }
            assertComposes("${label} $type-><init>", built, paragraph.at, paragraph.text, paragraph.holder, paragraph.field)
            assertEquals("${label}: the paragraph's own layout follows", laidOut, built.instructions()[paragraph.at + 4].opcode)
        }
        for ((found, parameters) in textLayouts) {
            val (text, register, first) = found
            val type = text.method.definingClass
            val laid = context.mutableClassDefBy(type).methods.single {
                it.name == text.method.name && it.parameterTypes.map(Any::toString) == parameters
            }
            assertLays("${label} $type->${text.method.name}", laid, register, text.hook)
            assertEquals("${label}: $type's own start follows", first, laid.instructions()[2].opcode)
        }
        for ((caption, parameters, before) in captionSites) {
            val type = caption.method.definingClass
            val built = context.mutableClassDefBy(type).methods.single {
                it.name == caption.method.name && it.parameterTypes.map(Any::toString) == parameters
            }
            assertCaptions("${label} $type->${caption.method.name}", built, caption.at, caption.text)
            assertEquals("${label}: $type's own code before the hook", before, built.instructions()[caption.at - 1].opcode)
        }
    }

    /**
     * Right before the StaticLayout constructor, now at [at] + 2, the text in [text] alone goes to
     * [LAYOUT_TEXT] and its answer back to [text], the text the constructor lays out; the one hook in
     * the method.
     */
    private fun assertCaptions(what: String, method: Method, at: Int, text: Int) {
        val code = method.instructions()
        val hooks = code.withIndex().filter { (it.value as? ReferenceInstruction)?.reference?.toString() == LAYOUT_TEXT }
        assertEquals("$what: hooks", listOf(at), hooks.map { it.index })
        assertEquals("$what: the hook", Opcode.INVOKE_STATIC_RANGE, code[at].opcode)
        val asked = code[at] as RegisterRangeInstruction
        assertEquals("$what: the text handed over", text, asked.startRegister)
        assertEquals("$what: the text alone", 1, asked.registerCount)
        assertEquals("$what: the answer", Opcode.MOVE_RESULT_OBJECT, code[at + 1].opcode)
        assertEquals("$what: the answer replaces the text", text, (code[at + 1] as OneRegisterInstruction).registerA)
        assertEquals("$what: the constructor follows", CAPTION_INIT, (code[at + 2] as ReferenceInstruction).reference.toString())
        assertEquals("$what: and lays out the answer", text, code[at + 2].namedRegisters()[1])
    }

    /** [hook] first, on the text in [register] alone, and its answer written back to [register], once. */
    private fun assertLays(what: String, method: Method, register: Int, hook: String = VIEW_TEXT) {
        val code = method.instructions()
        val hooks = code.withIndex().filter { (it.value as? ReferenceInstruction)?.reference?.toString() == hook }
        assertEquals("$what: hooks", listOf(0), hooks.map { it.index })
        assertEquals("$what: the hook", Opcode.INVOKE_STATIC_RANGE, code[0].opcode)
        val asked = code[0] as RegisterRangeInstruction
        assertEquals("$what: the text handed over", register, asked.startRegister)
        assertEquals("$what: the text alone", 1, asked.registerCount)
        assertEquals("$what: the answer", Opcode.MOVE_RESULT_OBJECT, code[1].opcode)
        assertEquals("$what: the answer replaces the text", register, (code[1] as OneRegisterInstruction).registerA)
    }

    private fun Method.isSetText() =
        name == "setText" && returnType == "V" && parameterTypes.map(Any::toString) == SET_TEXT

    private fun ClassDef.setText(): Method = methods.single { it.isSetText() }

    /** The hook first, on [register] alone, and its answer written back to [register]. */
    private fun assertAsks(what: String, method: Method, register: Int) {
        val code = method.instructions()
        val hooks = code.withIndex().filter { (it.value as? ReferenceInstruction)?.reference?.toString() == REPLACE_STRATEGY }
        assertEquals("$what: hooks", listOf(0), hooks.map { it.index })
        assertEquals("$what: the hook", Opcode.INVOKE_STATIC_RANGE, code[0].opcode)
        val asked = code[0] as RegisterRangeInstruction
        assertEquals("$what: the strategy asked about", register, asked.startRegister)
        assertEquals("$what: the strategy alone", 1, asked.registerCount)
        assertEquals("$what: the answer", Opcode.MOVE_RESULT, code[1].opcode)
        assertEquals("$what: the answer replaces the strategy", register, (code[1] as OneRegisterInstruction).registerA)
    }

    /**
     * At [at], the paint in [paint] goes to the paint parameter, the span and all ten registers from
     * `this` go to the hook, its answer goes back to the paint parameter, and draw returns on yes or
     * goes on to its typeface read on no.
     */
    private fun assertDraws(what: String, method: Method, at: Int, paint: Int) {
        val code = method.instructions()
        val hooks = code.withIndex().filter { (it.value as? ReferenceInstruction)?.reference?.toString() == SPAN_DRAWN }
        assertEquals("$what: hooks", listOf(at + 1), hooks.map { it.index })
        val self = method.implementation!!.registerCount - SPAN_DRAW.size - 1
        val last = self + SPAN_DRAW.size
        assertEquals("$what: the paint taken", Opcode.MOVE_OBJECT_FROM16, code[at].opcode)
        assertEquals("$what: the paint drawn with, into the paint parameter", listOf(last, paint), code[at].namedRegisters())
        assertEquals("$what: the hook", Opcode.INVOKE_STATIC_RANGE, code[at + 1].opcode)
        assertEquals("$what: this and every parameter", (self..last).toList(), code[at + 1].namedRegisters())
        assertEquals("$what: the answer", Opcode.MOVE_RESULT, code[at + 2].opcode)
        assertEquals("$what: the answer in the paint parameter", last, (code[at + 2] as OneRegisterInstruction).registerA)
        assertEquals("$what: the test", Opcode.IF_EQZ, code[at + 3].opcode)
        assertEquals("$what: the answer tested", last, (code[at + 3] as OneRegisterInstruction).registerA)
        // Falling through reaches the return at at + 4, so the branch is what lands on at + 5.
        assertEquals("$what: no goes on to the typeface read", setOf(at + 4, at + 5), ControlFlow.of(method).normal[at + 3].toSet())
        assertEquals("$what: yes returns", Opcode.RETURN_VOID, code[at + 4].opcode)
        val read = (code[at + 5] as ReferenceInstruction).reference.toString()
        assertTrue("$what: the typeface read follows, not $read", read.endsWith(";->getTypeface()Landroid/graphics/Typeface;"))
    }

    /**
     * Right after the text is kept at [at], the text in [text] alone goes to the hook, and its answer
     * goes back to [text] and into [field] of [holder], the one hook in the method.
     */
    private fun assertComposes(what: String, method: Method, at: Int, text: Int, holder: Int, field: String) {
        val code = method.instructions()
        val hooks = code.withIndex().filter { (it.value as? ReferenceInstruction)?.reference?.toString() == COMPOSE_TEXT }
        assertEquals("$what: hooks", listOf(at + 1), hooks.map { it.index })
        assertEquals("$what: the text kept first", Opcode.IPUT_OBJECT, code[at].opcode)
        assertEquals("$what: the field written first", field, (code[at] as ReferenceInstruction).reference.toString())
        assertEquals("$what: the hook", Opcode.INVOKE_STATIC_RANGE, code[at + 1].opcode)
        val asked = code[at + 1] as RegisterRangeInstruction
        assertEquals("$what: the text handed over", text, asked.startRegister)
        assertEquals("$what: the text alone", 1, asked.registerCount)
        assertEquals("$what: the answer", Opcode.MOVE_RESULT_OBJECT, code[at + 2].opcode)
        assertEquals("$what: the answer replaces the text", text, (code[at + 2] as OneRegisterInstruction).registerA)
        assertEquals("$what: the answer kept", Opcode.IPUT_OBJECT, code[at + 3].opcode)
        assertEquals("$what: the answer kept where the text was", listOf(text, holder), code[at + 3].namedRegisters())
        assertEquals("$what: in the same field", field, (code[at + 3] as ReferenceInstruction).reference.toString())
    }

    private fun ClassDef.paragraph(): Method = methods.single { it.name == "<init>" }

    private fun Method.instructions(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Method.holds(value: String) = instructions().any {
        ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == value
    }

    private fun ClassDef.process(): Method = methods.single { it.name == "A04" }

    private companion object {
        const val PROCESS = "Lfixture/EmojiCompat;"
        const val SPAN = "Lfixture/EmojiSpan;"
        const val TYPEFACE = "Landroid/graphics/Paint;->getTypeface()Landroid/graphics/Typeface;"
        const val IG_TEXT_VIEW = "Lcom/instagram/common/ui/base/IgTextView;"
        const val LINK_TEXT_VIEW = "Lcom/instagram/feed/ui/text/components/shared/LinkTextView;"
        const val PARAGRAPH = "Lfixture/Paragraph;"
        const val PARAGRAPH_TEXT = "$PARAGRAPH->A08:Ljava/lang/CharSequence;"
        const val INTRINSICS = "Lfixture/LayoutIntrinsics;"
        const val BUILDER = "Lfixture/TextLayoutBuilder;"
        const val LITHO = "Lfixture/LithoText;"
        const val RENDERCORE = "Lfixture/RenderText;"
        const val PARAMS = "Lfixture/TextLayoutParams;"
        const val CAPTION = "Lfixture/CaptionLayout;"
        const val COMMENT_ROW = "Lfixture/CommentRowLayout;"
        const val ALIGN_NORMAL = "Landroid/text/Layout\$Alignment;->ALIGN_NORMAL:Landroid/text/Layout\$Alignment;"
        const val CHAR_SEQUENCE_TYPE = "Ljava/lang/CharSequence;"

        fun extension(): ClassDef = ExtensionDex.classDef(EMOJI_STYLE)

        /**
         * Compose's paragraph cut down from 457's 04m6.<init>: with this copied to v2, it asks
         * EmojiCompat's process for the text, keeps the answer (v1) in its CharSequence field at 7 and
         * lays it out with a (TextPaint, CharSequence, int) constructor before it returns. Each flag
         * breaks one part of that.
         */
        fun paragraph(
            type: String = PARAGRAPH,
            keptTwice: Boolean = false,
            jumpAfter: Boolean = false,
            branchAfter: Boolean = false,
            laidOut: Boolean = true,
        ): ClassDef {
            val field = "$type->A08:Ljava/lang/CharSequence;"
            val body = """
                move-object v2, p0
                invoke-direct { v2 }, Ljava/lang/Object;-><init>()V
                invoke-static { }, $PROCESS->A00()$PROCESS
                move-result-object v0
                const/4 v3, 0x0
                invoke-virtual { v0, p1, v3, v3, v3 }, $PROCESS->A04(Ljava/lang/CharSequence;III)Ljava/lang/CharSequence;
                move-result-object v1
                ${if (jumpAfter) "if-eqz v1, :after" else ""}
                iput-object v1, v2, $field
                ${if (keptTwice) "iput-object v1, v2, $field" else ""}
                :after
                ${if (branchAfter) "if-eqz v1, :done" else ""}
                new-instance v4, $INTRINSICS
                invoke-direct { v4, v3, ${if (laidOut) "v1" else "p1"}, v3 }, $INTRINSICS-><init>(${LAYOUT_INTRINSICS.joinToString("")})V
                iput-object v4, v2, $type->A04:$INTRINSICS
                :done
                return-void
            """
            val flags = AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value
            val method = ImmutableMethod.of(
                MutableMethod(
                    ImmutableMethod(
                        type, "<init>", listOf(ImmutableMethodParameter("Ljava/lang/String;", null, null)), "V",
                        flags, null, null, ImmutableMethodImplementation(7, emptyList(), null, null),
                    ),
                ).apply { addInstructionsWithLabels(0, body.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")) },
            )
            return ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;",
                null, null, null, null, listOf(method))
        }

        /**
         * A text view whose setText hands the text and its buffer type on to TextView's, as 457's
         * IgTextView and LinkTextView end up doing. [locals] registers come before this, so the text,
         * p1, is v(locals + 1). Each flag breaks one part of that; without [declares] its only
         * method is a setText taking the text alone.
         */
        fun view(
            type: String,
            locals: Int = 1,
            static: Boolean = false,
            jumpOnto: Boolean = false,
            declares: Boolean = true,
        ): ClassDef {
            val parameters = if (declares) SET_TEXT else SET_TEXT.take(1)
            val passed = (0..parameters.size).joinToString(", ") { "p$it" }
            val body = if (static) {
                "return-void"
            } else {
                """
                    :start
                    ${if (jumpOnto) "const/4 v0, 0x1" else ""}
                    ${if (jumpOnto) "if-eqz p1, :start" else ""}
                    invoke-super { $passed }, Landroid/widget/TextView;->setText(${parameters.joinToString("")})V
                    return-void
                """
            }
            val flags = AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0)
            val registers = locals + (if (static) 0 else 1) + parameters.size
            val method = ImmutableMethod.of(
                MutableMethod(
                    ImmutableMethod(
                        type, "setText", parameters.map { ImmutableMethodParameter(it, null, null) }, "V",
                        flags, null, null, ImmutableMethodImplementation(registers, emptyList(), null, null),
                    ),
                ).apply { addInstructionsWithLabels(0, body.lines().joinToString("\n") { it.trim() }.trim()) },
            )
            return ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Landroid/widget/TextView;",
                null, null, null, null, listOf(method))
        }

        fun fonts(): ClassDef = ExtensionDex.classDef(EMOJI_FONTS)

        /**
         * An instance (CharSequence, int, int, int)CharSequence shaped like 450's 00Zx.A04: it checks
         * the start and the end for being negative and the range against the text, copies the
         * strategy and compares it with replace-all. Nineteen registers put the strategy, p4, in v18.
         * Each flag breaks one part of that. Its class also has [gets] static methods answering it,
         * as EmojiCompat's get does.
         */
        fun process(
            type: String = PROCESS,
            static: Boolean = false,
            counted: Boolean = false,
            startChecked: Boolean = true,
            compared: Boolean = true,
            loop: Boolean = false,
            gets: Int = 1,
        ): ClassDef {
            val parameters = listOf("Ljava/lang/CharSequence;", "I", "I") + (if (counted) listOf("I") else emptyList()) + "I"
            // A static process has no this, so its parameters start at p0.
            fun p(index: Int) = "p${index + if (static) 0 else 1}"
            val body = """
                :start
                const-string v0, "start cannot be negative"
                ${if (startChecked) "if-ltz ${p(1)}, :bad" else ""}
                const-string v0, "end cannot be negative"
                if-ltz ${p(2)}, :bad
                ${if (counted) "if-ltz ${p(3)}, :bad" else ""}
                const-string v0, "$RANGE_CHECK"
                const-string v0, "$LENGTH_CHECK"
                move/from16 v1, ${p(parameters.size - 1)}
                const/4 v0, 0x1
                ${if (compared) "if-eq v1, v0, :all" else "if-lez v1, :all"}
                :all
                ${if (loop) "if-nez v1, :start" else ""}
                return-object ${p(0)}
                :bad
                new-instance v0, Ljava/lang/IllegalArgumentException;
                invoke-direct { v0 }, Ljava/lang/IllegalArgumentException;-><init>()V
                throw v0
            """
            val flags = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value or (if (static) AccessFlags.STATIC.value else 0)
            val registers = 14 + (if (static) 0 else 1) + parameters.size
            val method = ImmutableMethod.of(
                MutableMethod(
                    ImmutableMethod(
                        type, "A04", parameters.map { ImmutableMethodParameter(it, null, null) }, "Ljava/lang/CharSequence;",
                        flags, null, null, ImmutableMethodImplementation(registers, emptyList(), null, null),
                    ),
                ).apply { addInstructionsWithLabels(0, body.trimIndent()) },
            )
            val getters = (0 until gets).map { number ->
                ImmutableMethod.of(
                    MutableMethod(
                        ImmutableMethod(
                            type, "A0$number", emptyList(), type, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
                            null, null, ImmutableMethodImplementation(1, emptyList(), null, null),
                        ),
                    ).apply { addInstructions(0, "const/4 v0, 0x0\nreturn-object v0") },
                )
            }
            return ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;",
                null, null, null, null, listOf(method) + getters)
        }

        /**
         * A span's draw shaped like 453's 00ae.draw with the indicator check and the rasterizer
         * inlined: it asks EmojiCompat's get, copies its paint (p9, v17) to v6, reads its typeface
         * at 3, draws two characters with it and puts the typeface back. Eight locals put this in
         * v8. Each flag breaks one part of that.
         */
        fun span(
            type: String = SPAN,
            static: Boolean = false,
            readTwice: Boolean = false,
            jumpOnto: Boolean = false,
            branchAfter: Boolean = false,
            drawnBefore: Boolean = false,
            tried: Boolean = false,
            paintAfter: Boolean = false,
            thisWritten: Boolean = false,
        ): ClassDef {
            val characters = """
                move-object/from16 v0, v9
                const/4 v2, 0x2
                new-array v1, v2, [C
                const/4 v2, 0x0
                const/4 v3, 0x2
                move/from16 v4, v13
                move/from16 v5, v15
                int-to-float v5, v5
                invoke-virtual/range { v0 .. v6 }, $DRAW_CHARACTERS
            """
            val body = """
                invoke-static { }, $PROCESS->A00()$PROCESS
                move-result-object v7
                move-object/from16 v6, v17
                ${if (thisWritten) "const/4 v8, 0x0" else ""}
                ${if (jumpOnto) "if-eqz v7, :read" else ""}
                ${if (drawnBefore) characters else ""}
                :read
                invoke-virtual { v6 }, $TYPEFACE
                move-result-object v7
                ${if (readTwice) "invoke-virtual { v6 }, $TYPEFACE" else ""}
                ${if (branchAfter) "if-eqz v7, :done" else ""}
                ${if (drawnBefore) "" else characters}
                ${if (paintAfter) "move-object/from16 v7, v17" else ""}
                invoke-virtual { v6, v7 }, Landroid/graphics/Paint;->setTypeface(Landroid/graphics/Typeface;)Landroid/graphics/Typeface;
                :done
                return-void
            """
            val flags = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value or (if (static) AccessFlags.STATIC.value else 0)
            val written = MutableMethod(
                ImmutableMethod(
                    type, "draw", SPAN_DRAW.map { ImmutableMethodParameter(it, null, null) }, "V",
                    flags, null, null, ImmutableMethodImplementation(18, emptyList(), null, null),
                ),
            ).apply { addInstructionsWithLabels(0, body.lines().joinToString("\n") { it.trim() }.trim()) }
            var method = ImmutableMethod.of(written)
            if (tried) {
                // The typeface read and everything after it in a try block whose handler returns.
                val code = method.implementation!!.instructions.toList() + ImmutableInstruction10x(Opcode.RETURN_VOID)
                val read = code.indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString() == TYPEFACE }
                val start = code.take(read).sumOf { it.codeUnits }
                val handler = code.dropLast(1).sumOf { it.codeUnits }
                method = ImmutableMethod(type, "draw", method.parameters, "V", flags, null, null,
                    ImmutableMethodImplementation(18, code, listOf(ImmutableTryBlock(start, handler - start,
                        listOf(ImmutableExceptionHandler("Ljava/lang/RuntimeException;", handler)))), null))
            }
            return ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Landroid/text/style/ReplacementSpan;",
                null, null, null, null, listOf(method))
        }

        /** fbui's TextLayoutBuilder cut down to the setText of 457's 02Ji.A08, which checks its text for a null span. */
        fun builder(type: String = BUILDER, static: Boolean = false): ClassDef {
            val flags = AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0)
            val method = ImmutableMethod.of(
                MutableMethod(
                    ImmutableMethod(
                        type, "A08", listOf(ImmutableMethodParameter(CHAR_SEQUENCE_TYPE, null, null)), "V",
                        flags, null, null, ImmutableMethodImplementation(if (static) 2 else 3, emptyList(), null, null),
                    ),
                ).apply { addInstructions(0, "const-string v0, \"$NULL_SPAN\"\nreturn-void") },
            )
            return ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;",
                null, null, null, null, listOf(method))
        }

        /**
         * A static text layout handing its text to [BUILDER]'s setText, cut down from 457's Litho
         * 02Dk.A00 (with [parameters] [LITHO_LAYOUT_START] plus the text and a number) or rendercore
         * 03Tl.A02: a branch lands on the setText call, as on 457, and two locals put the text,
         * p[text], in v(2 + text). Each flag breaks one part of that.
         */
        fun layout(
            type: String,
            name: String,
            parameters: List<String>,
            jumpOnto: Boolean = false,
            textWritten: Boolean = false,
            handsOther: Boolean = false,
        ): ClassDef {
            val text = "p${parameters.indexOf(CHAR_SEQUENCE_TYPE)}"
            val number = "p${parameters.indexOf("I")}"
            val set = "$BUILDER->A08($CHAR_SEQUENCE_TYPE)V"
            val body = """
                :start
                new-instance v0, $BUILDER
                ${if (jumpOnto) "if-eqz $number, :start" else ""}
                ${if (textWritten) "const-string $text, \"\"" else ""}
                const-string v1, "other"
                if-eqz $number, :set
                const/4 v1, 0x0
                iput-object v1, v0, $BUILDER->A04:Landroid/text/Layout;
                :set
                invoke-virtual { v0, ${if (handsOther) "v1" else text} }, $set
                invoke-virtual { v0 }, $BUILDER->A00()Landroid/text/Layout;
                move-result-object v1
                return-object v1
            """
            val method = ImmutableMethod.of(
                MutableMethod(
                    ImmutableMethod(
                        type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, "Landroid/text/Layout;",
                        AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null,
                        ImmutableMethodImplementation(2 + parameters.size, emptyList(), null, null),
                    ),
                ).apply { addInstructionsWithLabels(0, body.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")) },
            )
            return ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;",
                null, null, null, null, listOf(method))
        }

        fun litho(type: String = LITHO, jumpOnto: Boolean = false, textWritten: Boolean = false, handsOther: Boolean = false) =
            layout(type, "A00", LITHO_LAYOUT_START + listOf(CHAR_SEQUENCE_TYPE, "I"), jumpOnto, textWritten, handsOther)

        fun rendercore(type: String = RENDERCORE, jumpOnto: Boolean = false, textWritten: Boolean = false, handsOther: Boolean = false) =
            layout(type, "A02",
                listOf("Landroid/content/Context;", "Landroid/graphics/Typeface;", "Lfixture/TextStyle;", CHAR_SEQUENCE_TYPE, "I", "I"),
                jumpOnto, textWritten, handsOther)

        /** The params IgTextLayoutView's layouts are built from, cut down to 457's 02oW.A00, which loads [INVALID_LAYOUT]. */
        fun params(type: String = PARAMS, static: Boolean = false): ClassDef {
            val flags = AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0)
            val method = ImmutableMethod.of(
                MutableMethod(
                    ImmutableMethod(
                        type, "A00", listOf(ImmutableMethodParameter(CHAR_SEQUENCE_TYPE, null, null)), "Landroid/text/StaticLayout;",
                        flags, null, null, ImmutableMethodImplementation(if (static) 2 else 3, emptyList(), null, null),
                    ),
                ).apply { addInstructions(0, "const-string v0, \"$INVALID_LAYOUT\"\nconst/4 v0, 0x0\nreturn-object v0") },
            )
            return ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;",
                null, null, null, null, listOf(method))
        }

        /**
         * A caption layout cut down from the end of 457's 05h3.A03 (static, 05h3.A01): a branch skips
         * the text's copy to v7 and lands on the read of [PARAMS]'s paint, then the width, spacing and
         * padding are read and a StaticLayout is built at 12 with the text second in its range from v6
         * and answered. Fourteen locals put the parameters from v14. Each flag breaks one part of that.
         */
        fun caption(
            type: String = CAPTION,
            name: String = "A03",
            static: Boolean = false,
            answers: String = "Landroid/text/StaticLayout;",
            post: Boolean = true,
            paintOf: String = PARAMS,
            jumpOnto: Boolean = false,
            textReadAfter: Boolean = false,
            builtTwice: Boolean = false,
        ): ClassDef {
            val parameters = listOf("Landroid/content/Context;", PARAMS, if (post) FEED_MEDIA else "Ljava/lang/String;", CHAR_SEQUENCE_TYPE)
            val first = if (static) 0 else 1
            fun build(label: Boolean) = """
                new-instance v6, Landroid/text/StaticLayout;
                ${if (label) ":init" else ""}
                invoke-direct/range { v6 .. v13 }, $CAPTION_INIT
            """
            val body = """
                move-object/from16 v0, p${first + 1}
                move-object/from16 v7, p${first + 3}
                move-object/from16 v5, p${first + 3}
                if-eqz v5, :paint
                move-object v7, v5
                :paint
                iget-object v8, v0, $paintOf->A04:Landroid/text/TextPaint;
                iget v9, v0, $PARAMS->A00:I
                ${if (jumpOnto) "if-eqz v9, :init" else ""}
                sget-object v10, $ALIGN_NORMAL
                iget v11, v0, $PARAMS->A02:F
                iget v12, v0, $PARAMS->A01:F
                iget-boolean v13, v0, $PARAMS->A06:Z
                ${build(jumpOnto)}
                ${if (builtTwice) build(false) else ""}
                ${if (textReadAfter) "invoke-interface { v7 }, Ljava/lang/CharSequence;->length()I" else ""}
                return-object v6
            """
            val flags = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value or (if (static) AccessFlags.STATIC.value else 0)
            val method = ImmutableMethod.of(
                MutableMethod(
                    ImmutableMethod(
                        type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, answers,
                        flags, null, null, ImmutableMethodImplementation(14 + first + parameters.size, emptyList(), null, null),
                    ),
                ).apply { addInstructionsWithLabels(0, body.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")) },
            )
            return ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;",
                null, null, null, null, listOf(method))
        }
    }
}
