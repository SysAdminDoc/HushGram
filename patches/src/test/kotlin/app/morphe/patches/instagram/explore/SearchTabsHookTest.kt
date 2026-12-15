/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.Reference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Open Accounts first in search results (#1079), a switch of Hide the Explore grid: the tab the
 * search results screen read from its arguments handed to the extension right after the read, the
 * screen's way back to the tab you left it on landing past the hook, and the reader filled with the
 * holder's list of tab kinds, its own kind-to-place read, the tab controller's pager and the page it
 * shows, and the controller's call showing a tab, which the extension makes once the pager is laid
 * out.
 */
class SearchTabsHookTest {
    private companion object {
        val GOTOS = setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)
        const val VIEW_PAGER = "Landroidx/viewpager/widget/ViewPager;"

        /** The reader's stubs the patch fills. */
        val STUBS = setOf("kinds", "index", "pager", "current", "select")

        /** Each bundle's slice, read once for every test here. */
        val SLICES = HashMap<String, List<ClassDef>>()
    }

    /** The hook the patch writes is in the SearchTabs the bundle ships, public and static, and the reader has both stubs. */
    @Test
    fun theHookAndTheStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(SEARCH_TABS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$START_TAB is not in the extension: $declared", START_TAB.substringAfter("->") in declared)
        val stubs = ExtensionDex.classDef(SEARCH_TAB_READER).methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) }
            .associate { it.name to "(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertEquals("kinds", "(Ljava/lang/Object;)Ljava/util/List;", stubs["kinds"])
        assertEquals("index", "(Ljava/lang/Object;Ljava/lang/Object;)I", stubs["index"])
        assertEquals("pager", "(Ljava/lang/Object;)Ljava/lang/Object;", stubs["pager"])
        assertEquals("current", "(Ljava/lang/Object;)I", stubs["current"])
        assertEquals("select", "(Ljava/lang/Object;I)V", stubs["select"])
    }

    /**
     * In every declared build the results screen's set-up reads its starting tab twice, and each
     * read hands its number to the hook right after it with the tab holder, the branches onto the
     * controller's read still land on it, Instagram's code stays as it was around the hooks, and
     * the stubs read the holder's tab kinds and their places.
     */
    @Test
    fun eachDeclaredBuildHandsItsStartingTabToTheHook() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        // The declared build and the other builds of the version, each compiled on its own.
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every declared build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val name = bundle.parentFile.name + "/" + bundle.name
            val classes = slice(bundle)
            val context = PatchContexts.of(classes)

            val found = context.findSearchTabs()
            val stock = classes.first { it.type == found.type }.methods.single { it.isSetUp(found) }.code()
            val stockBranches = branches(stock)
            context.openAccountsFirst(found)

            assertEquals("$name: two reads, one per branch of the set-up", 2, found.sites.size)
            assertEquals("$name: the set-up's view first", "Landroid/view/View;", found.parameters.first())
            assertEquals("$name: the tab list", "Ljava/util/List;", found.kinds.type)
            assertEquals("$name: the list is the holder's", found.kinds.definingClass, found.index.definingClass)
            assertEquals("$name: a tab's place", "I", found.index.returnType)
            val kind = classes.single { it.type == found.index.parameterTypes.single().toString() }
            assertEquals("$name: the tab kinds are an enum", "Ljava/lang/Enum;", kind.superclass)
            assertEquals("$name: the controller is the holder's", found.kinds.definingClass, found.controller.definingClass)
            assertEquals("$name: the controller's call showing a tab", found.controller.type, found.select.definingClass)
            assertEquals("$name: it takes the tab", listOf("I"), found.select.parameterTypes.map(Any::toString))
            assertEquals("$name: the pager read", VIEW_PAGER, found.pager.returnType)
            assertTrue("$name: no parameters for the pager read", found.pager.parameterTypes.isEmpty())

            val sites = found.sites.sortedBy { it.index }
            for (site in sites) {
                assertTrue(
                    "$name: something branches onto the controller's read at ${site.index}",
                    stockBranches.any { (_, to) -> to == site.index },
                )
            }
            // 459 checks the controller is set, as for a lateinit field, and jumps past a throw to the
            // hand-off (LX/0I8u;->A03 on 386513489): that jump lands on the controller's call with the tab.
            for (site in sites) {
                val check = (site.index + 1 until site.index + 3).firstOrNull { stock[it].opcode == Opcode.IF_NEZ } ?: continue
                val handOff = stockBranches.single { (from, _) -> from == check }.second
                val controller = (stock[site.index] as OneRegisterInstruction).registerA
                assertEquals("$name: the checked controller", controller, (stock[check] as OneRegisterInstruction).registerA)
                assertEquals("$name: the checked controller's hand-off", found.select.toString(), stock[handOff].reference().toString())
                assertEquals("$name: with the tab", listOf(controller, site.tabRegister), (stock[handOff] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD) })
            }
            fun moved(at: Int) = at + 2 * sites.count { it.index <= at }

            val hooked = context.mutableClassDefBy(found.type).methods.single { it.isSetUp(found) }
            val code = hooked.code()
            val hooks = HashSet<Int>()
            sites.forEachIndexed { k, site ->
                val at = site.index + 2 * k
                hooks += at
                hooks += at + 1
                val read = code[at - 1]
                assertEquals("$name: the number read lands right before the hook", Opcode.MOVE_RESULT, read.opcode)
                assertEquals("$name: in the tab's register", site.tabRegister, (read as OneRegisterInstruction).registerA)
                val call = code[at]
                assertEquals("$name: the hook at $at", Opcode.INVOKE_STATIC, call.opcode)
                assertEquals("$name: calls $START_TAB", START_TAB, call.reference().toString())
                val registers = call as FiveRegisterInstruction
                assertEquals("$name: tab and holder", listOf(site.tabRegister, site.holderRegister), listOf(registers.registerC, registers.registerD))
                assertEquals("$name: two registers", 2, registers.registerCount)
                val answer = code[at + 1]
                assertEquals("$name: the answer", Opcode.MOVE_RESULT, answer.opcode)
                assertEquals("$name: back in the tab's register", site.tabRegister, (answer as OneRegisterInstruction).registerA)
                assertEquals("$name: the controller's read right after", moved(site.index), at + 2)
                val controller = code[at + 2]
                assertEquals("$name: the controller's read", Opcode.IGET_OBJECT, controller.opcode)
                assertEquals("$name: off the holder", found.kinds.definingClass, (controller.reference() as FieldReference).definingClass)
            }

            val kept = code.filterIndexed { at, _ -> at !in hooks }
            assertEquals("$name: Instagram's set-up around the hooks", stock.map { it.kind() }, kept.map { it.kind() })
            val targets = code.indices.mapNotNull { at -> (code[at] as? BuilderOffsetInstruction)?.let { at to it.target.location.index } }.toMap()
            for ((from, to) in stockBranches) {
                assertEquals("$name: the branch at $from still lands on what it did", moved(to), targets[moved(from)])
            }
            assertTrue("$name: nothing branches onto a hook", targets.values.none { it in hooks })

            assertStubsFilled(name, context, found)
            assertEquals(
                "$name: methods calling $START_TAB", 1,
                classes.map { it.type }.distinct().sumOf { type -> context.mutableClassDefBy(type).methods.count { m -> m.code().any { it.reference()?.toString() == START_TAB } } },
            )
        }
    }

    /** A build whose holder turns no tab kind into a place is refused, the step stays out, and nothing is written. */
    @Test
    fun aBuildWithNoTabKindsStaysOff() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundle = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }.first()
        val classes = slice(bundle)
        val kind = PatchContexts.of(classes).findSearchTabs().index.parameterTypes.single().toString()

        val without = classes.filter { it.type != kind }
        val context = PatchContexts.of(without)
        val refused = assertThrows(PatchException::class.java) { context.findSearchTabs() }
        assertTrue(refused.message, refused.message!!.contains("turning a tab kind into a number"))
        assertNull(context.searchTabsStep())
        val written = without.map { it.type }.distinct().filter { type ->
            context.mutableClassDefBy(type).methods.any { m -> m.code().any { it.reference()?.toString() == START_TAB } }
        }
        assertTrue("nothing calls the hook: $written", written.isEmpty())
        val stubs = context.mutableClassDefBy(SEARCH_TAB_READER).methods.filter { it.name in STUBS }
        assertEquals("every stub", STUBS, stubs.map { it.name }.toSet())
        assertTrue("the stubs stay stubs", stubs.all { stub -> stub.code().none { it.opcode == Opcode.CHECK_CAST } })
    }

    /** A build whose pager can't be asked for the page it shows is refused, so the extension never shows Accounts half-read. */
    @Test
    fun aBuildWithNoPagerReadStaysOff() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundle = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }.first()
        val without = slice(bundle).filter { it.type != VIEW_PAGER }
        val context = PatchContexts.of(without)
        val refused = assertThrows(PatchException::class.java) { context.findSearchTabs() }
        assertTrue(refused.message, refused.message!!.contains(VIEW_PAGER))
        assertNull(context.searchTabsStep())
        val stubs = context.mutableClassDefBy(SEARCH_TAB_READER).methods.filter { it.name in STUBS }
        assertTrue("the stubs stay stubs", stubs.all { stub -> stub.code().none { it.opcode == Opcode.CHECK_CAST } })
    }

    private fun assertStubsFilled(name: String, context: BytecodePatchContext, found: SearchTabSites) {
        val reader = context.mutableClassDefBy(SEARCH_TAB_READER).methods
        val kinds = reader.single { it.name == "kinds" }.code()
        assertEquals("$name: kinds", listOf(Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.RETURN_OBJECT), kinds.take(3).map { it.opcode })
        assertEquals("$name: kinds casts to the holder", found.kinds.definingClass, (kinds[0].reference() as TypeReference).type)
        assertEquals("$name: kinds reads the list", found.kinds.toString(), kinds[1].reference().toString())
        val index = reader.single { it.name == "index" }.code()
        assertEquals(
            "$name: index",
            listOf(Opcode.CHECK_CAST, Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT, Opcode.RETURN),
            index.take(5).map { it.opcode },
        )
        assertEquals("$name: index casts to the holder", found.index.definingClass, (index[0].reference() as TypeReference).type)
        assertEquals("$name: and to the kind", found.index.parameterTypes.single().toString(), (index[1].reference() as TypeReference).type)
        assertEquals("$name: index asks the holder", found.index.toString(), index[2].reference().toString())

        val holder = found.controller.definingClass
        val pager = reader.single { it.name == "pager" }.code()
        assertEquals(
            "$name: pager",
            listOf(Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT),
            pager.take(5).map { it.opcode },
        )
        assertEquals("$name: pager casts to the holder", holder, (pager[0].reference() as TypeReference).type)
        assertEquals("$name: pager reads the controller", found.controller.toString(), pager[1].reference().toString())
        assertEquals("$name: and asks it for its pager", found.pager.toString(), pager[2].reference().toString())
        val current = reader.single { it.name == "current" }.code()
        assertEquals(
            "$name: current",
            listOf(
                Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT,
                Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT, Opcode.RETURN,
            ),
            current.take(7).map { it.opcode },
        )
        assertEquals("$name: current reads the controller", found.controller.toString(), current[1].reference().toString())
        assertEquals("$name: and its pager", found.pager.toString(), current[2].reference().toString())
        assertEquals("$name: and the page it shows", "$VIEW_PAGER->getCurrentItem()I", current[4].reference().toString())
        val select = reader.single { it.name == "select" }.code()
        assertEquals(
            "$name: select",
            listOf(Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.INVOKE_VIRTUAL, Opcode.RETURN_VOID),
            select.take(4).map { it.opcode },
        )
        assertEquals("$name: select casts to the holder", holder, (select[0].reference() as TypeReference).type)
        assertEquals("$name: select reads the controller", found.controller.toString(), select[1].reference().toString())
        assertEquals("$name: and shows the tab the way the set-up does", found.select.toString(), select[2].reference().toString())
        val call = select[2] as FiveRegisterInstruction
        assertEquals("$name: on the controller, with the tab", 2, call.registerCount)
    }

    /**
     * The bundle's classes the patch reads: the ones loading the argument's name (pools included),
     * the classes their reads of it read a field off, the classes they hand an int to with nothing
     * back (the tab controller among them) and the pager, the kinds the holders turn into a number
     * (pools included, since the Accounts tab's name can be pooled), and the extension's reader.
     */
    private fun slice(bundle: File): List<ClassDef> = SLICES.getOrPut(bundle.path) {
        val loading = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, STARTING_TAB))
        val have = loading.mapTo(HashSet()) { it.type }
        val readers = loading.flatMap { it.methods }.filter { method ->
            method.code().any { (it.reference() as? MethodReference)?.name == "getInt" }
        }
        val holderTypes = readers.flatMap { it.code() }.filter { it.opcode == Opcode.IGET_OBJECT }
            .map { (it.reference() as FieldReference).definingClass }.filterTo(HashSet()) { it !in have }
        val controllerTypes = readers.flatMap { it.code() }.filter { it.opcode == Opcode.INVOKE_VIRTUAL }
            .mapNotNull { it.reference() as? MethodReference }
            .filter { it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("I") }
            .mapTo(HashSet()) { it.definingClass }.apply { add(VIEW_PAGER) }
            .filterTo(HashSet()) { it !in have && it !in holderTypes }
        val found = FixtureDex.classes(bundle, holderTypes + controllerTypes)
        val holders = found.filterKeys { it in holderTypes }.values.toList()
        have += found.keys
        val kindTypes = holders.flatMap { it.methods }.filter { it.returnType == "I" && it.parameterTypes.size == 1 }
            .map { it.parameterTypes.single().toString() }.filterTo(HashSet()) { it.startsWith("L") && it !in have }
        val kinds = FixtureDex.withStringPools(bundle, FixtureDex.classes(bundle, kindTypes).values).filter { have.add(it.type) }
        loading + found.values + kinds + ExtensionDex.classDef(SEARCH_TAB_READER)
    }

    /** Every branch in [code] as where it is and the instruction it lands on, by place. */
    private fun branches(code: List<Instruction>): List<Pair<Int, Int>> {
        val address = IntArray(code.size)
        var next = 0
        for (at in code.indices) {
            address[at] = next
            next += code[at].codeUnits
        }
        val byAddress = address.withIndex().associate { (at, unit) -> unit to at }
        return code.indices.mapNotNull { at ->
            (code[at] as? OffsetInstruction)?.let { at to byAddress.getValue(address[at] + it.codeOffset) }
        }
    }

    private fun Method.isSetUp(found: SearchTabSites) = name == found.name && parameterTypes.map(Any::toString) == found.parameters
    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()
    private fun Instruction.reference(): Reference? = (this as? ReferenceInstruction)?.reference
    private fun Instruction.kind() = if (opcode in GOTOS) Opcode.GOTO else opcode
}
