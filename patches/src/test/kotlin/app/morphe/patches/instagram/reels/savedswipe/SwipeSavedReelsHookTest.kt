/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.savedswipe

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.direct.reels.VIEWER_CONFIG
import app.morphe.patches.instagram.direct.reels.VIEWER_SOURCE
import app.morphe.patches.instagram.feed.back.enumConstantName
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Swipe through saved reels (#983): the factory every feed post's Reels viewer is built by hands the
 * extension its fragment first and the builder it answers, and the saved viewer bridge builds the
 * Saved reels tab's viewer with the fields Instagram's own build hands the config.
 */
class SwipeSavedReelsHookTest {
    private val fragment = "Landroidx/fragment/app/Fragment;"
    private val session = "Lcom/instagram/common/session/UserSession;"
    private val bundleType = "Landroid/os/Bundle;"
    private val writes = setOf(Opcode.IPUT, Opcode.IPUT_OBJECT, Opcode.IPUT_BOOLEAN)
    private val branches = setOf(
        Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32, Opcode.IF_EQ, Opcode.IF_NE, Opcode.IF_LT, Opcode.IF_GE, Opcode.IF_GT,
        Opcode.IF_LE, Opcode.IF_EQZ, Opcode.IF_NEZ, Opcode.IF_LTZ, Opcode.IF_GEZ, Opcode.IF_GTZ, Opcode.IF_LEZ,
    )

    /** The hooks and the bridges the patch writes are in the SavedReels the bundle ships, public and static. */
    @Test
    fun theHooksAndBridgesAreInTheExtension() {
        val declared = ExtensionDex.classDef(SAVED_REELS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        val wanted = listOf(SAVED_REELS_OPENING, SAVED_REELS_OPENED).map { it.substringAfter("->") } + listOf(
            "viewerSource(Ljava/lang/Object;)Ljava/lang/Object;",
            "viewerModule(Ljava/lang/Object;)Ljava/lang/String;",
            "feedConfig(Ljava/lang/Object;)Ljava/lang/Object;",
            "collectionId(Ljava/lang/Object;)Ljava/lang/String;",
            "collectionType(Ljava/lang/Object;)Ljava/lang/Object;",
            "savedViewer(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Object;",
        )
        for (hook in wanted) assertTrue("$hook is not in the extension: $declared", hook in declared)
    }

    @Test
    fun aBuildWithoutTheFactoryFailsBeforeAnythingChanges() {
        val context = PatchContexts.of(listOf(ImmutableClassDef.of(ExtensionDex.classDef(SAVED_REELS))))
        val failure = assertThrows(PatchException::class.java) { context.findSavedReelsOpen() }
        assertTrue(failure.message, failure.message!!.contains("0 methods take a fragment first and a viewer source"))
    }

    @Test
    fun eachDeclaredBuildOpensSavedReelsAsTheSavedTab() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                opens(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildOpensSavedReelsAsTheSavedTabToo() {
        for (base in Fixtures.otherBuilds()) opens(base, base.parentFile.name)
    }

    /**
     * The factory loading [FACTORY_MODULE] with everything the finder reads: its builder, the viewer's
     * config and source, the fragment, the saved feed's config, its collection and the collection's
     * type, and the string pools they ask.
     */
    private fun opens(bundle: File, label: String) {
        val loading = FixtureDex.classesLoading(bundle, FACTORY_MODULE)
        val answers = loading.flatMap { it.methods }.filter { it.parameterTypes.firstOrNull()?.toString() == fragment }
            .map { it.returnType }.filter { it.startsWith("L") }.toSet()
        val named = FixtureDex.classes(bundle, answers + setOf(VIEWER_CONFIG, VIEWER_SOURCE, fragment, SAVED_FEED_CONFIG, SAVED_COLLECTION))
        val kinds = named.getValue(SAVED_COLLECTION).methods.filter { it.name == "<init>" }
            .mapNotNull { it.parameterTypes.firstOrNull()?.toString() }.toSet()
        val slice = (loading + named.values + FixtureDex.classes(bundle, kinds - named.keys).values).distinctBy { it.type }
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, slice) + ImmutableClassDef.of(ExtensionDex.classDef(SAVED_REELS)))

        val found = context.findSavedReelsOpen()
        val factory = found.factory
        assertEquals("$label: handed a fragment first", fragment, factory.parameterTypes.first().toString())
        assertEquals("$label: answers the builder", found.builder, factory.returnType)
        val words = factory.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }
        assertEquals("$label: the fragment is the first parameter, after this when there's one", factory.implementation!!.registerCount - words, found.fragment)

        val stock = factory.implementation!!.instructions.toList()
        val stockReturns = stock.indices.filter { stock[it].opcode == Opcode.RETURN_OBJECT }
        assertEquals("$label: every return", stockReturns, found.returns)
        val ontoReturns = landings(stock).count { (_, target) -> target in stockReturns }
        assertCrossChecks(label, context, found, stock)

        context.hookSavedReelsOpen(found)
        val takes = factory.parameterTypes.map(Any::toString)
        val hooked = context.mutableClassDefBy(factory.definingClass).methods
            .single { it.name == factory.name && it.parameterTypes.map(Any::toString) == takes }
        val code = hooked.implementation!!.instructions.toList()

        val start = code[0] as RegisterRangeInstruction
        assertEquals("$label: the fragment is kept first", SAVED_REELS_OPENING, code[0].text())
        assertEquals("$label: handed the fragment", listOf(found.fragment, 1), listOf(start.startRegister, start.registerCount))
        assertEquals("$label: kept once", 1, code.count { it.text() == SAVED_REELS_OPENING })
        val asks = code.indices.filter { code[it].text() == SAVED_REELS_OPENED }
        assertEquals("$label: asked before each return", found.returns.size, asks.size)
        for (at in asks) {
            val answer = (code[at] as RegisterRangeInstruction).startRegister
            assertEquals("$label: one register", 1, (code[at] as RegisterRangeInstruction).registerCount)
            assertEquals("$label: its answer", Opcode.MOVE_RESULT_OBJECT, code[at + 1].opcode)
            assertEquals("$label: replaces the builder", answer, (code[at + 1] as OneRegisterInstruction).registerA)
            assertEquals("$label: cast back", Opcode.CHECK_CAST, code[at + 2].opcode)
            assertEquals("$label: to the builder", found.builder, code[at + 2].text())
            assertEquals("$label: on the builder", answer, (code[at + 2] as OneRegisterInstruction).registerA)
            assertEquals("$label: then returned", Opcode.RETURN_OBJECT, code[at + 3].opcode)
            assertEquals("$label: the same register", answer, (code[at + 3] as OneRegisterInstruction).registerA)
        }
        val targets = code.filterIsInstance<BuilderOffsetInstruction>().filter { it.opcode in branches }.map { it.target.location.index }
        assertEquals("$label: every jump onto a return lands on its hook", ontoReturns, targets.count { it in asks })
        assertTrue("$label: no jump skips a hook", targets.none { target -> asks.any { target in it + 1..it + 3 } })
        val added = asks.flatMap { listOf(it, it + 1, it + 2) }.toSet() + 0
        assertEquals("$label: Instagram's code is kept", stock.map { it.kind() }, code.filterIndexed { at, _ -> at !in added }.map { it.kind() })

        assertBridges(label, context, found)
    }

    /**
     * The fields the finder read are the ones the factory, the builder and Instagram's own build write:
     * the factory sets the reel and the module, the builder's constructor turns paging through a
     * collection on and picks pull to refresh, and the Saved reels tab's source is CLIPS_SAVED_TAB.
     */
    private fun assertCrossChecks(label: String, context: BytecodePatchContext, found: SavedReelsOpen, stock: List<Instruction>) {
        fun sets(code: List<Instruction>, field: String) = code.any { it.opcode in writes && it.text() == field }
        assertTrue("$label: the factory sets the reel ${found.mediaId}", sets(stock, found.mediaId))
        assertTrue("$label: the factory sets the module ${found.module}", sets(stock, found.module))
        val made = context.classDefBy(found.builder).methods
            .single { it.name == "<init>" && it.parameterTypes.map(Any::toString) == listOf(VIEWER_SOURCE, session) }
            .implementation!!.instructions.toList()
        assertTrue("$label: the builder turns paging through a collection on", sets(made, found.assetEnabled))
        assertTrue("$label: the builder picks pull to refresh", sets(made, found.pullToRefresh))
        assertTrue("$label: the builder keeps its source", sets(made, found.source))
        assertTrue("$label: and its session", sets(made, found.session))
        assertTrue("$label: the collection isn't the reel", found.assetId != found.mediaId)
        assertTrue("$label: the collection is a text", found.assetId.endsWith(":Ljava/lang/String;"))
        val tab = found.savedTab.substringAfter("->").substringBefore(':')
        assertEquals("$label: the Saved reels tab", SAVED_TAB_SOURCE,
            enumConstantName(context.classDefBy(VIEWER_SOURCE), ImmutableFieldReference(VIEWER_SOURCE, tab, VIEWER_SOURCE)))
        assertTrue("$label: the fragment's arguments", found.arguments.startsWith("$fragment->") && found.arguments.endsWith(bundleType))
        if ("386614099" in label) {
            val builder = found.builder
            // On 386614099 the factory is a static handed the fragment first, answering LX/09C2;, whose A00 builds the config.
            assertEquals("LX/0dhO;->A00", "${found.factory.definingClass}->${found.factory.name}")
            assertEquals(listOf("$builder->A3m:$VIEWER_SOURCE", "$builder->A3n:$session", "$builder->A1o:Ljava/lang/String;"),
                listOf(found.source, found.session, found.module))
            assertEquals(listOf("$builder->A1n:Ljava/lang/String;", "$builder->A1m:Ljava/lang/String;", "$builder->A0W:Ljava/lang/Boolean;", "$builder->A36:Z"),
                listOf(found.mediaId, found.assetId, found.assetEnabled, found.pullToRefresh))
            assertEquals("$VIEWER_SOURCE->A0l:$VIEWER_SOURCE", found.savedTab)
            assertEquals("$SAVED_FEED_CONFIG->A00:$SAVED_COLLECTION", found.feedCollection)
            assertEquals("$SAVED_COLLECTION->A0I:Ljava/lang/String;", found.collectionId)
            assertTrue(found.collectionType, found.collectionType.startsWith("$SAVED_COLLECTION->A08:"))
        }
    }

    /** The bridges read what the finder found and build the saved viewer as the Saved reels tab's. */
    private fun assertBridges(label: String, context: BytecodePatchContext, found: SavedReelsOpen) {
        val bridges = context.mutableClassDefBy(SAVED_REELS).methods.associateBy { it.name }
        fun texts(name: String) = bridges.getValue(name).visible().mapNotNull { it.text() }
        assertEquals("$label: the source", listOf(found.builder, found.source), texts("viewerSource"))
        assertEquals("$label: the module", listOf(found.builder, found.module), texts("viewerModule"))
        val feed = texts("feedConfig")
        assertEquals("$label: the fragment's cast", fragment, feed.first())
        assertTrue("$label: its arguments ${found.arguments}", found.arguments in feed)
        assertTrue("$label: the feed config's key", FEED_CONFIG_KEY in feed)
        assertEquals("$label: the collection id", listOf(SAVED_FEED_CONFIG, SAVED_FEED_CONFIG, found.feedCollection, found.collectionId), texts("collectionId"))
        assertEquals("$label: the collection type", listOf(SAVED_FEED_CONFIG, SAVED_FEED_CONFIG, found.feedCollection, found.collectionType), texts("collectionType"))

        val saved = bridges.getValue("savedViewer").visible()
        assertEquals(
            "$label: a new builder from the Saved reels tab's source and the old one's session, on its reel, paging the collection",
            listOf(
                found.builder, found.builder, found.savedTab, found.session, "${found.builder}-><init>($VIEWER_SOURCE$session)V",
                found.mediaId, found.mediaId, found.assetId, "Ljava/lang/Boolean;->TRUE:Ljava/lang/Boolean;", found.assetEnabled,
                found.pullToRefresh,
            ),
            saved.mapNotNull { it.text() },
        )
        val collection = saved.single { it.text() == found.assetId } as TwoRegisterInstruction
        val parameters = bridges.getValue("savedViewer").implementation!!.registerCount - 2
        assertEquals("$label: the collection is the one handed in", parameters + 1, collection.registerA)
        val refresh = saved.indexOfFirst { it.text() == found.pullToRefresh }
        assertEquals("$label: pull to refresh off", Opcode.IPUT_BOOLEAN, saved[refresh].opcode)
        assertEquals("$label: set from a zero", Opcode.CONST_4, saved[refresh - 1].opcode)
        assertEquals("$label: answered", Opcode.RETURN_OBJECT, saved.last().opcode)
    }

    /** Each branch of [code] and where it lands, by index. */
    private fun landings(code: List<Instruction>): List<Pair<Int, Int>> {
        val address = IntArray(code.size + 1)
        code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
        return code.indices.filter { code[it].opcode in branches }
            .map { it to address.indexOf(address[it] + (code[it] as OffsetInstruction).codeOffset) }
    }

    private fun Instruction.kind(): Opcode = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode

    private fun Instruction.text(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Method.visible(): List<Instruction> = implementation!!.instructions.filter { it.opcode != Opcode.NOP }
}
