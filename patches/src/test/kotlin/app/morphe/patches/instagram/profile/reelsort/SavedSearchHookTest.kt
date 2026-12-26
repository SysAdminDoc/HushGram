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
import app.morphe.patches.instagram.direct.lock.COLLECTION_ID_KEY
import app.morphe.patches.instagram.direct.lock.COLLECTION_NAME_KEY
import app.morphe.patches.instagram.direct.lock.SAVED_COLLECTION_TYPE
import app.morphe.patches.instagram.direct.lock.SAVED_POSTS_FEED
import app.morphe.patches.instagram.direct.lock.SAVED_REELS_FETCHER
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Search in Saved (#1098), a part of Sort reels on profiles: on every build of the declared version,
 * Saved's grid hands each page of loaded items to the extension first thing in its row maker and
 * makes rows of what comes back, its page handler says first when a first page is coming, and its
 * fetch, which every next page goes through, asks the extension first thing and returns when it says
 * to hold the load (the guard: a search never pages Saved on by itself). The options sheet of Saved
 * and of a collection offers the row once its own rows are in. Nothing else in any of them changes.
 * The stubs read an item's post and a screen's collection, add a plain row and rebuild the grid
 * through its own page handler.
 */
class SavedSearchHookTest {
    @Test
    fun theHooksAndStubsAreInTheExtension() {
        val methods = ExtensionDex.classDef(SAVED_SEARCH).methods
        val declared = methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$SAVED_SEARCH->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(SAVED_POSTS, SAVED_PAGE, SAVED_MAY_LOAD, SAVED_OFFER)) {
            assertTrue("$hook is not in the extension: $declared", hook in declared)
            assertFalse("a hook takes no boolean", "Z" in hook.substringAfter("(").substringBefore(")"))
        }
        for ((stub, parameters, returns) in SAVED_STUBS) {
            assertTrue("$stub is not a static stub of the extension", methods.count { it.name == stub && AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.parameterTypes.map(Any::toString) == parameters && it.returnType == returns } == 1)
        }
    }

    @Test
    fun anExtensionWithoutTheHooksFailsBeforeAnythingChanges() {
        val refused = assertThrows(PatchException::class.java) { PatchContexts.of(emptyList()).let { _ -> findSavedSearch() } }
        assertTrue(refused.message, refused.message!!.startsWith("$SAVED_SEARCH_PATCH: "))
        assertTrue(refused.message, refused.message!!.contains(SAVED_SEARCH))
    }

    /** A build where Saved's grid moved has no search in Saved, and Sort reels on profiles still goes in. */
    @Test
    fun aBuildWithoutSavedsGridGoesInWithoutTheSearch() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SAVED_SEARCH)))
        val refused = assertThrows(PatchException::class.java) { findSavedSearch() }
        assertTrue(refused.message, refused.message!!.startsWith("$SAVED_SEARCH_PATCH: "))
        assertNull("the optional part answers nothing rather than failing the patch", savedSearch())
    }

    @Test
    fun eachDeclaredBuildFiltersAndGuardsSaved() {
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
    fun eachOtherBuildFiltersAndGuardsSavedToo() {
        for (base in Fixtures.otherBuilds()) hooks(base, base.parentFile.name)
    }

    /** The DexDiff rules holding each hook to its method are in the contracts. */
    @Test
    fun theContractHoldsTheHooks() {
        val contracts = File("../scripts/injected-mutation-contracts.txt").takeIf { it.isFile } ?: File("scripts/injected-mutation-contracts.txt")
        val lines = contracts.readLines().map { it.trim() }
        val grid = "pooled class-holding feed_saved_collections savedFeedMode"
        val rows = "in instance (Ljava/util/List;)Ljava/util/List; $grid"
        val page = "in static (L*;L*;ZZZ)V $grid"
        val fetch = "in static (L*;ZZZ)V $grid"
        for (rule in listOf(
            "start-call $SAVED_POSTS $rows", "once-call $SAVED_POSTS $rows",
            "start-call $SAVED_PAGE $page", "once-call $SAVED_PAGE $page",
            "start-call $SAVED_MAY_LOAD $fetch", "once-call $SAVED_MAY_LOAD $fetch",
            "once-call $SAVED_OFFER in instance (Landroid/view/View;)V pooled holding $SAVED_OPTIONS_SHEET",
        )) {
            assertTrue("no rule: $rule", rule in lines)
        }
    }

    private fun hooks(bundle: File, label: String) {
        val loaded = load(bundle)
        val byType = loaded.associateBy { it.type }
        val context = PatchContexts.of(loaded + ExtensionDex.classDef(SAVED_SEARCH))
        val sites = runCatching { findSavedSearch() }.getOrElse { throw AssertionError("$label: ${it.message}", it) }

        val grid = context.classDefBy(sites.grid)
        for (string in listOf("feed_saved_collections", "savedFeedMode")) {
            assertTrue("$label: the grid's class loads $string, as its rules say", grid.methods.any { FixtureDex.loads(it, string, byType) })
        }
        assertEquals("$label: the grid's collection", SAVED_COLLECTION_TYPE, sites.gridCollection.type)
        assertEquals("$label: the page handler takes the grid second", sites.grid, sites.page.parameterTypes[1].toString())
        assertEquals("$label: the page's posts", sites.page.parameterTypes[0].toString(), sites.pageList.definingClass)
        assertEquals("$label: the fetch takes the grid", sites.grid, sites.fetch.parameterTypes[0].toString())
        assertNotNull("$label: Saved's Reels screen", sites.reelsScreen)
        assertEquals("$label: the Reels screen's collection", SAVED_COLLECTION_TYPE, sites.reelsCollection!!.type)
        assertTrue(
            "$label: the options sheet is the one named $SAVED_OPTIONS_SHEET",
            FixtureDex.loads(sites.options, SAVED_OPTIONS_SHEET, byType),
        )
        val optionsBefore = sites.options.code()
        val rowsCall = optionsBefore[sites.optionsAt]
        assertEquals("$label: the hook goes where the sheet is asked for its rows", sites.sheet, rowsCall.registersUsed().first())
        assertEquals("$label: a List of rows", "Ljava/util/List;", rowsCall.methodRef()!!.returnType)
        assertEquals("$label: the row adder takes a label and a click", listOf("Ljava/lang/String;", "Landroid/view/View\$OnClickListener;"),
            sites.adder.parameterTypes.map(Any::toString))
        val askedAt = sites.optionsAt in sites.options.jumpTargets()

        val of = { method: Method ->
            context.mutableClassDefBy(method.definingClass).methods.single {
                it.name == method.name && it.parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString) &&
                    it.returnType == method.returnType
            }
        }
        val rows = NeutralNativePath(of(sites.rows))
        val page = NeutralNativePath(of(sites.page))
        val fetch = NeutralNativePath(of(sites.fetch))
        val options = NeutralNativePath(of(sites.options))

        PatchContexts.on(context) { applySavedSearch(sites) }

        // The row maker hands the grid and its page of items over first, and makes rows of the answer.
        of(sites.rows).let { method ->
            val code = method.code()
            val registers = method.implementation!!.registerCount
            assertEquals("$label: the row maker asks first thing", SAVED_POSTS, code[0].methodText())
            assertEquals("$label: with itself and its items", (registers - 2) to 2, (code[0] as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
            assertEquals("$label: and takes the answer as its items", Opcode.MOVE_RESULT_OBJECT, code[1].opcode)
            assertEquals("$label: into its items", registers - 1, (code[1] as OneRegisterInstruction).registerA)
            rows.assertPreserved("$label: the row maker", method, setOf(0, 1))
            assertEquals("$label: one call to the extension", 1, code.count { it.methodText()?.startsWith(SAVED_SEARCH) == true })
        }
        // The page handler says first whether a first page is coming, with the grid and that flag.
        of(sites.page).let { method ->
            val code = method.code()
            val registers = method.implementation!!.registerCount
            assertEquals("$label: the page handler tells first thing", SAVED_PAGE, code[0].methodText())
            assertEquals("$label: with the grid and the first page flag", (registers - 4) to 2, (code[0] as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
            page.assertPreserved("$label: the page handler", method, setOf(0))
            assertEquals("$label: one call to the extension", 1, code.count { it.methodText()?.startsWith(SAVED_SEARCH) == true })
        }
        // The guard: the fetch asks first, with the grid and its first page flag, and returns on 0.
        of(sites.fetch).let { method ->
            val code = method.code()
            val registers = method.implementation!!.registerCount
            assertEquals("$label: the fetch asks first thing", SAVED_MAY_LOAD, code[0].methodText())
            assertEquals("$label: with the grid and the first page flag", (registers - 4) to 2, (code[0] as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
            assertEquals("$label: takes the answer", Opcode.MOVE_RESULT, code[1].opcode)
            assertEquals("$label: into a local", 0, (code[1] as OneRegisterInstruction).registerA)
            assertEquals("$label: and goes on unless it's 0", Opcode.IF_NEZ, code[2].opcode)
            assertEquals("$label: on the answer", 0, (code[2] as OneRegisterInstruction).registerA)
            assertEquals("$label: else returns before anything loads", Opcode.RETURN_VOID, code[3].opcode)
            assertEquals("$label: going on is the fetch as it was", listOf(3, 4), ControlFlow.of(method).normal[2].sorted())
            fetch.assertPreserved("$label: the fetch", method, setOf(0, 1, 2, 3))
            assertEquals("$label: one call to the extension", 1, code.count { it.methodText()?.startsWith(SAVED_SEARCH) == true })
        }
        // The options offer the row right before the sheet is asked for its rows.
        of(sites.options).let { method ->
            val code = method.code()
            val at = code.indexOfFirst { it.methodText() == SAVED_OFFER }
            assertTrue("$label: the options offer the row", at >= 0)
            val call = code[at] as FiveRegisterInstruction
            assertEquals("$label: with the sheet, its context and the options", listOf(sites.sheet, sites.context, sites.self),
                listOf(call.registerC, call.registerD, call.registerE))
            assertEquals("$label: right before the sheet is asked for its rows", rowsCall.methodText(), code[at + 1].methodText())
            if (askedAt) assertTrue("$label: what jumped to the ask jumps to the offer", at in method.jumpTargets())
            options.assertPreserved("$label: the options sheet", method, setOf(at))
            assertEquals("$label: one call to the extension", 1, code.count { it.methodText()?.startsWith(SAVED_SEARCH) == true })
        }

        val stubs = context.mutableClassDefBy(SAVED_SEARCH).methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) }.associateBy { it.name }
        val post = stubs.getValue("postOf").code()
        assertTrue("$label: postOf reads the item", post.any { it.opcode == Opcode.CHECK_CAST && it.typeText() == sites.item })
        val read = when (val held = sites.itemPost) {
            is MethodReference -> post.any { it.methodText() == held.text() }
            is FieldReference -> post.any { it.fieldText() == held.text() }
            else -> false
        }
        assertTrue("$label: and its post", read)
        val collection = stubs.getValue("collectionOf").code()
        assertTrue("$label: collectionOf reads the grid's", collection.any { it.fieldText() == sites.gridCollection.text() })
        assertTrue("$label: and the Reels screen's", collection.any { it.fieldText() == sites.reelsCollection!!.text() })
        assertTrue("$label: a collection's id", stubs.getValue("collectionId").code().any { it.fieldText() == sites.collectionId.text() })
        assertTrue("$label: a collection's name", stubs.getValue("collectionName").code().any { it.fieldText() == sites.collectionName.text() })
        val sheet = stubs.getValue("sheetCollection").code()
        assertTrue("$label: the options' collection", sheet.any { it.fieldText() == sites.optionsHolder.text() } &&
            sheet.any { it.opcode == Opcode.INVOKE_INTERFACE && it.methodText() == sites.optionsCollection.text() })
        assertTrue("$label: addSheetRow adds a plain row", stubs.getValue("addSheetRow").code().any { it.methodText() == sites.adder.text() })
        val rebuild = stubs.getValue("rebuildPosts").code()
        assertTrue("$label: rebuildPosts makes a page", rebuild.any { it.opcode == Opcode.NEW_INSTANCE && it.typeText() == sites.pageList.definingClass })
        assertTrue("$label: of the items it's handed", rebuild.any { it.opcode == Opcode.IPUT_OBJECT && it.fieldText() == sites.pageList.text() })
        val handled = rebuild.single { it.methodText() == sites.page.text() } as FiveRegisterInstruction
        val first = rebuild.filter { it.opcode == Opcode.CONST_4 }.associate { (it as OneRegisterInstruction).registerA to (it as NarrowLiteralInstruction).narrowLiteral }
        assertEquals("$label: and hands it to the page handler as a first page", 1, first[handled.registerE])
        assertEquals("$label: nothing else asked of it", listOf(0, 0), listOf(first[handled.registerF], first[handled.registerG]))
    }

    /**
     * The classes the finder reads: those loading Saved's strings and the collection reader's keys,
     * the post model, and the types Saved's grid and options name: its page, its items, its sheet.
     */
    private fun load(bundle: File): List<ClassDef> {
        val models = FixtureDex.models(bundle)
        val seeds = (FixtureDex.classesLoadingAny(bundle, setOf(SAVED_POSTS_FEED, SAVED_REELS_FETCHER, SAVED_OPTIONS_SHEET, COLLECTION_NAME_KEY, COLLECTION_ID_KEY)) +
            FixtureDex.classes(bundle, setOf(models.media, SAVED_COLLECTION_TYPE) + models.holders).values).distinctBy { it.type }
        val have = seeds.map { it.type }.toSet()
        val byType = seeds.associateBy { it.type }
        val named = seeds.filter { owner -> owner.fields.any { it.type == SAVED_COLLECTION_TYPE } || owner.methods.any { FixtureDex.loads(it, SAVED_OPTIONS_SHEET, byType) } }
            .flatMap { owner ->
                owner.methods.flatMap { method ->
                    method.parameterTypes.map(Any::toString) + method.code().mapNotNull { instruction ->
                        when (instruction.opcode) {
                            Opcode.CHECK_CAST, Opcode.NEW_INSTANCE -> instruction.typeText()
                            else -> instruction.methodRef()?.definingClass
                        }
                    }
                }
            }
            .filter { it.startsWith("L") && it !in have }.toSet()
        return (seeds + FixtureDex.classes(bundle, named).values).distinctBy { it.type }
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Method.text() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

    private fun Instruction.methodRef(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.methodText(): String? = methodRef()?.text()

    private fun Instruction.fieldText(): String? = ((this as? ReferenceInstruction)?.reference as? FieldReference)?.text()

    private fun Instruction.typeText(): String? = ((this as? ReferenceInstruction)?.reference as? TypeReference)?.type

    private fun Instruction.registersUsed(): List<Int> = when (this) {
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        else -> emptyList()
    }

    private fun MethodReference.text() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

    private fun FieldReference.text() = "$definingClass->$name:$type"
}
