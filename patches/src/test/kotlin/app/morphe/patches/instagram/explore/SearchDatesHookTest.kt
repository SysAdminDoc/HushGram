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
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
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
 * copied list of posts handed to the extension before its walk, and the reader filled with
 * Instagram's own read of a post's taken_at.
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
    }

    /** The hook the patch writes is in the SearchDates the bundle ships, public and static, and the reader has its stub. */
    @Test
    fun theHookAndTheStubAreInTheExtension() {
        val declared = ExtensionDex.classDef(SEARCH_DATES).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$KEEP_POSTS is not in the extension: $declared", KEEP_POSTS.substringAfter("->") in declared)
        val stub = ExtensionDex.classDef(SEARCH_DATE_READER).methods.single { it.name == TAKEN_AT_STUB }
        assertTrue("$TAKEN_AT_STUB static", AccessFlags.STATIC.isSet(stub.accessFlags))
        assertEquals(TAKEN_AT_SHAPE, "(${stub.parameterTypes.joinToString("")})${stub.returnType}")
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
     * post's taken_at that way, plus the extension's reader.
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
    ): List<ClassDef> {
        val copy = if (copies == 0) {
            listOf("invoke-interface {v1, v3}, Ljava/util/List;->add(Ljava/lang/Object;)Z")
        } else {
            listOf(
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
            "invoke-interface {v2}, Ljava/util/Iterator;->next()Ljava/lang/Object;",
            "move-result-object v3",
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
            classDef(item, listOf(method(item, "A00", emptyList(), post, 1, instance, "const/4 v0, 0x0\nreturn-object v0"))),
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

    private fun classDef(type: String, methods: List<Method>, flags: Int = instance): ClassDef =
        ImmutableClassDef(type, flags, "Ljava/lang/Object;", null, null, null, emptyList(), methods)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference

    private fun Instruction.referenceText(): String? = (reference() as? MethodReference)?.toString()

    /** The opcode, with every goto one kind: an insert can push a branch past a plain goto's reach. */
    private fun Instruction.kind(): Opcode = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode
}
