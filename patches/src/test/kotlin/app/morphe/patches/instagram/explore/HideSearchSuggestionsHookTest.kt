/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hide suggested accounts in search, a switch of Hide the Explore grid: the search screen's builder, found and hooked. */
class HideSearchSuggestionsHookTest {
    private val newSearch = "Lfixture/NewSearch;"
    private val item = "Lfixture/SearchItem;"
    private val kind = "Lfixture/SearchKind;"
    private val config = "Lfixture/SearchConfig;"
    private val builderParameters = listOf("Lfixture/Repository;", newSearch, "Ljava/util/List;", "Z")
    private val static = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value

    /** The hook the patch writes is in the SearchSuggestions the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(SEARCH_SUGGESTIONS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$NULL_STATE_ITEMS is not in the extension: $declared", NULL_STATE_ITEMS.substringAfter("->") in declared)
    }

    /** The builder starts by filtering its list, and Instagram's own code follows untouched. */
    @Test
    fun theBuilderIsHooked() {
        val context = PatchContexts.of(classes())
        val builderBefore = classes().single { it.type == newSearch }.methods.single().code()

        val sites = findSearchSuggestions()
        hideSearchSuggestions(sites)

        assertEquals("the items", item, sites.itemType)
        val builder = context.mutableClassDefBy(newSearch).methods.single()
        assertItemsFiltered("stand-in", builder, builder.implementation!!.registerCount - 2)
        assertEquals("Instagram's builder after the filter", builderBefore.map { it.opcode }, builder.code().drop(2).map { it.opcode })
    }

    /** A build the patch can't read fails at patch time, saying what it found, before anything is written. */
    @Test
    fun aBuildThePatchCantReadFailsBeforeAnythingChanges() {
        val cases = listOf(
            classes(builderHoldsRecents = false) to "expected one builder of the search screen taking a list and holding $SHOW_MORE_RECENTS, found 0",
            classes(loopsToStart = true) to "something in $newSearch->A00 jumps back to its start",
            classes(kindNames = listOf("RECENTS", "NULLSTATE_SUGGESTIONS")) to
                "expected the search screen's builder to cast to one class with a kind naming SUGGESTED_USERS, found []",
            classes(kindNames = listOf("SUGGESTED_USERS")) to "expected one enum field of $item whose type names all of $SEARCH_ITEM_KINDS",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(expected, PatchException::class.java) {
                hideSearchSuggestions(findSearchSuggestions())
            }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            val written = classes.map { it.type }.distinct().flatMap { type -> context.mutableClassDefBy(type).methods }
                .filter { method -> method.code().any { it.referenceText() == NULL_STATE_ITEMS } }
            assertTrue("$expected: something was written to $written", written.isEmpty())
        }
    }

    /** In each declared build the builder is there once and hooked. */
    @Test
    fun eachDeclaredBuildHooksTheBuilder() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        // The declared build and the other builds of the version, each compiled on its own.
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every declared build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val holders = mutableListOf<ClassDef>()
            val casts = mutableSetOf<String>()
            FixtureDex.forEach(bundle) { dex ->
                for (classDef in dex.classes) {
                    val holding = classDef.methods.filter { m -> m.code().any { it.string() == NULL_STATE_SUGGESTED } }
                    if (holding.isNotEmpty() || classDef.superclass == "Ljava/lang/Enum;") holders += ImmutableClassDef.of(classDef)
                    holding.forEach { m -> m.code().filter { it.opcode == Opcode.CHECK_CAST }.forEach { casts += (it.reference() as TypeReference).type } }
                }
            }
            FixtureDex.forEach(bundle) { dex ->
                for (classDef in dex.classes) {
                    if (classDef.type in casts && holders.none { it.type == classDef.type }) holders += ImmutableClassDef.of(classDef)
                }
            }
            val context = PatchContexts.of(holders)

            val sites = findSearchSuggestions()
            hideSearchSuggestions(sites)

