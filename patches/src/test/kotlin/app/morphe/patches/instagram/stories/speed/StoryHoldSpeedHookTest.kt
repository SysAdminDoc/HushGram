/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.speed

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.media.taptoplay.REEL_VIEWER_FRAGMENT
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.stories.time.STORY_ITEM
import app.morphe.patches.instagram.stories.zoom.PAUSE_MARK
import app.morphe.patches.instagram.stories.zoom.RESUME_MARK
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Hold for 2x on video stories (#967): the story item delegate's hold handler hands the story and the
 * viewer to StoryHoldSpeed right before its pause, which a yes skips, hands it the media type its
 * video scrubber is set up on, and the finger-up tells it first; the handler hands over the finger's
 * place first thing, for Only at the sides, and the reader gets the viewer's view to measure it
 * against. A build where any of that can't be placed leaves the patch without it, unchanged.
 */
class StoryHoldSpeedHookTest {
    /** The calls the patch writes are in the StoryHoldSpeed the bundle ships, public and static, and the reader's stubs are there. */
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(HOLD_SPEED).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$HOLD_SPEED->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(HOLD_SPEED_TOUCHED, HOLD_SPEED_STORY, HOLD_SPEED_SPEEDS, HOLD_SPEED_SCRUBBER, HOLD_SPEED_RELEASED)) {
            assertTrue("StoryHoldSpeed declares no $hook: $declared", hook in declared)
        }
        val reader = ExtensionDex.classDef(HOLD_SPEED_READER).methods.map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$reader", "mediaType(Ljava/lang/Object;)Ljava/lang/Object;" in reader)
        assertTrue("$reader", "resume(Ljava/lang/Object;)Z" in reader)
        assertTrue("$reader", "view(Ljava/lang/Object;)Landroid/view/View;" in reader)
    }

    /**
     * On 460.0.0.45.74 (386614099) the hold handler is 02OV.Fq1, pausing the viewer for long_pressed,
     * which it asks a string pool for, only when the viewer's A1n says so, and asking the story's
     * check on its kind (ReelItem.A1E on A1F) before its scrubber, and its finger-up is 02OV.Gdz. The
     * story's MediaType is ReelItem.A0I, a switch on A1F: a posted story (kind 1) answers its media's
     * type (#967). 459 named them 04V1.FiG, A1T, A1I, GUw and A0I, and compared the kind in place.
     */
    @Test
    fun theDeclaredBuildFindsTheHoldAndTheFingerUp() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                val sites = builds(bundle, bundle.name)
                if (version == "460.0.0.45.74") {
                    assertEquals(
                        "${bundle.name}: the delegate, the hold, the finger-up, the kind, the media type and the check",
                        listOf("LX/02OV;", "Fq1", "Gdz", "$STORY_ITEM->A1F", "$STORY_ITEM->A0I", "A1n"),
                        listOf(sites.pressClass, sites.press, sites.release, sites.typeField.short(),
                            "${sites.mediaType.definingClass}->${sites.mediaType.name}", sites.guard),
                    )
                }
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildFindsThemToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    /**
     * What scripts/injected-mutation-contracts.txt picks each hooked method by is that one method's
     * alone: the instance (float, float) method holding long_pressed and reelScrubberController, and
     * the instance (View, float, float, boolean) one holding tap_up and reelScrubberController.
     */
    @Test
    fun theContractRulesPickTheHookedMethodsAlone() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
        assertTrue("no declared build has a fixture", bundles.isNotEmpty())
        for (bundle in bundles) {
            val found = PatchContexts.of(classes(bundle)).findHoldSpeed()
            val holders = FixtureDex.classesLoading(bundle, SCRUBBER_MARK)
            val context = PatchContexts.of(FixtureDex.withStringPools(bundle, holders))
            fun picked(parameters: List<String>, mark: String) = holders.flatMap { classDef ->
                classDef.methods.filter { method ->
                    !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && method.parameters() == parameters &&
                        context.loadsString(method, mark) && context.loadsString(method, SCRUBBER_MARK)
                }
            }.map { "${it.definingClass}->${it.name}" }
            assertEquals("${bundle.name}: the hold's rule", listOf("${found.pressClass}->${found.press}"), picked(listOf("F", "F"), HOLD_PAUSE_REASON))
            assertEquals("${bundle.name}: the finger-up's rule", listOf("${found.pressClass}->${found.release}"), picked(RELEASE, "tap_up"))
        }
    }

    /** A second run finds its own calls and refuses instead of asking twice. */
    @Test
    fun aSecondRunRefuses() {
        val bundle = Fixtures.files { it.extension == "apks" }.first()
        val context = PatchContexts.of(classes(bundle))
        context.hookHoldSpeed(context.findHoldSpeed())
        val failure = assertThrows(PatchException::class.java) { context.findHoldSpeed() }
        assertTrue(failure.message, failure.message!!.contains("already calls $HOLD_SPEED"))
        assertNull(context.findHoldSpeedOrWarn())
    }

    /** A build the hold can't be read on fails before anything is written, and the patch goes on without it. */
    @Test
    fun aBuildTheHoldCantBeReadOnChangesNothing() {
        val bundle = Fixtures.files { it.extension == "apks" }.first()
        val all = classes(bundle)
        val cases = listOf(
            all.filter { it.type != HOLD_SPEED_READER } to "the extension has no $HOLD_SPEED_READER",
            all.filter { it.type != HOLD_SPEED } to "the extension has no $HOLD_SPEED",
            all.filter { it.type != STORY_ITEM } to "this build has no $STORY_ITEM",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val before = classes.associate { c -> c.type to c.methods.sumOf { it.code().size } }
            val failure = assertThrows(expected, PatchException::class.java) { context.findHoldSpeed() }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            assertNull(expected, context.findHoldSpeedOrWarn())
            val after = classes.associate { c -> c.type to context.classDefBy(c.type).methods.sumOf { it.code().size } }
            assertEquals("$expected: something was written", before, after)
        }
    }

    private fun builds(bundle: File, label: String): HoldSpeedSites {
        val classes = classes(bundle)
        val context = PatchContexts.of(classes)
        val sites = context.findHoldSpeed()
        val delegate = classes.single { it.type == sites.pressClass }
        val stockPress = delegate.methods.single { it.name == sites.press && it.parameters() == sites.pressParameters }
        val stockRelease = delegate.methods.single { it.name == sites.release && it.parameters() == RELEASE }
        context.hookHoldSpeed(sites)

        val hookedClass = context.mutableClassDefBy(sites.pressClass)
        val press = hookedClass.methods.single { it.name == sites.press && it.parameters() == sites.pressParameters }
        val code = press.code()
        for (hook in listOf(HOLD_SPEED_TOUCHED, HOLD_SPEED_STORY, HOLD_SPEED_SPEEDS, HOLD_SPEED_SCRUBBER)) {
            assertEquals("$label: ${sites.press} calls $hook once", 1, code.count { it.reference() == hook })
        }

        // First thing, the finger's place: the handler's first parameter, a float, read before anything can reuse it.
        assertEquals("$label: the hold handler's first parameter is a float", "F", sites.pressParameters.first())
        assertEquals("$label: ${sites.press} starts by handing over the finger's place", HOLD_SPEED_TOUCHED, code.first().reference())
        val inRegisters = 1 + sites.pressParameters.sumOf { if (it == "J" || it == "D") 2 else 1 }
        val firstParameter = press.implementation!!.registerCount - inRegisters + 1
        val touched = code.first() as RegisterRangeInstruction
        assertEquals("$label: p1, the first float", firstParameter, touched.startRegister)
        assertEquals("$label: alone", 1, touched.registerCount)

        // Before the viewer's check that can skip the pause (A1Y on 457), or before the pause on a build
        // without one: the story, then the viewer's ask, its answer, and a yes past the pause (#967).
        val story = code.indexOfFirst { it.reference() == HOLD_SPEED_STORY }
        assertEquals("$label: the ask follows", HOLD_SPEED_SPEEDS, code[story + 1].reference())
        assertEquals("$label: its answer", Opcode.MOVE_RESULT, code[story + 2].opcode)
        val answer = (code[story + 2] as OneRegisterInstruction).registerA
        assertEquals("$label: a yes branches", Opcode.IF_NEZ, code[story + 3].opcode)
        assertEquals("$label: on the answer", answer, (code[story + 3] as OneRegisterInstruction).registerA)
        val at = (story + 4 until code.size).first { index ->
            val call = (code[index] as? ReferenceInstruction)?.reference as? MethodReference
            code[index].opcode == Opcode.INVOKE_VIRTUAL && call?.definingClass == REEL_VIEWER_FRAGMENT &&
                call.returnType == "V" && call.parameterTypes.map(Any::toString) == listOf("Ljava/lang/String;")
        }
        val pause = code[at] as FiveRegisterInstruction
        val asked = code[story + 4]
        val askedViewer = (code[story + 1] as RegisterRangeInstruction).startRegister
        if (sites.guard == null) {
            assertEquals("$label: the pause comes next", story + 4, at)
            assertEquals("$label: the ask gets the viewer the pause is called on", pause.registerC, askedViewer)
        } else {
            val check = (asked as ReferenceInstruction).reference as MethodReference
            assertEquals("$label: the viewer's check comes next", sites.guard, check.name)
            assertEquals("$label: of the viewer", REEL_VIEWER_FRAGMENT, check.definingClass)
            assertEquals("$label: answering yes or no", "Z", check.returnType)
            assertEquals("$label: the ask gets the viewer the check is called with", asked.firstRegister(), askedViewer)
            assertEquals("$label: the check's answer is kept", Opcode.MOVE_RESULT, code[story + 5].opcode)
            val skip = code[story + 6]
            assertTrue("$label: and skips the pause", skip.opcode == Opcode.IF_EQZ || skip.opcode == Opcode.IF_NEZ)
            assertEquals("$label: right past it", at + 1, (skip as BuilderOffsetInstruction).target.location.index)
            // Five on 459's 386513489, whose reason comes from a string pool's call.
            assertTrue("$label: the pause is close behind", at - (story + 6) <= 5)
        }
        assertEquals("$label: a yes lands right after the pause", at + 1, (code[story + 3] as BuilderOffsetInstruction).target.location.index)
        // A no goes on through the check to the pause, so the answer's register may only be one that
        // way writes before it reads (457 puts the check's answer and the pause's reason in the
        // registers it's free to take); a build with no check reaches the pause right away.
        val firstUse = (story + 4..at).firstOrNull { answer in code[it].registers() }
        assertTrue("$label: the answer's register is written before the check or the pause reads it",
            firstUse == null || code[firstUse].writesOnly(answer))
        assertTrue("$label: and isn't the viewer asked about", answer != askedViewer)

        // Instagram's jumps onto where the hooks ask land on the hooks, none on what they're in front of.
        val branches = code.withIndex().filter { (index, it) -> index != story + 3 && it is BuilderOffsetInstruction && it.opcode !in TABLES }
            .map { (index, it) -> index to (it as BuilderOffsetInstruction).target.location.index }
        assertEquals("$label: nothing jumps past the hooks onto the instruction they're in front of",
            emptyList<Pair<Int, Int>>(), branches.filter { it.second == story + 4 })
        val stockCode = stockPress.code()
        val stockFlow = ControlFlow.of(stockPress)
        val stockOnAsk = stockCode.indices.count { index ->
            stockCode[index] is OffsetInstruction && stockCode[index].opcode !in TABLES && stockFlow.normal[index].first() == story - 1
        }
        assertEquals("$label: every jump onto that instruction lands on the hooks", stockOnAsk, branches.count { it.second == story })
        if (label.contains("-457.0.0.55.73-")) {
            assertTrue("$label: Instagram jumps onto the viewer's check, so onto the hooks", stockOnAsk > 0)
        }

        // The story's check on its kind: its answer goes to the extension at once, then skips the scrubber as before.
        val scrub = code.indexOfFirst { it.reference() == HOLD_SPEED_SCRUBBER }
        assertTrue("$label: the kind is asked after the pause", scrub > story + 4)
        val asks = (code[scrub - 2] as ReferenceInstruction).reference as MethodReference
        assertEquals("$label: of the story itself", "$STORY_ITEM Z 0", "${asks.definingClass} ${asks.returnType} ${asks.parameterTypes.size}")
        assertEquals("$label: whose check reads the kind", listOf(sites.typeField.short()),
            context.classDefBy(STORY_ITEM).methods.single { it.name == asks.name && it.parameterTypes.isEmpty() && it.returnType == "Z" }.code()
                .filter { it.opcode == Opcode.IGET_OBJECT }.map { ((it as ReferenceInstruction).reference as FieldReference).short() })
        assertEquals("$label: the story handed over is the one asked",
            code[scrub - 2].firstRegister(), (code[story] as RegisterRangeInstruction).startRegister)
        assertEquals("$label: right after its answer", Opcode.MOVE_RESULT, code[scrub - 1].opcode)
        val type = (code[scrub - 1] as OneRegisterInstruction).registerA
        val handed = code[scrub] as RegisterRangeInstruction
        assertEquals("$label: the answer goes in", type, handed.startRegister)
        assertEquals("$label: alone", 1, handed.registerCount)
        assertEquals("$label: and comes back", Opcode.MOVE_RESULT, code[scrub + 1].opcode)
        assertEquals("$label: to its register", type, (code[scrub + 1] as OneRegisterInstruction).registerA)
        assertEquals("$label: then a no skips the scrubber", Opcode.IF_EQZ, code[scrub + 2].opcode)
        assertEquals("$label: on that answer", type, (code[scrub + 2] as OneRegisterInstruction).registerA)

        // Everything else is Instagram's, in its order, and every branch lands where it did.
        val injected = setOf(0, story, story + 1, story + 2, story + 3, scrub, scrub + 1)
        val stock = stockPress.code()
        assertEquals("$label: ${sites.press} keeps its code",
            stock.filter { it.opcode != Opcode.NOP }.map { it.kind() },
            code.filterIndexed { at, _ -> at !in injected }.filter { it.opcode != Opcode.NOP }.map { it.kind() })
        fun toStock(at: Int) = at - injected.count { it < at }
        val flow = ControlFlow.of(stockPress)
        for ((at, instruction) in code.withIndex()) {
            if (at in injected || instruction !is BuilderOffsetInstruction || instruction.opcode in TABLES) continue
            assertEquals("$label: the branch at $at", flow.normal[toStock(at)].first(), toStock(instruction.target.location.index))
        }

        // The finger-up tells the extension first and is otherwise Instagram's.
        val release = hookedClass.methods.single { it.name == sites.release && it.parameters() == RELEASE }.code()
        assertEquals("$label: ${sites.release} starts with the release", HOLD_SPEED_RELEASED, release.first().reference())
        assertEquals("$label: once", 1, release.count { it.reference() == HOLD_SPEED_RELEASED })
        assertEquals("$label: ${sites.release} keeps its code",
            stockRelease.code().filter { it.opcode != Opcode.NOP }.map { it.kind() },
            release.drop(1).filter { it.opcode != Opcode.NOP }.map { it.kind() })

        // The reader asks the story its MediaType, the story's own switch on the kind the handler reads,
        // never the kind against the scrubber's constant, which is a live story's (#967).
        val media = context.mutableClassDefBy(HOLD_SPEED_READER).methods.single { it.name == "mediaType" }.code()
        assertEquals("$label: mediaType is filled", Opcode.INSTANCE_OF, media.first().opcode)
        assertEquals("$label: of a story", STORY_ITEM, ((media.first() as ReferenceInstruction).reference as TypeReference).type)
        assertEquals("$label: it asks the story's media type once",
            listOf("${sites.mediaType.definingClass}->${sites.mediaType.name}()Lcom/instagram/model/mediatype/MediaType;"),
            media.filter { it.opcode == Opcode.INVOKE_VIRTUAL }.map { it.reference() })
        assertTrue("$label: and reads no field or constant itself",
            media.none { it.opcode == Opcode.IGET_OBJECT || it.opcode == Opcode.SGET_OBJECT })
        assertEquals("$label: and answers it", Opcode.RETURN_OBJECT, media[media.indexOfFirst { it.opcode == Opcode.MOVE_RESULT_OBJECT } + 1].opcode)
        val typeOf = context.classDefBy(STORY_ITEM).methods.single { it.name == sites.mediaType.name && it.parameterTypes.isEmpty() &&
            it.returnType == "Lcom/instagram/model/mediatype/MediaType;" }.code()
        assertTrue("$label: which switches on the kind",
            typeOf.any { it.opcode == Opcode.IGET_OBJECT && ((it as ReferenceInstruction).reference as FieldReference).short() == sites.typeField.short() } &&
                typeOf.any { it.opcode == Opcode.PACKED_SWITCH || it.opcode == Opcode.SPARSE_SWITCH })

        // Plays the story again through the viewer's own resume, the way lifting a finger does.
        val resume = context.mutableClassDefBy(HOLD_SPEED_READER).methods.single { it.name == "resume" }.code()
        assertEquals("$label: resume is filled", Opcode.CHECK_CAST, resume.first().opcode)
        assertEquals("$label: as the viewer", REEL_VIEWER_FRAGMENT, ((resume.first() as ReferenceInstruction).reference as TypeReference).type)
        val resumed = resume.filter { it.reference()?.startsWith("$REEL_VIEWER_FRAGMENT->${sites.resume.name}(") == true }
        assertEquals("$label: it calls the viewer's resume once", 1, resumed.size)
        assertEquals("$label: that one", "${sites.resume.definingClass}->${sites.resume.name}(${sites.resume.parameterTypes.joinToString("")})V",
            resumed.single().reference())
        assertEquals("$label: with the reason a finger lifting gives", listOf("resume"),
            resume.filter { it.opcode == Opcode.CONST_STRING }.map { ((it as ReferenceInstruction).reference as StringReference).string })
        assertEquals("$label: and says it did", Opcode.RETURN, resume.last().opcode)

        // And hands Only at the sides the viewer's own view to measure the hold against.
        val view = context.mutableClassDefBy(HOLD_SPEED_READER).methods.single { it.name == "view" }.code()
        assertEquals("$label: view is filled", Opcode.CHECK_CAST, view.first().opcode)
        assertEquals("$label: as the viewer", REEL_VIEWER_FRAGMENT, ((view.first() as ReferenceInstruction).reference as TypeReference).type)
        val getView = view.single { it.opcode == Opcode.INVOKE_VIRTUAL }.reference()
        assertEquals("$label: its getView", "$REEL_VIEWER_FRAGMENT->getView()Landroid/view/View;", getView)
        assertEquals("$label: and answers it", Opcode.RETURN_OBJECT, view.last().opcode)
        return sites
    }

    /**
     * The classes loading the hold's reason and the viewer's pause and resume marks with their string
     * pools, the story item, the classes of the Integer constants they read, and the extension's two.
     */
    private fun classes(bundle: File): List<ClassDef> {
        val holders = listOf(HOLD_PAUSE_REASON, PAUSE_MARK, RESUME_MARK)
            .flatMap { FixtureDex.classesLoading(bundle, it) }.distinctBy { it.type }
        val constants = holders.flatMap { it.methods }.flatMap { it.code() }
            .filter { it.opcode == Opcode.SGET_OBJECT }
            .mapNotNull { (it as ReferenceInstruction).reference as? FieldReference }
            .filter { it.type == "Ljava/lang/Integer;" }.map { it.definingClass }.toSet()
        val models = FixtureDex.classes(bundle, setOf(STORY_ITEM, REEL_VIEWER_FRAGMENT) + constants)
        return (FixtureDex.withStringPools(bundle, (holders + models.values).distinctBy { it.type }) +
            ExtensionDex.classDef(HOLD_SPEED) + ExtensionDex.classDef(HOLD_SPEED_READER)).distinctBy { it.type }
    }

    private fun Method.parameters(): List<String> = parameterTypes.map(Any::toString)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun FieldReference.short(): String = "$definingClass->$name"

    /** A call's first register: `this` for an instance call, the first argument for a static one. */
    private fun Instruction.firstRegister(): Int = when (this) {
        is RegisterRangeInstruction -> startRegister
        is FiveRegisterInstruction -> registerC
        else -> error("not a call: $opcode")
    }

    /** Every register an instruction names, read or written, a wide write's second half included. */
    private fun Instruction.registers(): List<Int> = buildList {
        val instruction = this@registers
        if (instruction is OneRegisterInstruction) {
            add(instruction.registerA)
            if (instruction.opcode.setsWideRegister()) add(instruction.registerA + 1)
        }
        if (instruction is TwoRegisterInstruction) add(instruction.registerB)
        if (instruction is ThreeRegisterInstruction) add(instruction.registerC)
        if (instruction is FiveRegisterInstruction) {
            addAll(listOf(instruction.registerC, instruction.registerD, instruction.registerE,
                instruction.registerF, instruction.registerG).take(instruction.registerCount))
        }
        if (instruction is RegisterRangeInstruction) addAll(instruction.startRegister until instruction.startRegister + instruction.registerCount)
    }

    /** Whether the instruction writes [register] alone, reading nothing (a move-result, a constant). */
    private fun Instruction.writesOnly(register: Int): Boolean =
        this is OneRegisterInstruction && this !is TwoRegisterInstruction && opcode.setsRegister() &&
            !opcode.setsWideRegister() && registerA == register

    /** An instruction's opcode, with a goto dexlib2 widened past an insert read as the goto it was. */
    private fun Instruction.kind(): Opcode = when (opcode) {
        Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
        else -> opcode
    }

    private fun Instruction.reference(): String? = (this as? ReferenceInstruction)?.reference?.let {
        when (it) {
            is MethodReference -> "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}"
            is FieldReference -> "${it.definingClass}->${it.name}:${it.type}"
            else -> it.toString()
        }
    }

    private companion object {
        const val SCRUBBER_MARK = "reelScrubberController"
        val RELEASE = listOf("Landroid/view/View;", "F", "F", "Z")
        val TABLES = setOf(Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH, Opcode.FILL_ARRAY_DATA)
    }
}
