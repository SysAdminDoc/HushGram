/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.reelsort

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.NeutralNativePath
import app.morphe.patches.instagram.reels.origin.USER_KEY
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Search loaded posts (#1095), a part of Sort reels on profiles: on every build of the declared
 * version, the profile's load more and the reels fetcher's fetch of its next page each ask the
 * extension first thing and return when it says to hold the load, and nothing else in either changes.
 * The stubs rebuild the posts grid through its own rebuild and the Reels grid by clearing the rows it
 * keeps and showing them again.
 */
class LoadedPostsSearchHookTest {
    @Test
    fun theGuardsAndStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(LOADED_SEARCH).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$LOADED_SEARCH->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(MAY_LOAD_MORE, MAY_FETCH_MORE)) {
            assertTrue("$hook is not in the extension: $declared", hook in declared)
            assertFalse("a hook takes no boolean", "Z" in hook.substringAfter("(").substringBefore(")"))
        }
        for (stub in listOf("rebuildPosts", "rebuildReels")) {
            assertTrue("$stub is not in the extension: $declared", "$LOADED_SEARCH->$stub(Ljava/lang/Object;)V" in declared)
        }
    }

    @Test
    fun anExtensionWithoutTheGuardsFailsBeforeAnythingChanges() {
        val refused = assertThrows(PatchException::class.java) { PatchContexts.of(emptyList()).let { _ -> findLoadedSearch() } }
        assertTrue(refused.message, refused.message!!.startsWith("$LOADED_SEARCH_PATCH: "))
        assertTrue(refused.message, refused.message!!.contains(LOADED_SEARCH))
    }

    /** A build where a grid moved has no search, and Sort reels on profiles still goes in. */
    @Test
    fun aBuildWithoutTheGridsGoesInWithoutTheSearch() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(LOADED_SEARCH), ExtensionDex.classDef(LOADED_POSTS)))
        val refused = assertThrows(PatchException::class.java) { findLoadedSearch() }
        assertTrue(refused.message, refused.message!!.startsWith("$LOADED_SEARCH_PATCH: "))
        assertNull("the optional part answers nothing rather than failing the patch", loadedSearch())
    }

    @Test
    fun eachDeclaredBuildGuardsTheLoads() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                guards(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildGuardsThemToo() {
        for (base in Fixtures.otherBuilds()) guards(base, base.parentFile.name)
    }

    /** The DexDiff rules holding each guard to its method are in the contracts. */
    @Test
    fun theContractHoldsTheGuards() {
        val contracts = File("../scripts/injected-mutation-contracts.txt").takeIf { it.isFile } ?: File("scripts/injected-mutation-contracts.txt")
        val lines = contracts.readLines().map { it.trim() }
        val loadMore = "in instance (L*;)V pooled holding $PROFILE_LOAD_MORE"
        val fetch = "in instance (Ljava/util/List;)V calling instance LX/*;->*(Ljava/lang/Long;Ljava/lang/String;Ljava/util/List;ZZZ)V " +
            "pooled class-holding AbstractPaginatingClipsItemsFetcher.makeFetchRequest"
        for (rule in listOf(
            "start-call $MAY_LOAD_MORE $loadMore", "once-call $MAY_LOAD_MORE $loadMore",
            "start-call $MAY_FETCH_MORE $fetch", "once-call $MAY_FETCH_MORE $fetch",
        )) {
            assertTrue("no rule: $rule", rule in lines)
        }
    }

    private fun guards(bundle: File, label: String) {
        val loaded = load(bundle)
        val context = PatchContexts.of(loaded + ExtensionDex.classDef(LOADED_POSTS) + ExtensionDex.classDef(LOADED_SEARCH))
        val sites = runCatching { findLoadedSearch() }.getOrElse { throw AssertionError("$label: ${it.message}", it) }

        assertEquals("$label: the profile's screen loads more", "Lcom/instagram/profile/fragment/UserDetailFragment;", sites.loadMore.definingClass)
        val fetcher = context.classDefBy(sites.fetchMore.definingClass)
        assertTrue(
            "$label: the fetcher is the clips fetcher",
            fetcher.methods.any { FixtureDex.loads(it, "AbstractPaginatingClipsItemsFetcher.makeFetchRequest", loaded.associateBy { c -> c.type }) },
        )
        assertEquals("$label: the flag is the grid's", sites.reels.owner, sites.reelsKept.definingClass)
        assertEquals("$label: a boolean", "Z", sites.reelsKept.type)
        assertTrue(
            "$label: the show calls the build",
            sites.reelsShow.code().any { it.methodText() == "${sites.reels.owner}->${sites.reels.method.name}(${sites.reels.owner})Ljava/util/List;" },
        )

        val guarded = listOf(sites.loadMore to MAY_LOAD_MORE, sites.fetchMore to MAY_FETCH_MORE)
        val of = { method: Method ->
            context.mutableClassDefBy(method.definingClass).methods.single {
                it.name == method.name && it.parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString) &&
                    it.returnType == method.returnType
            }
        }
        val before = guarded.map { (method, _) -> NeutralNativePath(of(method)) }

        PatchContexts.on(context) { applyLoadedSearch(sites) }

        guarded.forEachIndexed { n, (target, hook) ->
            val method = of(target)
            val code = method.code()
            val self = method.implementation!!.registerCount - method.parameterTypes.size - 1
            assertEquals("$label: ${target.definingClass}->${target.name} asks first thing", hook, code[0].methodText())
            assertEquals("$label: with itself", self to 1, (code[0] as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
            assertEquals("$label: takes the answer", Opcode.MOVE_RESULT, code[1].opcode)
            assertEquals("$label: and goes on unless it's 0", Opcode.IF_NEZ, code[2].opcode)
            assertEquals("$label: else returns", Opcode.RETURN_VOID, code[3].opcode)
            assertEquals("$label: into a local", 0, (code[1] as OneRegisterInstruction).registerA)
            before[n].assertPreserved("$label: ${target.definingClass}->${target.name}", method, setOf(0, 1, 2, 3))
            assertEquals("$label: one call to the extension", 1, code.count { it.methodText()?.startsWith(LOADED_SEARCH) == true })
        }

        val stubs = context.mutableClassDefBy(LOADED_SEARCH).methods.associateBy { it.name }
        assertTrue(
            "$label: rebuildPosts calls the posts grid's rebuild",
            stubs.getValue("rebuildPosts").code().any { it.methodText() == "${sites.posts.owner}->${sites.posts.method.name}()V" },
        )
        val reels = stubs.getValue("rebuildReels").code()
        assertTrue("$label: rebuildReels clears the kept rows", reels.any { it.opcode == Opcode.IPUT_BOOLEAN && it.fieldText() == sites.reelsKept.text() })
        assertTrue("$label: and shows them again", reels.any { it.methodText() == "${sites.reels.owner}->${sites.reelsShow.name}()V" })
    }

    /**
     * The classes the finders read: Order of loaded posts' (the grids, their items and the post), the
     * classes loading the profile's load more log, and the classes the Reels tab calls a (List)V method
     * on, the fetcher among them.
     */
    private fun load(bundle: File): List<ClassDef> {
        val models = FixtureDex.models(bundle)
        val seeds = (FixtureDex.classesLoading(bundle, POSTS_UPDATE) + FixtureDex.classesLoading(bundle, USER_KEY) +
            FixtureDex.classesLoading(bundle, PROFILE_LOAD_MORE) + FixtureDex.classesLoading(bundle, MOST_VIEWS_SORT)).distinctBy { it.type } +
            FixtureDex.classes(bundle, setOf(models.media) + models.holders).values
        val first = PatchContexts.of(seeds)
        val postItem = postsGrid().itemType
        val grid = reelsGridType()
        val called = reelsTab().methods.flatMap { it.code() }.mapNotNull { it.methodRef() }
            .filter { it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/util/List;") && it.returnType == "V" }
            .map { it.definingClass }.toSet()
        val more = FixtureDex.classes(bundle, setOf(postItem, grid) + called).values.toList()
        val reelItem = PatchContexts.of(seeds + more).let { _ -> reelsBuild(grid) }.itemType
        val item = FixtureDex.classes(bundle, setOf(reelItem)).values.toList()
        val fields = item.flatMap { it.fields }.map { it.type }.filter { it.startsWith("L") }.toSet()
        return (seeds + more + item + FixtureDex.classes(bundle, fields).values).distinctBy { it.type }
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.methodRef(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.methodText(): String? = methodRef()?.let {
        "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}"
    }

    private fun Instruction.fieldText(): String? = ((this as? ReferenceInstruction)?.reference as? FieldReference)?.text()

    private fun FieldReference.text() = "$definingClass->$name:$type"
}