            val builder = context.mutableClassDefBy(sites.builderType).methods.single { it.name == sites.builderName && it.parameterTypes.map(CharSequence::toString) == sites.builderParameters }
            assertEquals("${bundle.name}: the builder's list", "Ljava/util/List;", sites.builderParameters[2])
            assertItemsFiltered(bundle.name, builder, builder.implementation!!.registerCount - 2)
            assertEquals(
                "${bundle.name}: methods calling $NULL_STATE_ITEMS", 1,
                holders.map { it.type }.distinct().sumOf { type -> context.mutableClassDefBy(type).methods.count { m -> m.code().any { it.referenceText() == NULL_STATE_ITEMS } } },
            )
        }
    }

    /** First thing: the list's register handed to the extension and its answer put back in it. */
    private fun assertItemsFiltered(what: String, method: Method, list: Int) {
        val code = method.code()
        assertEquals("$what: the call", Opcode.INVOKE_STATIC_RANGE, code[0].opcode)
        assertEquals("$what: the hook", NULL_STATE_ITEMS, code[0].referenceText())
        assertEquals("$what: the list", list, (code[0] as RegisterRangeInstruction).startRegister)
        assertEquals("$what: the answer", Opcode.MOVE_RESULT_OBJECT, code[1].opcode)
        assertEquals("$what: back in the list's register", list, (code[1] as OneRegisterInstruction).registerA)
        assertEquals("$what: hooks", 1, code.count { it.referenceText() == NULL_STATE_ITEMS })
    }

    /**
     * The screen's static builder, loading the two names and Show more and casting to its config and
     * to its items, whose kind is an enum naming RECENTS and SUGGESTED_USERS.
     */
    private fun classes(
        builderHoldsRecents: Boolean = true,
        loopsToStart: Boolean = false,
        kindNames: List<String> = listOf("RECENTS", "SUGGESTED_USERS", "NULLSTATE_SUGGESTIONS"),
    ): List<ClassDef> {
        val names = """
            const-string v0, "$NULL_STATE_SUGGESTED"
            const-string v0, "$FOLLOW_CHAINING_UNIT"
        """
        val builder = method(
            newSearch, "A00", builderParameters, "Lfixture/Screen;", 2, static,
            listOfNotNull(
                if (loopsToStart) ":start" else null,
                names,
                if (builderHoldsRecents) "const-string v0, \"$SHOW_MORE_RECENTS\"" else null,
                "invoke-interface {p2}, Ljava/util/List;->iterator()Ljava/util/Iterator;",
                "move-result-object v0",
                "invoke-interface {v0}, Ljava/util/Iterator;->next()Ljava/lang/Object;",
                "move-result-object v1",
                "check-cast v1, $item",
                "check-cast v0, $config",
                if (loopsToStart) "if-eqz p3, :start" else null,
                "const/4 v0, 0x0",
                "return-object v0",
            ).joinToString("\n"),
        )
        val setup = method(
            kind, "<clinit>", emptyList(), "V", 1, static or AccessFlags.CONSTRUCTOR.value,
            (kindNames.map { "const-string v0, \"$it\"" } + "return-void").joinToString("\n"),
        )
        val instance = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
        return listOf(
            classDef(newSearch, "Ljava/lang/Object;", listOf(builder)),
            classDef(item, "Ljava/lang/Object;", emptyList(), listOf(ImmutableField(item, "A03", kind, instance, null, null, null))),
            classDef(config, "Ljava/lang/Object;", emptyList(), listOf(ImmutableField(config, "A08", "Z", instance, null, null, null))),
            classDef(kind, "Ljava/lang/Enum;", listOf(setup)),
        )
    }

    private fun method(owner: String, name: String, parameters: List<String>, returns: String, registers: Int, flags: Int, body: String): Method {
        val total = registers + parameters.sumOf { if (it == "J" || it == "D") 2L else 1L }.toInt() + if (AccessFlags.STATIC.isSet(flags)) 0 else 1
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(total, emptyList(), null, null),
            ),
        )
        mutable.addInstructions(0, body.lines().filter { it.isNotBlank() }.joinToString("\n") { it.trim() })
        return ImmutableMethod.of(mutable)
    }

    private fun classDef(type: String, superclass: String, methods: List<Method>, fields: List<ImmutableField> = emptyList()): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, superclass, null, null, null, fields, methods)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference

    private fun Instruction.referenceText(): String? = (reference() as? MethodReference)?.toString()

    private fun Instruction.string(): String? = (reference() as? StringReference)?.string
}
