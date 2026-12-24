/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.tray

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.reachingWrites
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The midcard half of Hide Suggested for you between stories (#154): each midcard build asks the extension. */
class StoryMidcardsHookTest {
    private val session = "Lcom/instagram/common/session/UserSession;"
    private val integer = "Ljava/lang/Integer;"
    private val list = "Ljava/util/List;"
    /** The midcard reel constructor after its first object: 454 added a String after the type. */
    private val reelTakes = setOf(listOf(integer, list, list), listOf(integer, "Ljava/lang/String;", list, list))
    private val names = "Lfixture/MidcardNames;"
    private val reel = "Lfixture/Reel;"
    private val types = "Lfixture/MidcardTypes;"
    private val static = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value
    private val reelInit = "$reel-><init>(Lfixture/Owner;$integer$list$list)V"
    private val mapperRef = "$names->A00($integer)Ljava/lang/String;"
    private val helperRef = "Lfixture/MidcardHelper;->A1I($session$integer${list}I)V"
    private val viewerSetup = "Lfixture/ViewerSetup;"
    private val instantsHolder = "Lfixture/InstantsCard;"
    private val hasNext = "Ljava/util/Iterator;->hasNext()Z"
    private val branches = setOf(
        Opcode.IF_EQ, Opcode.IF_NE, Opcode.IF_LT, Opcode.IF_GE, Opcode.IF_GT, Opcode.IF_LE,
        Opcode.IF_EQZ, Opcode.IF_NEZ, Opcode.IF_LTZ, Opcode.IF_GEZ, Opcode.IF_GTZ, Opcode.IF_LEZ,
    )
    private val returns = setOf(Opcode.RETURN, Opcode.RETURN_WIDE, Opcode.RETURN_OBJECT, Opcode.RETURN_VOID)

    /** The hook the patch writes is in the StoriesTray the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(STORY_MIDCARD.substringBefore("->")).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$STORY_MIDCARD is not in the extension: $declared", STORY_MIDCARD.substringAfter("->") in declared)
    }

    /**
     * Each adder asks right after each build, with the type the reel took, and answers false or null
     * on a yes. An adder handing the type to a helper that builds and adds the reel, as the x86
     * 453.0.0.57.79 build does for two midcards, asks right before that call instead. The helper
     * itself, and the code rebuilding reels from their ids, which takes no list, stay as they were.
     */
    @Test
    fun eachAdderAsksRightAfterItsBuild() {
        val classes = classes()
        val context = PatchContexts.of(classes)
        val midcards = context.findStoryMidcards()
        assertEquals(mapperRef, midcards.mapper.toString())
        assertEquals(reelInit, midcards.reel.toString())
        assertEquals(listOf(helperRef), midcards.helpers.map { it.toString() })
        assertEquals(
            listOf(
                "Lfixture/SuggestedUsersAdder;->A03", "Lfixture/SuggestedUsersAsync;->A01", "Lfixture/Trending;->A00",
                "Lfixture/TrendingRange;->A00", "Lfixture/TwoCards;->A00",
            ),
            midcards.adders.map { "${it.type}->${it.name}" }.sorted(),
        )

        context.hideStoryMidcards(midcards)

        assertHooked("sync", context.mutableClassDefBy("Lfixture/SuggestedUsersAdder;").methods.single(), Opcode.RETURN, builds = 1)
        assertHooked("async", context.mutableClassDefBy("Lfixture/SuggestedUsersAsync;").methods.single(), Opcode.RETURN_OBJECT, builds = 1)
        assertHooked("two builds", context.mutableClassDefBy("Lfixture/TwoCards;").methods.single(), Opcode.RETURN, builds = 2)
        assertHooked("helper call", context.mutableClassDefBy("Lfixture/Trending;").methods.single(), Opcode.RETURN, builds = 0, helpers = listOf(helperRef), calls = 1)
        assertHooked("helper range call", context.mutableClassDefBy("Lfixture/TrendingRange;").methods.single(), Opcode.RETURN_OBJECT, builds = 0, helpers = listOf(helperRef), calls = 1)
        for (type in listOf("Lfixture/Rebuild;", "Lfixture/MidcardHelper;")) {
            val after = context.mutableClassDefBy(type).methods.single()
            assertEquals("$type changed", classes.single { it.type == type }.methods.single().code().map { it.opcode }, after.code().map { it.opcode })
        }
    }

    /**
     * The armeabi-v7a 454 build's helper copies its Integer to another register before building the
     * reel, and that's still the helper: both its callers ask before the call and it stays as it was.
     * A copy the helper could skip past or overwrite isn't the type every time, so it's no helper.
     */
    @Test
    fun aHelperBuildingWithACopyOfItsTypeIsStillTheHelper() {
        val classes = classes(helperCopy = "")
        val context = PatchContexts.of(classes)
        val midcards = context.findStoryMidcards()
        assertEquals(listOf(helperRef), midcards.helpers.map { it.toString() })
        assertTrue(midcards.adders.map { "${it.type}->${it.name}" }.containsAll(listOf("Lfixture/Trending;->A00", "Lfixture/TrendingRange;->A00")))
        context.hideStoryMidcards(midcards)
        assertHooked("helper call", context.mutableClassDefBy("Lfixture/Trending;").methods.single(), Opcode.RETURN, builds = 0, helpers = listOf(helperRef), calls = 1)
        val helper = classes.single { it.type == "Lfixture/MidcardHelper;" }.methods.single().code().map { it.opcode }
        assertEquals(helper, context.mutableClassDefBy("Lfixture/MidcardHelper;").methods.single().code().map { it.opcode })

        // Skipped past, overwritten, copied from elsewhere, its Integer overwritten, and a loop back to the
        // build after the copy is overwritten.
        val cases = listOf(
            "if-eqz p3, :build\nmove-object v2, v1\n:build\n" to "", "const/4 v2, 0x0\n" to "", "move-object v2, p0\n" to "",
            "move-object p1, v0\n" to "", ":again\n" to "const/4 v2, 0x0\nif-nez p3, :again\n",
        )
        for ((after, tail) in cases) {
            val found = PatchContexts.of(classes(helperCopy = after, helperTail = tail)).findStoryMidcards()
            assertTrue("$after$tail: ${found.helpers}", found.helpers.isEmpty())
            assertTrue("$after$tail: ${found.adders.map { it.type }}", found.adders.none { it.type.startsWith("Lfixture/Trending") })
        }
    }

    /** Before a helper call the type is the call's Integer operand, and the borrowed local is one the call doesn't read. */
    @Test
    fun theHelperCallsTypeIsItsIntegerOperand() {
        val context = PatchContexts.of(classes())
        context.hideStoryMidcards(context.findStoryMidcards())
        val code = context.mutableClassDefBy("Lfixture/Trending;").methods.single().code()
        val call = code.indexOfFirst { it.referenceText() == helperRef }
        // The fixture's call is {p0, v0, p1, p2} with v0 the type; v1 holds the true it answers and v2 is unused.
        assertEquals(0, (code[call - 7] as RegisterRangeInstruction).startRegister)
        assertEquals(2, (code[call - 6] as OneRegisterInstruction).registerA)
    }

    /** The register the hook borrows is one nothing reads afterwards, never the reel or the list. */
    @Test
    fun theBorrowedRegisterIsFree() {
        val context = PatchContexts.of(classes())
        context.hideStoryMidcards(context.findStoryMidcards())
        val code = context.mutableClassDefBy("Lfixture/SuggestedUsersAdder;").methods.single().code()
        val build = code.indexOfFirst { it.referenceText() == reelInit }
        val borrowed = (code[build + 2] as OneRegisterInstruction).registerA
        val built = (code[build] as FiveRegisterInstruction).registerC
        assertFalse("borrowed the reel's register", borrowed == built)
        // The fixture's v0 holds the type and nothing reads it again, so it's the one borrowed.
        assertEquals(0, borrowed)
    }

    /**
     * 458.0.0.58.163 builds the Suggested for you page and the Instants card right in the story
     * viewer's reel setup, which answers nothing. Each of those builds asks right after it, and a yes
     * goes where Instagram goes on without the card: the loop's next suggestion for the page, and
     * where the branch before the Instants card goes when there are too few. The adders stay adders.
     */
    @Test
    fun aMidcardBuiltInlineGoesAroundTheCard() {
        val context = PatchContexts.of(classes(inline = true))
        val midcards = context.findStoryMidcards()
        assertEquals(listOf("$viewerSetup->A1A"), midcards.inline.map { "${it.type}->${it.name}" })
        assertEquals(5, midcards.adders.size)
        context.hideStoryMidcards(midcards)

        val method = context.mutableClassDefBy(viewerSetup).methods.single()
        assertEquals(2, assertGoesAround("inline", method))
        val code = method.implementation!!.instructions
        val builds = code.indices.filter { code[it].referenceText() == reelInit }
        val landings = builds.map { code[(code[it + 5] as BuilderOffsetInstruction).target.location.index].referenceText() }
        assertEquals(listOf(hasNext, "Lfixture/Viewer;->next(Ljava/util/List;I)V"), landings)
        // The fixture's v0 holds the type, and neither the add nor the way around reads it again.
        assertEquals(listOf(0, 0), builds.map { (code[it + 2] as OneRegisterInstruction).registerA })
    }

    /**
     * 460 loads the Instants card's type over a constant the reel setup reads on from where the card is
     * skipped (`ReelViewerFragment.A1R` on 386614099). A yes puts that constant back before going there.
     */
    @Test
    fun aConstantTheCardWritesOverIsPutBack() {
        val context = PatchContexts.of(classes(
            inline = true, inlineBeforeBuild = "sget-object v3, $types->A1P:$integer",
            inlineAround = "invoke-static {v5, v3}, Lfixture/Viewer;->next(Ljava/util/List;I)V",
        ))
        context.hideStoryMidcards(context.findStoryMidcards())

        val method = context.mutableClassDefBy(viewerSetup).methods.single()
        assertEquals(2, assertGoesAround("inline", method))
        val code = method.implementation!!.instructions
        val build = code.indices.last { code[it].referenceText() == reelInit }
        assertEquals("the constant", 3 to 3, (code[build + 6] as OneRegisterInstruction).registerA to (code[build + 6] as NarrowLiteralInstruction).narrowLiteral)
    }

    /**
     * 459's armeabi-v7a build moves the Instants card into a static of its own answering an int
     * (`ReelViewerFragment.A03`), whose branches jump to the card when it's wanted and fall through to
     * a return when it isn't. Its build asks too, and a yes goes to that return.
     */
    @Test
    fun aCardBuiltInAStaticOfItsOwnGoesToItsOtherReturn() {
        val context = PatchContexts.of(classes(instantsCard = true))
        val midcards = context.findStoryMidcards()
        assertEquals(listOf("$instantsHolder->A03"), midcards.inline.map { "${it.type}->${it.name}" })
        context.hideStoryMidcards(midcards)

        val method = context.mutableClassDefBy(instantsHolder).methods.single()
        assertEquals(1, assertGoesAround("instants", method))
        val code = method.implementation!!.instructions
        val build = code.indexOfFirst { it.referenceText() == reelInit }
        val around = (code[build + 5] as BuilderOffsetInstruction).target.location.index
        assertEquals("the return without the card", Opcode.RETURN, code[around].opcode)
        assertEquals("what it answers without the card", 1, (code[around] as OneRegisterInstruction).registerA)
        // The borrowed register is none the add, its return or the way around reads.
        val borrowed = (code[build + 2] as OneRegisterInstruction).registerA
        assertTrue("v$borrowed", borrowed != 1 && borrowed != 2 && borrowed != 4)
        assertEquals("the card is still added after a no", "Ljava/util/ArrayList;->add(ILjava/lang/Object;)V", code[build + 6].referenceText())
    }

    /** 453 has a second namer holding the midcard's name; the one the reel constructor asks is taken. */
    @Test
    fun theNamerTheReelAsksIsTaken() {
        val found = PatchContexts.of(classes(twoMappers = true)).findStoryMidcards()
        assertEquals("$names->A00", "${found.mapper.definingClass}->${found.mapper.name}")
    }

    /** A build the patch can't read fails at patch time, saying what it found, before anything is written. */
    @Test
    fun aBuildThePatchCantReadFailsBeforeAnythingChanges() {
        val cases = listOf(
            classes(name = "story_interstitial_something_else") to "expected a static (Integer)String holding \"$SUGGESTED_USERS_MIDCARD\", found none",
            classes(reelNames = false) to "holding \"$SUGGESTED_USERS_MIDCARD\" with one reel constructor (Object, Integer, [String,] List, List) asking it, found 0",
            classes(adders = false) to "nothing taking a list builds a midcard with $reel-><init>",
            classes(repository = "Lfixture/SomeOtherRepository;") to "none of the 5 midcard adder(s) asks $SUGGESTED_USERS_REPOSITORY",
            // A check put in front of a call something jumps to would be skipped on that path.
            classes(helperJump = true) to "Lfixture/Trending;->A00 jumps straight to its midcard helper call",
            // A card built inline with no loop to go on with and no branch around it, and one whose way
            // around reads a register written after the branch.
            classes(inline = true, inlineGuard = "") to "$viewerSetup->A1A adds the midcard it builds at",
            classes(inline = true, inlineBeforeBuild = "const/4 v7, 0x0") to "$viewerSetup->A1A adds the midcard it builds at",
            // A card in a static of its own whose return before it reads a register the card's code
            // writes, and one with no return before it, where the code runs on into the card.
            classes(instantsCard = true, instantsBeforeBuild = "const/4 v1, 0x0") to "$instantsHolder->A03 adds the midcard it builds at",
            classes(instantsCard = true, instantsExit = "invoke-static {}, Lfixture/Viewer;->none()V") to "$instantsHolder->A03 adds the midcard it builds at",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(expected, PatchException::class.java) { context.hideStoryMidcards(context.findStoryMidcards()) }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            val written = classes.map { it.type }.distinct().flatMap { type -> context.mutableClassDefBy(type).methods }
                .filter { method -> method.code().any { it.referenceText() == STORY_MIDCARD } }
            assertTrue("$expected: something was written to $written", written.isEmpty())
        }
    }

    /**
     * In each declared build the type namer, the reel constructor and the adders are found, one adder
     * asks the suggested users repository, and every build in every adder asks the extension.
     */
    @Test
    fun eachDeclaredBuildAsksAfterEachMidcardBuild() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        // The declared build and the other builds of the version, each compiled on its own.
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every 452 build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        val hooksByBuild = linkedMapOf<String, Int>()
        for (bundle in bundles) {
            val holders = linkedMapOf<String, ClassDef>()
            val namers = HashSet<String>()
            // 457 asks a string pool for the name (LX/078q;->A00 on 386314341), so the classes asking
            // the pool and the pool come along. A namer has a static (Integer)String; the pool takes an int.
            for (classDef in FixtureDex.classesLoading(bundle, SUGGESTED_USERS_MIDCARD)) {
                holders[classDef.type] = classDef
                val names = classDef.methods.any { m ->
                    AccessFlags.STATIC.isSet(m.accessFlags) && m.returnType == "Ljava/lang/String;" &&
                        m.parameterTypes.map(CharSequence::toString) == listOf(integer)
                }
                if (names) namers += classDef.type
            }
            val reels = HashSet<String>()
            FixtureDex.forEach(bundle) { dex ->
                for (classDef in dex.classes) {
                    val builds = classDef.methods.any { m ->
                        m.name == "<init>" && m.parameterTypes.drop(1).map(CharSequence::toString) in reelTakes &&
                            m.code().any { (it.methodReference())?.definingClass in namers }
                    }
                    if (builds) {
                        holders[classDef.type] = ImmutableClassDef.of(classDef)
                        reels += classDef.type
                    }
                }
            }
            // The static void methods building a reel, which some builds outline a midcard build into.
            val outlined = HashSet<String>()
            FixtureDex.forEach(bundle) { dex ->
                for (classDef in dex.classes) {
                    val builders = classDef.methods.filter { m ->
                        m.code().any { instruction ->
                            instruction.methodReference()?.let {
                                it.definingClass in reels && it.name == "<init>" && it.parameterTypes.drop(1).map(CharSequence::toString) in reelTakes
                            } == true
                        }
                    }
                    if (builders.isNotEmpty() && classDef.type !in holders) holders[classDef.type] = ImmutableClassDef.of(classDef)
                    builders.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" }
                        .forEach { outlined += "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})V" }
                }
            }
            FixtureDex.forEach(bundle) { dex ->
                for (classDef in dex.classes) {
                    val calls = classDef.methods.any { m -> m.code().any { it.referenceText() in outlined } }
                    if (calls && classDef.type !in holders) holders[classDef.type] = ImmutableClassDef.of(classDef)
                }
            }
            val context = PatchContexts.of(holders.values)

            val midcards = context.findStoryMidcards()
            context.hideStoryMidcards(midcards)

            assertTrue("${bundle.name}: the namer ${midcards.mapper}", midcards.mapper.definingClass in namers)
            assertTrue("${bundle.name}: the reel ${midcards.reel}", midcards.reel.definingClass in reels)
            val reelText = midcards.reel.toString()
            val helpers = midcards.helpers.map { it.toString() }
            assertTrue("${bundle.name}: a helper that isn't a static void reel builder in $helpers", outlined.containsAll(helpers))
            var hooks = 0
            for (site in midcards.adders) {
                val before = holders.getValue(site.type).methods.single { it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters }
                val after = context.mutableClassDefBy(site.type).methods.single { it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters }
                val answer = if (after.returnType == "Z") Opcode.RETURN else Opcode.RETURN_OBJECT
                val builds = before.code().count { it.referenceText() == reelText }
                val calls = before.code().count { it.referenceText() in helpers }
                assertHooked("${bundle.name}: ${site.type}->${site.name}", after, answer, builds, midcards.mapper.toString(), reelText, helpers, calls)
                hooks += builds + calls
            }
            // 458.0.0.58.163 builds the Suggested for you page and the Instants card right in the story
            // viewer's reel setup instead; each of those builds asks too.
            for (site in midcards.inline) {
                val after = context.mutableClassDefBy(site.type).methods.single { it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters }
                hooks += assertGoesAround("${bundle.name}: ${site.type}->${site.name}", after, midcards.mapper.toString(), reelText)
            }
            // Keyed by folder as well, since every declared build but one is a base.apk.
            hooksByBuild["${bundle.parentFile.name}/${bundle.name}"] = hooks
            // On 451 that's eight adders, the async suggested users one among them, answering an object.
            val answers = midcards.adders.map { site ->
                holders.getValue(site.type).methods.single { it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters }.returnType == "Z"
            }
            assertTrue("${bundle.name}: no boolean adder in ${midcards.adders.map { "${it.type}->${it.name}" }}", true in answers)
            assertTrue("${bundle.name}: no adder answering an object in ${midcards.adders.map { "${it.type}->${it.name}" }}", false in answers)
        }
        // Every build of a version is the same code compiled its own way, so each one hides as many
        // midcards. A build that inlines or outlines a midcard where the others don't shows up here.
        assertEquals("the midcard checks in each build: $hooksByBuild", 1, hooksByBuild.values.toSet().size)
    }

    /**
     * Right after each call to the reel constructor, and right before each call to one of [helpers]:
     * the namer handed the type the reel takes, its answer handed to the hook, and on a yes a zero
     * answered, false or null.
     */
    private fun assertHooked(
        what: String,
        method: Method,
        answer: Opcode,
        builds: Int,
        mapper: String = mapperRef,
        reelText: String = reelInit,
        helpers: List<String> = emptyList(),
        calls: Int = 0,
    ) {
        val code = method.code()
        val at = code.indices.filter { code[it].referenceText() == reelText }
        val helped = code.indices.filter { code[it].referenceText() in helpers }
        assertEquals("$what: builds", builds, at.size)
        assertEquals("$what: helper calls", calls, helped.size)
        assertEquals("$what: hooks", builds + calls, code.count { it.referenceText() == STORY_MIDCARD })
        for (build in at) {
            val type = when (val call = code[build]) {
                is FiveRegisterInstruction -> call.registerE
                is RegisterRangeInstruction -> call.startRegister + 2
                else -> error("$what: ${call.opcode}")
            }
            assertCheck(what, code, build + 1, type, answer, mapper)
        }
        for (call in helped) {
            val instruction = code[call]
            val operand = instruction.methodReference()!!.parameterTypes.map(CharSequence::toString)
                .takeWhile { it != integer }.sumOf { if (it == "J" || it == "D") 2 else 1 }
            val type = when (instruction) {
                is FiveRegisterInstruction -> listOf(instruction.registerC, instruction.registerD, instruction.registerE, instruction.registerF, instruction.registerG)[operand]
                is RegisterRangeInstruction -> instruction.startRegister + operand
                else -> error("$what: ${instruction.opcode}")
            }
            assertCheck(what, code, call - 7, type, answer, mapper)
        }
    }

    /**
     * Right after each midcard build in [method] that asks, and nowhere else: the namer handed the type
     * the reel took, its answer handed to the hook, and on a yes a jump around the card, back to the
     * `Iterator.hasNext()` of its loop or to where the branch right before the build goes. Answers how
     * many builds ask.
     */
    private fun assertGoesAround(what: String, method: MutableMethod, mapper: String = mapperRef, reelText: String = reelInit): Int {
        val code = method.implementation!!.instructions
        val asking = code.indices.filter { code[it].referenceText() == reelText && code.getOrNull(it + 1)?.referenceText() == mapper }
        assertTrue("$what: no midcard build asks", asking.isNotEmpty())
        assertEquals("$what: hooks", asking.size, code.count { it.referenceText() == STORY_MIDCARD })
        for (build in asking) {
            val type = when (val call = code[build]) {
                is FiveRegisterInstruction -> call.registerE
                is RegisterRangeInstruction -> call.startRegister + 2
                else -> error("$what: ${call.opcode}")
            }
            assertEquals("$what: the namer", Opcode.INVOKE_STATIC_RANGE, code[build + 1].opcode)
            assertEquals("$what: the type", type, (code[build + 1] as RegisterRangeInstruction).startRegister)
            assertEquals("$what: the name", Opcode.MOVE_RESULT_OBJECT, code[build + 2].opcode)
            val free = (code[build + 2] as OneRegisterInstruction).registerA
            assertEquals("$what: the hook", STORY_MIDCARD, code[build + 3].referenceText())
            assertEquals("$what: what it's handed", free, (code[build + 3] as RegisterRangeInstruction).startRegister)
            assertEquals("$what: the answer", Opcode.MOVE_RESULT, code[build + 4].opcode)
            assertEquals("$what: the answer's register", free, (code[build + 4] as OneRegisterInstruction).registerA)
            assertEquals("$what: the check's register", free, (code[build + 5] as OneRegisterInstruction).registerA)
            val guard = (build - 1 downTo 0).first { code[it].opcode in branches }
            var jump = build + 5
            if (code[jump].opcode == Opcode.IF_EQZ) {
                // Constants the card's code wrote over go back first, each the one its register holds at the branch.
                while (code[++jump].opcode == Opcode.CONST) {
                    val register = (code[jump] as OneRegisterInstruction).registerA
                    val load = reachingWrites(method, code, register, guard).single()
                    assertEquals("$what: v$register", (code[load] as NarrowLiteralInstruction).narrowLiteral, (code[jump] as NarrowLiteralInstruction).narrowLiteral)
                }
                assertTrue("$what: puts something back", jump > build + 6)
                assertTrue("$what: then goes around", code[jump].opcode in setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32))
                assertEquals("$what: a no goes on", jump + 1, (code[build + 5] as BuilderOffsetInstruction).target.location.index)
            } else {
                assertEquals("$what: the check", Opcode.IF_NEZ, code[jump].opcode)
            }
            val around = (code[jump] as BuilderOffsetInstruction).target.location.index
            val guarded = { (code[guard] as BuilderOffsetInstruction).target.location.index }
            // Or the return right before where that branch goes, when it jumps to the card instead.
            val returned = { code[around].opcode in returns && around + 1 == guarded() }
            assertTrue(
                "$what: a yes goes to ${code[around].opcode} ${code[around].referenceText()} at $around",
                (around < build && code[around].referenceText() == hasNext) || around == guarded() || returned(),
            )
        }
        return asking.size
    }

    /** The seven instructions from [start]: the namer handed [type], the hook asked, and [answer] on a yes. */
    private fun assertCheck(what: String, code: List<Instruction>, start: Int, type: Int, answer: Opcode, mapper: String) {
        assertEquals("$what: the namer", Opcode.INVOKE_STATIC_RANGE, code[start].opcode)
        assertEquals("$what: the namer", mapper, code[start].referenceText())
        assertEquals("$what: the type", type, (code[start] as RegisterRangeInstruction).startRegister)
        assertEquals("$what: the name", Opcode.MOVE_RESULT_OBJECT, code[start + 1].opcode)
        val free = (code[start + 1] as OneRegisterInstruction).registerA
        assertEquals("$what: the hook", STORY_MIDCARD, code[start + 2].referenceText())
        assertEquals("$what: what it's handed", free, (code[start + 2] as RegisterRangeInstruction).startRegister)
        assertEquals("$what: the answer", Opcode.MOVE_RESULT, code[start + 3].opcode)
        assertEquals("$what: the answer's register", free, (code[start + 3] as OneRegisterInstruction).registerA)
        assertEquals("$what: the check", Opcode.IF_EQZ, code[start + 4].opcode)
        assertEquals("$what: Instagram's code", 5, (code[start + 4] as OffsetInstruction).codeOffset)
        assertEquals("$what: no card", 0, (code[start + 5] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("$what: answered", answer, code[start + 6].opcode)
        assertEquals("$what: answered", free, (code[start + 6] as OneRegisterInstruction).registerA)
    }

    /**
     * Shaped like 451's: a static namer of midcard types holding [name], a reel constructor asking it
     * with the type it takes, and the adders. One adds the Suggested for you page after asking
     * [repository] and answers whether it did, one answers the card or null, one builds two cards
     * (one with a range call), and a rebuild of reels from their ids takes no list. Two more hand
     * the type to a static helper that builds the card and adds it, shaped like the x86 build's
     * `0C4G.A1I`, one with a range call; with [helperJump] something jumps straight to the first's call.
     * With [helperCopy] the helper hands the reel a copy of its type, followed by that code. With
     * [inline], a viewer setup shaped like 458's `ReelViewerFragment.A1A` builds and adds two cards
     * itself: one per turn of a loop over an iterator, and one behind [inlineGuard] with
     * [inlineBeforeBuild] right after it. With [instantsCard], a static shaped like 459 armeabi-v7a's
     * `ReelViewerFragment.A03` builds and adds the Instants card alone, with [instantsExit] before the
     * code building it and [instantsBeforeBuild] first in that code.
     */
    private fun classes(
        name: String = SUGGESTED_USERS_MIDCARD,
        twoMappers: Boolean = false,
        reelNames: Boolean = true,
        adders: Boolean = true,
        repository: String = SUGGESTED_USERS_REPOSITORY,
        helperJump: Boolean = false,
        helperCopy: String? = null,
        helperTail: String = "",
        inline: Boolean = false,
        inlineGuard: String = "if-lt v2, v3, :next",
        inlineBeforeBuild: String = "",
        inlineAround: String = "",
        instantsCard: Boolean = false,
        instantsExit: String = "return v1",
        instantsBeforeBuild: String = "",
    ): List<ClassDef> {
        val namer = method(names, "A00", listOf(integer), "Ljava/lang/String;", 1, static, "const-string v0, \"$name\"\nreturn-object v0")
        val second = method(names, "A01", listOf(integer), "Ljava/lang/String;", 1, static, "const-string v0, \"$name\"\nreturn-object v0")
        val init = method(
            reel, "<init>", listOf("Lfixture/Owner;", integer, list, list), "V", 1, AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value,
            (if (reelNames) "invoke-static {p2}, $mapperRef\nmove-result-object v0\n" else "") + "return-void",
        )
        val sync = method(
            "Lfixture/SuggestedUsersAdder;", "A03", listOf(session, list, "I"), "Z", 3, static,
            """
                invoke-static {p0}, $repository->A00($session)Ljava/lang/Object;
                move-result-object v1
                if-nez v1, :build
                const/4 v0, 0x0
                return v0
                :build
                sget-object v0, $types->A0j:$integer
                new-instance v1, $reel
                const/4 v2, 0x0
                invoke-direct {v1, v2, v0, v2, v2}, $reelInit
                invoke-interface {p1, p2, v1}, $list->add(ILjava/lang/Object;)V
                const/4 v0, 0x1
                return v0
            """,
        )
        val async = method(
            "Lfixture/SuggestedUsersAsync;", "A01", listOf(session, list, "I"), "Lfixture/Pair;", 3, static,
            """
                if-nez p2, :build
                const/4 v0, 0x0
                return-object v0
                :build
                sget-object v0, $types->A0j:$integer
                new-instance v1, $reel
                const/4 v2, 0x0
                invoke-direct {v1, v2, v0, v2, v2}, $reelInit
                new-instance v0, Lfixture/Pair;
                return-object v0
            """,
        )
        val two = method(
            "Lfixture/TwoCards;", "A00", listOf(session, list), "Z", 5, static,
            """
                sget-object v2, $types->A0N:$integer
                new-instance v0, $reel
                const/4 v1, 0x0
                const/4 v3, 0x0
                const/4 v4, 0x0
                invoke-direct/range {v0 .. v4}, $reelInit
                invoke-interface {p1, v0}, $list->add(Ljava/lang/Object;)Z
                sget-object v2, $types->A0Y:$integer
                new-instance v0, $reel
                invoke-direct {v0, v1, v2, v3, v4}, $reelInit
                invoke-interface {p1, v0}, $list->add(Ljava/lang/Object;)Z
                const/4 v0, 0x1
                return v0
            """,
        )
        val rebuild = method(
            "Lfixture/Rebuild;", "A17", listOf("Lfixture/Viewer;", "Z"), "V", 3, static,
            """
                sget-object v0, $types->A00:$integer
                new-instance v1, $reel
                const/4 v2, 0x0
                invoke-direct {v1, v2, v0, v2, v2}, $reelInit
                return-void
            """,
        )
        val helper = if (helperCopy == null) method(
            "Lfixture/MidcardHelper;", "A1I", listOf(session, integer, list, "I"), "V", 2, static,
            """
                new-instance v0, $reel
                const/4 v1, 0x0
                invoke-direct {v0, v1, p1, v1, v1}, $reelInit
                invoke-interface {p2, p3, v0}, $list->add(ILjava/lang/Object;)V
                return-void
            """,
        ) else method(
            // Shaped like the armeabi-v7a 454 build's 0694.A1T, which hands the reel a copy of the type.
            "Lfixture/MidcardHelper;", "A1I", listOf(session, integer, list, "I"), "V", 3, static,
            """
                const/4 v1, 0x0
                new-instance v0, $reel
                move-object v2, p1
            """ + helperCopy + """
                invoke-direct {v0, v1, v2, v1, v1}, $reelInit
                invoke-interface {p2, p3, v0}, $list->add(ILjava/lang/Object;)V
            """ + helperTail + """
                return-void
            """,
        )
        val trending = method(
            "Lfixture/Trending;", "A00", listOf(session, list, "I"), "Z", 3, static,
            """
                if-nez p2, :add
                const/4 v0, 0x0
                return v0
                :add
                const/4 v1, 0x1
                sget-object v0, $types->A03:$integer
            """ + (if (helperJump) "if-eqz p2, :call\nsget-object v0, $types->A04:$integer\n:call\n" else "") +
                """
                invoke-static {p0, v0, p1, p2}, $helperRef
                return v1
            """,
        )
        val trendingRange = method(
            "Lfixture/TrendingRange;", "A00", listOf(session, list, "I"), "Lfixture/Pair;", 5, static,
            """
                if-nez p2, :add
                const/4 v0, 0x0
                return-object v0
                :add
                move-object v0, p0
                sget-object v1, $types->A04:$integer
                move-object v2, p1
                move v3, p2
                invoke-static/range {v0 .. v3}, $helperRef
                new-instance v0, Lfixture/Pair;
                return-object v0
            """,
        )
        val setup = method(
            viewerSetup, "A1A", listOf("Lfixture/Viewer;", "Z"), "V", 8, static,
            """
                const/4 v1, 0x0
                const/4 v7, 0x0
                new-instance v5, Ljava/util/ArrayList;
                invoke-direct {v5}, Ljava/util/ArrayList;-><init>()V
                invoke-interface {v5}, $list->iterator()Ljava/util/Iterator;
                move-result-object v6
                :loop
                invoke-interface {v6}, $hasNext
                move-result v2
                if-eqz v2, :instants
                invoke-interface {v6}, Ljava/util/Iterator;->next()Ljava/lang/Object;
                move-result-object v3
                sget-object v0, $types->A0j:$integer
                new-instance v4, $reel
                const/4 v2, 0x0
                invoke-direct {v4, v2, v0, v2, v2}, $reelInit
                invoke-virtual {v5, v1, v4}, Ljava/util/ArrayList;->add(ILjava/lang/Object;)V
                const/4 v7, 0x1
                goto :loop
                :instants
                invoke-virtual {v5}, Ljava/util/ArrayList;->size()I
                move-result v2
                const/4 v3, 0x3
            """ + "\n$inlineGuard\n$inlineBeforeBuild\n" + """
                sget-object v0, $types->A1P:$integer
                new-instance v4, $reel
                const/4 v2, 0x0
                invoke-direct {v4, v2, v0, v2, v2}, $reelInit
                invoke-virtual {v5, v1, v4}, Ljava/util/AbstractList;->add(ILjava/lang/Object;)V
                goto :done
                :next
                invoke-static {v5, v7}, Lfixture/Viewer;->next(Ljava/util/List;I)V
            """ + "\n$inlineAround\n" + """
                :done
                return-void
            """,
        )
        // Shaped like 459 armeabi-v7a's ReelViewerFragment.A03: jumps to the card when it's wanted,
        // answers 1 without it, and answers 0 once it's added.
        val instants = method(
            instantsHolder, "A03", listOf("Lfixture/Viewer;", "Ljava/util/ArrayList;", "Z"), "I", 6, static,
            """
                const/4 v1, 0x1
                const/4 v2, 0x0
                invoke-virtual {p1}, Ljava/util/ArrayList;->size()I
                move-result v0
                if-eq v0, v2, :build
                if-eqz p2, :build
            """ + "\n$instantsExit\n:build\n$instantsBeforeBuild\n" + """
                sget-object v3, $types->A15:$integer
                new-instance v4, $reel
                const/4 v5, 0x0
                invoke-direct {v4, v5, v3, v5, v5}, $reelInit
                invoke-virtual {p1, v2, v4}, Ljava/util/ArrayList;->add(ILjava/lang/Object;)V
                return v2
            """,
        )
        return listOfNotNull(
            classDef(names, if (twoMappers) listOf(namer, second) else listOf(namer)),
            if (inline) classDef(viewerSetup, listOf(setup)) else null,
            if (instantsCard) classDef(instantsHolder, listOf(instants)) else null,
            classDef(reel, listOf(init)),
            if (adders) classDef("Lfixture/SuggestedUsersAdder;", listOf(sync)) else null,
            if (adders) classDef("Lfixture/SuggestedUsersAsync;", listOf(async)) else null,
            if (adders) classDef("Lfixture/TwoCards;", listOf(two)) else null,
            classDef("Lfixture/Rebuild;", listOf(rebuild)),
            classDef("Lfixture/MidcardHelper;", listOf(helper)),
            if (adders) classDef("Lfixture/Trending;", listOf(trending)) else null,
            if (adders) classDef("Lfixture/TrendingRange;", listOf(trendingRange)) else null,
        )
    }

    private fun method(owner: String, name: String, parameters: List<String>, returns: String, registers: Int, flags: Int, body: String): Method {
        val total = registers + parameters.size + if (AccessFlags.STATIC.isSet(flags)) 0 else 1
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

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()
}
