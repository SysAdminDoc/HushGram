/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.suggested

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.explore.HIDE_GRID
import app.morphe.patches.instagram.explore.PAGING_TOKEN
import app.morphe.patches.instagram.explore.SECTIONS
import app.morphe.patches.instagram.explore.emptyExplorePages
import app.morphe.patches.instagram.explore.findExploreParser
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction3rc
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ExploreShopTilesTest {
    /** The hook and the three stubs the patch writes are in the ExploreShopping the bundle ships. */
    @Test
    fun theHookAndStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(EXPLORE_SHOPPING).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        val wanted = listOf(
            EXPLORE_PAGE_FILTER.substringAfter("->"), "content(Ljava/lang/Object;)Ljava/lang/Object;",
            "isTile(Ljava/lang/Object;)Z", "isSection(Ljava/lang/Object;)Z",
        )
        for (method in wanted) {
            assertTrue("$method is not in $EXPLORE_SHOPPING: $declared", method in declared)
        }
        assertEquals(SHOP_TILE, ExtensionDex.stringConstant(EXPLORE_SHOPPING, "SHOP_TILE"))
    }

    @Test
    fun theSectionsAreFound() {
        val found = PatchContexts.of(classes()).findExploreShopSections()

        assertEquals(PAGE_PARSER, found.page.type)
        assertEquals(3, found.page.register)
        assertEquals("$PAGE->A06:Ljava/util/List;", found.page.sections.toString())
        assertEquals(SECTION_PARSER, found.parser)
        assertEquals(SECTION, found.section)
        assertEquals("$SECTION->A01:$CONTENT", found.content.toString())
        assertEquals(TILE, found.tile)
    }

    /**
     * Each page's section list goes past the extension on the page's way out, and what comes back
     * is the page's list. The section parser is left as it was, so a section nested in another is
     * never taken out of its outer layout on its own (#393).
     */
    @Test
    fun eachPageGoesPastTheExtension() {
        val context = PatchContexts.of(classes())
        val found = context.findExploreShopSections()

        found.write(context)

        assertHooked("stand-in", context, found)
    }

    /** Hide the Explore grid's hook on the same return, written first, still runs ahead of this one. */
    @Test
    fun theSectionsAreFoundAfterHideTheExploreGrid() {
        val context = PatchContexts.of(classes())
        context.emptyExplorePages(context.findExploreParser())

        val found = context.findExploreShopSections()
        found.write(context)

        assertEquals(SECTION_PARSER, found.parser)
        assertHooked("after the grid", context, found)
        val code = pageCode(context)
        val grid = code.indices.single { code[it].calls(HIDE_GRID) }
        val shop = code.indices.single { code[it].calls(EXPLORE_PAGE_FILTER) }
        assertTrue("the grid's hook at $grid comes before the shop filter at $shop", grid < shop)
    }

    /** Written the other way round, both hooks still sit ahead of the page's one return. */
    @Test
    fun hideTheExploreGridWrittenAfterStillReachesTheReturn() {
        val context = PatchContexts.of(classes())
        context.findExploreShopSections().write(context)
        context.emptyExplorePages(context.findExploreParser())

        val code = pageCode(context)
        val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
        val shop = code.indices.single { code[it].calls(EXPLORE_PAGE_FILTER) }
        val grid = code.indices.single { code[it].calls(HIDE_GRID) }
        assertEquals(1, returns.size)
        assertTrue("both hooks ($shop, $grid) before the return at ${returns.single()}", shop < grid && grid < returns.single())
    }

    /** The section parser isn't hooked, so where it keeps the section it builds doesn't matter. */
    @Test
    fun aSectionPastV15IsStillFound() {
        val context = PatchContexts.of(classes(sectionRegister = 16))
        val found = context.findExploreShopSections()
        found.write(context)
        assertEquals(SECTION, found.section)
        assertHooked("past v15", context, found)
    }

    @Test
    fun noExplorePageParserFailsThePatch() = refused("page parser", classes().filter { it.type != PAGE_PARSER })

    @Test
    fun twoSectionParsersFailThePatch() = refused("2 parsers", classes(secondParser = true))

    @Test
    fun aSectionBuiltTwiceFailsThePatch() = refused("2 times", classes(builtTwice = true))

    @Test
    fun noShopKindFailsThePatch() = refused("found []", classes(kinds = listOf("MEDIA", "CLIPS")))

    @Test
    fun twoTileTypesFailThePatch() = refused(OTHER_TILE, classes(secondTile = true))

    @Test
    fun aKindNamedByTwoEnumsFailsThePatch() = refused("whose type names all of", classes(sizes = listOf("ONE_BY_ONE", SHOP_TILE)))

    @Test
    fun aSectionTheExtensionCantReadFailsThePatch() {
        refused("isn't public", classes(sectionFlags = AccessFlags.FINAL.value))
        refused("isn't public", classes(holderFlags = AccessFlags.FINAL.value))
        refused("isn't public", classes(tileFlags = AccessFlags.FINAL.value))
    }

    @Test
    fun theStubsMissingFromTheExtensionFailWriting() {
        val context = PatchContexts.of(classes(extension = false) + emptyExtension())
        val found = context.findExploreShopSections()
        assertThrows(PatchException::class.java) { found.write(context) }
    }

    /**
     * In each declared build, Explore's page parser reads its sections with one section parser, the
     * one holding "DiscoverySection", whose section gives the stubs their type, and the page's
     * section list goes past the extension. On 453's 385914557 that's LX/01W9 and its section LX/039B.
     */
    @Test
    fun eachDeclaredBuildHooksExploresSections() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                hooksExploresSections(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /**
     * The same in the other builds of each declared version; 451's 385713109 and 385713111 ask a
     * string pool for the sections' key, so their page parser holds only its paging token.
     */
    @Test
    fun eachOtherBuildHooksExploresSections() {
        var checked = 0
        for (apk in Fixtures.otherBuilds()) {
            hooksExploresSections(apk, apk.parentFile.name)
            checked++
        }
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, checked)
        assertEquals("the builds besides the declared one", Fixtures.OTHER_BUILDS, checked)
    }

    /**
     * Slices the fixture the way the finder reads it: the classes holding the sections' key, the
     * paging token or the section parser's string, with the string pools they call, then the classes
     * of each type the parser builds, the fields of those, the fields of those, and theirs, so every
     * candidate the finder weighs is there to weigh.
     */
    private fun hooksExploresSections(bundle: File, label: String) {
        val fieldTypes = HashMap<String, List<String>>()
        val holders = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            val holding = dex.stringSection.any { it == SECTIONS || it == PAGING_TOKEN || it == DISCOVERY_SECTION }
            for (classDef in dex.classes) {
                val types = classDef.instanceFields.map { it.type }.distinct()
                if (types.isNotEmpty()) fieldTypes[classDef.type] = types
                if (holding && classDef.methods.any { it.holds(SECTIONS) || it.holds(PAGING_TOKEN) || it.holds(DISCOVERY_SECTION) }) {
                    holders += ImmutableClassDef.of(classDef)
                }
            }
        }
        val parser = holders.filter { holder -> holder.methods.any { it.holds(DISCOVERY_SECTION) } }
        assertEquals("$label: holders of $DISCOVERY_SECTION", 1, parser.size)
        val built: List<String> = parser.single().methods.flatMap { it.implementation?.instructions ?: emptyList() }
            .filter { it.opcode == Opcode.NEW_INSTANCE }.map { ((it as ReferenceInstruction).reference as TypeReference).type }
        var level: Set<String> = built.toSet()
        val wanted = HashSet(level)
        repeat(3) {
            level = level.flatMap { fieldTypes[it].orEmpty() }.toSet()
            wanted.addAll(level)
        }
        // From 455 the page reads each section through a static helper handed the parser (0030.A0V on
        // 386113969), so the classes of the page's static calls come along too.
        wanted += holders.filter { holder -> holder.methods.any { it.holds(SECTIONS) || it.holds(PAGING_TOKEN) } }
            .flatMap { holder -> holder.methods.flatMap { it.implementation?.instructions ?: emptyList() } }
            .filter { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE }
            .map { ((it as ReferenceInstruction).reference as MethodReference).definingClass }
        val sliced = FixtureDex.classes(bundle, wanted - holders.map { it.type }.toSet()).values + holders
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, sliced) + ExtensionDex.classDef(EXPLORE_SHOPPING))

        val found = context.findExploreShopSections()
        found.write(context)

        assertEquals("$label: the section parser", parser.single().type, found.parser)
        assertHooked("$label ${found.page.type}", context, found)
    }

    private fun Method.holds(string: String): Boolean = implementation?.instructions?.any {
        ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == string
    } == true

    private fun pageCode(context: BytecodePatchContext): List<Instruction> =
        context.mutableClassDefBy(PAGE_PARSER).methods.single { it.name == "unsafeParseFromJson" }
            .implementation!!.instructions.toList()

    /**
     * Right before the page parser hands back its page, the page's section list goes to the
     * extension and what comes back is written back into the page, once in the parser, through a
     * register other than the page's. The section parser calls nothing of the extension's. The
     * content stub reads the section's content field, the tile stub tests for the tile and the
     * section stub for the section.
     */
    private fun assertHooked(what: String, context: BytecodePatchContext, found: ExploreShopSections) {
        val page = found.page
        val code = context.mutableClassDefBy(page.type).methods.single {
            it.name == "unsafeParseFromJson" && it.parameterTypes.map(CharSequence::toString) == page.parameters
        }.implementation!!.instructions.toList()
        val calls = code.indices.filter { code[it].calls(EXPLORE_PAGE_FILTER) }
        assertEquals("$what: one hook in the page parser", 1, calls.size)
        val at = calls.single()
        val sections = page.sections.toString()
        val read = code[at - 1]
        assertEquals("$what: the page's sections read", Opcode.IGET_OBJECT, read.opcode)
        assertEquals("$what: the sections field", sections, (read as ReferenceInstruction).reference.toString())
        val temp = (read as TwoRegisterInstruction).registerA
        assertEquals("$what: read from the page", page.register, read.registerB)
        assertTrue("$what: through a register other than the page's", temp != page.register)
        val call = code[at] as FiveRegisterInstruction
        assertEquals("$what: a static call", Opcode.INVOKE_STATIC, code[at].opcode)
        assertEquals("$what: with the sections", listOf(1, temp), listOf(call.registerCount, call.registerC))
        assertEquals("$what: its answer", Opcode.MOVE_RESULT_OBJECT, code[at + 1].opcode)
        assertEquals("$what: kept", temp, (code[at + 1] as OneRegisterInstruction).registerA)
        val write = code[at + 2]
        assertEquals("$what: written back", Opcode.IPUT_OBJECT, write.opcode)
        assertEquals("$what: into the sections field", sections, (write as ReferenceInstruction).reference.toString())
        assertEquals("$what: of the page", listOf(temp, page.register), listOf((write as TwoRegisterInstruction).registerA, write.registerB))
        assertEquals("$what: then the page returned", Opcode.RETURN_OBJECT, code[at + 3].opcode)
        assertEquals("$what: the page", page.register, (code[at + 3] as OneRegisterInstruction).registerA)
        val parserCalls = context.mutableClassDefBy(found.parser).methods.flatMap { it.implementation?.instructions ?: emptyList() }
            .filter { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.definingClass == EXPLORE_SHOPPING }
        assertTrue("$what: the section parser is left alone: $parserCalls", parserCalls.isEmpty())

        val stubs = context.mutableClassDefBy(EXPLORE_SHOPPING).methods
        val content = stubs.single { it.name == "content" }.implementation!!.instructions.toList()
        assertEquals("$what: content", listOf(Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.RETURN_OBJECT), content.take(3).map { it.opcode })
        assertEquals("$what: content cast", found.section, (content[0] as ReferenceInstruction).reference.toString())
        assertEquals("$what: content field", found.content.toString(), (content[1] as ReferenceInstruction).reference.toString())
        val contentRead = content[1] as TwoRegisterInstruction
        assertEquals("$what: content read from the cast section", (content[0] as OneRegisterInstruction).registerA, contentRead.registerB)
        assertEquals("$what: content returned", contentRead.registerA, (content[2] as OneRegisterInstruction).registerA)
        val tile = stubs.single { it.name == "isTile" }.implementation!!.instructions.toList()
        assertEquals("$what: isTile", listOf(Opcode.INSTANCE_OF, Opcode.RETURN), tile.take(2).map { it.opcode })
        assertEquals("$what: isTile type", found.tile, (tile[0] as ReferenceInstruction).reference.toString())
        assertEquals("$what: isTile answer", (tile[0] as TwoRegisterInstruction).registerA, (tile[1] as OneRegisterInstruction).registerA)
        val isSection = stubs.single { it.name == "isSection" }.implementation!!.instructions.toList()
        assertEquals("$what: isSection", listOf(Opcode.INSTANCE_OF, Opcode.RETURN), isSection.take(2).map { it.opcode })
        assertEquals("$what: isSection type", found.section, (isSection[0] as ReferenceInstruction).reference.toString())
        assertEquals("$what: isSection answer", (isSection[0] as TwoRegisterInstruction).registerA, (isSection[1] as OneRegisterInstruction).registerA)
    }

    private fun Instruction.calls(method: String) = (this as? ReferenceInstruction)?.reference?.toString() == method

    private fun refused(why: String, classes: List<ClassDef>) {
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(classes).findExploreShopSections() }
        assertTrue(failure.message!!, failure.message!!.contains(why))
    }

    private companion object {
        const val DISCOVERY_SECTION = "DiscoverySection"
        const val PAGE_PARSER = "Lfixture/ExplorePageParser;"
        const val PAGE = "Lfixture/ExplorePage;"
        const val SECTION_PARSER = "Lfixture/SectionParser;"
        const val OTHER_PARSER = "Lfixture/OtherSectionParser;"
        const val SECTION = "Lfixture/Section;"
        const val CONTENT = "Lfixture/SectionContent;"
        const val TILE = "Lfixture/Tile;"
        const val OTHER_TILE = "Lfixture/OtherTile;"
        const val KIND = "Lfixture/TileKind;"
        const val SIZE = "Lfixture/TileSize;"
        const val LAYOUT = "Lfixture/Layout;"
        const val JSON = "Lfixture/JsonParser;"
        const val PUBLIC = 0x11 // public final

        fun method(owner: String, name: String, parameters: List<String>, returns: String, flags: Int, registers: Int, code: List<Instruction>) =
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(registers, code, null, null),
            )

        fun type(type: String, flags: Int = PUBLIC, superclass: String = "Ljava/lang/Object;", fields: List<Pair<String, String>> = emptyList(), methods: List<ImmutableMethod> = emptyList(), fieldFlags: Int = PUBLIC) =
            ImmutableClassDef(
                type, flags, superclass, null, null, null,
                fields.map { (name, fieldType) -> ImmutableField(type, name, fieldType, fieldFlags, null, null, null) },
                methods,
            )

        fun enum(type: String, names: List<String>) = type(
            type, PUBLIC or AccessFlags.ENUM.value, "Ljava/lang/Enum;",
            methods = listOf(
                method(
                    type, "<clinit>", emptyList(), "V", AccessFlags.STATIC.value or AccessFlags.CONSTRUCTOR.value, 1,
                    names.map { ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(it)) } +
                        ImmutableInstruction10x(Opcode.RETURN_VOID),
                ),
            ),
        )

        fun string(key: String) = ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(key))

        /** Reads [key]'s value with [parser]'s instance: sget-object, then parseFromJsonParser on it. */
        fun parse(parser: String) = listOf(
            ImmutableInstruction21c(Opcode.SGET_OBJECT, 1, ImmutableFieldReference(parser, "A00", parser)),
            ImmutableInstruction35c(
                Opcode.INVOKE_VIRTUAL, 2, 1, 5, 0, 0, 0,
                ImmutableMethodReference(parser, "parseFromJsonParser", listOf(JSON), "Ljava/lang/Object;"),
            ),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 2),
        )

        /**
         * Shaped like 451's: Explore's page parser reads "sectional_items" with the section parser
         * and keeps the list in the page. The section parser holds "DiscoverySection", answers null
         * for JSON it can't read, and otherwise builds a section of a layout and its content and
         * hands it back. The content keeps a tile of its own, a list and a section to fall back on.
         * A tile has a size and a kind, and the kinds name the shop tile's.
         */
        fun classes(
            kinds: List<String> = listOf("MEDIA", "CLIPS", SHOP_TILE),
            sizes: List<String> = listOf("ONE_BY_ONE", "TWO_BY_TWO"),
            secondParser: Boolean = false,
            builtTwice: Boolean = false,
            secondTile: Boolean = false,
            sectionFlags: Int = PUBLIC,
            holderFlags: Int = PUBLIC,
            tileFlags: Int = PUBLIC,
            sectionRegister: Int = 0,
            extension: Boolean = true,
        ): List<ClassDef> {
            val page = listOf<Instruction>(
                ImmutableInstruction21c(Opcode.NEW_INSTANCE, 3, ImmutableTypeReference(PAGE)),
                ImmutableInstruction35c(Opcode.INVOKE_DIRECT, 1, 3, 0, 0, 0, 0, ImmutableMethodReference(PAGE, "<init>", emptyList(), "V")),
                string(SECTIONS),
            ) + parse(SECTION_PARSER) + (if (secondParser) parse(OTHER_PARSER) else emptyList()) + listOf(
                ImmutableInstruction22c(Opcode.IPUT_OBJECT, 2, 3, ImmutableFieldReference(PAGE, "A06", "Ljava/util/List;")),
                string("more_available"),
                ImmutableInstruction22c(Opcode.IPUT_BOOLEAN, 1, 3, ImmutableFieldReference(PAGE, "A09", "Z")),
                string("auto_load_more_enabled"),
                ImmutableInstruction22c(Opcode.IPUT_BOOLEAN, 1, 3, ImmutableFieldReference(PAGE, "A0A", "Z")),
                string("session_paging_token"),
                ImmutableInstruction11x(Opcode.RETURN_OBJECT, 3),
            )
            // The section in v[sectionRegister] with its layout and content after it, or in v0 with
            // them in v1 and v2. Past v15 the constructor is called with a range.
            val r = if (sectionRegister > 15) sectionRegister + 3 else 3
            fun build(into: Int): List<Instruction> {
                val init = ImmutableMethodReference(SECTION, "<init>", listOf(LAYOUT, CONTENT), "V")
                return listOf(
                    ImmutableInstruction21c(Opcode.NEW_INSTANCE, into, ImmutableTypeReference(SECTION)),
                    if (into > 15) ImmutableInstruction3rc(Opcode.INVOKE_DIRECT_RANGE, into, 3, init)
                    else ImmutableInstruction35c(Opcode.INVOKE_DIRECT, 3, into, 1, 2, 0, 0, init),
                    ImmutableInstruction11x(Opcode.RETURN_OBJECT, into),
                )
            }
            //   0 const-string   2 if-eqz +8   4 new-instance   6 invoke-direct   9 return   10 const/4   11 return
            val section = listOf<Instruction>(
                ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(DISCOVERY_SECTION)),
                ImmutableInstruction21t(Opcode.IF_EQZ, 1, 8),
            ) + build(sectionRegister) + listOf(
                ImmutableInstruction11n(Opcode.CONST_4, 0, 0),
                ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
            ) + (if (builtTwice) build(1) else emptyList())
            val parserMethod = method(
                SECTION_PARSER, "unsafeParseFromJson", listOf(JSON), "Ljava/lang/Object;", PUBLIC, r + 2, section,
            )
            val contentFields = listOf("A00" to TILE, "A01" to "Ljava/util/List;", "A02" to SECTION, "A03" to "I") +
                (if (secondTile) listOf("A04" to OTHER_TILE) else emptyList())
            val built = listOf(
                type(
                    PAGE_PARSER,
                    methods = listOf(method(PAGE_PARSER, "unsafeParseFromJson", listOf(JSON), "Ljava/lang/Object;", PUBLIC, 6, page)),
                ),
                type(PAGE, fields = listOf("A03" to "Ljava/lang/String;", "A06" to "Ljava/util/List;", "A09" to "Z", "A0A" to "Z")),
                type(SECTION_PARSER, methods = listOf(parserMethod)),
                type(SECTION, sectionFlags, fields = listOf("A00" to LAYOUT), fieldFlags = PUBLIC),
                type(CONTENT, fields = contentFields),
                type(TILE, tileFlags, fields = listOf("A00" to SIZE, "A01" to KIND, "A02" to "Ljava/lang/String;")),
                type(OTHER_TILE, fields = listOf("A00" to KIND)),
                enum(KIND, kinds),
                enum(SIZE, sizes),
                enum(LAYOUT, listOf("ONE_BY_TWO", "THREE_BY_FOUR")),
            ).map { if (it.type == SECTION) withContent(it, holderFlags) else it }
            return built + if (extension) listOf(ExtensionDex.classDef(EXPLORE_SHOPPING)) else emptyList()
        }

        /** The section with its content field, A01, given [flags]. */
        fun withContent(section: ClassDef, flags: Int): ClassDef = ImmutableClassDef(
            section.type, section.accessFlags, section.superclass, null, null, null,
            section.fields.map { ImmutableField.of(it) } + ImmutableField(section.type, "A01", CONTENT, flags, null, null, null),
            emptyList(),
        )

        /** An ExploreShopping with no stubs in it. */
        fun emptyExtension(): ClassDef = type(EXPLORE_SHOPPING)
    }
}
