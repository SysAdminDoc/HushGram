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
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The full screen viewer opened from a Reels tab sorted by Most viewed (#1263): on every build of the
 * declared version, the viewer hands the extension the reels a grid's store holds right after reading
 * them to start from, and starts from what comes back. The fetchers' fetch asks the extension first
 * thing and returns when told to skip, and the store listener the viewer hands its fetcher asks it
 * with the grid's key before writing a page into the grid's store. Nothing else in those methods
 * changes, and the stub reading the viewer's fetcher reads the field its start hands the listener to.
 */
class LoadedReelsViewerHookTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(LOADED_POSTS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$LOADED_POSTS->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(VIEWER_REELS, MAY_VIEWER_PAGE, MAY_GRID_SYNC, "$LOADED_POSTS->viewerPager(Ljava/lang/Object;)Ljava/lang/Object;")) {
            assertTrue("$hook is not in the extension: $declared", hook in declared)
            assertFalse("a hook takes no boolean", "Z" in hook.substringAfter("(").substringBefore(")"))
        }
    }

    @Test
    fun aBuildWithoutTheViewerLeavesItOutWithoutFailing() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(LOADED_POSTS)))
        val refused = assertThrows(PatchException::class.java) { PatchContexts.on(context) { findReelsViewer() } }
        assertTrue(refused.message, refused.message!!.startsWith("$LOADED_ORDER_PATCH: "))
        assertTrue(refused.message, refused.message!!.contains(VIEWER_SYNC))
        assertNull(PatchContexts.on(context) { reelsViewerOrNull() })
    }

    @Test
    fun eachDeclaredBuildHooksTheViewer() {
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
    fun eachOtherBuildHooksItToo() {
        for (base in Fixtures.otherBuilds()) hooks(base, base.parentFile.name)
    }

    /** The DexDiff rules holding each hook to the viewer are in the contracts, and the old ones are gone. */
    @Test
    fun theContractHoldsTheHooks() {
        val contracts = File("../scripts/injected-mutation-contracts.txt").takeIf { it.isFile } ?: File("scripts/injected-mutation-contracts.txt")
        val lines = contracts.readLines().map { it.trim() }
        val seed = "in instance (Lkotlin/jvm/functions/Function0;Z)V pooled holding $VIEWER_SYNC"
        val fetch = "in instance (Ljava/lang/Long;Ljava/lang/String;Ljava/util/List;ZZZZZZ)V pooled holding $VIEWER_FETCH"
        val sync = "in instance (L*;)V holding LX/*;->*(Ljava/lang/String;)LX/*; LX/*;->*(LX/*;LX/*;Ljava/lang/String;Ljava/util/List;ZZZ)V"
        for (rule in listOf("once-call $VIEWER_REELS $seed", "start-call $MAY_VIEWER_PAGE $fetch", "once-call $MAY_VIEWER_PAGE $fetch",
            "start-call $MAY_GRID_SYNC $sync", "once-call $MAY_GRID_SYNC $sync")) {
            assertTrue("no rule: $rule", rule in lines)
        }
        assertEquals("a rule still holds a hook to ClipsViewerRepository, which a profile's viewer never makes", emptyList<String>(),
            lines.filter { !it.startsWith("#") && "ClipsViewerRepository" in it && ("viewerReels" in it || "mayViewerPage" in it) })
    }

    private fun hooks(bundle: File, label: String) {
        val loaded = FixtureDex.classesLoadingAny(bundle, setOf(VIEWER_SYNC, VIEWER_FETCH))
        // The classes the viewer's start makes and the types of the fields it reads: the store listener and the fetcher's own class.
        val named = loaded.flatMap { it.methods }.flatMap { it.code() }.mapNotNull { instruction ->
            when (val reference = (instruction as? ReferenceInstruction)?.reference) {
                is TypeReference -> reference.type.takeIf { instruction.opcode == Opcode.NEW_INSTANCE }
                is FieldReference -> reference.type.takeIf { instruction.opcode == Opcode.IGET_OBJECT }
                else -> null
            }
        }.filter { it.startsWith("L") }.toSet() - loaded.map { it.type }.toSet()
        val context = PatchContexts.of(loaded + FixtureDex.classes(bundle, named).values + ExtensionDex.classDef(LOADED_POSTS))
        val sites = runCatching { PatchContexts.on(context) { findReelsViewer() } }.getOrElse { throw AssertionError("$label: ${it.message}", it) }
        val seedOf = { mutable(context, sites.seed) }
        val fetchOf = { mutable(context, sites.fetch) }
        val syncOf = { mutable(context, sites.sync) }
        val seedBefore = NeutralNativePath(seedOf())
        val fetchBefore = NeutralNativePath(fetchOf())
        val syncBefore = NeutralNativePath(syncOf())

        // Read off the stock code apart from the finder: the start reads a list with the grid's key and a flag, and moves it.
        val stock = seedOf().code()
        val call = stock[sites.read]
        val read = (call as ReferenceInstruction).reference as MethodReference
        assertEquals("$label: the start reads a grid's reels by key", listOf("Ljava/lang/String;", "Z"), read.parameterTypes.map(CharSequence::toString))
        assertEquals("$label: as a list", "Ljava/util/List;", read.returnType)
        assertEquals("$label: the key is the read's first argument", sites.key, (call as FiveRegisterInstruction).registerD)
        assertEquals("$label: the reels are moved right after", Opcode.MOVE_RESULT_OBJECT to sites.reels,
            stock[sites.read + 1].opcode to (stock[sites.read + 1] as OneRegisterInstruction).registerA)
        val self = sites.seed.implementation!!.registerCount - 1 - sites.seed.parameterTypes.size
        assertTrue("$label: the start's own register holds the viewer", sites.self == self || stock.take(sites.read).any {
            (it.opcode == Opcode.MOVE_OBJECT || it.opcode == Opcode.MOVE_OBJECT_FROM16) &&
                (it as TwoRegisterInstruction).registerA == sites.self && it.registerB == self
        })
        // The listener is made with the store the start reads and a key, which it keeps.
        assertTrue("$label: the listener is made with the store and the key", stock.any { instruction ->
            val made = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            instruction.opcode == Opcode.INVOKE_DIRECT && made?.name == "<init>" && made.definingClass == sites.syncKey.definingClass &&
                made.parameterTypes.map(CharSequence::toString) == listOf(read.definingClass, "Ljava/lang/String;")
        })
        assertEquals("$label: the listener is the sync's", sites.sync.definingClass, sites.syncKey.definingClass)
        assertEquals("$label: and keeps the key", "Ljava/lang/String;", sites.syncKey.type)
        val pagerClass = context.classDefByOrNull(sites.pager.type) ?: throw AssertionError("$label: no ${sites.pager.type}")
        assertTrue("$label: the viewer's fetcher is one of the fetchers", pagerClass.type == sites.fetch.definingClass || pagerClass.superclass == sites.fetch.definingClass)
        assertEquals("$label: the fetcher field is the viewer's", sites.seed.definingClass, sites.pager.definingClass)

        PatchContexts.on(context) { applyReelsViewer(sites) }

        val seed = seedOf()
        val seedCode = seed.code()
        val at = sites.read + 2
        assertEquals("$label: the viewer hands over the reels right after moving them", VIEWER_REELS, seedCode[at].methodText())
        assertEquals("$label: with itself and the grid's key", listOf(sites.self, sites.key, sites.reels),
            (seedCode[at] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD, it.registerE).take(it.registerCount) })
        assertEquals("$label: and takes the list back into the same register", Opcode.MOVE_RESULT_OBJECT to sites.reels,
            seedCode[at + 1].opcode to (seedCode[at + 1] as OneRegisterInstruction).registerA)
        seedBefore.assertPreserved("$label: ${sites.seed.definingClass}->${sites.seed.name}", seed, setOf(at, at + 1))
        assertEquals("$label: the start calls the extension once", 1, seedCode.count { it.methodText()?.startsWith(LOADED_POSTS) == true })

        val fetch = fetchOf()
        val fetchCode = fetch.code()
        val locals = fetch.implementation!!.registerCount - 1 - fetch.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2L else 1L }.toInt()
        assertEquals("$label: the fetch asks first thing", MAY_VIEWER_PAGE, fetchCode[0].methodText())
        assertEquals("$label: with the fetcher", locals to 1, (fetchCode[0] as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
        assertEquals("$label: the answer", Opcode.MOVE_RESULT to 0, fetchCode[1].opcode to (fetchCode[1] as OneRegisterInstruction).registerA)
        assertEquals("$label: goes on to the stock start unless it's 0", Opcode.IF_NEZ, fetchCode[2].opcode)
        val fetchAddresses = fetchCode.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        assertEquals("$label: which it jumps to", fetchAddresses[4], fetchAddresses[2] + (fetchCode[2] as OffsetInstruction).codeOffset)
        assertEquals("$label: else it returns at once", Opcode.RETURN_VOID, fetchCode[3].opcode)
        fetchBefore.assertPreserved("$label: ${sites.fetch.definingClass}->${sites.fetch.name}", fetch, setOf(0, 1, 2, 3))
        assertEquals("$label: the fetch calls the extension once", 1, fetchCode.count { it.methodText()?.startsWith(LOADED_POSTS) == true })

        val sync = syncOf()
        val syncCode = sync.code()
        val keyRead = syncCode[0]
        assertEquals("$label: the listener reads its key first thing", Opcode.IGET_OBJECT, keyRead.opcode)
        assertEquals("$label: off itself", 0 to sync.implementation!!.registerCount - 1 - sync.parameterTypes.size,
            (keyRead as TwoRegisterInstruction).registerA to keyRead.registerB)
        assertEquals("$label: the key field", "${sites.syncKey.definingClass}->${sites.syncKey.name}:${sites.syncKey.type}", ((keyRead as ReferenceInstruction).reference as FieldReference).let {
            "${it.definingClass}->${it.name}:${it.type}"
        })
        assertEquals("$label: and asks with it", MAY_GRID_SYNC, syncCode[1].methodText())
        assertEquals(listOf(0), (syncCode[1] as FiveRegisterInstruction).let { listOf(it.registerC).take(it.registerCount) })
        assertEquals("$label: the answer", Opcode.MOVE_RESULT to 0, syncCode[2].opcode to (syncCode[2] as OneRegisterInstruction).registerA)
        assertEquals("$label: goes on to the stock start unless it's 0", Opcode.IF_NEZ, syncCode[3].opcode)
        val syncAddresses = syncCode.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        assertEquals("$label: which it jumps to", syncAddresses[5], syncAddresses[3] + (syncCode[3] as OffsetInstruction).codeOffset)
        assertEquals("$label: else it leaves the store as it is", Opcode.RETURN_VOID, syncCode[4].opcode)
        syncBefore.assertPreserved("$label: ${sites.sync.definingClass}->${sites.sync.name}", sync, setOf(0, 1, 2, 3, 4))
        assertEquals("$label: the listener calls the extension once", 1, syncCode.count { it.methodText()?.startsWith(LOADED_POSTS) == true })

        val stub = context.mutableClassDefBy(LOADED_POSTS).methods.single { it.name == "viewerPager" }.code()
        assertTrue("$label: the stub reads the viewer's fetcher", stub.any { instruction ->
            instruction.opcode == Opcode.IGET_OBJECT && ((instruction as ReferenceInstruction).reference as FieldReference).let {
                it.definingClass == sites.pager.definingClass && it.name == sites.pager.name && it.type == sites.pager.type
            }
        })
    }

    private fun mutable(context: app.morphe.patcher.patch.BytecodePatchContext, method: Method): Method =
        context.mutableClassDefBy(method.definingClass).methods.single {
            it.name == method.name && it.parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString) &&
                it.returnType == method.returnType
        }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.methodText(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.let {
        "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}"
    }
}
