/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.tray

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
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
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hide the Music for you card's half of Hide suggested stories: the card's flag read, found and answered. */
class HideMusicCardHookTest {
    private val session = "Lcom/instagram/common/session/UserSession;"
    private val configs = "Lcom/facebook/mobileconfig/factory/MobileConfigUnsafeContext;"
    private val gate = "Lfixture/MusicCardGate;"
    private val caller = "Lfixture/MusicCardInjector;"
    private val repository = "Lfixture/MusicCardRepository;"
    private val viewerFilter = "Lfixture/ReelViewerFilter;"
    private val flagHex = MUSIC_CARD_FLAG.toString(16)

    /** The hook the patch writes is in the StoriesTray the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(MUSIC_CARD.substringBefore("->")).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$MUSIC_CARD is not in the extension: $declared", MUSIC_CARD.substringAfter("->") in declared)
    }

    /** The check's flag read gets its answer passed through the extension, and nothing else in it changes. */
    @Test
    fun theCardsFlagIsAnswered() {
        val context = PatchContexts.of(classes())
        val before = classes().single { it.type == gate }.methods.single { it.name == "A00" }.code().size

        context.hideMusicCard()

        val patched = context.mutableClassDefBy(gate).methods.single { it.name == "A00" }
        assertAnswered("stand-in", patched)
        assertEquals("what else was added", before + 2, patched.code().size)
    }

    /** A build the patch can't read fails at patch time, saying what it found, before anything is written. */
    @Test
    fun aBuildThePatchCantReadFailsBeforeAnythingChanges() {
        val cases = listOf(
            classes(repositoryHolds = "SomethingElse") to "no class holds $MUSIC_CARD_REPOSITORY",
            classes(reads = 0) to "expected one read of the Music for you card flag $flagHex, found 0",
            classes(reads = 2) to "expected one read of the Music for you card flag $flagHex, found 2",
            classes(flag = MUSIC_CARD_FLAG + 1) to "expected one read of the Music for you card flag $flagHex, found 0",
            classes(sharedRead = true) to "the read of $flagHex in $gate->A00 is shared with another flag",
            classes(takes = "Ljava/lang/Object;") to "$flagHex is read in $gate->A00(Ljava/lang/Object;)Z, not in a check of the session",
            classes(casts = false) to "nothing that asks $gate->A00 casts to the class holding $MUSIC_CARD_REPOSITORY",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(expected, PatchException::class.java) { context.hideMusicCard() }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            val written = classes.map { it.type }.distinct().flatMap { type -> context.mutableClassDefBy(type).methods }
                .filter { method -> method.code().any { it.referenceText() == MUSIC_CARD } }
            assertTrue("$expected: something was written to $written", written.isEmpty())
        }
    }

    /**
     * 451's 385713073 builds the repository in a static factory of another class (`0QbN.A00`),
     * which holds its name, and the code asking the check casts to the class the factory makes.
     */
    @Test
    fun aRepositoryBuiltByAFactoryIsTheCardsData() {
        val context = PatchContexts.of(classes(factory = true))
        assertEquals("$gate->A00", context.findMusicCard().let { "${it.type}->${it.name}" })
        context.hideMusicCard()
        assertAnswered("factory stand-in", context.mutableClassDefBy(gate).methods.single { it.name == "A00" })
    }

    /**
     * The viewer's copies of the check are answered too: handed its list alone (456 to 458) or the
     * list and a flag (459's ReelViewerFragment.A1W). A copy handed anything else is an update the
     * patch hasn't seen.
     */
    @Test
    fun theViewersCopiesOfTheCheckAreAnsweredToo() {
        val list = "Ljava/util/List;"
        val context = PatchContexts.of(classes(copies = listOf(listOf(list), listOf(list, "Z"))))
        assertEquals("$gate->A00", context.findMusicCard().let { "${it.type}->${it.name}" })
        context.hideMusicCard()
        assertAnswered("the check", context.mutableClassDefBy(gate).methods.single { it.name == "A00" })
        for (name in listOf("A00", "A01")) {
            assertAnswered("the copy $name", context.mutableClassDefBy(viewerFilter).methods.single { it.name == name })
        }

        val odd = PatchContexts.of(classes(copies = listOf(listOf(list, "Ljava/lang/Object;"))))
        val failure = assertThrows(PatchException::class.java) { odd.hideMusicCard() }
        assertTrue(failure.message, failure.message!!.contains("expected one read of the Music for you card flag $flagHex, found 2"))
    }

