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
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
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
        assertTrue("$reader", "video(Ljava/lang/Object;)Z" in reader)
        assertTrue("$reader", "view(Ljava/lang/Object;)Landroid/view/View;" in reader)
    }

    /**
     * On 457.0.0.55.73 the hold handler is 067p.Fsx, pausing the viewer for long_pressed and reading the
     * story's media type (ReelItem.A1I) against 0007.A0u, and its finger-up is 067p.Ge9.
     */
    @Test
    fun theDeclaredBuildFindsTheHoldAndTheFingerUp() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                val sites = builds(bundle, bundle.name)
                if (version == "457.0.0.55.73") {
                    assertEquals(
                        "${bundle.name}: the delegate, the hold, the finger-up, the type and the video type",
                        listOf("LX/067p;", "Fsx", "Ge9", "$STORY_ITEM->A1I", "LX/0007;->A0u"),
                        listOf(sites.pressClass, sites.press, sites.release, sites.typeField.short(), sites.videoType.short()),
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

        // Before the pause: the story, then the viewer's ask, its answer, and a yes past the pause.
        val story = code.indexOfFirst { it.reference() == HOLD_SPEED_STORY }
        assertEquals("$label: the ask follows", HOLD_SPEED_SPEEDS, code[story + 1].reference())
        assertEquals("$label: its answer", Opcode.MOVE_RESULT, code[story + 2].opcode)
        val answer = (code[story + 2] as OneRegisterInstruction).registerA
        assertEquals("$label: a yes branches", Opcode.IF_NEZ, code[story + 3].opcode)
        assertEquals("$label: on the answer", answer, (code[story + 3] as OneRegisterInstruction).registerA)
        val pause = code[story + 4]
        assertEquals("$label: the pause comes next", Opcode.INVOKE_VIRTUAL, pause.opcode)
        val paused = (pause as ReferenceInstruction).reference as MethodReference
        assertEquals("$label: the viewer's", REEL_VIEWER_FRAGMENT, paused.definingClass)
        assertEquals("$label: the ask gets the viewer the pause is called on",
            (pause as FiveRegisterInstruction).registerC, (code[story + 1] as RegisterRangeInstruction).startRegister)
        assertEquals("$label: a yes lands right after the pause",
            story + 5, (code[story + 3] as BuilderOffsetInstruction).target.location.index)
        assertTrue("$label: the answer's register isn't the viewer or the reason", answer != pause.registerC && answer != pause.registerD)

        // The media type: handed to the extension as soon as it's read, then compared as before.
        val scrub = code.indexOfFirst { it.reference() == HOLD_SPEED_SCRUBBER }
        assertTrue("$label: the type is read after the pause", scrub > story + 4)
        val read = code[scrub - 1]
        assertEquals("$label: right after the story's type read", Opcode.IGET_OBJECT, read.opcode)
        assertEquals("$label: of the type field", sites.typeField.short(), ((read as ReferenceInstruction).reference as FieldReference).short())
        val type = (read as TwoRegisterInstruction).registerA
        assertEquals("$label: the story handed over is the one whose type is read",
            read.registerB, (code[story] as RegisterRangeInstruction).startRegister)
        val handed = code[scrub] as RegisterRangeInstruction
        assertEquals("$label: the type goes in", type, handed.startRegister)
        assertEquals("$label: alone", 1, handed.registerCount)
        assertEquals("$label: and comes back", Opcode.MOVE_RESULT_OBJECT, code[scrub + 1].opcode)
        assertEquals("$label: to its register", type, (code[scrub + 1] as OneRegisterInstruction).registerA)
        assertEquals("$label: as an Integer", Opcode.CHECK_CAST, code[scrub + 2].opcode)
        assertEquals("$label: cast in place", type, (code[scrub + 2] as OneRegisterInstruction).registerA)
        assertEquals("$label: Integer", "Ljava/lang/Integer;", ((code[scrub + 2] as ReferenceInstruction).reference as TypeReference).type)
        assertEquals("$label: then the video type", Opcode.SGET_OBJECT, code[scrub + 3].opcode)
        assertEquals("$label: and the compare", Opcode.IF_NE, code[scrub + 4].opcode)

        // Everything else is Instagram's, in its order, and every branch lands where it did.
        val injected = setOf(0, story, story + 1, story + 2, story + 3, scrub, scrub + 1, scrub + 2)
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

        // The reader tells a video story by the same type and value.
        val video = context.mutableClassDefBy(HOLD_SPEED_READER).methods.single { it.name == "video" }.code()
        assertEquals("$label: video is filled", Opcode.INSTANCE_OF, video.first().opcode)
        assertEquals("$label: it reads the type", listOf(sites.typeField.short()),
            video.filter { it.opcode == Opcode.IGET_OBJECT }.map { ((it as ReferenceInstruction).reference as FieldReference).short() })
        assertEquals("$label: against the video type", listOf(sites.videoType.short()),
            video.filter { it.opcode == Opcode.SGET_OBJECT }.map { ((it as ReferenceInstruction).reference as FieldReference).short() })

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
