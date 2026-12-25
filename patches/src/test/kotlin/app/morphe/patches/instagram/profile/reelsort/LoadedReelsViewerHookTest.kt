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
 * The full screen viewer opened from a Reels tab sorted by Most viewed (#1263): on every build of the
 * declared version, the viewer hands the extension the reels a grid has loaded right after reading
 * them to start from, and starts from what comes back, and its fetch of its next page asks the
 * extension first thing and answers its nothing-to-fetch singleton when told to skip. Nothing else in
 * either method changes.
 */
class LoadedReelsViewerHookTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(LOADED_POSTS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$LOADED_POSTS->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(VIEWER_REELS, MAY_VIEWER_PAGE)) {
            assertTrue("$hook is not in the extension: $declared", hook in declared)
            assertFalse("a hook takes no boolean", "Z" in hook.substringAfter("(").substringBefore(")"))
        }
    }

    @Test
    fun aBuildWithoutTheViewerLeavesItOutWithoutFailing() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(LOADED_POSTS)))
        val refused = assertThrows(PatchException::class.java) { context.findReelsViewer() }
        assertTrue(refused.message, refused.message!!.startsWith("$LOADED_ORDER_PATCH: "))
        assertTrue(refused.message, refused.message!!.contains(VIEWER_SEED))
        assertNull(context.reelsViewerOrNull())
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

    /** The DexDiff rules holding each hook to the viewer are in the contracts. */
    @Test
    fun theContractHoldsTheHooks() {
        val contracts = File("../scripts/injected-mutation-contracts.txt").takeIf { it.isFile } ?: File("scripts/injected-mutation-contracts.txt")
        val lines = contracts.readLines().map { it.trim() }
        val seed = "in instance (L*;)V pooled holding $VIEWER_SEED"
        val page = "in static (L*;Ljava/lang/Boolean;Ljava/lang/Long;Ljava/lang/String;Ljava/util/List;L*;Z)Ljava/lang/Object; pooled holding $VIEWER_NEXT_PAGE"
        for (rule in listOf("once-call $VIEWER_REELS $seed", "start-call $MAY_VIEWER_PAGE $page", "once-call $MAY_VIEWER_PAGE $page")) {
            assertTrue("no rule: $rule", rule in lines)
        }
    }

    private fun hooks(bundle: File, label: String) {
        val context = PatchContexts.of(FixtureDex.classesLoading(bundle, VIEWER_SEED) + ExtensionDex.classDef(LOADED_POSTS))
        val sites = runCatching { context.findReelsViewer() }.getOrElse { throw AssertionError("$label: ${it.message}", it) }
        val seedOf = { mutable(context, sites.seed) }
        val pageOf = { mutable(context, sites.page) }
        val seedBefore = NeutralNativePath(seedOf())
        val pageBefore = NeutralNativePath(pageOf())

        // Read off the stock code apart from the finder: the start reads a list with the grid's key and a flag, and moves it.
        val stock = seedOf().code()
        val call = stock[sites.read]
        val read = (call as ReferenceInstruction).reference as MethodReference
        assertEquals("$label: the start reads a grid's reels by key", listOf("Ljava/lang/String;", "Z"), read.parameterTypes.map(CharSequence::toString))
        assertEquals("$label: as a list", "Ljava/util/List;", read.returnType)
        assertEquals("$label: the key is the read's first argument", sites.key, (call as FiveRegisterInstruction).registerD)
        assertEquals("$label: the reels are moved right after", Opcode.MOVE_RESULT_OBJECT to sites.reels,
            stock[sites.read + 1].opcode to (stock[sites.read + 1] as OneRegisterInstruction).registerA)
        assertEquals("$label: the start is the viewer's own", sites.page.parameterTypes[0].toString(), sites.seed.definingClass)
        assertEquals("$label: and so is its own register", sites.seed.implementation!!.registerCount - 2, sites.self)
        // The fetch answers a singleton as it returns with nothing to fetch.
        assertEquals("$label: the singleton is of its own type", sites.unit.definingClass, sites.unit.type)

        context.applyReelsViewer(sites)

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

        val page = pageOf()
        val pageCode = page.code()
        val locals = page.implementation!!.registerCount - page.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }
        assertEquals("$label: the fetch asks first thing", MAY_VIEWER_PAGE, pageCode[0].methodText())
        assertEquals("$label: with the viewer", locals to 1, (pageCode[0] as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
        assertEquals("$label: the answer", Opcode.MOVE_RESULT to 0, pageCode[1].opcode to (pageCode[1] as OneRegisterInstruction).registerA)
        assertEquals("$label: goes on to the stock start unless it's 0", Opcode.IF_NEZ, pageCode[2].opcode)
        val addresses = pageCode.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        assertEquals("$label: which it jumps to", addresses[5], addresses[2] + (pageCode[2] as OffsetInstruction).codeOffset)
        assertEquals("$label: else it answers the singleton", "${sites.unit.definingClass}->${sites.unit.name}:${sites.unit.type}",
            ((pageCode[3] as ReferenceInstruction).reference as FieldReference).let { "${it.definingClass}->${it.name}:${it.type}" })
        assertEquals("$label: at once", Opcode.RETURN_OBJECT, pageCode[4].opcode)
        pageBefore.assertPreserved("$label: ${sites.page.definingClass}->${sites.page.name}", page, setOf(0, 1, 2, 3, 4))
        assertEquals("$label: the fetch calls the extension once", 1, pageCode.count { it.methodText()?.startsWith(LOADED_POSTS) == true })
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