    /** A factory holding the name but making something else names no repository. */
    @Test
    fun aFactoryMakingAnotherClassFailsThePatch() {
        val context = PatchContexts.of(classes(factory = true, factoryMakes = "Lfixture/Other;"))
        val failure = assertThrows(PatchException::class.java) { context.hideMusicCard() }
        assertTrue(failure.message, failure.message!!.contains("no class holds $MUSIC_CARD_REPOSITORY"))
    }

    /**
     * In each declared build one read of the flag is a check of the session, asked by code that
     * casts to the music midcard repository, and it's answered. On 451's 385713073 that's
     * LX/06yB.A00, asked by the code that adds the card to the viewer's list. 456 also copies the
     * check into the viewer's two list filters (ReelViewerFragment.A1g and 0MbB.A04 on 386214574),
     * each handed only the list, and those reads are answered too. 459 keeps one copy
     * (ReelViewerFragment.A1W on 386513489), handed the list and a boolean.
     */
    @Test
    fun eachDeclaredBuildHidesTheCard() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        // The declared build and the other builds of the version, each compiled on its own.
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every 456 build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val loaders = mutableMapOf<String, List<Method>>()
            val holders = mutableListOf<ClassDef>()
            FixtureDex.forEach(bundle) { dex ->
                for (classDef in dex.classes) {
                    val loads = classDef.methods.filter { it.loadsTheFlag() }
                    if (loads.isNotEmpty()) loaders[classDef.type] = loads.map(ImmutableMethod::of)
                    if (loads.isNotEmpty() || classDef.methods.any { it.holds(MUSIC_CARD_REPOSITORY) }) holders += ImmutableClassDef.of(classDef)
                }
            }
            val names = loaders.mapValues { (_, loads) -> loads.joinToString { it.name } }
            val loads = loaders.flatMap { (type, methods) -> methods.map { type to it } }
            val checks = loads.filter { (_, method) -> method.parameterTypes.map(CharSequence::toString) == listOf(session) }
            assertEquals("${bundle.name}: checks of the session loading $flagHex: $names", 1, checks.size)
            val (gateType, gate) = checks.single()
            val gateName = gate.name
            for ((type, method) in loads - checks.toSet()) {
                // The list first, then flags only (459 hands its one copy a boolean too).
                val handed = method.parameterTypes.map(CharSequence::toString)
                assertEquals("${bundle.name}: what $type->${method.name} is handed first", "Ljava/util/List;", handed.firstOrNull())
                assertTrue("${bundle.name}: what $type->${method.name} is handed after: $handed", handed.drop(1).all { it.length == 1 })
            }
            FixtureDex.forEach(bundle) { dex ->
                for (classDef in dex.classes) {
                    if (classDef.type !in loaders && classDef.methods.any { m -> m.code().any { it.calls(gateType, gateName) } }) {
                        holders += ImmutableClassDef.of(classDef)
                    }
                }
            }
            val context = PatchContexts.of(holders)

            val read = context.findMusicCard()
            context.hideMusicCard()

