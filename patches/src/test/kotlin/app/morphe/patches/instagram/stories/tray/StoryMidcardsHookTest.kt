/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.tray

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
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
    private val string = "Ljava/lang/String;"
    /** The midcard reel constructor after its first object on every 460 build: the type, a String and two lists. */
    private val reelTakes = listOf(integer, string, list, list)
    private val names = "Lfixture/MidcardNames;"
    private val reel = "Lfixture/Reel;"
    private val types = "Lfixture/MidcardTypes;"
    private val static = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value
    private val reelInit = "$reel-><init>(Lfixture/Owner;$integer$string$list$list)V"
    private val mapperRef = "$names->A00($integer)Ljava/lang/String;"
    private val viewerSetup = "Lfixture/ViewerSetup;"
    private val hasNext = "Ljava/util/Iterator;->hasNext()Z"
    private val branches = setOf(
        Opcode.IF_EQ, Opcode.IF_NE, Opcode.IF_LT, Opcode.IF_GE, Opcode.IF_GT, Opcode.IF_LE,
        Opcode.IF_EQZ, Opcode.IF_NEZ, Opcode.IF_LTZ, Opcode.IF_GEZ, Opcode.IF_GTZ, Opcode.IF_LEZ,
    )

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
     * on a yes. The code rebuilding reels from their ids, which takes no list, stays as it was.
     */
    @Test
    fun eachAdderAsksRightAfterItsBuild() {
        val classes = classes()
        val context = PatchContexts.of(classes)
        val midcards = findStoryMidcards()
        assertEquals(mapperRef, midcards.mapper.toString())
        assertEquals(reelInit, midcards.reel.toString())
        assertEquals(
            listOf("Lfixture/SuggestedUsersAdder;->A03", "Lfixture/SuggestedUsersAsync;->A01", "Lfixture/TwoCards;->A00"),
            midcards.adders.map { "${it.type}->${it.name}" }.sorted(),
        )

        hideStoryMidcards(midcards)

        assertHooked("sync", context.mutableClassDefBy("Lfixture/SuggestedUsersAdder;").methods.single(), Opcode.RETURN, builds = 1)
        assertHooked("async", context.mutableClassDefBy("Lfixture/SuggestedUsersAsync;").methods.single(), Opcode.RETURN_OBJECT, builds = 1)
        assertHooked("two builds", context.mutableClassDefBy("Lfixture/TwoCards;").methods.single(), Opcode.RETURN, builds = 2)
        val rebuild = "Lfixture/Rebuild;"
        val after = context.mutableClassDefBy(rebuild).methods.single()
        assertEquals("$rebuild changed", classes.single { it.type == rebuild }.methods.single().code().map { it.opcode }, after.code().map { it.opcode })
    }

    /** The register the hook borrows is one nothing reads afterwards, never the reel or the list. */
    @Test
    fun theBorrowedRegisterIsFree() {
        val context = PatchContexts.of(classes())
        hideStoryMidcards(findStoryMidcards())
        val code = context.mutableClassDefBy("Lfixture/SuggestedUsersAdder;").methods.single().code()
        val build = code.indexOfFirst { it.referenceText() == reelInit }
        val borrowed = (code[build + 2] as OneRegisterInstruction).registerA
        val built = (code[build] as RegisterRangeInstruction).startRegister
        assertFalse("borrowed the reel's register", borrowed == built)
        // The fixture writes v0 again before it reads it, so it's the one borrowed.
        assertEquals(0, borrowed)
    }

    /**
     * Every 460 build makes the Suggested for you page and the Instants card right in the story
     * viewer's reel setup (ReelViewerFragment.A1R on 386614099), which answers nothing. Each of those builds asks right after it, and a yes
     * goes where Instagram goes on without the card: the loop's next suggestion for the page, and
     * where the branch before the Instants card goes when there are too few. The adders stay adders.
     */
    @Test
    fun aMidcardBuiltInlineGoesAroundTheCard() {
        val context = PatchContexts.of(classes(inline = true))
        val midcards = findStoryMidcards()
        assertEquals(listOf("$viewerSetup->A1A"), midcards.inline.map { "${it.type}->${it.name}" })
        assertEquals(3, midcards.adders.size)
        hideStoryMidcards(midcards)

        val method = context.mutableClassDefBy(viewerSetup).methods.single()
        assertEquals(2, assertGoesAround("inline", method))
        val code = method.implementation!!.instructions
        val builds = code.indices.filter { code[it].referenceText() == reelInit }
        val landings = builds.map { code[(code[it + 5] as BuilderOffsetInstruction).target.location.index].referenceText() }
        assertEquals(listOf(hasNext, "Lfixture/Viewer;->next(Ljava/util/List;I)V"), landings)
        // The fixture never uses v0, so neither the add nor the way around reads it.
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
        hideStoryMidcards(findStoryMidcards())

        val method = context.mutableClassDefBy(viewerSetup).methods.single()
        assertEquals(2, assertGoesAround("inline", method))
        val code = method.implementation!!.instructions
        val build = code.indices.last { code[it].referenceText() == reelInit }
        assertEquals("the constant", 3 to 3, (code[build + 6] as OneRegisterInstruction).registerA to (code[build + 6] as NarrowLiteralInstruction).narrowLiteral)
    }

    /** 453 has a second namer holding the midcard's name; the one the reel constructor asks is taken. */
    @Test
    fun theNamerTheReelAsksIsTaken() {
        val found = PatchContexts.of(classes(twoMappers = true)).let { _ -> findStoryMidcards() }
        assertEquals("$names->A00", "${found.mapper.definingClass}->${found.mapper.name}")
    }

    /** A build the patch can't read fails at patch time, saying what it found, before anything is written. */
    @Test
    fun aBuildThePatchCantReadFailsBeforeAnythingChanges() {
        val cases = listOf(
            classes(name = "story_interstitial_something_else") to "expected a static (Integer)String holding \"$SUGGESTED_USERS_MIDCARD\", found none",
            classes(reelNames = false) to "holding \"$SUGGESTED_USERS_MIDCARD\" with one reel constructor (Object, Integer, String, List, List) asking it, found 0",
            classes(adders = false) to "nothing taking a list builds a midcard with $reel-><init>",
            classes(repository = "Lfixture/SomeOtherRepository;") to "none of the 3 midcard adder(s) asks $SUGGESTED_USERS_REPOSITORY",
            // A card built inline with no loop to go on with and no branch around it, and one whose way
            // around reads a register written after the branch.
            classes(inline = true, inlineGuard = "") to "$viewerSetup->A1A adds the midcard it builds at",
            classes(inline = true, inlineBeforeBuild = "const/4 v7, 0x0") to "$viewerSetup->A1A adds the midcard it builds at",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(expected, PatchException::class.java) { hideStoryMidcards(findStoryMidcards()) }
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
        assertEquals("every 460 build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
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
                        m.name == "<init>" && m.parameterTypes.drop(1).map(CharSequence::toString) == reelTakes &&
                            m.code().any { (it.methodReference())?.definingClass in namers }
                    }
                    if (builds) {
                        holders[classDef.type] = ImmutableClassDef.of(classDef)
                        reels += classDef.type
                    }
                }
            }
            // The methods building a reel.
            FixtureDex.forEach(bundle) { dex ->
                for (classDef in dex.classes) {
                    val builds = classDef.methods.any { m ->
                        m.code().any { instruction ->
                            instruction.methodReference()?.let {
                                it.definingClass in reels && it.name == "<init>" && it.parameterTypes.drop(1).map(CharSequence::toString) == reelTakes
                            } == true
                        }
                    }
                    if (builds && classDef.type !in holders) holders[classDef.type] = ImmutableClassDef.of(classDef)
                }
            }
            val context = PatchContexts.of(holders.values)

            val midcards = findStoryMidcards()
            hideStoryMidcards(midcards)

            assertTrue("${bundle.name}: the namer ${midcards.mapper}", midcards.mapper.definingClass in namers)
            assertTrue("${bundle.name}: the reel ${midcards.reel}", midcards.reel.definingClass in reels)
            val reelText = midcards.reel.toString()
            var hooks = 0
            for (site in midcards.adders) {
                val before = holders.getValue(site.type).methods.single { it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters }
                val after = context.mutableClassDefBy(site.type).methods.single { it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters }
                val answer = if (after.returnType == "Z") Opcode.RETURN else Opcode.RETURN_OBJECT
                val builds = before.code().count { it.referenceText() == reelText }
                assertHooked("${bundle.name}: ${site.type}->${site.name}", after, answer, builds, midcards.mapper.toString(), reelText)
                hooks += builds
            }
            // The Suggested for you page and the Instants card are built right in the story viewer's
            // reel setup instead (ReelViewerFragment.A1R on 386614099); each of those builds asks too.
            for (site in midcards.inline) {
                val after = context.mutableClassDefBy(site.type).methods.single { it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters }
                hooks += assertGoesAround("${bundle.name}: ${site.type}->${site.name}", after, midcards.mapper.toString(), reelText)
            }
            // Keyed by folder as well, since every declared build but one is a base.apk.
            hooksByBuild["${bundle.parentFile.name}/${bundle.name}"] = hooks
            // The adders answer both ways, the async suggested users one answering an object.
            val answers = midcards.adders.map { site ->
                holders.getValue(site.type).methods.single { it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters }.returnType == "Z"
            }
            assertTrue("${bundle.name}: no boolean adder in ${midcards.adders.map { "${it.type}->${it.name}" }}", true in answers)
            assertTrue("${bundle.name}: no adder answering an object in ${midcards.adders.map { "${it.type}->${it.name}" }}", false in answers)
        }
        // Every build of a version is the same code compiled its own way, so each one hides as many
        // midcards. A build that inlines a midcard where the others don't shows up here.
        assertEquals("the midcard checks in each build: $hooksByBuild", 1, hooksByBuild.values.toSet().size)
    }

    /**
     * Right after each call to the reel constructor: the namer handed the type the reel takes, its
     * answer handed to the hook, and on a yes a zero answered, false or null.
     */
    private fun assertHooked(
        what: String,
        method: Method,
        answer: Opcode,
        builds: Int,
        mapper: String = mapperRef,
        reelText: String = reelInit,
    ) {
        val code = method.code()
        val at = code.indices.filter { code[it].referenceText() == reelText }
        assertEquals("$what: builds", builds, at.size)
        assertEquals("$what: hooks", builds, code.count { it.referenceText() == STORY_MIDCARD })
        for (build in at) {
            assertCheck(what, code, build + 1, (code[build] as RegisterRangeInstruction).startRegister + 2, answer, mapper)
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
            val type = (code[build] as RegisterRangeInstruction).startRegister + 2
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
            val guarded = (code[guard] as BuilderOffsetInstruction).target.location.index
            assertTrue(
                "$what: a yes goes to ${code[around].opcode} ${code[around].referenceText()} at $around",
                (around < build && code[around].referenceText() == hasNext) || around == guarded,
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
     * Shaped like 460's: a static namer of midcard types holding [name], a reel constructor asking it
     * with the type it takes before a String and two lists, so every build is a range call over six
     * registers, and the adders. One adds the Suggested for you page after asking [repository] and
     * answers whether it did, one answers the card or null, one builds two cards, and a rebuild of
     * reels from their ids takes no list. With [inline], a viewer setup shaped like 460's
     * `ReelViewerFragment.A1R` (on 386614099) builds and adds two cards itself: one per turn of a loop over an
     * iterator, and one behind [inlineGuard] with [inlineBeforeBuild] right after it.
     */
    private fun classes(
        name: String = SUGGESTED_USERS_MIDCARD,
        twoMappers: Boolean = false,
        reelNames: Boolean = true,
        adders: Boolean = true,
        repository: String = SUGGESTED_USERS_REPOSITORY,
        inline: Boolean = false,
        inlineGuard: String = "if-lt v2, v3, :next",
        inlineBeforeBuild: String = "",
        inlineAround: String = "",
    ): List<ClassDef> {
        val namer = method(names, "A00", listOf(integer), string, 1, static, "const-string v0, \"$name\"\nreturn-object v0")
        val second = method(names, "A01", listOf(integer), string, 1, static, "const-string v0, \"$name\"\nreturn-object v0")
        val init = method(
            reel, "<init>", listOf("Lfixture/Owner;", integer, string, list, list), "V", 1,
            AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value,
            (if (reelNames) "invoke-static {p2}, $mapperRef\nmove-result-object v0\n" else "") + "return-void",
        )
        // A build into [first] and the five registers after it: the reel, its owner, the type loaded from
        // [type], then the String and the two lists, all null.
        fun build(first: Int, type: String) = """
            new-instance v$first, $reel
            const/4 v${first + 1}, 0x0
            sget-object v${first + 2}, $types->$type:$integer
            const/4 v${first + 3}, 0x0
            const/4 v${first + 4}, 0x0
            const/4 v${first + 5}, 0x0
            invoke-direct/range {v$first .. v${first + 5}}, $reelInit
        """
        val sync = method(
            "Lfixture/SuggestedUsersAdder;", "A03", listOf(session, list, "I"), "Z", 7, static,
            """
                invoke-static {p0}, $repository->A00($session)Ljava/lang/Object;
                move-result-object v1
                if-nez v1, :build
                const/4 v0, 0x0
                return v0
                :build
            """ + build(1, "A0j") + """
                invoke-interface {p1, p2, v1}, $list->add(ILjava/lang/Object;)V
                const/4 v0, 0x1
                return v0
            """,
        )
        val async = method(
            "Lfixture/SuggestedUsersAsync;", "A01", listOf(session, list, "I"), "Lfixture/Pair;", 7, static,
            """
                if-nez p2, :build
                const/4 v0, 0x0
                return-object v0
                :build
            """ + build(1, "A0j") + """
                new-instance v0, Lfixture/Pair;
                return-object v0
            """,
        )
        val two = method(
            "Lfixture/TwoCards;", "A00", listOf(session, list), "Z", 6, static,
            build(0, "A0N") + """
                invoke-interface {p1, v0}, $list->add(Ljava/lang/Object;)Z
                sget-object v2, $types->A0Y:$integer
                new-instance v0, $reel
                invoke-direct/range {v0 .. v5}, $reelInit
                invoke-interface {p1, v0}, $list->add(Ljava/lang/Object;)Z
                const/4 v0, 0x1
                return v0
            """,
        )
        val rebuild = method(
            "Lfixture/Rebuild;", "A17", listOf("Lfixture/Viewer;", "Z"), "V", 6, static,
            build(0, "A00") + "\nreturn-void",
        )
        // v1 is the position, v7 a flag, v5 the list, v6 the iterator; each card is built in v8 to v13.
        val setup = method(
            viewerSetup, "A1A", listOf("Lfixture/Viewer;", "Z"), "V", 14, static,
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
            """ + build(8, "A0j") + """
                invoke-virtual {v5, v1, v8}, Ljava/util/ArrayList;->add(ILjava/lang/Object;)V
                const/4 v7, 0x1
                goto :loop
                :instants
                invoke-virtual {v5}, Ljava/util/ArrayList;->size()I
                move-result v2
                const/4 v3, 0x3
            """ + "\n$inlineGuard\n$inlineBeforeBuild\n" + build(8, "A1P") + """
                invoke-virtual {v5, v1, v8}, Ljava/util/AbstractList;->add(ILjava/lang/Object;)V
                goto :done
                :next
                invoke-static {v5, v7}, Lfixture/Viewer;->next(Ljava/util/List;I)V
            """ + "\n$inlineAround\n" + """
                :done
                return-void
            """,
        )
        return listOfNotNull(
            classDef(names, if (twoMappers) listOf(namer, second) else listOf(namer)),
            if (inline) classDef(viewerSetup, listOf(setup)) else null,
            classDef(reel, listOf(init)),
            if (adders) classDef("Lfixture/SuggestedUsersAdder;", listOf(sync)) else null,
            if (adders) classDef("Lfixture/SuggestedUsersAsync;", listOf(async)) else null,
            if (adders) classDef("Lfixture/TwoCards;", listOf(two)) else null,
            classDef("Lfixture/Rebuild;", listOf(rebuild)),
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
        mutable.addInstructions(0, body.lines().filter { it.isNotBlank() }.joinToString("\n") { it.trim() })
        return ImmutableMethod.of(mutable)
    }

    private fun classDef(type: String, methods: List<Method>): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, null, methods)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()
}
