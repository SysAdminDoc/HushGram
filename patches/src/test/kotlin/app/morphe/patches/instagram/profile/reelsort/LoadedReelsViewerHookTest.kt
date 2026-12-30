/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.reelsort

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.ContractRules
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.NeutralNativePath
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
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
 * with the grid's key before writing a page into the grid's store. Past its drop of seen reels, the
 * start hands the extension what's left and goes on with what comes back; the store's whole list
 * write asks the extension with the key and the list first thing, and the viewer's list asks with the
 * reels and its flag for more first thing, clearing the flag when told to. Nothing else in those
 * methods changes, and the stub reading the viewer's fetcher reads the field its start hands the
 * listener to.
 */
class LoadedReelsViewerHookTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(LOADED_POSTS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$LOADED_POSTS->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(VIEWER_REELS, MAY_VIEWER_PAGE, MAY_GRID_SYNC, VIEWER_KEPT, VIEWER_MORE, MAY_GRID_WRITE,
            "$LOADED_POSTS->viewerPager(Ljava/lang/Object;)Ljava/lang/Object;")) {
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

    /**
     * The DexDiff rules holding each hook to the viewer are in the contracts, and the old ones are gone.
     * The declared build gets each rule as written here. Every build a rule is scoped to or away from
     * still gets a rule of each kind for each hook in the same method, whatever it holds by (386614048
     * to 386614051 outline the store's logged write, so its rules there go by the grid's fields).
     */
    @Test
    fun theContractHoldsTheHooks() {
        val contracts = ContractRules
        val lines = contracts.readLines().map { it.trim() }
        val seed = "in instance (Lkotlin/jvm/functions/Function0;Z)V pooled holding $VIEWER_SYNC"
        val fetch = "in instance (Ljava/lang/Long;Ljava/lang/String;Ljava/util/List;ZZZZZZ)V pooled holding $VIEWER_FETCH"
        val sync = "in instance (L*;)V holding LX/*;->*(Ljava/lang/String;)LX/*; LX/*;->*(LX/*;LX/*;Ljava/lang/String;Ljava/util/List;ZZZ)V"
        val write = "in instance (Ljava/lang/String;Ljava/util/List;ZZ)V holding itas-android LX/*;->*(LX/*;Ljava/util/List;ZZ)V"
        val add = "in instance (Ljava/util/List;Z)V pooled holding $VIEWER_ADD"
        val rules = listOf("once-call $VIEWER_REELS $seed", "start-call $MAY_VIEWER_PAGE $fetch", "once-call $MAY_VIEWER_PAGE $fetch",
            "start-call $MAY_GRID_SYNC $sync", "once-call $MAY_GRID_SYNC $sync", "once-call $VIEWER_KEPT $seed",
            "start-call $MAY_GRID_WRITE $write", "once-call $MAY_GRID_WRITE $write", "once-call $VIEWER_MORE $add")
        // Swipe through a chat's reels puts its own calls first in the reel list's add, ahead of viewerMore when it
        // applies later, and viewerMore only clears a flag, so it's held to one call there and not to going first.
        assertEquals("viewerMore is held to going first", emptyList<String>(),
            lines.filter { !it.startsWith("#") && it.split(" ").contains("start-call") && VIEWER_MORE in it })
        val declared = contracts.holdingOn(AppCompatibilities.INSTAGRAM_TARGET_VERSION_CODE)
        for (rule in rules) assertTrue("no rule: $rule", rule in declared)
        // The kind, the hook and the method it goes in: the five words before what the rule holds by.
        fun site(rule: String) = rule.split(" ").take(5)
        for (code in contracts.scopedVersionCodes()) {
            val held = contracts.holdingOn(code).map(::site)
            for (rule in rules) assertTrue("$code: no rule ${site(rule).joinToString(" ")} ...", site(rule) in held)
        }
        assertEquals("a rule still holds a hook to ClipsViewerRepository, which a profile's viewer never makes", emptyList<String>(),
            lines.filter { !it.startsWith("#") && "ClipsViewerRepository" in it && ("viewerReels" in it || "mayViewerPage" in it) })
    }

    private fun hooks(bundle: File, label: String) {
        val loaded = FixtureDex.classesLoadingAny(bundle, setOf(VIEWER_SYNC, VIEWER_FETCH, VIEWER_ADD))
        // The classes the viewer's start makes, the types of the fields it reads and the class of its (String, Z)List read:
        // the store listener, the fetcher's own class and the grid's store.
        val named = loaded.flatMap { it.methods }.flatMap { it.code() }.mapNotNull { instruction ->
            when (val reference = (instruction as? ReferenceInstruction)?.reference) {
                is TypeReference -> reference.type.takeIf { instruction.opcode == Opcode.NEW_INSTANCE }
                is FieldReference -> reference.type.takeIf { instruction.opcode == Opcode.IGET_OBJECT }
                is MethodReference -> reference.definingClass.takeIf {
                    reference.returnType == "Ljava/util/List;" && reference.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/String;", "Z")
                }
                else -> null
            }
        }.filter { it.startsWith("L") }.toSet() - loaded.map { it.type }.toSet()
        val context = PatchContexts.of(loaded + FixtureDex.classes(bundle, named).values + ExtensionDex.classDef(LOADED_POSTS))
        val sites = runCatching { PatchContexts.on(context) { findReelsViewer() } }.getOrElse { throw AssertionError("$label: ${it.message}", it) }
        val seedOf = { mutable(context, sites.seed) }
        val fetchOf = { mutable(context, sites.fetch) }
        val syncOf = { mutable(context, sites.sync) }
        val writeOf = { mutable(context, sites.write) }
        val addOf = { mutable(context, sites.add) }
        val seedBefore = NeutralNativePath(seedOf())
        val fetchBefore = NeutralNativePath(fetchOf())
        val syncBefore = NeutralNativePath(syncOf())
        val writeBefore = NeutralNativePath(writeOf())
        val addBefore = NeutralNativePath(addOf())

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
        // Later, the start drops seen reels from a list it keeps, and writes what's left over the store with the store's whole write.
        val trim = (stock[sites.trim] as ReferenceInstruction).reference as MethodReference
        assertTrue("$label: the drop comes after the read", sites.trim > sites.read + 1)
        assertEquals("$label: the drop takes a list and answers one", listOf("Ljava/lang/String;", "Ljava/util/List;", "I", "Z", "Z") to "Ljava/util/List;",
            trim.parameterTypes.map(CharSequence::toString) to trim.returnType)
        assertEquals("$label: what's left is moved right after", Opcode.MOVE_RESULT_OBJECT to sites.kept,
            stock[sites.trim + 1].opcode to (stock[sites.trim + 1] as OneRegisterInstruction).registerA)
        assertEquals("$label: the store's whole write is the store's", read.definingClass, sites.write.definingClass)
        assertTrue("$label: the start writes what's left over the store", stock.drop(sites.trim + 2).any {
            ((it as? ReferenceInstruction)?.reference as? MethodReference)?.let { call ->
                call.definingClass == sites.write.definingClass && call.name == sites.write.name &&
                    call.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/String;", "Ljava/util/List;", "Z", "Z")
            } == true
        })
        assertEquals("$label: the viewer's list takes reels and a flag", listOf("Ljava/util/List;", "Z"), sites.add.parameterTypes.map(CharSequence::toString))

        PatchContexts.on(context) { applyReelsViewer(sites) }

        val seed = seedOf()
        val seedCode = seed.code()
        val at = sites.read + 2
        assertEquals("$label: the viewer hands over the reels right after moving them", VIEWER_REELS, seedCode[at].methodText())
        assertEquals("$label: with itself and the grid's key", listOf(sites.self, sites.key, sites.reels),
            (seedCode[at] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD, it.registerE).take(it.registerCount) })
        assertEquals("$label: and takes the list back into the same register", Opcode.MOVE_RESULT_OBJECT to sites.reels,
            seedCode[at + 1].opcode to (seedCode[at + 1] as OneRegisterInstruction).registerA)
        // Past the two put in at the read.
        val keptAt = sites.trim + 4
        assertEquals("$label: right after the drop moves what's left", Opcode.MOVE_RESULT_OBJECT, seedCode[keptAt - 1].opcode)
        assertEquals("$label: the viewer hands over what's left", VIEWER_KEPT, seedCode[keptAt].methodText())
        assertEquals("$label: with itself", listOf(sites.self, sites.kept),
            (seedCode[keptAt] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD).take(it.registerCount) })
        assertEquals("$label: and takes the list back into the same register", Opcode.MOVE_RESULT_OBJECT to sites.kept,
            seedCode[keptAt + 1].opcode to (seedCode[keptAt + 1] as OneRegisterInstruction).registerA)
        seedBefore.assertPreserved("$label: ${sites.seed.definingClass}->${sites.seed.name}", seed, setOf(at, at + 1, keptAt, keptAt + 1))
        assertEquals("$label: the start calls the extension twice", 2, seedCode.count { it.methodText()?.startsWith(LOADED_POSTS) == true })

        val write = writeOf()
        val writeCode = write.code()
        val writeLocals = write.implementation!!.registerCount - 1 - write.parameterTypes.size
        assertEquals("$label: the store's whole write asks first thing", MAY_GRID_WRITE, writeCode[0].methodText())
        assertEquals("$label: with the key and the list", (writeLocals + 1) to 2, (writeCode[0] as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
        assertEquals("$label: the answer", Opcode.MOVE_RESULT to 0, writeCode[1].opcode to (writeCode[1] as OneRegisterInstruction).registerA)
        assertEquals("$label: goes on to the stock write unless it's 0", Opcode.IF_NEZ, writeCode[2].opcode)
        val writeAddresses = writeCode.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        assertEquals("$label: which it jumps to", writeAddresses[4], writeAddresses[2] + (writeCode[2] as OffsetInstruction).codeOffset)
        assertEquals("$label: else it leaves the store as it is", Opcode.RETURN_VOID, writeCode[3].opcode)
        writeBefore.assertPreserved("$label: ${sites.write.definingClass}->${sites.write.name}", write, setOf(0, 1, 2, 3))
        assertEquals("$label: the store's write calls the extension once", 1, writeCode.count { it.methodText()?.startsWith(LOADED_POSTS) == true })

        val add = addOf()
        val addCode = add.code()
        val addLocals = add.implementation!!.registerCount - 1 - add.parameterTypes.size
        assertEquals("$label: the viewer's list asks first thing", VIEWER_MORE, addCode[0].methodText())
        assertEquals("$label: with the reels and the flag", (addLocals + 1) to 2, (addCode[0] as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
        assertEquals("$label: the answer", Opcode.MOVE_RESULT to 0, addCode[1].opcode to (addCode[1] as OneRegisterInstruction).registerA)
        assertEquals("$label: keeps the flag unless it's 0", Opcode.IF_NEZ, addCode[2].opcode)
        val addAddresses = addCode.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        assertEquals("$label: by jumping to the stock start", addAddresses[4], addAddresses[2] + (addCode[2] as OffsetInstruction).codeOffset)
        assertEquals("$label: else it clears the flag", Opcode.CONST_16 to (addLocals + 2), addCode[3].opcode to (addCode[3] as OneRegisterInstruction).registerA)
        assertEquals("$label: to 0", 0, (addCode[3] as NarrowLiteralInstruction).narrowLiteral)
        addBefore.assertPreserved("$label: ${sites.add.definingClass}->${sites.add.name}", add, setOf(0, 1, 2, 3))
        assertEquals("$label: the viewer's list calls the extension once", 1, addCode.count { it.methodText()?.startsWith(LOADED_POSTS) == true })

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