            assertEquals("${bundle.name}: the check", "$gateType->$gateName", "${read.type}->${read.name}")
            for ((type, method) in loads) {
                val patched = context.mutableClassDefBy(type).methods
                assertAnswered("${bundle.name}: $type->${method.name}", patched.single {
                    it.name == method.name && it.parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString)
                })
                assertEquals("${bundle.name}: methods hooked in $type", 1, patched.count { m -> m.code().any { it.referenceText() == MUSIC_CARD } })
            }
        }
    }

    /** Right after the flag's move-result: the range call with that register, and its answer back in it. */
    private fun assertAnswered(what: String, method: Method) {
        val code = method.code()
        val load = code.indexOfFirst { it.opcode == Opcode.CONST_WIDE && (it as WideLiteralInstruction).wideLiteral == MUSIC_CARD_FLAG }
        assertTrue("$what: no load of $flagHex", load >= 0)
        val result = (load + 1 until code.size).first { code[it].opcode == Opcode.MOVE_RESULT }
        val register = (code[result] as OneRegisterInstruction).registerA
        assertEquals("$what: hooks", 1, code.count { it.referenceText() == MUSIC_CARD })
        assertEquals("$what: the call", Opcode.INVOKE_STATIC_RANGE, code[result + 1].opcode)
        assertEquals("$what: the hook", MUSIC_CARD, code[result + 1].referenceText())
        assertEquals("$what: what it's handed", register, (code[result + 1] as RegisterRangeInstruction).startRegister)
        assertEquals("$what: the answer", Opcode.MOVE_RESULT, code[result + 2].opcode)
        assertEquals("$what: the register", register, (code[result + 2] as OneRegisterInstruction).registerA)
    }

    /**
     * Shaped like 450's: a static check of the session reading the flag through a cast config, a
     * caller that casts something to the repository class and asks the check, and the repository,
     * whose constructor holds its name. With [factory], as on 451, a static factory of another
     * class holds the name instead and makes [factoryMakes].
     */
    private fun classes(
        repositoryHolds: String = MUSIC_CARD_REPOSITORY,
        reads: Int = 1,
        flag: Long = MUSIC_CARD_FLAG,
        sharedRead: Boolean = false,
        takes: String = session,
        casts: Boolean = true,
        factory: Boolean = false,
        factoryMakes: String = repository,
        copies: List<List<String>> = emptyList(),
    ): List<ClassDef> {
        val static = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value
        val readFlag = List(reads) {
            """
                invoke-static {p0}, Lfixture/Configs;->of(Ljava/lang/Object;)Ljava/lang/Object;
                move-result-object v2
                ${if (sharedRead) "if-eqz v2, :cast$it" else ""}
                const-wide v0, 0x${flag.toString(16)}L
                ${if (sharedRead) ":cast$it" else ""}
                check-cast v2, $configs
                invoke-interface {v2, v0, v1}, $configs->read(J)Z
                move-result v0
            """.trimIndent()
        }.joinToString("\n")
        val check = method(gate, "A00", listOf(takes), "Z", 3, static, readFlag + "\nreturn v0")
        val ask = method(
            caller, "A00", listOf(session, "Ljava/lang/Object;"), "Z", 2, static,
            listOf(
                if (casts) "check-cast p1, $repository" else "",
                "invoke-static {p0}, $gate->A00($takes)Z",
                "move-result v0",
                "return v0",
            ).filter { it.isNotBlank() }.joinToString("\n"),
        )
        val init = method(
            repository, "<init>", listOf(session), "V", 2, AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value,
            if (factory) "return-void" else "const-string v0, \"$repositoryHolds\"\nreturn-void",
        )
        val make = method(
            "Lfixture/MusicCardFactory;", "A00", listOf("Ljava/lang/Object;"), repository, 2, static,
            "new-instance v1, $factoryMakes\nconst-string v0, \"$repositoryHolds\"\nreturn-object v1",
        )
        // The stories viewer's own copies of the check, each reading the flag itself (456 on).
        val copyMethods = copies.mapIndexed { index, parameters ->
            method(viewerFilter, "A0$index", parameters, "Z", 3, static, """
                invoke-static {p0}, Lfixture/Configs;->of(Ljava/lang/Object;)Ljava/lang/Object;
                move-result-object v2
                const-wide v0, 0x${flag.toString(16)}L
                check-cast v2, $configs
                invoke-interface {v2, v0, v1}, $configs->read(J)Z
                move-result v0
                return v0
            """.trimIndent())
        }
        return listOfNotNull(
            classDef(gate, "Ljava/lang/Object;", listOf(check)),
            classDef(caller, "Ljava/lang/Object;", listOf(ask)),
            classDef(repository, "Ljava/lang/Object;", listOf(init)),
            if (factory) classDef("Lfixture/MusicCardFactory;", "Ljava/lang/Object;", listOf(make)) else null,
            if (copyMethods.isNotEmpty()) classDef(viewerFilter, "Ljava/lang/Object;", copyMethods) else null,
        )
    }

    private fun method(owner: String, name: String, parameters: List<String>, returns: String, registers: Int, flags: Int, body: String): Method {
        val total = registers + parameters.size + if (AccessFlags.STATIC.isSet(flags)) 0 else 1
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(total, emptyList(), null, null),
            ),
        )
        mutable.addInstructionsWithLabels(0, body.lines().filter { it.isNotBlank() }.joinToString("\n") { it.trim() })
        return ImmutableMethod.of(mutable)
    }

    private fun classDef(type: String, superclass: String, methods: List<Method>): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, superclass, null, null, null, null, methods)

    private fun Method.loadsTheFlag(): Boolean = code().any {
        it.opcode == Opcode.CONST_WIDE && (it as WideLiteralInstruction).wideLiteral == MUSIC_CARD_FLAG
    }

    private fun Method.holds(string: String): Boolean = code().any { it.string() == string }

    private fun Instruction.calls(type: String, name: String): Boolean {
        val called = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
        return called.definingClass == type && called.name == name
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Instruction.string(): String? = ((this as? ReferenceInstruction)?.reference as? StringReference)?.string
}
