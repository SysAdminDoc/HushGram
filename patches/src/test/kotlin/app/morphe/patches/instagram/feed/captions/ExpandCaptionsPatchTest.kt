/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.captions

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.instagram.misc.extension.loadsString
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
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Expand captions (#771) switches its status method on and asks the extension for the line count
 * right before Instagram cuts a caption, handing it the surface the post shows on, so the feeds get
 * the count picked in settings and Reels and stories keep Instagram's.
 */
class ExpandCaptionsPatchTest {
    /** The hook the patch writes is in the CaptionLength the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(CAPTION_LENGTH).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$CAPTION_MAX_LINES is not in the extension: $declared", CAPTION_MAX_LINES.substringAfter("->") in declared)
    }

    @Test
    fun theStatusMethodIsSwitchedOn() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)) + classes())
        expandCaptionsPatch.execute(context)
        val status = context.method(SETTINGS_STATUS, EXPAND_CAPTIONS_STATUS).code()
        assertEquals(1, (status.first() as NarrowLiteralInstruction).narrowLiteral)
        val other = context.method(SETTINGS_STATUS, "hideCaptions").code()
        assertEquals("another patch's status is still off", 0, (other.first() as NarrowLiteralInstruction).narrowLiteral)
    }

    /** The builder is the static Context-and-props caller; the measurer returning text is passed over. */
    @Test
    fun theCutIsFound() {
        val found = PatchContexts.of(classes()).let { _ -> findCaptionTrim() }

        assertEquals(BUILDER, found.type)
        assertEquals("A03", found.name)
        assertEquals(listOf(CONTEXT, PROPS, STRING), found.parameters)
        assertEquals(SPANNABLE, found.returnType)
        assertEquals("the trim call", 10, found.call)
        assertEquals("the line count's register in the range", 28, found.lines)
        assertEquals("the props still in parameter 1's own register", 31, found.props)
        assertEquals("$PROPS->surface:$SURFACE", found.surface)
    }

    /** The hook reads the surface out of the props and writes the extension's answer over the count. */
    @Test
    fun theHookAsksBeforeTheCut() {
        val context = PatchContexts.of(classes())
        val found = findCaptionTrim()
        val stock = context.builder(found).code()
        val props = context.builder(found).parameterRegisterNumber(1)

        found.write()

        assertEquals("parameter 1 of a static method with 30 locals", 31, props)
        assertEquals("read from parameter 1 itself while nothing wrote it", props, found.props)
        assertHooked("stand-in", context.builder(found).code(), stock, found, props)
        val measurer = context.mutableClassDefBy(MEASURER).methods.single().code()
        assertTrue("the measurer is left alone", measurer.none { it.method()?.toString() == CAPTION_MAX_LINES })
    }

    /** #771: the hashtag hook is in the CaptionHashtags the bundle ships, public and static. */
    @Test
    fun theHashtagHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(CAPTION_HASHTAGS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$CAPTION_WITHOUT_HASHTAGS is not in the extension: $declared", CAPTION_WITHOUT_HASHTAGS.substringAfter("->") in declared)
    }

    /**
     * #771: the two methods handing the caption to the call that puts it after the name, the builder
     * and the open caption's builder, and in each the caption's reads out of the post's comment: the
     * translation and the text field in the builder, the text field in the other, each with the
     * register the props sit in.
     */
    @Test
    fun theCaptionTextIsFound() {
        val context = PatchContexts.of(classes())
        val found = findCaptionText(findCaptionTrim())

        assertEquals(BUILDER, found.type)
        assertEquals(PROPS, found.props)
        assertEquals("$PROPS->surface:$SURFACE", found.surface)
        assertEquals(setOf("A03", "A0F"), found.builders.map { it.name }.toSet())
        val trim = found.builders.single { it.name == "A03" }
        assertEquals(listOf(CONTEXT, PROPS, STRING), trim.parameters)
        assertEquals(SPANNABLE, trim.returnType)
        assertEquals("the translation, then the text field", listOf(true, false), trim.reads.map { it.translated })
        assertEquals("where each read's answer is taken", listOf(33, 45), trim.reads.map { it.read })
        assertEquals("both into v0", listOf(0, 0), trim.reads.map { it.text })
        assertEquals("the props in v6", listOf(6, 6), trim.reads.map { it.props })
        val open = found.builders.single { it.name == "A0F" }
        assertEquals(listOf(CONTEXT, PROPS, STRING, STRING), open.parameters)
        assertEquals("the translation, then the text field", listOf(true, false), open.reads.map { it.translated })
        assertEquals("where each read's answer is taken", listOf(20, 37), open.reads.map { it.read })
        assertEquals("both into v7", listOf(7, 7), open.reads.map { it.text })
        assertEquals("the props in v6", listOf(6, 6), open.reads.map { it.props })
    }

    /**
     * #771: each read of the caption goes past CaptionHashtags right after it, with the props' surface.
     * The text field's read jumps back to where the translation's read goes on, and lands past the
     * translation's hook.
     */
    @Test
    fun theHashtagHookFollowsEachCaptionRead() {
        val context = PatchContexts.of(classes())
        val found = findCaptionText(findCaptionTrim())
        val stock = found.builders.associate { it.name to context.textBuilder(found, it).code() }
        val stockTargets = stock.mapValues { branchTargets(it.value) }
        val trim = found.builders.single { it.name == "A03" }
        val merge = trim.reads.single { it.translated }.read + 1
        assertTrue("the stand-in jumps back onto the translation's next instruction", merge in stockTargets.getValue("A03"))

        found.write()

        for (builder in found.builders) {
            assertTextHooked("stand-in ${builder.name}", context.textBuilder(found, builder).code(), stock.getValue(builder.name),
                stockTargets.getValue(builder.name), builder, found.surface)
        }
        val code = context.textBuilder(found, trim).code()
        val goto = code.indices.single { code[it].opcode.kind() == Opcode.GOTO }
        val landing = landing(code, goto)
        assertEquals("the text's jump lands on Instagram's merge", Opcode.IF_EQZ, code[landing].opcode)
        assertEquals("right past the translation's hook", CAPTION_WITHOUT_HASHTAGS, code[landing - 2].method()?.toString())
    }

    /** #771: the whole patch hooks every read of the caption, the line count's hook in the same builder included. */
    @Test
    fun theWholePatchAsksForTheCaptionToo() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)) + classes())
        val found = findCaptionText(findCaptionTrim())
        val stock = found.builders.associate { it.name to context.textBuilder(found, it).code() }
        val stockTargets = stock.mapValues { branchTargets(it.value) }

        expandCaptionsPatch.execute(context)

        for (builder in found.builders) {
            assertTextHooked("whole patch ${builder.name}", context.textBuilder(found, builder).code(), stock.getValue(builder.name),
                stockTargets.getValue(builder.name), builder, found.surface)
        }
        val asking = context.mutableClassDefBy(BUILDER).methods.filter { method ->
            method.code().any { it.method()?.toString() == CAPTION_WITHOUT_HASHTAGS }
        }.map { it.name }.sorted()
        assertEquals("only the two builders ask", listOf("A03", "A0F"), asking)
    }

    @Test
    fun aBuilderNotPuttingTheCaptionInFailsThePatch() = refusedText("found 0", classes(text = "uncalled"))

    @Test
    fun noCaptionReadFailsThePatch() = refusedText("text field 0 times", classes(text = "none"))

    @Test
    fun twoTextReadsFailThePatch() = refusedText("text field 2 times", classes(text = "twice"))

    @Test
    fun aCaptionReadOverItsPropsFailsThePatch() = refusedText("writes over the props", classes(text = "over"))

    @Test
    fun aCaptionFromNoPropsFailsThePatch() = refusedText("with no call taking", classes(text = "unprovided"))

    @Test
    fun twoTranslationsFailThePatch() = refusedText("reads 2 translations", classes(text = "translations"))

    @Test
    fun aStaticTextBuilderFailsThePatch() = refusedText("is static", classes(text = "static"))

    /**
     * #821: the Reels tab's own caption renders settle their line count where the open caption's
     * Integer.MAX_VALUE meets the cut ones, after a goto in one look and by falling through in the other.
     */
    @Test
    fun theReelCaptionCountsAreFound() {
        val found = PatchContexts.of(classes()).let { _ -> findReelCaptionLines() }.associateBy { it.type }

        assertEquals(setOf(REEL_GOTO, REEL_FALLTHROUGH), found.keys)
        assertEquals("the goto look meets past its own count", 8, found.getValue(REEL_GOTO).merge)
        assertEquals("the goto look counts in v3", 3, found.getValue(REEL_GOTO).lines)
        assertEquals("the falling look meets after the const", 10, found.getValue(REEL_FALLTHROUGH).merge)
        assertEquals("the falling look counts in v5", 5, found.getValue(REEL_FALLTHROUGH).lines)
    }

    /** The hook is where every path to the count meets, and the branches that went there now run it first. */
    @Test
    fun theReelCaptionCountAsksWhereThePathsMeet() {
        val context = PatchContexts.of(classes())
        for (found in findReelCaptionLines()) {
            val stock = context.render(found.type).code()
            found.write()
            assertReelHooked(found.type, context.render(found.type).code(), stock, found.merge, found.lines)
        }
    }

    /**
     * Hide captions writes its question at the top of the same render first in a real patch run, which moves
     * everything down; the count's hook still lands where the paths meet.
     */
    @Test
    fun theReelCaptionCountFollowsCodeWrittenAboveIt() {
        val context = PatchContexts.of(classes())
        val found = findReelCaptionLines().single { it.type == REEL_GOTO }
        val method = context.mutableClassDefBy(REEL_GOTO).methods.single { it.name == "A0p" }
        method.addInstructions(0, "const/4 v0, 0x0\nconst/4 v1, 0x0\nconst/4 v2, 0x0")
        val stock = method.code()

        found.write()

        assertReelHooked("moved down", context.render(REEL_GOTO).code(), stock, found.merge + 3, found.lines)
    }

    @Test
    fun theWholePatchAsksInBothReelLooks() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)) + classes())
        val stock = listOf(REEL_GOTO, REEL_FALLTHROUGH).associateWith { type ->
            context.mutableClassDefBy(type).methods.associate { it.name to it.code() }
        }
        val counts = findReelCaptionLines().associateBy { it.type }
        expandCaptionsPatch.execute(context)
        for (type in listOf(REEL_GOTO, REEL_FALLTHROUGH)) {
            val asks = context.render(type).code().count { it.method()?.toString() == CAPTION_REEL_LINES }
            assertEquals("$type asks once", 1, asks)
            assertReelHooked(type, context.render(type).code(), stock.getValue(type).getValue("A0p"),
                counts.getValue(type).merge, counts.getValue(type).lines)
            // #821: and wherever its class reads the open flag, after the count's hook is in.
            val reads = context.mutableClassDefBy(type).methods.sumOf { method ->
                assertOpenHooked("$type->${method.name}", method.code(), stock.getValue(type).getValue(method.name), "$type->open:Z")
            }
            assertEquals("$type: the render's two reads and the helper's", 3, reads)
        }
    }

    /** #821: each reel caption render's class, once, with the flag it hands to String.valueOf before the key. */
    @Test
    fun theReelCaptionFlagsAreFound() {
        val found = PatchContexts.of(classes()).let { _ -> findReelCaptionOpens() }.associate { it.type to it.flag }
        assertEquals(mapOf(REEL_GOTO to "$REEL_GOTO->open:Z", REEL_FALLTHROUGH to "$REEL_FALLTHROUGH->open:Z"), found)
    }

    /**
     * #821: every read of the open flag in the render's class, its helpers' included, asks whether to draw the
     * caption open, the answer back in the read's register. A read right before a label branches land on keeps
     * the branches on Instagram's instruction, past the question.
     */
    @Test
    fun everyReadOfTheOpenFlagAsks() {
        for (shapes in listOf(listOf("goto", "fallthrough"), listOf("landing"))) {
            val context = PatchContexts.of(classes(reels = shapes))
            for (found in findReelCaptionOpens()) {
                val stock = context.mutableClassDefBy(found.type).methods.associate { it.name to it.code() }
                val hooked = found.write()
                val reads = context.mutableClassDefBy(found.type).methods.sumOf { method ->
                    assertOpenHooked("${found.type}->${method.name}", method.code(), stock.getValue(method.name), found.flag)
                }
                assertEquals("${found.type}: every read asks", reads, hooked)
                assertTrue("${found.type}: the helper asks too",
                    context.mutableClassDefBy(found.type).methods.single { it.name == "A0A" }.code()
                        .any { it.method()?.toString() == CAPTION_REEL_OPEN })
            }
        }
        val landing = PatchContexts.of(classes(reels = listOf("landing")))
        val code = landing.render(REEL_GOTO).code()
        val read = code.indices.last { code[it].opcode == Opcode.IGET_BOOLEAN && (code[it] as TwoRegisterInstruction).registerA == 6 }
        assertTrue("the fixture's last read sits right before the merge", read + 1 in branchTargets(code))
    }

    @Test
    fun theOpenHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(CAPTION_LENGTH).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$CAPTION_REEL_OPEN is not in the extension: $declared", CAPTION_REEL_OPEN.substringAfter("->") in declared)
    }

    @Test
    fun theReelHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(CAPTION_LENGTH).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$CAPTION_REEL_LINES is not in the extension: $declared", CAPTION_REEL_LINES.substringAfter("->") in declared)
    }

    @Test
    fun noReelCaptionFailsThePatch() = refusedLines("found 0", classes(reels = emptyList()))

    @Test
    fun aReelCaptionThatNeverOpensFailsThePatch() = refusedLines("found 0", classes(reels = listOf("never")))

    @Test
    fun aReelCaptionOpeningTwiceFailsThePatch() = refusedLines("found 2", classes(reels = listOf("twice")))

    @Test
    fun aReelCaptionWithoutItsFlagFailsThePatch() = refusedLines("doesn't hand a boolean field", classes(reels = listOf("unkeyed")))

    @Test
    fun noCaptionViewFailsThePatch() = refused("isn't in the app", classes(view = false))

    @Test
    fun aViewWithTwoTrimHelpersFailsThePatch() = refused("found 2", classes(secondHelper = true))

    @Test
    fun noBuilderFailsThePatch() = refused("found 0", classes(builders = 0))

    @Test
    fun twoBuildersFailThePatch() = refused("found 2", classes(builders = 2))

    @Test
    fun aBuilderCuttingTwiceFailsThePatch() = refused("2 times, not once", classes(variant = "twice"))

    @Test
    fun aJumpToTheCutFailsThePatch() = refused("jumps straight to the trim call", classes(variant = "jump"))

    @Test
    fun aBuilderReusingThePropsRegisterFailsThePatch() =
        refused("keeps parameter 1 (v31) in no register sure to hold it", classes(variant = "spoiled"))

    /**
     * 460's builder (LX/01hP->A03 on 386614099) copies the props to a local first thing (v3 on every
     * 460 build) and later reuses parameter 1's register for something else: the hook reads the copy,
     * v6 here.
     */
    @Test
    fun aBuilderReusingThePropsRegisterAfterCopyingThemReadsTheCopy() {
        val context = PatchContexts.of(classes(variant = "reused"))
        val found = findCaptionTrim()
        val stock = context.builder(found).code()

        found.write()

        assertEquals("the copy made at the start", 6, found.props)
        assertHooked("reused", context.builder(found).code(), stock, found, 6)
    }

    /**
     * #1138: 460's builder reads the count on the way to the cut and cuts some captions with a helper
     * of its own, so the question goes where the count's paths meet, and the branch onto that place
     * lands on the question.
     */
    @Test
    fun aCountReadBeforeTheCutIsAskedWhereItSettles() {
        val context = PatchContexts.of(classes(variant = "settled"))
        val found = findCaptionTrim()
        val stock = context.builder(found).code()

        assertEquals("where the one-line and two-line counts meet", 6, found.settle)
        assertEquals("the count's own register, before the copy into the range", 7, found.count)
        assertEquals("the props still in parameter 1", 31, found.settledProps)

        found.write()

        val code = context.builder(found).code()
        assertHooked("settled", code, stock, found, 31)
        assertTrue("the branch onto the meeting lands on the question", 6 in branchTargets(code))
    }

    /** A count nothing but the cut reads is still asked for right before the cut. */
    @Test
    fun aCountOnlyTheCutReadsIsAskedAtTheCut() {
        assertEquals(null, PatchContexts.of(classes()).let { _ -> findCaptionTrim() }.settle)
    }

    @Test
    fun propsWithoutASurfaceFailThePatch() = refused("found 0", classes(surfaces = 0))

    @Test
    fun propsWithTwoSurfacesFailThePatch() = refused("found 2", classes(surfaces = 2))

    /** On each declared build the patch finds the one caption builder and asks before its cut. */
    @Test
    fun eachDeclaredBuildAsksBeforeTheCut() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                asksBeforeTheCut(bundle, bundle.name, settles = true)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildAsksBeforeTheCutToo() {
        var checked = 0
        for (base in Fixtures.otherBuilds()) {
            asksBeforeTheCut(base, base.parentFile.name)
            checked++
        }
        assertEquals("the builds besides the declared one", Fixtures.OTHER_BUILDS, checked)
    }

    /**
     * Slices the fixture the way the finder reads it: the caption view, every class calling the
     * helper its onMeasure cuts with, the props those callers take and the enums the props hold,
     * with their string pools. The whole patch then runs, and only the one builder is hooked.
     */
    private fun asksBeforeTheCut(bundle: File, label: String, settles: Boolean = false) {
        val view = FixtureDex.classes(bundle, setOf(EXPANDING_TEXT_VIEW)).values.singleOrNull()
            ?: throw AssertionError("$label: no $EXPANDING_TEXT_VIEW")
        val measure = view.methods.single { it.name == "onMeasure" && it.parameterTypes.map(CharSequence::toString) == listOf("I", "I") }
        val helper = measure.code().mapNotNull { it.method() }.filter { it.isTrim() }
            .map { it.toString() }.distinct().singleOrNull()
            ?: throw AssertionError("$label: onMeasure calls no single trim helper")
        val callers = LinkedHashMap<String, ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            if (dex.methodSection.none { it.toString() == helper }) return@forEach
            for (classDef in dex.classes) {
                if (classDef.type in callers) continue
                if (classDef.methods.any { method -> method.code().any { it.method()?.toString() == helper } }) {
                    callers[classDef.type] = ImmutableClassDef.of(classDef)
                }
            }
        }
        assertTrue("$label: more than the view and the builder cut with it: ${callers.keys}", callers.size >= 3)
        val props = callers.values.flatMap { it.methods }
            .filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == SPANNABLE && it.parameterTypes.size >= 2 }
            .mapTo(HashSet()) { it.parameterTypes[1].toString() }
        val propsClasses = FixtureDex.classes(bundle, props).values
        val fieldTypes = propsClasses.flatMap { it.fields }.map { it.type }.filter { it.startsWith("L") }.toSet()
        val enums = FixtureDex.classes(bundle, fieldTypes).values.filter { it.superclass == ENUM }
        val reelHolders = FixtureDex.classesLoading(bundle, REEL_CAPTION_EXPANDED)
        val sliced = (callers.values + propsClasses + enums + reelHolders).distinctBy { it.type }
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)) + FixtureDex.withStringPools(bundle, sliced))
        val found = findCaptionTrim()
        // #1138: 460 reads the count before the cut, so the question goes where it settles.
        if (settles) assertTrue("$label: the count settles before the cut", found.settle != null)
        val stock = context.builder(found).code()
        val propsRegister = if (found.settle == null) found.props else found.settledProps
        // #771: the caption builder and the open caption's builder each read the caption's
        // translation and then its text out of the post's comment, and each is the one method of its
        // shape in the slice holding itas-android, the way the contracts' rules pick them.
        val text = findCaptionText(found)
        assertEquals("$label: the two builders", 2, text.builders.size)
        val trimText = text.builders.singleOrNull { it.name == found.name && it.parameters == found.parameters }
            ?: throw AssertionError("$label: the caption builder isn't among ${text.builders.map { it.name }}")
        assertEquals("$label: the caption builder's reads", listOf(true, false), trimText.reads.map { it.translated })
        val openText = text.builders.single { it !== trimText }
        assertEquals("$label: the open caption's builder's reads", listOf(true, false), openText.reads.map { it.translated })
        assertEquals("$label: the open caption's builder's shape", 4, openText.parameters.size)
        assertTrue("$label: the open caption's builder's shape: ${openText.parameters}",
            openText.parameters[0] == CONTEXT && openText.parameters[1] == text.props && openText.parameters[2] == STRING && openText.parameters[3] == STRING)
        for (builder in text.builders) {
            val method = context.textBuilder(text, builder)
            val shape = method.parameterTypes.map(CharSequence::toString)
            val static = AccessFlags.STATIC.isSet(method.accessFlags)
            assertTrue("$label: ${builder.name} holds itas-android", loadsString(method, ITAS))
            val sameShape = sliced.flatMap { holder -> context.mutableClassDefBy(holder.type).methods.toList() }.filter { other ->
                AccessFlags.STATIC.isSet(other.accessFlags) == static && other.returnType == SPANNABLE &&
                    other.parameterTypes.map(CharSequence::toString).map { if (it.startsWith("LX/")) "LX/" else it } ==
                    shape.map { if (it.startsWith("LX/")) "LX/" else it } && loadsString(other, ITAS)
            }
            assertEquals("$label: one method of ${builder.name}'s shape holds itas-android", 1, sameShape.size)
        }
        val textStock = text.builders.associate { it.name to context.textBuilder(text, it).code() }
        val textStockTargets = textStock.mapValues { branchTargets(it.value) }
        // #821: both looks of the Reels tab's own caption, on every build.
        val reels = findReelCaptionLines()
        assertEquals("$label: the reel caption's two looks", 2, reels.size)
        val reelStock = reels.associate { it.type to context.render(it.type, it.name).code() }
        val opens = findReelCaptionOpens()
        assertEquals("$label: the two looks' classes", reels.map { it.type }.toSet(), opens.map { it.type }.toSet())
        val openStock = opens.associate { open -> open.type to context.mutableClassDefBy(open.type).methods.associate { it.key() to it.code() } }

        expandCaptionsPatch.execute(context)

        for (reel in reels) {
            assertReelHooked(
                "$label ${reel.type}", context.render(reel.type, reel.name).code(), reelStock.getValue(reel.type), reel.merge, reel.lines,
            )
        }
        // #821: every read of each look's open flag, in the render and in its class's helpers, asks.
        for (open in opens) {
            val methods = context.mutableClassDefBy(open.type).methods
            val reads = methods.sumOf { method ->
                assertOpenHooked("$label ${open.type}->${method.name}", method.code(), openStock.getValue(open.type).getValue(method.key()), open.flag)
            }
            assertTrue("$label ${open.type}: its render reads the flag more than once", reads > 1)
            assertTrue("$label ${open.type}: a helper reads it too",
                methods.count { method -> method.code().any { it.method()?.toString() == CAPTION_REEL_OPEN } } > 1)
        }

        val status = context.method(SETTINGS_STATUS, EXPAND_CAPTIONS_STATUS).code()
        assertEquals("$label: status", 1, (status.first() as NarrowLiteralInstruction).narrowLiteral)
        // Discussion #1168: the caption tap sits in the builder's class, and the whole patch hooks it too.
        val inPlace = context.method(SETTINGS_STATUS, CAPTION_IN_PLACE_STATUS).code()
        assertEquals("$label: caption in place status", 1, (inPlace.first() as NarrowLiteralInstruction).narrowLiteral)
        assertHooked("$label ${found.type}->${found.name}", context.builder(found).code(), stock, found, propsRegister)
        val hooked = sliced.flatMap { holder ->
            context.mutableClassDefBy(holder.type).methods.filter { method ->
                method.code().any { it.method()?.toString() == CAPTION_MAX_LINES }
            }.map { "${it.definingClass}->${it.name}" }
        }
        assertEquals("$label: only the caption builder asks", listOf("${found.type}->${found.name}"), hooked)
        // #771: and every read of the caption in those two builders goes past CaptionHashtags, nowhere else.
        for (builder in text.builders) {
            assertTextHooked("$label ${text.type}->${builder.name}", context.textBuilder(text, builder).code(),
                textStock.getValue(builder.name), textStockTargets.getValue(builder.name), builder, text.surface)
        }
        val asking = sliced.flatMap { holder ->
            context.mutableClassDefBy(holder.type).methods.filter { method ->
                method.code().any { it.method()?.toString() == CAPTION_WITHOUT_HASHTAGS }
            }.map { "${it.definingClass}->${it.name}" }
        }
        assertEquals("$label: only the two builders ask for the caption",
            text.builders.map { "${text.type}->${it.name}" }.sorted(), asking.sorted())
    }

    /**
     * #771: three instructions right after each of [builder]'s caption reads: the surface out of the
     * props into a borrowed low local, the call with the surface and the caption, and its answer over
     * the caption. Instagram's next instruction follows, whatever landed on it still does and nothing
     * lands on the hook, and Instagram's own code is all still there, the line count's hook aside.
     * [stockTargets] is read before the patch runs: dexlib2's branch offsets are live, so the stock
     * list's own branches already land where the patched method's do once the hook is in.
     */
    private fun assertTextHooked(
        what: String, code: List<Instruction>, stock: List<Instruction>, stockTargets: Set<Int>,
        builder: CaptionTextBuilder, surfaceField: String,
    ) {
        val calls = code.indices.filter { code[it].method()?.toString() == CAPTION_WITHOUT_HASHTAGS }
        assertEquals("$what: a hook for each read", builder.reads.size, calls.size)
        val targets = branchTargets(code)
        for ((at, read) in calls.zip(builder.reads)) {
            val taken = code[at - 2]
            assertEquals("$what: the caption's answer first", Opcode.MOVE_RESULT_OBJECT, taken.opcode)
            assertEquals("$what: in the caption's register", read.text, (taken as OneRegisterInstruction).registerA)
            val asked = code[at - 3].method()
            if (read.translated) {
                assertEquals("$what: the translation's look-up", STRING, asked?.returnType)
                assertEquals("$what: the translation's look-up", listOf(STRING), asked?.parameterTypes?.map(CharSequence::toString))
            } else {
                assertEquals("$what: the text field's read", listOf("I"), asked?.parameterTypes?.map(CharSequence::toString))
                assertEquals("$what: by its number", CAPTION_TEXT_FIELD, (code[at - 4] as NarrowLiteralInstruction).narrowLiteral)
            }
            val surface = code[at - 1]
            assertEquals("$what: the surface", Opcode.IGET_OBJECT, surface.opcode)
            assertEquals("$what: the surface field", surfaceField, (surface as ReferenceInstruction).reference.toString())
            val holder = (surface as TwoRegisterInstruction).registerA
            assertEquals("$what: read from the props", read.props, surface.registerB)
            val call = code[at] as FiveRegisterInstruction
            assertEquals("$what: a static call", Opcode.INVOKE_STATIC, code[at].opcode)
            assertEquals("$what: two arguments", 2, call.registerCount)
            assertEquals("$what: the surface and the caption", listOf(holder, read.text), listOf(call.registerC, call.registerD))
            assertEquals("$what: its answer", Opcode.MOVE_RESULT_OBJECT, code[at + 1].opcode)
            assertEquals("$what: over the caption", read.text, (code[at + 1] as OneRegisterInstruction).registerA)
            assertTrue("$what: a low local of its own", holder <= 15 && holder != read.text && holder != read.props)
            assertTrue("$what: nothing lands on the hook", (at - 1..at + 1).none { it in targets })
            assertEquals("$what: Instagram's next instruction follows", stock[read.read + 1].opcode.kind(), code[at + 2].opcode.kind())
            assertEquals("$what: what landed after the read still does", read.read + 1 in stockTargets, at + 2 in targets)
        }
        assertEquals("$what: as many landings", stockTargets.size, targets.size)
        val lines = code.indices.filter { code[it].method()?.toString() == CAPTION_MAX_LINES }.flatMap { it - 3..it + 2 }
        assertStockKept(what, stock, code.filterIndexed { index, _ -> !isHashtagHook(code, index) && index !in lines })
    }

    /** Whether [index] is one of the three instructions of a hashtag hook: the surface, the call or its answer. */
    private fun isHashtagHook(code: List<Instruction>, index: Int): Boolean =
        (index - 1..index + 1).any { code.getOrNull(it)?.method()?.toString() == CAPTION_WITHOUT_HASHTAGS }

    /** Where the branch at [at] lands. */
    private fun landing(code: List<Instruction>, at: Int): Int {
        val addresses = IntArray(code.size + 1)
        code.forEachIndexed { index, instruction -> addresses[index + 1] = addresses[index] + instruction.codeUnits }
        val target = addresses[at] + (code[at] as OffsetInstruction).codeOffset
        return code.indices.single { addresses[it] == target }
    }

    /**
     * Six instructions in front of the cut: the props into a borrowed local, its surface field, the
     * count beside it, the call, its answer, and the answer back in the count's register. Instagram's
     * own code is all still there, and the cut comes right after. Where the count settles before the
     * cut (#1138) the six are at that place instead, Instagram's instruction from there follows, and
     * nothing lands past them.
     */
    private fun assertHooked(what: String, code: List<Instruction>, stock: List<Instruction>, found: CaptionTrim, props: Int) {
        val calls = code.indices.filter { code[it].method()?.toString() == CAPTION_MAX_LINES }
        assertEquals("$what: one hook", 1, calls.size)
        val start = calls.single() - 3
        val load = code[start] as TwoRegisterInstruction
        val holder = load.registerA
        assertEquals("$what: the props", Opcode.MOVE_OBJECT_FROM16, code[start].opcode)
        assertEquals("$what: from parameter 1", props, load.registerB)
        val surface = code[start + 1]
        assertEquals("$what: the surface", Opcode.IGET_OBJECT, surface.opcode)
        assertEquals("$what: the surface field", found.surface, (surface as ReferenceInstruction).reference.toString())
        assertEquals("$what: read from the props", holder, (surface as TwoRegisterInstruction).registerB)
        assertEquals("$what: into the same local", holder, surface.registerA)
        val copy = code[start + 2] as TwoRegisterInstruction
        assertEquals("$what: the count", Opcode.MOVE_FROM16, code[start + 2].opcode)
        val count = copy.registerA
        val counted = if (found.settle == null) found.lines else found.count
        assertEquals("$what: from the range, or where the count settles", counted, copy.registerB)
        val call = code[start + 3] as FiveRegisterInstruction
        assertEquals("$what: a static call", Opcode.INVOKE_STATIC, code[start + 3].opcode)
        assertEquals("$what: two arguments", 2, call.registerCount)
        assertEquals("$what: the surface and the count", listOf(holder, count), listOf(call.registerC, call.registerD))
        assertEquals("$what: its answer", Opcode.MOVE_RESULT, code[start + 4].opcode)
        assertEquals("$what: in the count's local", count, (code[start + 4] as OneRegisterInstruction).registerA)
        val back = code[start + 5] as TwoRegisterInstruction
        assertEquals("$what: written back", Opcode.MOVE_FROM16, code[start + 5].opcode)
        assertEquals("$what: over the count", counted, back.registerA)
        assertEquals("$what: from the answer", count, back.registerB)
        val settle = found.settle
        if (settle == null) {
            // 460's cut is a method of a single instance.
            assertEquals("$what: the cut follows", Opcode.INVOKE_VIRTUAL_RANGE, code[start + 6].opcode)
            assertTrue("$what: the cut follows", code[start + 6].method()?.isTrim() == true)
        } else {
            // On the real builds the hashtag hooks (#771) above it move the place down by theirs.
            assertEquals("$what: at the place the count settles", settle, start - (0 until start).count { isHashtagHook(code, it) })
            assertEquals("$what: Instagram's instruction from there follows", stock[settle].opcode.kind(), code[start + 6].opcode.kind())
            assertTrue("$what: nothing lands past the question", (start + 1..start + 6).none { it in branchTargets(code) })
        }
        assertTrue("$what: low locals, as the invoke and the iget need", holder <= 15 && count <= 15 && holder != count)
        // The hashtag hooks (#771) sit in the same builder once the whole patch ran; assertTextHooked holds them to their places.
        assertStockKept(what, stock, code.filterIndexed { index, _ -> index !in start..start + 5 && !isHashtagHook(code, index) })
    }

    private fun assertStockKept(what: String, stock: List<Instruction>, kept: List<Instruction>) {
        fun kinds(code: List<Instruction>) = code.map { it.opcode.kind() }.filter { it != Opcode.NOP }
        assertEquals("$what: Instagram's own code is kept", kinds(stock), kinds(kept))
    }

    private fun Opcode.kind() = if (this == Opcode.GOTO_16 || this == Opcode.GOTO_32) Opcode.GOTO else this

    /**
     * Two instructions at [merge]: the count into the extension as a one-register range, and its answer back
     * in the same register. Whatever branched onto the merge now lands on the hook, nothing lands past it, and
     * Instagram's own code is all still there.
     */
    private fun assertReelHooked(what: String, code: List<Instruction>, stock: List<Instruction>, merge: Int, lines: Int) {
        val calls = code.indices.filter { code[it].method()?.toString() == CAPTION_REEL_LINES }
        assertEquals("$what: one hook", 1, calls.size)
        val at = calls.single()
        // The open flag's questions (#821), two instructions after each of its reads, move the merge down by theirs above it.
        val opensAbove = (0 until at).count { code[it].method()?.toString() == CAPTION_REEL_OPEN }
        assertEquals("$what: at the merge", merge + 2 * opensAbove, at)
        val call = code[at] as RegisterRangeInstruction
        assertEquals("$what: a range call", Opcode.INVOKE_STATIC_RANGE, code[at].opcode)
        assertEquals("$what: the count alone", listOf(lines, 1), listOf(call.startRegister, call.registerCount))
        assertEquals("$what: its answer", Opcode.MOVE_RESULT, code[at + 1].opcode)
        assertEquals("$what: back in the count", lines, (code[at + 1] as OneRegisterInstruction).registerA)
        assertEquals("$what: Instagram's merge follows", stock[merge].opcode, code[at + 2].opcode)
        val targets = branchTargets(code)
        assertTrue("$what: a branch lands on the hook", at in targets)
        assertTrue("$what: no branch skips the hook", at + 2 !in targets)
        assertStockKept(what, stock, code.filterIndexed { index, _ -> index != at && index != at + 1 && !isOpenHook(code, index) })
    }

    /** Whether [index] is one of the two instructions of an open flag's question: the call or its answer. */
    private fun isOpenHook(code: List<Instruction>, index: Int): Boolean =
        code[index].method()?.toString() == CAPTION_REEL_OPEN ||
            index > 0 && code[index - 1].method()?.toString() == CAPTION_REEL_OPEN

    /**
     * Each read of [flag] in [code] goes straight on to the question, a one-register range over the read's
     * register, and its answer back in that register; no branch lands on either, and Instagram's own code is
     * all still there. Returns how many reads it saw.
     */
    private fun assertOpenHooked(what: String, code: List<Instruction>, stock: List<Instruction>, flag: String): Int {
        val reads = code.indices.filter {
            code[it].opcode == Opcode.IGET_BOOLEAN && (code[it] as ReferenceInstruction).reference.toString() == flag
        }
        val targets = branchTargets(code)
        for (read in reads) {
            val register = (code[read] as OneRegisterInstruction).registerA
            val call = code[read + 1]
            assertEquals("$what: the question right after the read at $read", CAPTION_REEL_OPEN, call.method()?.toString())
            assertEquals("$what: a range call", Opcode.INVOKE_STATIC_RANGE, call.opcode)
            assertEquals("$what: the read's register alone", listOf(register, 1),
                listOf((call as RegisterRangeInstruction).startRegister, call.registerCount))
            assertEquals("$what: its answer", Opcode.MOVE_RESULT, code[read + 2].opcode)
            assertEquals("$what: back in the read's register", register, (code[read + 2] as OneRegisterInstruction).registerA)
            assertTrue("$what: no branch lands on the question", read + 1 !in targets && read + 2 !in targets)
        }
        assertEquals("$what: a question for each read and no other",
            reads.size, code.count { it.method()?.toString() == CAPTION_REEL_OPEN })
        // The line count's question, when the whole patch ran, is held to its place by assertReelHooked.
        assertStockKept(what, stock, code.filterIndexed { index, _ ->
            !isOpenHook(code, index) && code[index].method()?.toString() != CAPTION_REEL_LINES &&
                (index == 0 || code[index - 1].method()?.toString() != CAPTION_REEL_LINES)
        })
        return reads.size
    }

    private fun branchTargets(code: List<Instruction>): Set<Int> {
        val addresses = IntArray(code.size + 1)
        code.forEachIndexed { index, instruction -> addresses[index + 1] = addresses[index] + instruction.codeUnits }
        val byAddress = code.indices.associateBy { addresses[it] }
        return code.indices.mapNotNullTo(HashSet()) { at ->
            (code[at] as? OffsetInstruction)?.let { byAddress[addresses[at] + it.codeOffset] }
        }
    }

    private fun refusedLines(why: String, classes: List<ClassDef>) {
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(classes).let { _ -> findReelCaptionLines() } }
        assertTrue(failure.message!!, failure.message!!.startsWith("Expand captions: the reel caption's lines: ") && failure.message!!.contains(why))
    }

    /** A render by its type and name: the fixtures' renders are A0p, a real build's are whatever its Redex named them. */
    private fun BytecodePatchContext.render(type: String, name: String = "A0p"): Method =
        mutableClassDefBy(type).methods.single { it.name == name }

    private fun refused(why: String, classes: List<ClassDef>) {
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(classes).let { _ -> findCaptionTrim() } }
        assertTrue(failure.message!!, failure.message!!.startsWith("Expand captions: ") && failure.message!!.contains(why))
    }

    private fun refusedText(why: String, classes: List<ClassDef>) {
        val failure = assertThrows(PatchException::class.java) {
            val context = PatchContexts.of(classes)
            findCaptionText(findCaptionTrim())
        }
        assertTrue(failure.message!!, failure.message!!.startsWith("Expand captions: the caption's text: ") && failure.message!!.contains(why))
    }

    private fun BytecodePatchContext.builder(found: CaptionTrim): Method =
        mutableClassDefBy(found.type).methods.single {
            it.name == found.name && it.parameterTypes.map(CharSequence::toString) == found.parameters
        }

    private fun BytecodePatchContext.textBuilder(found: CaptionText, builder: CaptionTextBuilder): Method =
        mutableClassDefBy(found.type).methods.single {
            it.name == builder.name && it.returnType == builder.returnType && it.parameterTypes.map(CharSequence::toString) == builder.parameters
        }

    private fun BytecodePatchContext.method(type: String, name: String): Method = classDefBy(type).methods.first { it.name == name }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    /** A method within its class, overloads told apart. */
    private fun Method.key(): String = "$name(${parameterTypes.joinToString("")})$returnType"

    private fun Instruction.method(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun MethodReference.isTrim(): Boolean = returnType == CHAR_SEQUENCE && parameterTypes.size == 6

    private companion object {
        const val OBJECT = "Ljava/lang/Object;"
        const val ENUM = "Ljava/lang/Enum;"
        const val CONTEXT = "Landroid/content/Context;"
        const val STRING = "Ljava/lang/String;"
        const val CHAR_SEQUENCE = "Ljava/lang/CharSequence;"
        const val SPANNABLE = "Landroid/text/SpannableStringBuilder;"
        const val SEARCH_CONTEXT = "Lcom/instagram/search/common/analytics/SearchContext;"
        const val ITAS = "itas-android"
        const val LAYOUT = "Lfixture/Layout;"
        const val PROPS = "Lfixture/CaptionProps;"
        const val SURFACE = "Lfixture/Surface;"
        const val KIND = "Lfixture/Kind;"
        const val BUILDER = "Lfixture/CaptionBuilder;"
        const val MEASURER = "Lfixture/Measurer;"
        const val TREE = "Lfixture/Tree;"

        /** The call handing over the comment the props hold (#771). */
        const val COMMENT_OF = "Lfixture/Comments;->of($PROPS)$TREE"
        const val NO_COMMENT = "Lfixture/Comments;->none()$TREE"

        /** "text".hashCode(), the number the comment's text field is looked up by. */
        const val TEXT_FIELD = "0x36452d"
        const val TRIM_ARGUMENTS = "($LAYOUT$CHAR_SEQUENCE$CHAR_SEQUENCE${CHAR_SEQUENCE}IZ)$CHAR_SEQUENCE"

        /**
         * Shaped like 460's LX/06d2->A01 (386614099), the helper ExpandingTextView's onMeasure cuts with, a
         * method of the single instance in [TRIM_INSTANCE].
         */
        const val HELPER = "Lfixture/Trim;->A01$TRIM_ARGUMENTS"
        const val TRIM_INSTANCE = "Lfixture/Trim;->A00:Lfixture/Trim;"
        const val OTHER_HELPER = "Lfixture/OtherTrim;->A01$TRIM_ARGUMENTS"

        const val PUBLIC = 0x1
        val PUBLIC_FINAL = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
        val PUBLIC_STATIC = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value

        fun method(owner: String, name: String, parameters: List<String>, returnType: String, flags: Int, registers: Int, smali: String): Method {
            val method = MutableMethod(
                ImmutableMethod(
                    owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returnType, flags, null, null,
                    ImmutableMethodImplementation(registers, emptyList(), null, null),
                ),
            )
            method.addInstructions(0, smali)
            return ImmutableMethod.of(method)
        }

        /** The caption view: onMeasure loads six arguments and cuts with the helper, twice over with [second]. */
        fun view(second: Boolean): ClassDef {
            val other = if (second) "invoke-virtual/range {v0 .. v6}, $OTHER_HELPER" else ""
            val measure = method(EXPANDING_TEXT_VIEW, "onMeasure", listOf("I", "I"), "V", PUBLIC, 10, """
                sget-object v0, $TRIM_INSTANCE
                const/4 v1, 0x0
                const/4 v2, 0x0
                const/4 v3, 0x0
                const/4 v4, 0x0
                const/4 v5, 0x1
                const/4 v6, 0x0
                invoke-virtual/range {v0 .. v6}, $HELPER
                $other
                return-void
            """.trimIndent())
            return ImmutableClassDef(EXPANDING_TEXT_VIEW, PUBLIC, "Landroid/widget/TextView;", null, null, null, null, listOf(measure))
        }

        /**
         * Like 460's LX/01hP->A03 (386614099), static with a Context and the props first: (Context, props,
         * String), 30 locals, the props read once at the start, and the cut an instance range call over
         * v23..v29, the helper's single instance loaded into v23 right before, with the count in v28. "twice"
         * cuts again after, "jump" branches straight onto the cut, "reused" reuses the props'
         * register before the cut (the copy in v6 still holds them, as on 460), "spoiled" writes over
         * that copy too. Past the cut it reads the caption the way that builder does (#771):
         * the translation, tested once for being empty and then looked up again, falls through to the
         * merge, and the comment's text field, read at the method's end, jumps back onto it. Then it
         * hands the caption to [captionText]'s A01 unless [text] is "uncalled". [text] also shapes
         * the reads: "none" reads no text field, "twice" reads it twice, "over" writes over the
         * props before the read, "unprovided" reads it from a comment no call on the props gave,
         * "translations" looks a translation up twice.
         */
        fun builder(owner: String, variant: String, text: String = "ok"): Method {
            val jump = if (variant == "jump") "if-eqz v6, :cut" else ""
            // #1138: one line or two meet, and a cut of Instagram's own reads the count first.
            val settled = if (variant == "settled") {
                "iget-boolean v1, v6, $PROPS->translated:Z\nif-eqz v1, :counted\nconst/4 v7, 0x1\n:counted\nconst/4 v2, 0x2\nif-eq v7, v2, :ownCut"
            } else {
                ""
            }
            val ownCut = if (variant == "settled") ":ownCut\nconst/4 v0, 0x0\nreturn-object v0" else ""
            val spoil = when (variant) {
                "reused" -> "move-object/from16 v31, v0"
                "spoiled" -> "move-object/from16 v31, v0\nmove-object v6, v0"
                else -> ""
            }
            val again = if (variant == "twice") "invoke-virtual/range {v23 .. v29}, $HELPER\nmove-result-object v7" else ""
            val named = if (text == "uncalled") "" else
                "invoke-direct/range {v18 .. v23}, $owner->A01($CONTEXT$SPANNABLE$PROPS$SEARCH_CONTEXT$STRING)$SPANNABLE\nmove-result-object v7"
            val lookUp = "invoke-virtual {v9, v0}, $owner->A0G($STRING)$STRING\nmove-result-object v0"
            val translations = if (text == "translations") lookUp else ""
            val comment = if (text == "unprovided") "invoke-static {}, $NO_COMMENT" else "invoke-static {v6}, $COMMENT_OF"
            val field = if (text == "none") "const v1, 0x1" else "const v1, $TEXT_FIELD"
            val second = if (text == "twice") {
                "$comment\nmove-result-object v0\nconst v1, $TEXT_FIELD\ninvoke-interface {v0, v1}, $TREE->string(I)$STRING\nmove-result-object v0"
            } else {
                ""
            }
            val over = if (text == "over") "const/4 v6, 0x0" else ""
            return method(owner, "A03", listOf(CONTEXT, PROPS, STRING), SPANNABLE, PUBLIC_STATIC, 33, """
                move-object/from16 v6, v31
                const/4 v7, 0x2
                const/4 v0, 0x0
                $spoil
                $jump
                $settled
                move-object/from16 v24, v0
                move-object/from16 v25, v32
                move-object/from16 v26, v32
                move-object/from16 v27, v32
                move/from16 v28, v7
                const/16 v29, 0x0
                sget-object v23, $TRIM_INSTANCE
                :cut
                invoke-virtual/range {v23 .. v29}, $HELPER
                move-result-object v7
                $again
                const/4 v9, 0x0
                const-string v4, ""
                iget-boolean v1, v6, $PROPS->translated:Z
                if-eqz v1, :own
                invoke-static {v6}, $COMMENT_OF
                move-result-object v0
                const/16 v1, 0xdfb
                invoke-interface {v0, v1}, $TREE->string(I)$STRING
                move-result-object v0
                $lookUp
                if-eqz v0, :own
                invoke-virtual {v0}, $STRING->length()I
                move-result v1
                if-eqz v1, :own
                invoke-static {v6}, $COMMENT_OF
                move-result-object v0
                const/16 v1, 0xdfb
                invoke-interface {v0, v1}, $TREE->string(I)$STRING
                move-result-object v0
                $lookUp
                $translations
                :merge
                if-eqz v0, :kept
                move-object v4, v0
                :kept
                $named
                new-instance v0, $SPANNABLE
                invoke-direct {v0, v7}, $SPANNABLE-><init>($CHAR_SEQUENCE)V
                return-object v0
                :own
                $comment
                move-result-object v0
                $over
                $field
                invoke-interface {v0, v1}, $TREE->string(I)$STRING
                move-result-object v0
                $second
                goto :merge
                $ownCut
            """.trimIndent())
        }

        /**
         * Shaped like 460's LX/01hP->A0J on 386614099, the open caption's builder (#771): instance (Context, props,
         * String, String), the props in v6, the translation looked up twice the way the builder does,
         * the second answer into v7, or else the comment's text field read into v7 at the end, jumping
         * back past the translation's test. Then the caption goes in a SpannableStringBuilder to A01.
         */
        fun openBuilder(owner: String): Method =
            method(owner, "A0F", listOf(CONTEXT, PROPS, STRING, STRING), SPANNABLE, PUBLIC_FINAL, 14, """
                move-object v6, v11
                iget-boolean v0, v6, $PROPS->translated:Z
                if-eqz v0, :own
                invoke-static {v6}, $COMMENT_OF
                move-result-object v0
                const/16 v1, 0xdfb
                invoke-interface {v0, v1}, $TREE->string(I)$STRING
                move-result-object v0
                invoke-virtual {v9, v0}, $owner->A0G($STRING)$STRING
                move-result-object v0
                if-eqz v0, :own
                invoke-virtual {v0}, $STRING->length()I
                move-result v0
                if-eqz v0, :own
                invoke-static {v6}, $COMMENT_OF
                move-result-object v0
                const/16 v1, 0xdfb
                invoke-interface {v0, v1}, $TREE->string(I)$STRING
                move-result-object v0
                invoke-virtual {v9, v0}, $owner->A0G($STRING)$STRING
                move-result-object v7
                if-eqz v7, :own
                :have
                new-instance v2, $SPANNABLE
                invoke-direct {v2}, $SPANNABLE-><init>()V
                invoke-virtual {v2, v7}, $SPANNABLE->append($CHAR_SEQUENCE)$SPANNABLE
                move-object v0, v9
                move-object v1, v10
                move-object v3, v6
                const/4 v4, 0x0
                move-object v5, v12
                invoke-direct/range {v0 .. v5}, $owner->A01($CONTEXT$SPANNABLE$PROPS$SEARCH_CONTEXT$STRING)$SPANNABLE
                move-result-object v0
                return-object v0
                :own
                invoke-static {v6}, $COMMENT_OF
                move-result-object v1
                const v0, $TEXT_FIELD
                invoke-interface {v1, v0}, $TREE->string(I)$STRING
                move-result-object v7
                if-nez v7, :have
                const-string v7, ""
                goto :have
            """.trimIndent())

        /**
         * Shaped like 460's LX/01hP->A01 on 386614099 (#771): private instance (Context, caption, props,
         * SearchContext, String) putting the props' own String after the caption, which is empty on
         * the feeds and Reels. "static" makes the method static.
         */
        fun captionText(owner: String, text: String): Method {
            val flags = if (text == "static") AccessFlags.PRIVATE.value or AccessFlags.STATIC.value
                else AccessFlags.PRIVATE.value or AccessFlags.FINAL.value
            return method(owner, "A01", listOf(CONTEXT, SPANNABLE, PROPS, SEARCH_CONTEXT, STRING), SPANNABLE, flags, 12, """
                move-object v3, v9
                const-string v4, "$ITAS"
                iget-object v2, v3, $PROPS->caption:$STRING
                invoke-virtual {v2}, $STRING->length()I
                move-result v1
                if-lez v1, :done
                new-instance v0, $SPANNABLE
                invoke-direct {v0, v8}, $SPANNABLE-><init>($CHAR_SEQUENCE)V
                const-string v1, " "
                invoke-virtual {v0, v1}, $SPANNABLE->append($CHAR_SEQUENCE)$SPANNABLE
                move-result-object v1
                invoke-virtual {v1, v2}, $SPANNABLE->append($CHAR_SEQUENCE)$SPANNABLE
                move-result-object v8
                :done
                iget-object v0, v3, $PROPS->surface:$SURFACE
                return-object v8
            """.trimIndent())
        }

        /** An enum whose static initializer loads [names], the way Instagram's surface enum keeps its names. */
        fun enum(type: String, names: List<String>): ClassDef {
            val loads = names.joinToString("\n") { "const-string v0, \"$it\"" }
            val initializer = method(type, "<clinit>", emptyList(), "V", AccessFlags.STATIC.value or AccessFlags.CONSTRUCTOR.value, 1,
                "$loads\nreturn-void")
            return ImmutableClassDef(type, PUBLIC_FINAL or AccessFlags.ENUM.value, ENUM, null, null, null, null, listOf(initializer))
        }

        const val REEL_GOTO = "Lfixture/ReelCaption;"
        const val REEL_FALLTHROUGH = "Lfixture/OtherReelCaption;"
        const val SCOPE = "Lfixture/Scope;"
        const val COMPONENT = "Lfixture/Component;"

        /**
         * A Reels caption render, one of the two looks (LX/01D2->A0p and LX/0LzN->A0p on 386614099), with
         * the open count's const going on to a goto back to the merge ("goto") or falling into it
         * ("fallthrough"), as an instance (scope) -> component method with this in v8. Its open flag goes
         * to String.valueOf before the key. "never" opens at 5 lines instead of MAX_VALUE, "twice" settles
         * a count twice, "unkeyed" doesn't hand the flag to String.valueOf, "landing" reads the flag again
         * right before the merge, where branches land. Its static A0A reads the flag too, as a helper of
         * each look's class does on every 460 build.
         */
        fun reelRender(owner: String, shape: String): ClassDef {
            val flag = "$owner->open:Z"
            val whole = if (shape == "never") "0x5" else "0x7fffffff"
            val keyed = if (shape == "unkeyed") "const/4 v1, 0x0" else
                "iget-boolean v0, v8, $flag\ninvoke-static {v0}, Ljava/lang/String;->valueOf(Z)Ljava/lang/String;\nmove-result-object v1"
            val body = if (shape == "fallthrough") """
                $keyed
                const-string v0, "$REEL_CAPTION_EXPANDED"
                iget v5, v8, $owner->lines:I
                iget-boolean v7, v8, $flag
                if-nez v7, :whole
                const/4 v7, 0x1
                if-ge v5, v7, :merge
                :whole
                const v5, $whole
                :merge
                iget-boolean v7, v8, $owner->other:Z
                invoke-static {v5}, Lfixture/Text;->lines(I)V
                const/4 v0, 0x0
                return-object v0
            """ else {
                val again = if (shape == "twice") """
                    iget-boolean v3, v8, $flag
                    if-nez v3, :whole2
                    const/4 v3, 0x2
                    :merge2
                    invoke-static {v3}, Lfixture/Text;->lines(I)V
                    const/4 v0, 0x0
                    return-object v0
                    :whole2
                    const v3, 0x7fffffff
                    goto :merge2
                """ else ""
                val landing = if (shape == "landing") "iget-boolean v6, v8, $flag" else ""
                """
                $keyed
                const-string v0, "$REEL_CAPTION_EXPANDED"
                iget-boolean v3, v8, $flag
                if-nez v3, :whole
                if-eqz v2, :props
                const/4 v3, 0x1
                $landing
                :merge
                const/16 v7, 0xe
                invoke-static {v3}, Lfixture/Text;->lines(I)V
                $again
                const/4 v0, 0x0
                return-object v0
                :props
                iget v3, v8, $owner->lines:I
                const/4 v4, 0x1
                if-ge v3, v4, :merge
                :whole
                const v3, $whole
                goto :merge
                """
            }
            val render = method(owner, "A0p", listOf(SCOPE), COMPONENT, PUBLIC_FINAL, 10, body.trimIndent())
            // A static helper of the render's class drawing the date under an open caption (#821).
            val date = method(owner, "A0A", listOf(SCOPE, owner), COMPONENT, PUBLIC_STATIC, 3, """
                iget-boolean v0, v2, $flag
                if-eqz v0, :closed
                const/4 v0, 0x0
                return-object v0
                :closed
                const/4 v0, 0x0
                return-object v0
            """.trimIndent())
            val fields = listOf(
                ImmutableField(owner, "open", "Z", PUBLIC_FINAL, null, null, null),
                ImmutableField(owner, "other", "Z", PUBLIC_FINAL, null, null, null),
                ImmutableField(owner, "lines", "I", PUBLIC_FINAL, null, null, null),
            )
            return ImmutableClassDef(owner, PUBLIC_FINAL, "Lfixture/Render;", null, null, null, fields, listOf(render, date))
        }

        fun classes(
            view: Boolean = true,
            secondHelper: Boolean = false,
            builders: Int = 1,
            variant: String = "ok",
            surfaces: Int = 1,
            reels: List<String> = listOf("goto", "fallthrough"),
            text: String = "ok",
        ): List<ClassDef> {
            val reelClasses = reels.mapIndexed { index, shape ->
                reelRender(if (shape == "fallthrough" || index > 0) REEL_FALLTHROUGH else REEL_GOTO, shape)
            }
            val surfaceFields = listOf("surface", "previous").take(surfaces).map { ImmutableField(PROPS, it, SURFACE, PUBLIC_FINAL, null, null, null) }
            val fields = surfaceFields + listOf(
                ImmutableField(PROPS, "kind", KIND, PUBLIC_FINAL, null, null, null),
                ImmutableField(PROPS, "fallback", SURFACE, PUBLIC_STATIC, null, null, null),
                ImmutableField(PROPS, "lines", "Ljava/lang/Integer;", PUBLIC_FINAL, null, null, null),
                ImmutableField(PROPS, "title", STRING, PUBLIC_FINAL, null, null, null),
                ImmutableField(PROPS, "caption", STRING, PUBLIC_FINAL, null, null, null),
            )
            val props = ImmutableClassDef(PROPS, PUBLIC_FINAL, OBJECT, null, null, null, fields, emptyList())
            val builderClasses = listOf(BUILDER, "Lfixture/OtherBuilder;").take(builders).map { type ->
                ImmutableClassDef(type, PUBLIC_FINAL, OBJECT, null, null, null, null,
                    listOf(builder(type, variant, text), openBuilder(type), captionText(type, text)))
            }
            // Calls the helper too, static with a Context first, but hands back plain text, which the finder passes over.
            val measurer = method(MEASURER, "A00", listOf(CONTEXT, PROPS), CHAR_SEQUENCE, PUBLIC_STATIC, 9, """
                sget-object v0, $TRIM_INSTANCE
                const/4 v1, 0x0
                const/4 v2, 0x0
                const/4 v3, 0x0
                const/4 v4, 0x0
                const/4 v5, 0x1
                const/4 v6, 0x0
                invoke-virtual/range {v0 .. v6}, $HELPER
                move-result-object v0
                return-object v0
            """.trimIndent())
            return (if (view) listOf(view(secondHelper)) else emptyList()) + builderClasses + props +
                ImmutableClassDef(MEASURER, PUBLIC_FINAL, OBJECT, null, null, null, null, listOf(measurer)) +
                enum(SURFACE, listOf("NOT_SET", "MAIN_FEED", "CLIPS_VIEWER", "STORY_VIEWER")) +
                enum(KIND, listOf("PHOTO", "VIDEO", "CLIPS_VIEWER")) + reelClasses +
                ImmutableClassDef("Lfixture/Unrelated;", PUBLIC, OBJECT, null, null, null, null, emptyList())
        }
    }
}
