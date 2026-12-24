/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Date button on search results (#898): the bar set up of a search's results screen hands its bar
 * over first thing and calls back right before each return, with every jump to a return going
 * through the call, and the stub puts the button on through the bar's own icon button setter, in
 * every build of the declared version.
 */
class SearchDateButtonFixtureTest {
    /** The hooks and the stub are in the SearchDateButton the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(SEARCH_DATE_BUTTON).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(SEARCH_BAR_CONFIGURE, SEARCH_BAR_CONFIGURED)) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
        assertTrue("the stub is not in the extension: $declared", "$ADD_BUTTON_STUB$ADD_BUTTON_SHAPE" in declared)
    }

    @Test
    fun eachDeclaredBuildPutsTheButtonOnTheResultsBar() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                placesTheButton(slice(bundle), bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /** The same in the other builds of each declared version, which Redex compiled on their own. */
    @Test
    fun eachOtherBuildPutsTheButtonOnTheResultsBar() {
        val builds = Fixtures.otherBuilds()
        for (apk in builds) placesTheButton(slice(apk), apk.parentFile.name)
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, builds.size)
    }

    @Test
    fun noExtensionFailsTheFind() {
        // Read outside assertThrows, so a run without the fixtures skips here instead of failing.
        val declared = DECLARED
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(declared.filter { it.type != SEARCH_DATE_BUTTON }).findSearchDateBar() }
        assertTrue(failure.message!!, failure.message!!.contains("the extension has no $SEARCH_DATE_BUTTON"))
    }

    /**
     * A build whose results bar moved goes in without the button: nothing is written, the stub
     * puts nothing on, and the rest of Hide the Explore grid carries on.
     */
    @Test
    fun aBuildWithoutTheBarGoesInWithoutTheButton() {
        val bars = DECLARED.filter { holder -> holder.methods.any { it.returnType == ACTION_BUTTON } }.map { it.type }.toSet()
        assertTrue("the slice holds the bar", bars.isNotEmpty())
        val classes = DECLARED.filter { it.type !in bars }
        val context = PatchContexts.of(classes)
        val failure = assertThrows(PatchException::class.java) { context.findSearchDateBar() }
        assertTrue(failure.message!!, failure.message!!.contains("found 0"))
        val skipped = PatchContexts.of(classes)
        assertNull(skipped.searchDateButton())

        val stub = skipped.mutableClassDefBy(SEARCH_DATE_BUTTON).methods.single { it.name == ADD_BUTTON_STUB }
        assertEquals(listOf(Opcode.CONST_4, Opcode.RETURN_OBJECT), stub.code().map { it.opcode })
        val holders = classes.filter { holder -> holder.methods.any { m -> m.parameterTypes.map(Any::toString).any { it in bars } } }
        assertTrue("the slice still holds the set up", holders.isNotEmpty())
        for (holder in holders) {
            val written = skipped.mutableClassDefBy(holder.type).methods.filter { m -> m.code().any { it.referenceText()?.startsWith(SEARCH_DATE_BUTTON) == true } }
            assertTrue("${holder.type}: nothing is written", written.isEmpty())
        }
    }

    /** Finds and patches one build, then reads back the set up's hooks and the stub's body. */
    private fun placesTheButton(classes: List<ClassDef>, label: String) {
        val context = PatchContexts.of(classes)
        val found = context.findSearchDateBar()
        val stock = classes.single { it.type == found.method.definingClass }.methods
            .single { it.name == found.method.name && it.parameterTypes.map(Any::toString) == listOf(found.bar) && it.returnType == "V" }
        val what = "$label ${stock.definingClass}->${stock.name}"
        val stockCode = stock.code().filter { it.opcode != Opcode.NOP }
        val returns = stockCode.count { it.opcode == Opcode.RETURN_VOID }
        assertTrue("$what: returns", returns > 0)

        val write = context.searchDateButton()
        assertTrue("$what: the date button goes in", write != null)
        write!!()

        val method = context.mutableClassDefBy(stock.definingClass).methods
            .single { it.name == stock.name && it.parameterTypes.map(Any::toString) == listOf(found.bar) && it.returnType == "V" }
        val all = method.implementation!!.instructions.toList()
        val code = all.filter { it.opcode != Opcode.NOP }

        // First thing, the bar goes over from its parameter register, as a range.
        assertEquals("$what: a range call first", Opcode.INVOKE_STATIC_RANGE, code.first().opcode)
        assertEquals("$what: to configure", SEARCH_BAR_CONFIGURE, code.first().referenceText())
        val handed = code.first() as RegisterRangeInstruction
        assertEquals("$what: the bar's register", stock.implementation!!.registerCount - 1, handed.startRegister)
        assertEquals("$what: one register", 1, handed.registerCount)
        assertEquals("$what: once", 1, code.count { it.referenceText() == SEARCH_BAR_CONFIGURE })
        assertEquals("$what: the same registers", stock.implementation!!.registerCount, method.implementation!!.registerCount)

        // Right before each return, the call back.
        assertEquals("$what: one call per return and the entry", stockCode.size + 1 + returns, code.size)
        val calls = code.indices.filter { code[it].referenceText() == SEARCH_BAR_CONFIGURED }
        assertEquals("$what: one call per return", returns, calls.size)
        for (at in calls) {
            assertEquals("$what: a plain call", Opcode.INVOKE_STATIC, code[at].opcode)
            assertEquals("$what: right before a return", Opcode.RETURN_VOID, code[at + 1].opcode)
        }
        val kept = code.drop(1).filter { it.referenceText() != SEARCH_BAR_CONFIGURED }
        assertEquals("$what: Instagram's own code is kept", stockCode.map { it.opcode.kind() }, kept.map { it.opcode.kind() })

        // No jump skips a call to land on its return, or runs the entry hook again.
        for (jump in all.filterIsInstance<BuilderOffsetInstruction>()) {
            val at = jump.target.location.index
            assertTrue("$what: a jump lands on the entry hook", at != 0)
            assertTrue("$what: a jump skips the call to land on a return", all[at].opcode != Opcode.RETURN_VOID)
        }

        assertStubAdds("$label $ADD_BUTTON_STUB", context.mutableClassDefBy(SEARCH_DATE_BUTTON).methods.single { it.name == ADD_BUTTON_STUB }, found)
    }

    /**
     * The stub puts the button on only when it was handed the bar, by casting it and calling its
     * icon button setter with the tap and the icon, and answers what the setter made, or null.
     */
    private fun assertStubAdds(what: String, stub: Method, found: SearchDateBar) {
        val code = stub.code()
        assertEquals("$what: four registers", 4, stub.implementation!!.registerCount)
        assertEquals("$what: the body", STUB_BODY, code.map { it.opcode })
        assertEquals("$what: checks it's the bar", found.bar, ((code[0] as ReferenceInstruction).reference as TypeReference).type)
        assertEquals("$what: then casts it", found.bar, ((code[2] as ReferenceInstruction).reference as TypeReference).type)
        val adder = "${found.add.definingClass}->${found.add.name}(${found.add.parameterTypes.joinToString("")})${found.add.returnType}"
        assertEquals("$what: the bar's setter", adder, code[3].referenceText())
        assertEquals("$what: on the bar's own class", found.bar, found.add.definingClass)
        assertEquals("$what: an ActionButton", ACTION_BUTTON, found.add.returnType)
        assertEquals("$what: the check skips to null", 6, (stub.implementation!!.instructions.toList()[1] as BuilderOffsetInstruction).target.location.index)
    }

    /**
     * The classes loading the bar helper's name, the bars their one-parameter methods take, their
     * string pools, the extension's SearchDateButton and SettingsStatus, whose answer the step turns on.
     */
    private fun slice(bundle: File): List<ClassDef> {
        val found = FixtureDex.classesLoading(bundle, SERP_BAR_CONFIGURATOR)
        assertTrue("${bundle.name}: a class loading $SERP_BAR_CONFIGURATOR", found.isNotEmpty())
        val have = found.map { it.type }.toSet()
        val bars = found.flatMap { it.methods }
            .filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.parameterTypes.size == 1 }
            .map { it.parameterTypes.single().toString() }.filter { it.startsWith("L") }.toSet()
        val more = FixtureDex.classes(bundle, bars - have).values
        return FixtureDex.withStringPools(bundle, (found + more).distinctBy { it.type }).distinctBy { it.type } +
            ExtensionDex.classDef(SEARCH_DATE_BUTTON) + ExtensionDex.classDef(SETTINGS_STATUS)
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()
    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()
    private fun Opcode.kind(): Opcode = if (this == Opcode.GOTO_16 || this == Opcode.GOTO_32) Opcode.GOTO else this

    private companion object {
        val STUB_BODY = listOf(
            Opcode.INSTANCE_OF, Opcode.IF_EQZ, Opcode.CHECK_CAST,
            Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT,
            Opcode.CONST_4, Opcode.RETURN_OBJECT,
        )

        /** The declared bundle's slice, read once for the tests that only need one build. */
        val DECLARED: List<ClassDef> by lazy {
            val bundle = Fixtures.files { it.extension == "apks" && it.name.contains("-${Fixtures.VERSION}-") }.first()
            SearchDateButtonFixtureTest().slice(bundle)
        }
    }
}
