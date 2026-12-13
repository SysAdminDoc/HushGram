/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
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

/**
 * Filter search results by date (#898), a switch of Hide the Explore grid: the results grid builder's
 * copied list of posts handed to the extension before its walk, the For you tab's sections handed
 * over as their builder answers them, and the reader filled with Instagram's own read of a post's
 * taken_at, of a For you tile's post and of a section's tiles.
 */
class SearchDatesHookTest {
    private val grid = "Lfixture/ResultsGrid;"
    private val otherGrid = "Lfixture/OtherResultsGrid;"
    private val unit = "Lfixture/GridUnit;"
    private val item = "Lfixture/GridItem;"
    private val post = "Lfixture/Post;"
    private val trees = "Lfixture/Trees;"
    private val tree = "Lfixture/Tree;"
    private val otherTree = "Lfixture/OtherTree;"
    private val postTime = "Lfixture/PostTime;"
    private val forYou = "Lfixture/ForYouList;"
    private val otherForYou = "Lfixture/OtherForYouList;"
    private val elsewhere = "Lfixture/ElsewhereList;"
    private val checks = "Lfixture/Checks;"
    private val reelTile = "Lfixture/ReelTile;"
    private val postTile = "Lfixture/PostTile;"
    private val headerTile = "Lfixture/HeaderTile;"
    private val section = "Lfixture/Section;"
    private val layoutType = "Lfixture/Layout;"
    private val tileBase = "Lfixture/Tile;"
    private val cellType = "Lfixture/Cell;"
    private val sizeType = "Lfixture/Size;"
    private val initFlags = AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value
    private val sectionBuilderParameters = listOf(section, forYou, "Ljava/util/List;", "Ljava/util/List;", "Ljava/util/List;", "Z")
    private val treeCall = "$trees->A00($post)$tree"
    private val otherTreeCall = "$trees->A01($post)$otherTree"
    private val longRead = "$tree->CuU(I)Ljava/lang/Long;"
    private val builderParameters = listOf(RESULTS_SESSION, unit, RESULTS_SEARCH_CONTEXT)
    private val static = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value
    private val instance = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
    private val key = SEARCH_TAKEN_AT.hashCode()

    private companion object {
        val LITERALS = setOf(Opcode.CONST, Opcode.CONST_16, Opcode.CONST_HIGH16, Opcode.CONST_4)

        /** Where the stand-in builder asks its copied list for an iterator. */
        const val STAND_IN_WALK = 19

        /** Where the stand-in For you section builder answers its sections. */
        const val STAND_IN_RETURN = 4
    }

    /** The hook the patch writes is in the SearchDates the bundle ships, public and static, and the reader has its stub. */
    @Test
    fun theHookAndTheStubAreInTheExtension() {
        val declared = ExtensionDex.classDef(SEARCH_DATES).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$KEEP_POSTS is not in the extension: $declared", KEEP_POSTS.substringAfter("->") in declared)
        assertTrue("$KEEP_SECTIONS is not in the extension: $declared", KEEP_SECTIONS.substringAfter("->") in declared)
        val stubs = listOf(TAKEN_AT_STUB to TAKEN_AT_SHAPE) + TILE_STUBS
        assertEquals("the stubs", 6, stubs.map { it.first }.toSet().size)
        for ((name, shape) in stubs) {
            val stub = ExtensionDex.classDef(SEARCH_DATE_READER).methods.single { it.name == name }
            assertTrue("$name static", AccessFlags.STATIC.isSet(stub.accessFlags))
            assertEquals(name, shape, "(${stub.parameterTypes.joinToString("")})${stub.returnType}")
        }
    }

    /**
     * The For you section builder hands the sections it answers over and answers what comes back,
     * the rest as it was, the setter it was found by stays as it was, and the stubs read a tile's
     * post and a section's tiles.
     */
    @Test
    fun theForYouSectionsAreHandedOverAtTheirReturnAndTheStubsFilled() {
        val stock = tileClasses()
        val context = PatchContexts.of(stock)
        val before = stock.single { it.type == forYou }.methods.single { it.name == "A0F" }.code()
        val setter = stock.single { it.type == forYou }.methods.single { it.name == "A2g" }.code()

        val sites = context.findSearchTiles(post)
        context.filterSearchTiles(sites)

        assertEquals("the builder", forYou, sites.builderType)
        assertEquals("its name", "A0F", sites.builderName)
        assertEquals("its parameters", sectionBuilderParameters, sites.builderParameters)
        assertEquals("its return", STAND_IN_RETURN, sites.at)
        assertEquals("the sections' register", 0, sites.sections)
        assertEquals("the tiles", "$section->A03:Ljava/util/List;", sites.tiles)
        assertEquals("the post fields", listOf("$reelTile->A05:$post", "$postTile->A01:$post"), sites.posts)
        assertEquals("the tile", tileBase, sites.tile)
        assertEquals("the place read", "$section->A00($tileBase)$cellType", sites.place)
        assertEquals("the place", cellType, sites.cell)
        assertEquals("its row", "$cellType->A01:I", sites.row)
        assertEquals("its column", "$cellType->A00:I", sites.column)
        assertEquals("the size", "$tileBase->A04:$sizeType", sites.size)
        assertEquals("rows tall", "$sizeType->A04:I", sites.tall)
        assertEquals("columns wide", "$sizeType->A02:I", sites.wide)
        assertEquals("the constructor", "$section-><init>($layoutType${RESULTS_SEARCH_CONTEXT}Ljava/util/List;Ljava/util/Map;I)V", sites.made)
        assertEquals(
            "made from",
            listOf("$section->A01:$layoutType", "$section->A02:$RESULTS_SEARCH_CONTEXT", "Ljava/util/List;", "Ljava/util/Map;", "I"),
            sites.madeFrom,
        )
        val hooked = context.mutableClassDefBy(forYou).methods.single { it.name == "A0F" }
        assertSectionsHandedOver("stand-in", hooked, sites)
        val kept = hooked.code().filterIndexed { at, _ -> at != sites.at && at != sites.at + 1 }
        assertEquals("Instagram's builder around the hook", before.map { it.kind() }, kept.map { it.kind() })
        val setterAfter = context.mutableClassDefBy(forYou).methods.single { it.name == "A2g" }.code()
        assertEquals("the setter", setter.map { it.kind() }, setterAfter.map { it.kind() })
        assertTileStubFilled("stand-in", context, sites)
        assertSectionStubFilled("stand-in", context, sites)
        assertPlaceStubFilled("stand-in", context, sites)
        assertCellStubFilled("stand-in", context, sites)
        assertMadeStubFilled("stand-in", context, sites)
    }

