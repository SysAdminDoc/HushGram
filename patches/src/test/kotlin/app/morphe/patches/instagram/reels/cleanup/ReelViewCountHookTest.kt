/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA as MEDIA
import app.morphe.patches.instagram.feed.likes.LIKES_HIDDEN_FIELD
import app.morphe.patches.instagram.misc.extension.PatchLogCapture
import app.morphe.patches.instagram.reels.lowviews.IG_PLAY_COUNT_FIELD
import app.morphe.patches.instagram.reels.lowviews.PLAY_COUNT_FIELD
import app.morphe.patches.instagram.reels.lowviews.VIEW_COUNT_FIELD
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.namedRegisters
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Format
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Show view counts on reels (#936): the comment count's builder copied into the clips UFI with the
 * extension's state, text and description, the copy asked for right after each place the UFI adds
 * the comment count, and the extension's stubs filled to read the reel's Media. On a made-up UFI for
 * the exact code, and on every declared build and its other builds for the real one. Anything that
 * doesn't fit leaves the view count out with a warning, never the rest of Clean up Reels.
 */
class ReelViewCountHookTest {
    private companion object {
        const val UFI = "Lfixture/Ufi;"
        const val MODEL = "Lfixture/Model;"
        const val STATE = "Lfixture/State;"
        const val COUNT = "Lfixture/Count;"
        const val ITEM = "Lfixture/Item;"
        const val BUILT = "Lfixture/Built;"
        const val SCOPE = "Lfixture/Scope;"
        const val COLUMN = "Lfixture/Column;"
        const val FUNCTION0 = "Lkotlin/jvm/functions/Function0;"
        const val STRING = "Ljava/lang/String;"
        const val OBJECT = "Ljava/lang/Object;"
        const val COUNT_BUILDER = "$UFI->count($SCOPE${FUNCTION0}JJ)$BUILT"
        const val ADD = "$COLUMN->add($BUILT)V"

        // The made-up builder's instructions: the state read, the description and the text builder's call.
        const val FIXTURE_STATE = 1
        const val FIXTURE_DESCRIBE = 12
        const val FIXTURE_BUILD = 15

        /** The instruction formats naming registers in four bits. */
        val FOUR_BIT_FORMATS = setOf(
            Format.Format11n, Format.Format12x, Format.Format22c, Format.Format22s, Format.Format22t, Format.Format35c, Format.Format45cc,
        )
    }

    @Test
    fun theHooksAndStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(REEL_VIEW_COUNT).methods
        listOf(
            "state($OBJECT)$OBJECT", "label($STRING)$STRING", "description($OBJECT)$STRING", "media($OBJECT)$OBJECT",
            "playCount($OBJECT)Ljava/lang/Integer;", "igPlayCount($OBJECT)Ljava/lang/Integer;",
            "viewCount($OBJECT)Ljava/lang/Integer;", "countsHidden($OBJECT)Ljava/lang/Boolean;", "countState(I)$OBJECT",
            "combinedViewCount($OBJECT)Ljava/lang/Long;", "built($OBJECT)V",
        ).forEach { wanted ->
            assertTrue(wanted, declared.any {
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags) &&
                    "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == wanted
            })
        }
    }

    /** The copy holds the stock code with its three changes, and the render adds what it builds right after the comment count. */
    @Test
    fun theViewCountIsBuiltAndAddedAfterTheCommentCount() {
        val context = PatchContexts.of(classes(adds = 2))
        val builder = context.classDefBy(UFI).methods.single { it.name == "count" }
        val stock = builder.code()
        val sites = context.findReelViewCount(builder)
        assertEquals(FIXTURE_STATE, sites.state)
        assertEquals(0, sites.model)
        assertEquals(FIXTURE_DESCRIBE, sites.describe)
        assertEquals(3, sites.counted)
        assertEquals(FIXTURE_BUILD, sites.build)
        assertEquals(4, sites.text)
        assertEquals(2, sites.adds)
        assertEquals(COUNT, sites.countType)
        assertEquals(MODEL, sites.modelType)
        assertEquals("item", sites.getter)
        assertEquals(ITEM, sites.item)
        assertEquals("media", sites.mediaField)
        assertEquals(listOf("plays", "igPlays", "views", "hidden"), listOf(sites.plays, sites.igPlays, sites.views, sites.hidden))
        assertEquals("the combined count is the last fallback (#1006)", "combined", sites.combined)

        val warnings = PatchLogCapture.warnings { context.showReelViewCount(sites) }
        assertEquals("[]", warnings.toString())
        val ufi = context.mutableClassDefBy(UFI)
        val copy = ufi.methods.single { it.name == VIEW_COUNT_BUILDER }
        assertEquals(AccessFlags.PRIVATE.value or AccessFlags.FINAL.value, copy.accessFlags)
        assertEquals(builder.parameterTypes.map(Any::toString), copy.parameterTypes.map(Any::toString))
        assertEquals(BUILT, copy.returnType)
        assertEquals(builder.implementation!!.registerCount, copy.implementation!!.registerCount)
        assertCopy("fixture", sites, stock, copy.code())
        // Its one branch still lands on the code making no count, two further on.
        assertEquals(20, ((copy.code()[4]) as BuilderOffsetInstruction).target.location.index)
        assertShapes("the stock builder is kept", stock, ufi.methods.single { it.name == "count" }.code())

        val render = ufi.methods.single { it.name == "render" }.code()
        val reference = "$UFI->$VIEW_COUNT_BUILDER($SCOPE${FUNCTION0}JJ)$BUILT"
        val calls = render.indices.filter { render[it].called() == reference }
        assertEquals(listOf(8, 20), calls)
        calls.forEach { at ->
            assertEquals(COUNT_BUILDER, render[at - 3].called())
            assertEquals(Opcode.INVOKE_DIRECT_RANGE, render[at].opcode)
            assertEquals("the comment count's arguments", render[at - 3].namedRegisters(), render[at].namedRegisters())
            assertEquals(Opcode.MOVE_RESULT_OBJECT, render[at + 1].opcode)
            assertEquals(0, (render[at + 1] as OneRegisterInstruction).registerA)
            assertEquals("the play button learns the count built (#990)", VIEW_COUNT_BUILT, render[at + 2].called())
            assertEquals(listOf(0), render[at + 2].namedRegisters())
            assertEquals(ADD, render[at + 3].called())
            assertEquals("added the same way", render[at - 1].namedRegisters(), render[at + 3].namedRegisters())
        }
        assertEquals("the comment count is still added twice", 2, render.count { it.called() == COUNT_BUILDER })

        val stubs = context.mutableClassDefBy(REEL_VIEW_COUNT).methods
        fun stub(name: String) = stubs.single { it.name == name }.code()
        assertTrue(stub("media").any { it.called() == "$MODEL->item()$ITEM" })
        assertTrue(stub("media").any { (it as? ReferenceInstruction)?.reference?.toString() == "$ITEM->media:$MEDIA" })
        assertEquals(listOf("$MEDIA->plays()Ljava/lang/Integer;"), stub("playCount").mapNotNull { it.called() })
        assertEquals(listOf("$MEDIA->igPlays()Ljava/lang/Integer;"), stub("igPlayCount").mapNotNull { it.called() })
        assertEquals(listOf("$MEDIA->views()Ljava/lang/Integer;"), stub("viewCount").mapNotNull { it.called() })
        assertEquals(listOf("$MEDIA->hidden()Ljava/lang/Boolean;"), stub("countsHidden").mapNotNull { it.called() })
        assertEquals(listOf("$MEDIA->combined()Ljava/lang/Long;"), stub("combinedViewCount").mapNotNull { it.called() })
        val made = stub("countState")
        assertEquals(COUNT, ((made.first { it.opcode == Opcode.NEW_INSTANCE } as ReferenceInstruction).reference as TypeReference).type)
        assertEquals(listOf("$COUNT-><init>(I)V"), made.mapNotNull { it.called() })
    }

    @Test
    fun aBuilderThatDoesNotFitLeavesTheViewCountOut() {
        mapOf(
            "the state isn't checked first" to classes(unchecked = true),
            "the count's int isn't kept" to classes(dropsCount = true),
            "the answer is read after the add" to classes(readsAfterAdd = true),
            "no Media on the model" to classes(noMedia = true),
            "no ig_play_count getter on Media" to classes(noIgPlays = true),
        ).forEach { (case, classes) ->
            val context = PatchContexts.of(classes)
            val builder = context.classDefBy(UFI).methods.single { it.name == "count" }
            var sites: ReelViewCountSites? = null
            val warnings = PatchLogCapture.warnings { sites = context.findReelViewCountWhereItFits(builder) }
            assertNull(case, sites)
            assertEquals(case, 1, warnings.size)
            assertTrue("$case: $warnings", warnings.single().startsWith("Show view counts on reels: ") &&
                !warnings.single().startsWith("Show view counts on reels: Show view counts on reels") &&
                warnings.single().endsWith("Clean up Reels goes in without Show view counts on reels."))
        }
    }

    /**
     * 459's arm64 build adds the comment count through an add it shares with another path's comment
     * button, which jumps onto it, and jumps past the add from elsewhere. The comment count goes in
     * through a copy of the add with the view count after it, so the jump onto the add still lands on
     * Instagram's add, handing on what that path built, and the jump past it still lands after it.
     */
    @Test
    fun aJumpOntoTheAddSkipsTheViewCount() {
        val context = PatchContexts.of(classes(sharedAdd = true))
        val builder = context.classDefBy(UFI).methods.single { it.name == "count" }
        val sites = context.findReelViewCount(builder)
        assertEquals(1, sites.adds)
        val warnings = PatchLogCapture.warnings { context.showReelViewCount(sites) }
        assertEquals("[]", warnings.toString())

        val render = context.mutableClassDefBy(UFI).methods.single { it.name == "render" }.implementation!!.instructions
        val reference = "$UFI->$VIEW_COUNT_BUILDER($SCOPE${FUNCTION0}JJ)$BUILT"
        val asked = render.indices.single { render[it].called() == reference }
        assertEquals("the comment count is added first", ADD, render[asked - 1].called())
        assertEquals(VIEW_COUNT_BUILT, render[asked + 2].called())
        val add = asked + 3
        assertEquals("Instagram's add hands on the view count", ADD, render[add].called())
        val landings = render.filterIsInstance<BuilderOffsetInstruction>().map { it.target.location.index }
        assertEquals("the other path's goto lands on Instagram's add", add, landings.single { it in asked - 1..add })
        assertTrue("the jump past the add lands right after it: $landings", add + 1 in landings)
    }

    /** Media without the combined count keeps the other three, and its stub answers null as built (#1006). */
    @Test
    fun mediaWithoutTheCombinedCountKeepsTheOthers() {
        val context = PatchContexts.of(classes(combined = false))
        val builder = context.classDefBy(UFI).methods.single { it.name == "count" }
        val sites = context.findReelViewCount(builder)
        assertNull(sites.combined)
        assertEquals("plays", sites.plays)
        val warnings = PatchLogCapture.warnings { context.showReelViewCount(sites) }
        assertEquals("[]", warnings.toString())
        val stub = context.mutableClassDefBy(REEL_VIEW_COUNT).methods.single { it.name == "combinedViewCount" }.code()
        assertTrue(stub.none { it.called() != null })
    }

    /** A render that changed between the look and the change keeps its own, and nothing is added. */
    @Test
    fun aRenderChangedSinceTheLookLeavesTheViewCountOut() {
        val context = PatchContexts.of(classes(adds = 1))
        val builder = context.classDefBy(UFI).methods.single { it.name == "count" }
        val sites = context.findReelViewCount(builder)
        val render = context.mutableClassDefBy(UFI).methods.single { it.name == "render" }
        render.addInstructions(0, addBlock())
        val before = render.code().size

        val warnings = PatchLogCapture.warnings { context.showReelViewCount(sites) }
        assertEquals(warnings.toString(), 1, warnings.size)
        assertTrue(warnings.single(), warnings.single().contains("added 2 times now, not 1"))
        assertTrue(context.mutableClassDefBy(UFI).methods.none { it.name == VIEW_COUNT_BUILDER })
        assertEquals(before, render.code().size)
    }

    /**
     * On each declared build: the comment count's builder copied with its three changes, the copy
     * asked for after every add of the comment count with the same registers, and the stubs filled.
     */
    @Test
    fun eachDeclaredBuildShowsTheViewCount() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                showsTheViewCount(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildShowsTheViewCount() {
        val builds = Fixtures.otherBuilds()
        for (apk in builds) showsTheViewCount(apk, apk.parentFile.name)
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, builds.size)
    }

    private fun showsTheViewCount(bundle: File, label: String) {
        val MEDIA = FixtureDex.models(bundle).media
        val sliced = FixtureDex.classesLoading(bundle, UFI_COUNT)
        val slicedTypes = sliced.associateBy { it.type }
        // The comment count's builder, as the contracts find it: the one instance method taking the
        // scope, the tap action and two colors that loads the count's text name.
        val builders = sliced.flatMap { it.methods }.filter { method ->
            val parameters = method.parameterTypes.map(Any::toString)
            !AccessFlags.STATIC.isSet(method.accessFlags) && parameters.size == 4 && parameters[0].startsWith("L") &&
                parameters.drop(1) == listOf(FUNCTION0, "J", "J") && method.returnType.startsWith("L") &&
                FixtureDex.loads(method, UFI_COUNT, slicedTypes)
        }
        assertEquals("$label: ${builders.map { "${it.definingClass}->${it.name}" }}", 1, builders.size)
        val builder = builders.single()
        val ufi = slicedTypes.getValue(builder.definingClass)
        // And what the patch reads off it: the UFI's fields' classes, the count's class, Media, then the model's getters' answers.
        val first = ufi.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type.startsWith("L") }.map { it.type }.toSet() +
            builder.code().filter { it.opcode == Opcode.INSTANCE_OF }.map { ((it as ReferenceInstruction).reference as TypeReference).type } +
            MEDIA
        val loaded = FixtureDex.classes(bundle, first - slicedTypes.keys)
        val answers = loaded.values.filter { AccessFlags.INTERFACE.isSet(it.accessFlags) }.flatMap { it.methods }
            .map { it.returnType }.filter { it.startsWith("L") }.toSet()
        val more = FixtureDex.classes(bundle, answers - slicedTypes.keys - loaded.keys)
        val classes = FixtureDex.withStringPools(
            bundle, sliced + loaded.values + more.values + ImmutableClassDef.of(ExtensionDex.classDef(REEL_VIEW_COUNT)),
        ).distinctBy { it.type }
        val context = PatchContexts.of(classes)

        val stock = builder.code()
        val sites = context.findReelViewCount(builder)
        assertTrue("$label: the comment count is added ${sites.adds} times", sites.adds >= 1)
        // The description the copy drops is the one the contracts tell the stock builder by.
        val described = stock[sites.describe].calledReference()!!
        assertTrue(label, stock[sites.describe].opcode == Opcode.INVOKE_STATIC || stock[sites.describe].opcode == Opcode.INVOKE_STATIC_RANGE)
        assertEquals(label, listOf(OBJECT, "I"), described.parameterTypes.drop(1).map(Any::toString))
        assertEquals(label, 3, described.parameterTypes.size)
        assertEquals(label, STRING, described.returnType)
        val stockAdds = viewCountAdds(context.classDefBy(ufi.type), builder)

        val warnings = PatchLogCapture.warnings { context.showReelViewCount(sites) }
        assertEquals(label, "[]", warnings.toString())
        val patched = context.mutableClassDefBy(ufi.type)
        val copy = patched.methods.single { it.name == VIEW_COUNT_BUILDER }
        assertEquals(label, builder.parameterTypes.map(Any::toString), copy.parameterTypes.map(Any::toString))
        assertEquals(label, builder.implementation!!.registerCount, copy.implementation!!.registerCount)
        assertCopy(label, sites, stock, copy.code())
        assertShapes("$label: the stock builder is kept", stock, patched.methods.single { it.name == builder.name &&
            it.parameterTypes.map(Any::toString) == builder.parameterTypes.map(Any::toString) }.code())

        val reference = "${ufi.type}->$VIEW_COUNT_BUILDER(${builder.parameterTypes.joinToString("")})${builder.returnType}"
        val stockReference = "${ufi.type}->${builder.name}(${builder.parameterTypes.joinToString("")})${builder.returnType}"
        val asked = patched.methods.flatMap { method -> method.code().let { code -> code.indices.filter { code[it].called() == reference }.map { code to it } } }
        assertEquals(label, stockAdds.size, asked.size)
        asked.forEach { (code, at) ->
            // Whatever jumped onto the add (459's arm64 shares it with the comment button) lands on Instagram's, past the view count.
            val landings = code.filterIsInstance<BuilderOffsetInstruction>().map { it.target.location.index }.toSet()
            assertTrue("$label: something lands on the view count at $at", (at - 1..at + 2).none { it in landings })
            assertEquals(label, stockReference, code[at - 3].called())
            assertEquals(label, kind(code[at - 3]), kind(code[at]))
            assertEquals("$label: the comment count's arguments", code[at - 3].namedRegisters(), code[at].namedRegisters())
            assertEquals(label, Opcode.MOVE_RESULT_OBJECT, code[at + 1].opcode)
            assertEquals(label, (code[at - 2] as OneRegisterInstruction).registerA, (code[at + 1] as OneRegisterInstruction).registerA)
            assertEquals("$label: the play button learns the count built (#990)", VIEW_COUNT_BUILT, code[at + 2].called())
            assertEquals(label, listOf((code[at + 1] as OneRegisterInstruction).registerA), code[at + 2].namedRegisters())
            assertEquals(label, code[at - 1].called(), code[at + 3].called())
            assertEquals("$label: added the same way", code[at - 1].namedRegisters(), code[at + 3].namedRegisters())
            assertTrue("$label: a 4-bit form names no register past v15", code.subList(at, at + 4).none { it.overflows() })
        }

        val stubs = context.mutableClassDefBy(REEL_VIEW_COUNT).methods
        fun stub(name: String) = stubs.single { it.name == name }.code()
        assertTrue(label, stub("media").any { it.called() == "${sites.modelType}->${sites.getter}()${sites.item}" })
        assertTrue(label, stub("media").any { (it as? ReferenceInstruction)?.reference?.toString() == "${sites.item}->${sites.mediaField}:$MEDIA" })
        assertEquals(label, listOf("$MEDIA->${sites.plays}()Ljava/lang/Integer;"), stub("playCount").mapNotNull { it.called() })
        assertEquals(label, listOf("$MEDIA->${sites.igPlays}()Ljava/lang/Integer;"), stub("igPlayCount").mapNotNull { it.called() })
        assertEquals(label, listOf("$MEDIA->${sites.views}()Ljava/lang/Integer;"), stub("viewCount").mapNotNull { it.called() })
        assertEquals(label, listOf("$MEDIA->${sites.hidden}()Ljava/lang/Boolean;"), stub("countsHidden").mapNotNull { it.called() })
        assertEquals(label, listOf("${sites.countType}-><init>(I)V"), stub("countState").mapNotNull { it.called() })
        // Every build carries Media's combined count, the one most Reels tab reels have (#1006).
        assertNotNull(label, sites.combined)
        assertEquals(label, listOf("$MEDIA->${sites.combined}()Ljava/lang/Long;"), stub("combinedViewCount").mapNotNull { it.called() })
    }

    /** The copy is the stock code with the state and the description replaced and the label put in front of the text builder. */
    private fun assertCopy(label: String, sites: ReelViewCountSites, stock: List<Instruction>, copy: List<Instruction>) {
        assertEquals(label, stock.size + 2, copy.size)
        fun assertCall(at: Int, reference: String, register: Int) {
            assertEquals("$label: $at", Opcode.INVOKE_STATIC_RANGE, copy[at].opcode)
            assertEquals("$label: $at", reference, copy[at].called())
            assertEquals("$label: $at", listOf(register), copy[at].namedRegisters())
        }
        assertCall(sites.state, VIEW_COUNT_STATE, sites.model)
        assertCall(sites.describe, VIEW_COUNT_DESCRIPTION, sites.counted)
        assertCall(sites.build, VIEW_COUNT_LABEL, sites.text)
        assertEquals(label, Opcode.MOVE_RESULT_OBJECT, copy[sites.build + 1].opcode)
        assertEquals(label, sites.text, (copy[sites.build + 1] as OneRegisterInstruction).registerA)
        assertEquals("$label: the text builder right after", stock[sites.build].called(), copy[sites.build + 2].called())
        val rest = copy.filterIndexed { at, _ -> at != sites.build && at != sites.build + 1 }
        assertShapes("$label: the rest is the stock", stock.filterIndexed { at, _ -> at != sites.state && at != sites.describe },
            rest.filterIndexed { at, _ -> at != sites.state && at != sites.describe })
    }

    private fun assertShapes(what: String, expected: List<Instruction>, actual: List<Instruction>) {
        fun shapes(code: List<Instruction>) = code.filter { it.opcode != Opcode.NOP }
            .map { Triple(kind(it), (it as? ReferenceInstruction)?.reference?.toString(), it.namedRegisters()) }
        assertEquals(what, shapes(expected), shapes(actual))
    }

    /** An opcode with the goto widths read as one, since an insert can widen a goto. */
    private fun kind(instruction: Instruction) = when (instruction.opcode) {
        Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
        else -> instruction.opcode
    }

    private fun Instruction.calledReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.called(): String? = calledReference()?.toString()

    /** Whether a 4-bit register form names a register it can't hold. */
    private fun Instruction.overflows(): Boolean =
        opcode.format in FOUR_BIT_FORMATS && namedRegisters().any { it > 15 }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    /** The made-up render's call of the comment count's builder and its add, as a block, the add under [label] when there's one. */
    private fun addBlock(label: String? = null) = """
        move-object v3, p0
        const/4 v4, 0x0
        const/4 v5, 0x0
        const-wide/16 v6, 0x0
        const-wide/16 v8, 0x0
        invoke-direct/range { v3 .. v9 }, $COUNT_BUILDER
        move-result-object v0
    """.trimIndent() + (if (label != null) "\n:$label" else "") + "\ninvoke-virtual { p1, v0 }, $ADD"

    /**
     * A made-up clips UFI: the model it reads the comment count's state off, the count's class, the
     * reel item holding Media, Media's count getters, the extension, and a render adding the comment
     * count [adds] times. With [sharedAdd] the render adds it once, through an add another path jumps
     * onto with something else to add, and jumps past that add too, as 459's arm64 build does. The other
     * flags make it not fit in one way each.
     */
    private fun classes(
        adds: Int = 1,
        unchecked: Boolean = false,
        dropsCount: Boolean = false,
        sharedAdd: Boolean = false,
        readsAfterAdd: Boolean = false,
        noMedia: Boolean = false,
        combined: Boolean = true,
        noIgPlays: Boolean = false,
    ): List<ClassDef> {
        val check = if (unchecked) "invoke-static { v1 }, Ljava/util/Objects;->requireNonNull($OBJECT)$OBJECT\n" else ""
        val builder = method(UFI, "count", listOf(SCOPE, FUNCTION0, "J", "J"), BUILT, 14, """
            iget-object v0, p0, $UFI->model:$MODEL
            invoke-interface { v0 }, $MODEL->count()$STATE
            move-result-object v1
            ${check}instance-of v2, v1, $COUNT
            if-eqz v2, :none
            check-cast v1, $COUNT
            iget v2, v1, $COUNT->n:I
            invoke-static { v2 }, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
            move-result-object v3
            invoke-static { v3 }, $STRING->valueOf($OBJECT)$STRING
            move-result-object v4
            const/4 v2, 0x0
            invoke-static { v0, v3, v2 }, Lfixture/Words;->say($MODEL${OBJECT}I)$STRING
            move-result-object v5
            const-string v6, "$UFI_COUNT"
            invoke-direct { p0, v4, v5, v6 }, $UFI->text($STRING$STRING$STRING)$BUILT
            move-result-object v0
            return-object v0
            :none
            const/4 v0, 0x0
            return-object v0
        """, flags = AccessFlags.PRIVATE.value or AccessFlags.FINAL.value)
        val text = method(UFI, "text", listOf(STRING, STRING, STRING), BUILT, 5, """
            const/4 v0, 0x0
            return-object v0
        """, flags = AccessFlags.PRIVATE.value or AccessFlags.FINAL.value)
        val after = if (readsAfterAdd) "invoke-virtual { p1, v0 }, $ADD\n" else "const/4 v1, 0x1\n"
        val body = if (sharedAdd) {
            "if-eqz p1, :other\n" + addBlock("add") + "\n:after\n" + after + "return-void\n" +
                ":other\nconst/4 v0, 0x0\nif-eqz v0, :after\ngoto :add"
        } else {
            (1..adds).joinToString("\n") { addBlock() } + "\n:after\n" + after + "return-void"
        }
        val render = method(UFI, "render", listOf(COLUMN), "V", 12, body,
            flags = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value)
        val ufi = ImmutableClassDef(
            UFI, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, OBJECT, null, null, null,
            listOf(ImmutableField(UFI, "model", MODEL, AccessFlags.PRIVATE.value or AccessFlags.FINAL.value, null, null, null)),
            listOf(builder, text, render),
        )
        val abstract = AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value
        val model = ImmutableClassDef(
            MODEL, AccessFlags.PUBLIC.value or AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value, OBJECT, null, null, null, null,
            listOf(
                ImmutableMethod(MODEL, "count", null, STATE, abstract, null, null, null),
                ImmutableMethod(MODEL, "item", null, ITEM, abstract, null, null, null),
            ),
        )
        val state = ImmutableClassDef(STATE, AccessFlags.PUBLIC.value or AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value,
            OBJECT, null, null, null, null, null)
        val kept = if (dropsCount) "const/4 v0, 0x0\niput v0, p0, $COUNT->n:I" else "iput p1, p0, $COUNT->n:I"
        val count = ImmutableClassDef(
            COUNT, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, OBJECT, listOf(STATE), null, null,
            listOf(ImmutableField(COUNT, "n", "I", AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null)),
            listOf(method(COUNT, "<init>", listOf("I"), "V", 3, """
                invoke-direct { p0 }, $OBJECT-><init>()V
                $kept
                return-void
            """, flags = AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value)),
        )
        val item = ImmutableClassDef(
            ITEM, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, OBJECT, null, null, null,
            listOf(ImmutableField(ITEM, "media", if (noMedia) OBJECT else MEDIA, AccessFlags.PUBLIC.value, null, null, null)),
            null,
        )
        fun getter(name: String, field: String, returns: String) = method(MEDIA, name, emptyList(), returns, 2, """
            const v0, ${field.hashCode()}
            const/4 v0, 0x0
            return-object v0
        """, flags = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value)
        val media = ImmutableClassDef(
            MEDIA, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, OBJECT, null, null, null, null,
            listOfNotNull(
                getter("plays", PLAY_COUNT_FIELD, "Ljava/lang/Integer;"),
                getter("igPlays", IG_PLAY_COUNT_FIELD, "Ljava/lang/Integer;").takeUnless { noIgPlays },
                getter("views", VIEW_COUNT_FIELD, "Ljava/lang/Integer;"), getter("hidden", LIKES_HIDDEN_FIELD, "Ljava/lang/Boolean;"),
            ) + if (combined) listOf(getter("combined", COMBINED_VIEW_COUNT_FIELD, "Ljava/lang/Long;")) else emptyList(),
        )
        return listOf(ufi, model, state, count, item, media, ImmutableClassDef.of(ExtensionDex.classDef(REEL_VIEW_COUNT)))
    }

    private fun method(type: String, name: String, parameters: List<String>, returns: String, registers: Int, body: String, flags: Int): Method =
        ImmutableMethod.of(
            MutableMethod(
                ImmutableMethod(
                    type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                    ImmutableMethodImplementation(registers, emptyList(), null, null),
                ),
            ).apply { addInstructionsWithLabels(0, body.trimIndent().lines().joinToString("\n") { it.trim() }) },
        )
}
