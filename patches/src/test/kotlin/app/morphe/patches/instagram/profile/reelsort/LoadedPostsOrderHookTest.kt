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
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Order of loaded posts on profiles (#1096), a part of Sort reels on profiles: on every build of the
 * declared version, the posts grid's rebuild and the Reels grid's build of its rows each hand the grid
 * to the extension first thing and the items they've loaded right after reading them, building their
 * rows from what comes back, and nothing else in either method changes. The stubs read an item's post
 * and a post's time, counts and pins.
 */
class LoadedPostsOrderHookTest {
    @Test
    fun theHooksAndStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(LOADED_POSTS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$LOADED_POSTS->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(POSTS_REBUILDING, POSTS_LOADED, REELS_REBUILDING, REELS_LOADED, REELS_SORTED)) {
            assertTrue("$hook is not in the extension: $declared", hook in declared)
            assertFalse("a hook takes no boolean", "Z" in hook.substringAfter("(").substringBefore(")"))
        }
        for (stub in listOf(
            "postMedia", "reelMedia", "takenAt", "likeCount", "commentCount", "gridPins", "reelPins", "playCount", "igPlayCount",
            "viewCount", "tabGridKey", "clipMedia",
        )) {
            assertTrue("$stub is not in the extension: $declared", declared.any { it.startsWith("$LOADED_POSTS->$stub(Ljava/lang/Object;)") })
        }
    }

    @Test
    fun anExtensionWithoutTheHooksFailsBeforeAnythingChanges() {
        val refused = assertThrows(PatchException::class.java) { PatchContexts.of(emptyList()).let { _ -> findLoadedPosts() } }
        assertTrue(refused.message, refused.message!!.startsWith("$LOADED_ORDER_PATCH: "))
        assertTrue(refused.message, refused.message!!.contains(LOADED_POSTS))
    }

    @Test
    fun aBuildWithoutThePostsGridFailsAndSortReelsGoesInWithoutTheOrder() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(LOADED_POSTS)))
        val refused = assertThrows(PatchException::class.java) { findLoadedPosts() }
        assertTrue(refused.message, refused.message!!.contains(POSTS_UPDATE))
        assertFalse("the optional part answers no rather than failing the patch", addLoadedOrder())
    }

    @Test
    fun eachDeclaredBuildHooksBothGrids() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                hooks(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildHooksThemToo() {
        for (base in Fixtures.otherBuilds()) hooks(base, base.parentFile.name)
    }

    /** The DexDiff rules holding each hook to its grid's build are in the contracts. */
    @Test
    fun theContractHoldsTheHooks() {
        val contracts = File("../scripts/injected-mutation-contracts.txt").takeIf { it.isFile } ?: File("scripts/injected-mutation-contracts.txt")
        val lines = contracts.readLines().map { it.trim() }
        val posts = "in instance ()V pooled holding $POSTS_UPDATE"
        val reels = "in static (L*;)Ljava/util/List; pooled class-holding clipsGridItemDefinition"
        val sort = "in static (L*;L*;)V calling instance Ljava/lang/Enum;->ordinal()I pooled class-holding $USER_KEY"
        for (rule in listOf(
            "start-call $POSTS_REBUILDING $posts", "once-call $POSTS_REBUILDING $posts", "once-call $POSTS_LOADED $posts",
            "start-call $REELS_REBUILDING $reels", "once-call $REELS_REBUILDING $reels", "once-call $REELS_LOADED $reels",
            "start-call $REELS_SORTED $sort", "once-call $REELS_SORTED $sort",
        )) {
            assertTrue("no rule: $rule", rule in lines)
        }
    }

    private fun hooks(bundle: File, label: String) {
        val context = PatchContexts.of(load(bundle) + ExtensionDex.classDef(LOADED_POSTS))
        val sites = runCatching { findLoadedPosts() }.getOrElse { throw AssertionError("$label: ${it.message}", it) }
        val media = FixtureDex.models(bundle).media

        assertEquals("$label: the posts grid's item holds the post", media, sites.postMedia.type)
        assertEquals("$label: the Reels item holds a reel", sites.reelClip.type, sites.clipMedia.definingClass)
        assertEquals("$label: which holds the post", media, sites.clipMedia.type)
        // The Reels grid is the one a profile's Reels tab makes with its name.
        val gridClass = context.classDefBy(sites.reels.owner)
        assertTrue("$label: the Reels grid keeps text", gridClass.fields.any { it.type == "Ljava/lang/String;" })

        val grids = listOf(sites.posts to (POSTS_REBUILDING to POSTS_LOADED), sites.reels to (REELS_REBUILDING to REELS_LOADED))
        val of = { grid: LoadedGrid ->
            context.mutableClassDefBy(grid.owner).methods.single {
                it.name == grid.method.name && it.parameterTypes.map(CharSequence::toString) == grid.method.parameterTypes.map(CharSequence::toString) &&
                    it.returnType == grid.method.returnType
            }
        }
        val before = grids.map { (grid, _) -> NeutralNativePath(of(grid)) }
        // The Reels tab switches its sort in its one static (tab, sort)V method, the sort being the enum of Latest and Most viewed.
        val switch = sites.sortSwitch
        val sortType = switch.method.parameterTypes[1].toString()
        assertEquals("$label: the switch is the Reels tab's", PatchContexts.on(context) { reelsTabType() }, switch.method.definingClass)
        assertEquals("$label: and takes the tab", switch.method.definingClass, switch.method.parameterTypes[0].toString())
        val sortClass = context.classDefBy(sortType)
        assertEquals("$label: the sort is an enum", "Ljava/lang/Enum;", sortClass.superclass)
        val names = sortClass.methods.flatMap { it.code() }.mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }
        // Where the build loads the names through a string pool, the finder's pooled read is the check.
        if (MOST_VIEWS_SORT in names) assertTrue("$label: of Latest and Most viewed: $names", "SORT_BY_LATEST" in names)
        assertEquals("$label: the tab's grid is the Reels grid", sites.reels.owner, switch.grid.type)
        assertEquals("$label: the tab keeps the key of the grid it shows", switch.method.definingClass to "Ljava/lang/String;",
            switch.key.definingClass to switch.key.type)
        assertTrue("$label: which the switch writes", switchOfStock(context, switch).any {
            it.opcode == Opcode.IPUT_OBJECT && it.fieldRef() == switch.key.ref()
        })
        val switchOf = {
            context.mutableClassDefBy(switch.method.definingClass).methods.single {
                it.name == switch.method.name && it.parameterTypes.map(CharSequence::toString) == switch.method.parameterTypes.map(CharSequence::toString)
            }
        }
        val switchBefore = NeutralNativePath(switchOf())
        // Read off the stock code apart from the finder: the read is of a List field, and the list is walked with each item cast to the item type.
        for ((grid, _) in grids) {
            val code = of(grid).code()
            val read = code[grid.read]
            assertEquals("$label: ${grid.owner} reads its loaded items off a field", Opcode.IGET_OBJECT, read.opcode)
            assertEquals("$label: a List", "Ljava/util/List;", ((read as ReferenceInstruction).reference as FieldReference).type)
            val casts = code.drop(grid.read).filter { it.opcode == Opcode.CHECK_CAST }
                .map { ((it as ReferenceInstruction).reference as TypeReference).type }
            assertTrue("$label: ${grid.owner} casts its items to ${grid.itemType}", grid.itemType in casts)
        }

        PatchContexts.on(context) { applyLoadedPosts(sites) }

        grids.forEachIndexed { n, (grid, hooks) ->
            val (rebuilding, loaded) = hooks
            val method = of(grid)
            val code = method.code()
            val self = method.implementation!!.registerCount - method.parameterTypes.size - (if (AccessFlags.STATIC.isSet(method.accessFlags)) 0 else 1)
            assertEquals("$label: ${grid.owner} hands itself over first thing", rebuilding, code[0].methodText())
            assertEquals("$label: the grid", self to 1, (code[0] as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
            // The entry hook adds one instruction ahead of the read.
            val read = grid.read + 1
            assertEquals("$label: the read stays", Opcode.IGET_OBJECT, code[read].opcode)
            assertEquals("$label: ${grid.owner} hands over its items right after reading them", loaded, code[read + 1].methodText())
            assertEquals("$label: the items' register", grid.register to 1, (code[read + 1] as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
            assertEquals("$label: and takes the list back", Opcode.MOVE_RESULT_OBJECT, code[read + 2].opcode)
            assertEquals("$label: into the same register", grid.register, (code[read + 2] as OneRegisterInstruction).registerA)
            before[n].assertPreserved("$label: ${grid.owner}->${grid.method.name}", method, setOf(0, read + 1, read + 2))
            val calls = code.count { it.methodText()?.startsWith(LOADED_POSTS) == true }
            assertEquals("$label: ${grid.owner} calls the extension twice", 2, calls)
        }

        val sorted = switchOf()
        val sortCode = sorted.code()
        val registers = sorted.implementation!!.registerCount
        assertEquals("$label: the switch reads the tab's grid first thing", switch.grid.ref(), sortCode[0].fieldRef())
        assertEquals("$label: off the tab, into its first local", 0 to registers - 2,
            (sortCode[0] as TwoRegisterInstruction).let { it.registerA to it.registerB })
        assertEquals("$label: and hands it over with the sort", REELS_SORTED, sortCode[1].methodText())
        assertEquals("$label: the grid, the tab and the sort", listOf(0, registers - 2, registers - 1),
            (sortCode[1] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD, it.registerE).take(it.registerCount) })
        switchBefore.assertPreserved("$label: ${switch.method.definingClass}->${switch.method.name}", sorted, setOf(0, 1))
        assertEquals("$label: the switch calls the extension once", 1, sortCode.count { it.methodText()?.startsWith(LOADED_POSTS) == true })

        val stubs = context.mutableClassDefBy(LOADED_POSTS).methods.associateBy { it.name }
        val postMedia = stubs.getValue("postMedia").code()
        assertTrue("$label: postMedia checks the item's type", postMedia.any { it.typeText() == sites.posts.itemType && it.opcode == Opcode.INSTANCE_OF })
        assertTrue("$label: and reads its post", postMedia.any { it.fieldRef() == sites.postMedia.ref() })
        val reelMedia = stubs.getValue("reelMedia").code()
        assertTrue("$label: reelMedia checks the item's type", reelMedia.any { it.typeText() == sites.reels.itemType && it.opcode == Opcode.INSTANCE_OF })
        assertTrue("$label: reads its reel", reelMedia.any { it.fieldRef() == sites.reelClip.ref() })
        assertTrue("$label: and the reel's post", reelMedia.any { it.fieldRef() == sites.clipMedia.ref() })
        val clipMedia = stubs.getValue("clipMedia").code()
        assertTrue("$label: clipMedia checks it's a reel", clipMedia.any { it.typeText() == sites.clipMedia.definingClass && it.opcode == Opcode.INSTANCE_OF })
        assertTrue("$label: and reads its post", clipMedia.any { it.fieldRef() == sites.clipMedia.ref() })
        val tabGridKey = stubs.getValue("tabGridKey").code()
        assertTrue("$label: tabGridKey checks it's the tab", tabGridKey.any { it.typeText() == switch.method.definingClass && it.opcode == Opcode.INSTANCE_OF })
        assertTrue("$label: and reads its key", tabGridKey.any { it.fieldRef() == switch.key.ref() })
        for (stub in listOf("takenAt", "likeCount", "commentCount", "gridPins", "reelPins", "playCount", "igPlayCount", "viewCount")) {
            val getter = sites.getters.getValue(stub)
            assertTrue("$label: $stub calls the post's getter", stubs.getValue(stub).code().any { it.methodText() == "$media->${getter.name}()${getter.returnType}" })
        }
    }

    /**
     * The classes the finder reads: those loading the posts grid's log and the Reels tab's argument,
     * the post and its holders, the posts grid's item, the Reels grid, its item and the item's fields,
     * each read off the stock code as the step before brings it in.
     */
    private fun load(bundle: File): List<ClassDef> {
        val models = FixtureDex.models(bundle)
        val seeds = (FixtureDex.classesLoading(bundle, POSTS_UPDATE) + FixtureDex.classesLoading(bundle, USER_KEY) +
            FixtureDex.classesLoading(bundle, MOST_VIEWS_SORT)).distinctBy { it.type } +
            FixtureDex.classes(bundle, setOf(models.media) + models.holders).values
        val first = PatchContexts.of(seeds)
        val postItem = postsGrid().itemType
        val grid = reelsGridType()
        val more = FixtureDex.classes(bundle, setOf(postItem, grid)).values.toList()
        val reelItem = PatchContexts.of(seeds + more).let { _ -> reelsBuild(grid) }.itemType
        val item = FixtureDex.classes(bundle, setOf(reelItem)).values.toList()
        val fields = item.flatMap { it.fields }.map { it.type }.filter { it.startsWith("L") }.toSet()
        return (seeds + more + item + FixtureDex.classes(bundle, fields).values).distinctBy { it.type }
    }

    /** The sort switch's code as the build has it, read before the patch goes in. */
    private fun switchOfStock(context: app.morphe.patcher.patch.BytecodePatchContext, switch: ReelsSortSwitch): List<Instruction> =
        context.classDefBy(switch.method.definingClass).methods.single {
            it.name == switch.method.name && it.parameterTypes.map(CharSequence::toString) == switch.method.parameterTypes.map(CharSequence::toString)
        }.code()

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.methodText(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.let {
        "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}"
    }

    private fun Instruction.typeText(): String? = ((this as? ReferenceInstruction)?.reference as? TypeReference)?.type

    private fun Instruction.fieldRef(): String? = ((this as? ReferenceInstruction)?.reference as? FieldReference)?.let {
        "${it.definingClass}->${it.name}:${it.type}"
    }

    private fun com.android.tools.smali.dexlib2.iface.Field.ref() = "$definingClass->$name:$type"
}