    /** Hooked after another hook moved the section builder's code, it refuses rather than land somewhere else. */
    @Test
    fun aSectionBuilderChangedAfterTheFindIsRefused() {
        val classes = tileClasses()
        val context = PatchContexts.of(classes)
        val sites = context.findSearchTiles(post)
        context.mutableClassDefBy(forYou).methods.single { it.name == "A0F" }.addInstructions(0, "nop")

        val failure = assertThrows(PatchException::class.java) { context.filterSearchTiles(sites) }

        assertTrue(failure.message, failure.message!!.contains("$forYou->A0F changed before the For you filter went in"))
        val reader = context.mutableClassDefBy(SEARCH_DATE_READER).methods
        assertTrue("the stubs", reader.none { it.isFilled() })
        assertEquals("hooks", 0, context.mutableClassDefBy(forYou).methods.sumOf { m -> m.code().count { it.referenceText() == KEEP_SECTIONS } })
    }

    /** A For you build the patch can't read fails at patch time, saying what it found, before anything is written. */
    @Test
    fun aForYouBuildThePatchCantReadFailsBeforeAnythingChanges() {
        val builder = "$forYou->A0F"
        val tiles = "$section->A03:Ljava/util/List;"
        val made = "[$layoutType, $RESULTS_SEARCH_CONTEXT, Ljava/util/List;, Ljava/util/Map;, I]"
        val cases = listOf(
            tileClasses(setters = 0) to "expected one For you list setter reading $post off its tiles in a class loading $TOP_SERP, found 0",
            tileClasses(setters = 2) to "expected one For you list setter reading $post off its tiles in a class loading $TOP_SERP, found 2",
            tileClasses(fieldPublic = false) to "the tile post $reelTile->A05:$post isn't a public field",
            tileClasses(kindPublic = false) to "the tile post $reelTile->A05:$post isn't a public field",
            tileClasses(builders = 0) to "expected one For you section builder in $forYou loading $TOP_SERP, found 0",
            tileClasses(builders = 2) to "expected one For you section builder in $forYou loading $TOP_SERP, found 2",
            tileClasses(returns = 2) to "expected $builder to answer its sections once, found 2 returns",
            tileClasses(returnJumpedTo = true) to "something in $builder jumps to its return",
            tileClasses(sectionPublic = false) to "the section $section has no one public list of tiles, found 1 lists",
            tileClasses(sectionLists = 2) to "the section $section has no one public list of tiles, found 2 lists",
            tileClasses(readsTiles = false) to "$builder never reads $tiles",
            tileClasses(reader = false) to "the extension has no $SEARCH_DATE_READER",
            tileClasses(sectionInits = 0) to "expected one constructor in the section $section, found 0",
            tileClasses(sectionInits = 2) to "expected one constructor in the section $section, found 2",
            tileClasses(initPublic = false) to "the section $section isn't made public from its tiles, their places and its rows, but from $made",
            tileClasses(initMaps = 2) to "the section $section isn't made public from its tiles, their places and its rows, but from",
            tileClasses(storesTiles = false) to "the section $section isn't made public from its tiles, their places and its rows, but from $made",
            tileClasses(layoutPublic = false) to "the section $section keeps the $layoutType it's made from in no public field",
            tileClasses(places = 0) to "expected one public read of a tile's place in the section $section, found 0",
            tileClasses(places = 2) to "expected one public read of a tile's place in the section $section, found 2",
            tileClasses(placePublic = false) to "expected one public read of a tile's place in the section $section, found 1",
            tileClasses(columnPublic = false) to "the place $cellType isn't made public from a row and a column it keeps in public fields",
            tileClasses(sizes = 0) to "the tile $tileBase has no one public size it keeps its rows and columns in, found 0",
            tileClasses(sizes = 2) to "the tile $tileBase has no one public size it keeps its rows and columns in, found 2",
            tileClasses(widePublic = false) to "the tile $tileBase has no one public size it keeps its rows and columns in, found 1",
        ) + TILE_STUBS.map { (name, shape) -> tileClasses(without = name) to "$SEARCH_DATE_READER has no static $name$shape" }
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(expected, PatchException::class.java) {
                context.filterSearchTiles(context.findSearchTiles(post))
            }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            val written = classes.map { it.type }.distinct().flatMap { type -> context.mutableClassDefBy(type).methods }
                .filter { method ->
                    method.code().any { it.referenceText() == KEEP_SECTIONS } || method.definingClass == SEARCH_DATE_READER && method.isFilled()
                }
            assertTrue("$expected: something was written to $written", written.isEmpty())
        }
    }

    /** The builder hands its copied list over right before its walk, the rest of it as it was, and the stub reads taken_at. */
    @Test
    fun theBuilderIsHookedBeforeItsWalkAndTheStubFilled() {
        val stock = classes()
        val context = PatchContexts.of(stock)
        val before = stock.single { it.type == grid }.methods.single().code()

        val sites = context.findSearchDates()
        context.filterSearchDates(sites)

        assertEquals("the builder", grid, sites.builderType)
        assertEquals("its parameters", builderParameters, sites.builderParameters)
        assertEquals("the walk", STAND_IN_WALK, sites.at)
        assertEquals("the copied list", 1, sites.list)
        assertEquals("the post", post, sites.post)
        assertEquals("the tree", treeCall, sites.tree)
        assertEquals("its long read", longRead, sites.longRead)
        val hooked = context.mutableClassDefBy(grid).methods.single()
        assertListHandedOver("stand-in", hooked, sites)
        val kept = hooked.code().filterIndexed { at, _ -> at != sites.at }
        assertEquals("Instagram's builder around the hook", before.map { it.kind() }, kept.map { it.kind() })
        assertStubFilled("stand-in", context, sites)
    }

    /**
     * 458 has one static do the loop's next, its cast and the read of an item's post. The copy is
     * found through it, and the filter still goes in right before the walk.
     */
    @Test
    fun aCopyThroughOneCallIsFoundToo() {
        val stock = classes(oneCall = "outlined")
        val context = PatchContexts.of(stock)
        val before = stock.single { it.type == grid }.methods.single().code()

        val sites = context.findSearchDates()
        context.filterSearchDates(sites)

        assertEquals("the walk", STAND_IN_WALK - 3, sites.at)
        assertEquals("the copied list", 1, sites.list)
        assertEquals("the post", post, sites.post)
        val hooked = context.mutableClassDefBy(grid).methods.single()
        assertListHandedOver("one call", hooked, sites)
        val kept = hooked.code().filterIndexed { at, _ -> at != sites.at }
        assertEquals("Instagram's builder around the hook", before.map { it.kind() }, kept.map { it.kind() })
        assertStubFilled("one call", context, sites)
    }

    /** Hooked after another hook moved the builder's code, it refuses rather than land somewhere else. */
    @Test
    fun aBuilderChangedAfterTheFindIsRefused() {
        val classes = classes()
        val context = PatchContexts.of(classes)
        val sites = context.findSearchDates()
        val stubBefore = context.stub().code().map { it.opcode }
        context.mutableClassDefBy(grid).methods.single().addInstructions(0, "nop")

        val failure = assertThrows(PatchException::class.java) { context.filterSearchDates(sites) }

        assertTrue(failure.message, failure.message!!.contains("$grid->A02 changed before the posts filter went in"))
        assertEquals("the stub", stubBefore, context.stub().code().map { it.opcode })
        assertEquals("hooks", 0, context.mutableClassDefBy(grid).methods.single().code().count { it.referenceText() == KEEP_POSTS })
    }

    /** A build the patch can't read fails at patch time, saying what it found, before anything is written. */
    @Test
    fun aBuildThePatchCantReadFailsBeforeAnythingChanges() {
        val where = "$grid->A02"
        val cases = listOf(
            classes(builders = 0) to "expected one results grid builder loading $END_OF_SERP_RECOMMENDATION, found 0",
            classes(builders = 2) to "expected one results grid builder loading $END_OF_SERP_RECOMMENDATION, found 2",
            classes(copies = 0) to "expected $where to copy one grid unit's posts into a list, found 0",
            classes(copies = 2) to "expected $where to copy one grid unit's posts into a list, found 2",
            classes(oneCall = "another register") to "expected $where to copy one grid unit's posts into a list, found 0",
            classes(walks = false) to "$where never walks the list of posts it copied",
            classes(listOverwritten = true) to "$where puts something else in the list's register before its walk",
            classes(walkJumpedTo = true) to "something in $where jumps to the walk of its posts",
            classes(postPublic = false) to "the result post $post isn't public",
            classes(reads = 0) to "expected one way to read $SEARCH_TAKEN_AT off $post, found 0",
            classes(reads = 2) to "expected one way to read $SEARCH_TAKEN_AT off $post, found 2",
            classes(treesPublic = false) to "$treeCall isn't a public static",
            classes(treeInterface = false) to "$longRead isn't on a public interface",
            classes(reader = false) to "the extension has no $SEARCH_DATE_READER",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(expected, PatchException::class.java) {
                context.filterSearchDates(context.findSearchDates())
            }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            val written = classes.map { it.type }.distinct().flatMap { type -> context.mutableClassDefBy(type).methods }
                .filter { method ->
                    method.code().any { it.referenceText() == KEEP_POSTS } ||
                        method.definingClass == SEARCH_DATE_READER && method.code().any { it.opcode == Opcode.INSTANCE_OF }
                }
            assertTrue("$expected: something was written to $written", written.isEmpty())
        }
    }

    /** In every declared build the results grid builder is there once, hooked right before its walk, and the stub reads the build's taken_at. */
    @Test
    fun eachDeclaredBuildHooksTheResultsGrid() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        // The declared build and the other builds of the version, each compiled on its own.
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every declared build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val classes = realClasses(bundle)
            val context = PatchContexts.of(classes)

            val sites = context.findSearchDates()
            val stock = classes.first { it.type == sites.builderType }.methods.single {
                it.name == sites.builderName && it.parameterTypes.map(CharSequence::toString) == sites.builderParameters
            }.code()
            context.filterSearchDates(sites)

            assertEquals("${bundle.name}: the session first", RESULTS_SESSION, sites.builderParameters.first())
            assertTrue("${bundle.name}: a search context", RESULTS_SEARCH_CONTEXT in sites.builderParameters)
            val hooked = context.mutableClassDefBy(sites.builderType).methods.single {
                it.name == sites.builderName && it.parameterTypes.map(CharSequence::toString) == sites.builderParameters
            }
            assertListHandedOver(bundle.name, hooked, sites)
            val kept = hooked.code().filterIndexed { at, _ -> at != sites.at }
            assertEquals("${bundle.name}: Instagram's builder around the hook", stock.map { it.kind() }, kept.map { it.kind() })
            assertEquals("${bundle.name}: the tree takes the post", sites.post, sites.tree.substringAfter("(").substringBefore(")"))
            assertStubFilled(bundle.name, context, sites)
            assertEquals(
                "${bundle.name}: methods calling $KEEP_POSTS", 1,
                classes.map { it.type }.distinct().sumOf { type -> context.mutableClassDefBy(type).methods.count { m -> m.code().any { it.referenceText() == KEEP_POSTS } } },
            )
        }
    }

    /**
     * In every declared build the For you list setter is there once, in a class loading top_serp,
     * reading the results grid's post off its tiles, and its class's section builder is there once,
     * hooked before its return, and the stubs read each kind of tile and a section's tiles.
     */
    @Test
    fun eachDeclaredBuildFiltersTheForYouSections() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every declared build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val classes = realTileClasses(bundle)
            val context = PatchContexts.of(classes)

            val dates = context.findSearchDates()
            val sites = context.findSearchTiles(dates.post)
            val stock = classes.first { it.type == sites.builderType }.methods.single { it.isSectionBuilder(sites) }.code()
            context.filterSearchDates(dates)
            context.filterSearchTiles(sites)

            assertTrue("${bundle.name}: kinds of tile", sites.posts.isNotEmpty())
            assertTrue("${bundle.name}: each a field of the post", sites.posts.all { it.endsWith(":${dates.post}") })
            assertTrue("${bundle.name}: the builder takes its class", sites.builderType in sites.builderParameters)
            assertEquals("${bundle.name}: the section first", sites.tiles.substringBefore("->"), sites.builderParameters.first())
            val hooked = context.mutableClassDefBy(sites.builderType).methods.single { it.isSectionBuilder(sites) }
            assertSectionsHandedOver(bundle.name, hooked, sites)
            val kept = hooked.code().filterIndexed { at, _ -> at != sites.at && at != sites.at + 1 }
            assertEquals("${bundle.name}: Instagram's builder around the hook", stock.map { it.kind() }, kept.map { it.kind() })
            assertTileStubFilled(bundle.name, context, sites)
            assertSectionStubFilled(bundle.name, context, sites)
            assertPlaceStubFilled(bundle.name, context, sites)
            assertCellStubFilled(bundle.name, context, sites)
            assertMadeStubFilled(bundle.name, context, sites)
            assertStubFilled(bundle.name, context, dates)
            assertEquals(
                "${bundle.name}: methods calling $KEEP_SECTIONS", 1,
                classes.map { it.type }.distinct().sumOf { type -> context.mutableClassDefBy(type).methods.count { m -> m.code().any { it.referenceText() == KEEP_SECTIONS } } },
            )
        }
    }

    private fun Method.isSectionBuilder(sites: SearchTileSites): Boolean =
        name == sites.builderName && parameterTypes.map(CharSequence::toString) == sites.builderParameters

    /** Before the builder's return: its sections handed to the extension, the answer put back, then Instagram's return of it. */
    private fun assertSectionsHandedOver(what: String, method: Method, sites: SearchTileSites) {
        val code = method.code()
        assertEquals("$what: the call", Opcode.INVOKE_STATIC_RANGE, code[sites.at].opcode)
        assertEquals("$what: the hook", KEEP_SECTIONS, code[sites.at].referenceText())
        assertEquals("$what: the sections", sites.sections, (code[sites.at] as RegisterRangeInstruction).startRegister)
        assertEquals("$what: one register", 1, (code[sites.at] as RegisterRangeInstruction).registerCount)
        assertEquals("$what: its answer", Opcode.MOVE_RESULT_OBJECT, code[sites.at + 1].opcode)
        assertEquals("$what: in the sections' register", sites.sections, (code[sites.at + 1] as OneRegisterInstruction).registerA)
        assertEquals("$what: then the return", Opcode.RETURN_OBJECT, code[sites.at + 2].opcode)
        assertEquals("$what: of the answer", sites.sections, (code[sites.at + 2] as OneRegisterInstruction).registerA)
        assertEquals("$what: hooks", 1, code.count { it.referenceText() == KEEP_SECTIONS })
    }

    /**
     * The tile stub tests for each kind of tile in turn, casts it, reads its post and has the post
     * stub date it, and answers that; past the last kind it answers null.
     */
    private fun assertTileStubFilled(what: String, context: BytecodePatchContext, sites: SearchTileSites) {
        val stub = context.mutableClassDefBy(SEARCH_DATE_READER).methods.single { it.name == TILE_TAKEN_AT_STUB }
        val code = stub.code()
        val written = stub.implementation!!.instructions.toList()
        sites.posts.forEachIndexed { kind, field ->
            val at = kind * 7
            assertEquals("$what $kind: the class test", Opcode.INSTANCE_OF, code[at].opcode)
            assertEquals("$what $kind: of the tile's class", field.substringBefore("->"), (code[at].reference() as TypeReference).type)
            assertEquals("$what $kind: tested", Opcode.IF_EQZ, code[at + 1].opcode)
            assertEquals("$what $kind: else the next kind", at + 7, (written[at + 1] as BuilderOffsetInstruction).target.location.index)
            assertEquals("$what $kind: cast", Opcode.CHECK_CAST, code[at + 2].opcode)
            assertEquals("$what $kind: its post", Opcode.IGET_OBJECT, code[at + 3].opcode)
            assertEquals("$what $kind: the field", field, (code[at + 3].reference() as FieldReference).toString())
            assertEquals("$what $kind: dated", "$SEARCH_DATE_READER->$TAKEN_AT_STUB$TAKEN_AT_SHAPE", code[at + 4].referenceText())
            assertEquals("$what $kind: its answer", Opcode.MOVE_RESULT_OBJECT, code[at + 5].opcode)
            assertEquals("$what $kind: answered", Opcode.RETURN_OBJECT, code[at + 6].opcode)
        }
        val end = sites.posts.size * 7
        assertEquals("$what: null otherwise", Opcode.CONST_4, code[end].opcode)
        assertEquals("$what: answered too", Opcode.RETURN_OBJECT, code[end + 1].opcode)
        assertEquals("$what: two registers", 2, stub.implementation!!.registerCount)
    }

    /** The section stub tests for a section, casts it and answers its tiles; anything else gets null. */
    private fun assertSectionStubFilled(what: String, context: BytecodePatchContext, sites: SearchTileSites) {
        val stub = context.mutableClassDefBy(SEARCH_DATE_READER).methods.single { it.name == SECTION_TILES_STUB }
        val code = stub.code()
        val written = stub.implementation!!.instructions.toList()
        val sectionType = sites.tiles.substringBefore("->")
        assertEquals("$what: the class test", Opcode.INSTANCE_OF, code[0].opcode)
        assertEquals("$what: of the section's class", sectionType, (code[0].reference() as TypeReference).type)
        assertEquals("$what: tested", Opcode.IF_EQZ, code[1].opcode)
        assertEquals("$what: anything else goes to null", 5, (written[1] as BuilderOffsetInstruction).target.location.index)
        assertEquals("$what: cast", Opcode.CHECK_CAST, code[2].opcode)
        assertEquals("$what: its tiles", Opcode.IGET_OBJECT, code[3].opcode)
        assertEquals("$what: the field", sites.tiles, (code[3].reference() as FieldReference).toString())
        assertEquals("$what: answered", Opcode.RETURN_OBJECT, code[4].opcode)
        assertEquals("$what: null otherwise", Opcode.CONST_4, code[5].opcode)
        assertEquals("$what: answered too", Opcode.RETURN_OBJECT, code[6].opcode)
        assertEquals("$what: two registers", 2, stub.implementation!!.registerCount)
    }

    /**
     * The place stub casts the section and the tile, asks the section for the tile's place and
     * answers a new int[4] of its row and column, then the rows tall and columns wide of the tile's size.
     */
    private fun assertPlaceStubFilled(what: String, context: BytecodePatchContext, sites: SearchTileSites) {
        val stub = context.mutableClassDefBy(SEARCH_DATE_READER).methods.single { it.name == TILE_PLACE_STUB }
        val code = stub.code()
        assertEquals("$what: six registers", 6, stub.implementation!!.registerCount)
        assertEquals("$what: the section cast", sites.tiles.substringBefore("->"), (code[0].reference() as TypeReference).type)
        assertEquals("$what: of the first parameter", 4, (code[0] as OneRegisterInstruction).registerA)
        assertEquals("$what: the tile cast", sites.tile, (code[1].reference() as TypeReference).type)
        assertEquals("$what: of the second", 5, (code[1] as OneRegisterInstruction).registerA)
        assertEquals("$what: the place read", sites.place, code[2].referenceText())
        assertEquals("$what: of the tile in the section", listOf(4, 5), (code[2] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD) })
        assertEquals("$what: the place", Opcode.MOVE_RESULT_OBJECT, code[3].opcode)
        assertEquals("$what: four numbers", Opcode.NEW_ARRAY, code[5].opcode)
        assertEquals("$what: of ints", "[I", (code[5].reference() as TypeReference).type)
        val reads = code.filter { it.opcode == Opcode.IGET || it.opcode == Opcode.IGET_OBJECT }.map { (it.reference() as FieldReference).toString() }
        assertEquals("$what: what it reads", listOf(sites.row, sites.column, sites.size, sites.tall, sites.wide), reads)
        val off = code.withIndex().single { it.value.opcode == Opcode.IGET_OBJECT }
        assertEquals("$what: the size off the tile", 5, (off.value as TwoRegisterInstruction).registerB)
        // Each number goes in its slot: the read, the slot's index, then the store of that read there.
        val stores = code.withIndex().filter { it.value.opcode == Opcode.APUT }
        assertEquals("$what: four stores", 4, stores.size)
        stores.forEachIndexed { slot, (at, store) ->
            val value = code[at - 2] as TwoRegisterInstruction
            val index = code[at - 1] as NarrowLiteralInstruction
            assertEquals("$what $slot: a number read", Opcode.IGET, code[at - 2].opcode)
            assertEquals("$what $slot: its slot", slot, index.narrowLiteral)
            assertEquals("$what $slot: the read stored", value.registerA, (store as ThreeRegisterInstruction).registerA)
            assertEquals("$what $slot: in the array", 1, store.registerB)
            assertEquals("$what $slot: at its slot", (code[at - 1] as OneRegisterInstruction).registerA, store.registerC)
        }
        val answer = code.indexOfFirst { it.opcode == Opcode.RETURN_OBJECT }
        assertEquals("$what: the array answered", 1, (code[answer] as OneRegisterInstruction).registerA)
        assertEquals("$what: after the last store", stores.last().index + 1, answer)
    }

    /** The cell stub makes Instagram's place from the row and column handed in and answers it. */
    private fun assertCellStubFilled(what: String, context: BytecodePatchContext, sites: SearchTileSites) {
        val stub = context.mutableClassDefBy(SEARCH_DATE_READER).methods.single { it.name == CELL_STUB }
        val code = stub.code()
        assertEquals("$what: three registers", 3, stub.implementation!!.registerCount)
        assertEquals("$what: a new place", Opcode.NEW_INSTANCE, code[0].opcode)
        assertEquals("$what: of the place's class", sites.cell, (code[0].reference() as TypeReference).type)
        assertEquals("$what: made", "${sites.cell}-><init>(II)V", code[1].referenceText())
        val made = code[1] as FiveRegisterInstruction
        assertEquals("$what: from the row and column", listOf(0, 1, 2), listOf(made.registerC, made.registerD, made.registerE))
        assertEquals("$what: answered", Opcode.RETURN_OBJECT, code[2].opcode)
        assertEquals("$what: the new place", 0, (code[2] as OneRegisterInstruction).registerA)
    }

    /**
     * The section stub makes a section with Instagram's constructor from the tiles, places and rows
     * handed in and every other part read off the section it's made like, and answers it.
     */
    private fun assertMadeStubFilled(what: String, context: BytecodePatchContext, sites: SearchTileSites) {
        val stub = context.mutableClassDefBy(SEARCH_DATE_READER).methods.single { it.name == SECTION_STUB }
        val code = stub.code()
        val parts = sites.madeFrom.size
        val sectionType = sites.tiles.substringBefore("->")
        assertEquals("$what: the constructor's registers and four", parts + 5, stub.implementation!!.registerCount)
        assertTrue("$what: a register for each part", parts + 4 <= 15)
        val like = parts + 1
        assertEquals("$what: the section it's made like cast", sectionType, (code[0].reference() as TypeReference).type)
        assertEquals("$what: the first parameter", like, (code[0] as OneRegisterInstruction).registerA)
        assertEquals("$what: a new section", Opcode.NEW_INSTANCE, code[1].opcode)
        assertEquals("$what: of the section's class", sectionType, (code[1].reference() as TypeReference).type)
        assertEquals("$what: in the first register", 0, (code[1] as OneRegisterInstruction).registerA)
        sites.madeFrom.forEachIndexed { index, part ->
            val step = code[2 + index]
            assertEquals("$what $index: into its register", index + 1, (step as TwoRegisterInstruction).registerA)
            when (part) {
                "Ljava/util/List;" -> assertEquals("$what $index: the tiles", Opcode.MOVE_OBJECT to like + 1, step.opcode to step.registerB)
                "Ljava/util/Map;" -> assertEquals("$what $index: the places", Opcode.MOVE_OBJECT to like + 2, step.opcode to step.registerB)
                "I" -> assertEquals("$what $index: the rows", Opcode.MOVE to like + 3, step.opcode to step.registerB)
                else -> {
                    assertEquals("$what $index: read", Opcode.IGET_OBJECT to like, step.opcode to step.registerB)
                    assertEquals("$what $index: off the section", part, (step.reference() as FieldReference).toString())
                }
            }
        }
        val made = code[2 + parts]
        assertEquals("$what: made", Opcode.INVOKE_DIRECT_RANGE, made.opcode)
        assertEquals("$what: by Instagram's constructor", sites.made, made.referenceText())
        assertEquals("$what: from the new section up", 0 to parts + 1, (made as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
        assertEquals("$what: answered", Opcode.RETURN_OBJECT, code[3 + parts].opcode)
        assertEquals("$what: the new section", 0, (code[3 + parts] as OneRegisterInstruction).registerA)
    }

    /** Whether the patch wrote this stub: the extension's own answer null touches no class, field or method. */
    private fun Method.isFilled(): Boolean = name != "<init>" && code().any { it is ReferenceInstruction }

    /** At the walk: the copied list's register handed to the extension, then Instagram's own ask for its iterator. */
    private fun assertListHandedOver(what: String, method: Method, sites: SearchDateSites) {
        val code = method.code()
        assertEquals("$what: the call", Opcode.INVOKE_STATIC_RANGE, code[sites.at].opcode)
        assertEquals("$what: the hook", KEEP_POSTS, code[sites.at].referenceText())
        assertEquals("$what: the list", sites.list, (code[sites.at] as RegisterRangeInstruction).startRegister)
        assertEquals("$what: one register", 1, (code[sites.at] as RegisterRangeInstruction).registerCount)
        val walk = code[sites.at + 1]
        assertEquals("$what: then the walk", Opcode.INVOKE_INTERFACE, walk.opcode)
        assertEquals("$what: of a list", "Ljava/util/List;->iterator()Ljava/util/Iterator;", walk.referenceText())
        assertEquals("$what: of the same list", sites.list, (walk as FiveRegisterInstruction).registerC)
        assertEquals("$what: hooks", 1, code.count { it.referenceText() == KEEP_POSTS })
    }

    /**
     * The stub tests for a post of its class, asks the tree static for its tree and the tree for the
     * key's long, and answers that; anything else gets null.
     */
    private fun assertStubFilled(what: String, context: BytecodePatchContext, sites: SearchDateSites) {
        val stub = context.stub()
        val code = stub.code()
        assertEquals("$what: the class test", Opcode.INSTANCE_OF, code[0].opcode)
        assertEquals("$what: of the post's class", sites.post, (code[0].reference() as TypeReference).type)
        assertEquals("$what: tested", Opcode.IF_EQZ, code[1].opcode)
        assertEquals("$what: cast", Opcode.CHECK_CAST, code[2].opcode)
        assertEquals("$what: the tree", sites.tree, code[3].referenceText())
        assertEquals("$what: its register", Opcode.MOVE_RESULT_OBJECT, code[4].opcode)
        assertEquals("$what: the key", Opcode.CONST, code[5].opcode)
        assertEquals("$what: taken_at's hash", key, (code[5] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("$what: the read", sites.longRead, code[6].referenceText())
        assertEquals("$what: its answer", Opcode.MOVE_RESULT_OBJECT, code[7].opcode)
        assertEquals("$what: answered", Opcode.RETURN_OBJECT, code[8].opcode)
        assertEquals("$what: null otherwise", Opcode.CONST_4, code[9].opcode)
        assertEquals("$what: answered too", Opcode.RETURN_OBJECT, code[10].opcode)
        val written = stub.implementation!!.instructions.toList()
        assertEquals("$what: anything else goes to null", 9, (written[1] as BuilderOffsetInstruction).target.location.index)
        assertEquals("$what: three registers", 3, stub.implementation!!.registerCount)
    }

    private fun BytecodePatchContext.stub(): Method =
        mutableClassDefBy(SEARCH_DATE_READER).methods.single { it.name == TAKEN_AT_STUB }

    /**
     * Shaped like 457's: an instance builder loading the marker that takes the session first and a
     * search context, copies a grid unit's items' posts into a new list in one loop and then walks
     * that list for the tiles, a public post class, a public static handing a post its tree, the
     * tree's public interface with its read of an optional long by a key's hash, a method reading a
     * post's taken_at that way, plus the extension's reader. With [oneCall] the loop is 458's, where
     * one static of the item's class does the next, the cast and the read of the post.
     */
    private fun classes(
        builders: Int = 1,
        copies: Int = 1,
        walks: Boolean = true,
        listOverwritten: Boolean = false,
        walkJumpedTo: Boolean = false,
        postPublic: Boolean = true,
        reads: Int = 1,
        treesPublic: Boolean = true,
        treeInterface: Boolean = true,
        reader: Boolean = true,
        oneCall: String = "",
    ): List<ClassDef> {
        val next = listOf(
            "invoke-interface {v2}, Ljava/util/Iterator;->next()Ljava/lang/Object;",
            "move-result-object v3",
        )
        val copy = if (copies == 0) {
            next + listOf("invoke-interface {v1, v3}, Ljava/util/List;->add(Ljava/lang/Object;)Z")
        } else if (oneCall.isNotEmpty()) {
            listOf(
                "invoke-static {v2}, $item->A01(Ljava/util/Iterator;)$post",
                "move-result-object v3",
                "invoke-interface {v1, v3}, Ljava/util/List;->add(Ljava/lang/Object;)Z",
            )
        } else {
            next + listOf(
                "check-cast v3, $item",
                "invoke-virtual {v3}, $item->A00()$post",
                "move-result-object v3",
                "invoke-interface {v1, v3}, Ljava/util/List;->add(Ljava/lang/Object;)Z",
            )
        }
        val tile = if (copies == 2) {
            listOf(
                "check-cast v3, $item",
                "invoke-virtual {v3}, $item->A00()$post",
                "move-result-object v3",
                "invoke-interface {v4, v3}, Ljava/util/List;->add(Ljava/lang/Object;)Z",
            )
        } else {
            listOf("invoke-interface {v4, v3}, Ljava/util/List;->add(Ljava/lang/Object;)Z")
        }
        val tiles = listOf(
            "new-instance v4, Ljava/util/ArrayList;",
            "invoke-direct {v4}, Ljava/util/ArrayList;-><init>()V",
        )
        val body = listOf(
            "const-string v0, \"$END_OF_SERP_RECOMMENDATION\"",
            "new-instance v1, Ljava/util/ArrayList;",
            "invoke-direct {v1}, Ljava/util/ArrayList;-><init>()V",
        ) + (if (walkJumpedTo) tiles else emptyList()) + listOf(
            "invoke-virtual {p2}, $unit->A00()Ljava/util/List;",
            "move-result-object v2",
            "invoke-interface {v2}, Ljava/util/List;->iterator()Ljava/util/Iterator;",
            "move-result-object v2",
            ":copy",
            "invoke-interface {v2}, Ljava/util/Iterator;->hasNext()Z",
            "move-result v3",
            "if-eqz v3, :walk",
        ) + copy + listOf(
            "goto :copy",
            ":walk",
        ) + (if (walkJumpedTo) emptyList() else tiles) + listOfNotNull(
            if (listOverwritten) "move-object v1, v4" else null,
            "invoke-interface {${if (walks) "v1" else "v4"}}, Ljava/util/List;->iterator()Ljava/util/Iterator;",
            "move-result-object v2",
            ":tiles",
            "invoke-interface {v2}, Ljava/util/Iterator;->hasNext()Z",
            "move-result v3",
            "if-eqz v3, :done",
            "invoke-interface {v2}, Ljava/util/Iterator;->next()Ljava/lang/Object;",
            "move-result-object v3",
        ) + tile + listOf(
            "goto :tiles",
            ":done",
            "return-object v4",
        )
        // 458's static doing the loop's steps for it, or one casting the iterator instead of what it handed over.
        val itemsPost = listOf(
            "invoke-interface {p0}, Ljava/util/Iterator;->next()Ljava/lang/Object;",
            "move-result-object ${if (oneCall == "another register") "v0" else "p0"}",
            "check-cast p0, $item",
            "invoke-virtual {p0}, $item->A00()$post",
            "move-result-object p0",
            "return-object p0",
        ).joinToString("\n")
        val builder = { owner: String -> method(owner, "A02", builderParameters, "Ljava/util/List;", 5, instance, body.joinToString("\n")) }
        val read = { call: String, owner: String ->
            """
                invoke-static {p0}, $call
                move-result-object v0
                const v1, $key
                invoke-interface {v0, v1}, $owner->CuU(I)Ljava/lang/Long;
                move-result-object v0
                return-object v0
            """
        }
        val readers = listOfNotNull(
            if (reads > 0) method(postTime, "A00", listOf(post), "Ljava/lang/Long;", 2, static, read(treeCall, tree)) else null,
            if (reads > 1) method(postTime, "A01", listOf(post), "Ljava/lang/Long;", 2, static, read(otherTreeCall, otherTree)) else null,
        )
        val treeFlags = if (treeInterface) {
            AccessFlags.PUBLIC.value or AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value
        } else {
            AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value
        }
        val abstractRead = { owner: String ->
            ImmutableMethod(owner, "CuU", listOf(ImmutableMethodParameter("I", null, null)), "Ljava/lang/Long;",
                AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, null, null, null)
        }
        val treeStatics = listOf(
            method(trees, "A00", listOf(post), tree, 1, static, "const/4 v0, 0x0\nreturn-object v0"),
            method(trees, "A01", listOf(post), otherTree, 1, static, "const/4 v0, 0x0\nreturn-object v0"),
        )
        return listOfNotNull(
            if (builders > 0) classDef(grid, listOf(builder(grid))) else null,
            if (builders > 1) classDef(otherGrid, listOf(builder(otherGrid))) else null,
            classDef(
                item,
                listOfNotNull(
                    method(item, "A00", emptyList(), post, 1, instance, "const/4 v0, 0x0\nreturn-object v0"),
                    if (oneCall.isEmpty()) null else method(item, "A01", listOf("Ljava/util/Iterator;"), post, 1, static, itemsPost),
                ),
            ),
            classDef(post, emptyList(), flags = if (postPublic) instance else AccessFlags.FINAL.value),
            classDef(trees, treeStatics, flags = if (treesPublic) instance else AccessFlags.FINAL.value),
            classDef(tree, listOf(abstractRead(tree)), flags = treeFlags),
            classDef(otherTree, listOf(abstractRead(otherTree)), flags = AccessFlags.PUBLIC.value or AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value),
            if (readers.isNotEmpty()) classDef(postTime, readers) else null,
            if (reader) ExtensionDex.classDef(SEARCH_DATE_READER) else null,
        )
    }

    /**
     * The real build's classes the patch reads: the ones loading the marker (pools included), every
     * class loading taken_at's hash, and the classes a read of that hash names: the static handing a
     * post its tree, the post's class and the tree's interface. Plus the extension's reader.
     */
    private fun realClasses(bundle: File): List<ClassDef> {
        val loading = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, END_OF_SERP_RECOMMENDATION))
        val have = loading.mapTo(HashSet()) { it.type }
        val reading = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                if (classDef.type !in have && classDef.methods.any { it.loadsKey() }) {
                    reading += ImmutableClassDef.of(classDef)
                    have += classDef.type
                }
            }
        }
        val named = HashSet<String>()
        // 458's builder has one static of the item's class read each post off the loop's iterator.
        for (call in loading.flatMap { it.methods }.flatMap { it.code() }) {
            val handed = call.takeIf { it.opcode == Opcode.INVOKE_STATIC }?.reference() as? MethodReference ?: continue
            if (handed.parameterTypes.map(CharSequence::toString) == listOf("Ljava/util/Iterator;")) named += handed.definingClass
        }
        for (method in (loading + reading).flatMap { it.methods }) {
            val code = method.code()
            for (at in code.indices) {
                if (!code[at].isKey()) continue
                val call = code.getOrNull(at - 2)?.takeIf { it.opcode == Opcode.INVOKE_STATIC }?.reference() as? MethodReference ?: continue
                named += call.definingClass
                named += call.returnType
                named += call.parameterTypes.map(CharSequence::toString)
            }
        }
        val found = loading + reading + FixtureDex.classes(bundle, named.filterTo(HashSet()) { it.startsWith("L") && it !in have }).values
        return found + ExtensionDex.classDef(SEARCH_DATE_READER)
    }

    /**
     * Shaped like 457's For you tab: [classes] plus, in a class loading top_serp, an instance setter
     * taking a list and a boolean, which null checks the list, then walks it and tells a reel tile,
     * a post tile and a header apart by instance-of, reading the post off the first two and a
     * string off the header, and a static section builder taking a section and the class, loading
     * top_serp, reading the section's tiles and answering a list from a call; the same setter in a
     * class not loading top_serp; the tile and section classes with their public fields, the
     * section's constructor and its read of a tile's place, the place made from a row and a column,
     * the tile with its size and the size made from its spans and ratio; and the extension's reader,
     * with or without each stub.
     */
    private fun tileClasses(
        setters: Int = 1,
        fieldPublic: Boolean = true,
        kindPublic: Boolean = true,
        builders: Int = 1,
        returns: Int = 1,
        returnJumpedTo: Boolean = false,
        sectionPublic: Boolean = true,
        sectionLists: Int = 1,
        readsTiles: Boolean = true,
        reader: Boolean = true,
        without: String? = null,
        sectionInits: Int = 1,
        initPublic: Boolean = true,
        initMaps: Int = 1,
        storesTiles: Boolean = true,
        layoutPublic: Boolean = true,
        places: Int = 1,
        placePublic: Boolean = true,
        columnPublic: Boolean = true,
        sizes: Int = 1,
        widePublic: Boolean = true,
    ): List<ClassDef> {
        val setter = { owner: String ->
            val body = listOf(
                "invoke-static {p1}, $checks->A00(Ljava/lang/Object;)V",
                "invoke-interface {p1}, Ljava/util/List;->iterator()Ljava/util/Iterator;",
                "move-result-object v0",
                ":loop",
                "invoke-interface {v0}, Ljava/util/Iterator;->hasNext()Z",
                "move-result v1",
                "if-eqz v1, :done",
                "invoke-interface {v0}, Ljava/util/Iterator;->next()Ljava/lang/Object;",
                "move-result-object v1",
                "instance-of v2, v1, $reelTile",
                "if-eqz v2, :post",
                "check-cast v1, $reelTile",
                "iget-object v1, v1, $reelTile->A05:$post",
                "goto :loop",
                ":post",
                "instance-of v2, v1, $postTile",
                "if-eqz v2, :header",
                "check-cast v1, $postTile",
                "iget-object v1, v1, $postTile->A01:$post",
                "goto :loop",
                ":header",
                "instance-of v2, v1, $headerTile",
                "if-eqz v2, :loop",
                "check-cast v1, $headerTile",
                "iget-object v1, v1, $headerTile->A00:Ljava/lang/String;",
                "goto :loop",
                ":done",
                "return-void",
            )
            method(owner, "A2g", listOf("Ljava/util/List;", "Z"), "V", 3, instance, body.joinToString("\n"))
        }
        val builder = { owner: String, name: String ->
            val body = listOfNotNull(
                "const-string v0, \"$TOP_SERP\"",
                if (readsTiles) "iget-object v0, p0, $section->A03:Ljava/util/List;" else "move-object v0, p2",
                if (returnJumpedTo) "if-eqz v0, :answer" else null,
                "invoke-static {v0}, $checks->A01(Ljava/util/List;)Ljava/util/List;",
                "move-result-object v0",
                if (returns > 1) "if-nez v0, :answer" else null,
                if (returns > 1) "return-object p2" else null,
                ":answer",
                "return-object v0",
            )
            method(owner, name, sectionBuilderParameters, "Ljava/util/List;", 1, static, body.joinToString("\n"))
        }
        val surface = { owner: String -> method(owner, "A01", emptyList(), "Ljava/lang/String;", 1, instance, "const-string v0, \"$TOP_SERP\"\nreturn-object v0") }
        val field = { owner: String, name: String, type: String, isPublic: Boolean ->
            ImmutableField(owner, name, type, if (isPublic) instance else AccessFlags.FINAL.value, null, null, null)
        }
        val extensionReader = ExtensionDex.classDef(SEARCH_DATE_READER).let { stock ->
            if (without == null) stock else classDef(stock.type, stock.methods.filter { it.name != without }, flags = stock.accessFlags)
        }
        // The section is made from the layout and search context it keeps, its tiles, their places and its rows.
        val madeParts = listOf(layoutType, RESULTS_SEARCH_CONTEXT, "Ljava/util/List;") + List(initMaps) { "Ljava/util/Map;" } + "I"
        val madeStores = listOf("A01:$layoutType", "A02:$RESULTS_SEARCH_CONTEXT", if (storesTiles) "A03:Ljava/util/List;" else null) +
            List(initMaps) { "A04:Ljava/util/Map;" } + "A00:I"
        val sectionInit = { parameters: List<String> ->
            val stores = madeStores.take(parameters.size).mapIndexedNotNull { at, field ->
                field?.let { (if (it.endsWith(":I")) "iput" else "iput-object") + " p${at + 1}, p0, $section->$it" }
            }
            method(section, "<init>", parameters, "V", 0, if (initPublic) initFlags else AccessFlags.CONSTRUCTOR.value, (stores + "return-void").joinToString("\n"))
        }
        val placeRead = { name: String ->
            val body = "iget-object v0, p0, $section->A04:Ljava/util/Map;\n" +
                "invoke-interface {v0, p1}, Ljava/util/Map;->get(Ljava/lang/Object;)Ljava/lang/Object;\n" +
                "move-result-object v0\ncheck-cast v0, $cellType\nreturn-object v0"
            method(section, name, listOf(tileBase), cellType, 1, if (placePublic) instance else AccessFlags.FINAL.value, body)
        }
        val sectionMethods = List(sectionInits) { if (it == 0) sectionInit(madeParts) else sectionInit(madeParts.dropLast(1)) } +
            List(places) { placeRead("A0${it}") }
        val cellInit = method(cellType, "<init>", listOf("I", "I"), "V", 0, initFlags,"iput p1, p0, $cellType->A01:I\niput p2, p0, $cellType->A00:I\nreturn-void")
        val cellFields = listOf(field(cellType, "A00", "I", columnPublic), field(cellType, "A01", "I", true))
        // A tile's size keeps its aspect ratio, two spans of its own, its rows tall and its columns wide.
        val sizeStores = listOf("A03:I", "A01:I", "A04:I", "A02:I", "A00:F")
        val sizeInit = method(
            sizeType, "<init>", listOf("I", "I", "I", "I", "F"), "V", 0, initFlags,
            (sizeStores.mapIndexed { at, store -> "iput p${at + 1}, p0, $sizeType->$store" } + "return-void").joinToString("\n"),
        )
        val sizeFields = sizeStores.map { field(sizeType, it.substringBefore(":"), it.substringAfter(":"), it != "A02:I" || widePublic) }
        val tileFields = List(sizes) { field(tileBase, "A0${4 + it}", sizeType, true) }
        val forYouMethods = listOfNotNull(
            setter(forYou),
            surface(forYou),
            if (builders > 0) builder(forYou, "A0F") else null,
            if (builders > 1) builder(forYou, "A0G") else null,
        )
        val sectionFields = listOf(
            field(section, "A00", "I", true),
            field(section, "A01", layoutType, layoutPublic),
            field(section, "A02", RESULTS_SEARCH_CONTEXT, true),
            field(section, "A03", "Ljava/util/List;", true),
            field(section, "A04", "Ljava/util/Map;", true),
        ) + if (sectionLists > 1) listOf(field(section, "A05", "Ljava/util/List;", true)) else emptyList()
        val passThrough = method(checks, "A01", listOf("Ljava/util/List;"), "Ljava/util/List;", 0, static, "return-object p0")
        return classes(reader = false) + listOfNotNull(
            if (setters > 0) classDef(forYou, forYouMethods) else null,
            if (setters > 1) classDef(otherForYou, listOf(setter(otherForYou), surface(otherForYou))) else null,
            classDef(elsewhere, listOf(setter(elsewhere))),
            classDef(checks, listOf(method(checks, "A00", listOf("Ljava/lang/Object;"), "V", 0, static, "return-void"), passThrough)),
            classDef(reelTile, emptyList(), flags = if (kindPublic) instance else AccessFlags.FINAL.value, fields = listOf(field(reelTile, "A05", post, fieldPublic))),
            classDef(postTile, emptyList(), fields = listOf(field(postTile, "A01", post, true))),
            classDef(headerTile, emptyList(), fields = listOf(field(headerTile, "A00", "Ljava/lang/String;", true))),
            classDef(section, sectionMethods, flags = if (sectionPublic) instance else AccessFlags.FINAL.value, fields = sectionFields),
            classDef(layoutType, emptyList()),
            classDef(cellType, listOf(cellInit), fields = cellFields),
            classDef(tileBase, emptyList(), fields = tileFields),
            classDef(sizeType, listOf(sizeInit), fields = sizeFields),
            if (reader) extensionReader else null,
        )
    }

    /**
     * [realClasses] plus the classes loading top_serp (pools included), the classes owning a field
     * of the results post that any of their code reads, the For you tiles among them, and the first
     * parameter's class of each static of theirs answering a list, the For you section among them,
     * then the classes its one-thing reads take and answer (the tile and its place) and the classes
     * of the tile's fields (its size).
     */
    private fun realTileClasses(bundle: File): List<ClassDef> {
        val base = realClasses(bundle)
        val post = PatchContexts.of(base).findSearchDates().post
        val have = base.mapTo(HashSet()) { it.type }
        val serp = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, TOP_SERP)).filter { have.add(it.type) }
        val methods = serp.flatMap { it.methods }
        val owners = methods.asSequence().flatMap { it.code().asSequence() }
            .filter { it.opcode == Opcode.IGET_OBJECT }
            .map { it.reference() as FieldReference }
            .filter { it.type == post }
            .map { it.definingClass }
            .filterTo(HashSet()) { it !in have }
        val sections = methods.asSequence()
            .filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "Ljava/util/List;" }
            .mapNotNull { it.parameterTypes.firstOrNull()?.toString() }
            .filterTo(HashSet()) { it.startsWith("L") }
        val loaded = (base + serp + FixtureDex.classes(bundle, owners + sections.filter { it !in have }).values).toMutableList()
        loaded.forEach { have.add(it.type) }
        val more = { types: Collection<String> ->
            loaded += FixtureDex.classes(bundle, types.filterTo(HashSet()) { it.startsWith("L") && !it.startsWith("Ljava/") && it !in have }).values
            loaded.forEach { have.add(it.type) }
        }
        // The sections' instance reads of one thing name a tile and its place, and a tile's fields its size.
        val reads = loaded.filter { it.type in sections }.flatMap { it.methods }
            .filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.size == 1 }
        more(reads.flatMap { listOf(it.parameterTypes.first().toString(), it.returnType) })
        val tiles = reads.mapTo(HashSet()) { it.parameterTypes.first().toString() }
        more(loaded.filter { it.type in tiles }.flatMap { it.fields }.map { it.type })
        return loaded
    }

    private fun Instruction.isKey(): Boolean = opcode in LITERALS && (this as NarrowLiteralInstruction).narrowLiteral == key

    private fun Method.loadsKey(): Boolean = code().any { it.isKey() }

    private fun method(owner: String, name: String, parameters: List<String>, returns: String, registers: Int, flags: Int, body: String): Method {
        val total = registers + parameters.sumOf { if (it == "J" || it == "D") 2L else 1L }.toInt() + if (AccessFlags.STATIC.isSet(flags)) 0 else 1
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(total, emptyList(), null, null),
            ),
        )
        mutable.addInstructionsWithLabels(0, body.lines().filter { it.isNotBlank() }.joinToString("\n") { it.trim() })
        return ImmutableMethod.of(mutable)
    }

    private fun classDef(type: String, methods: List<Method>, flags: Int = instance, fields: List<Field> = emptyList()): ClassDef =
        ImmutableClassDef(type, flags, "Ljava/lang/Object;", null, null, null, fields, methods)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference

    private fun Instruction.referenceText(): String? = (reference() as? MethodReference)?.toString()

    /** The opcode, with every goto one kind: an insert can push a branch past a plain goto's reach. */
    private fun Instruction.kind(): Opcode = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode
}
