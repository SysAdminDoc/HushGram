/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.download.INSTAGRAM_MEDIA
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA as MEDIA
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21s
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction31t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutablePackedSwitchPayload
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableSwitchElement
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HideExploreGridHookTest {
    /** The hook the patch writes is in the ExploreGrid the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(HIDE_GRID.substringBefore("->")).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$HIDE_GRID is not in the extension: $declared", HIDE_GRID.substringAfter("->") in declared)
    }

    @Test
    fun theParserIsFoundWithItsPageFields() {
        val context = PatchContexts.of(listOf(parser()))

        val found = context.findExploreParser()

        assertEquals(PARSER, found.type)
        assertEquals(PAGE, found.page)
        assertEquals(3, found.register)
        assertEquals("A06", found.sections.name)
        assertEquals("A09", found.moreAvailable.name)
        assertEquals("A0A", found.autoLoadMore.name)
    }

    /** On the way out, the page goes past the extension, and a yes empties it and turns off its "more" flags. */
    @Test
    fun thePageIsEmptiedOnTheWayOut() {
        val context = PatchContexts.of(listOf(parser()))

        context.emptyExplorePages(context.findExploreParser())

        assertEmptiedBeforeReturn("stand-in", context.mutableClassDefBy(PARSER).methods.single { it.name == "unsafeParseFromJson" })
    }

    /** The parser's loop jumps straight to its return, and that jump goes through the hook too. */
    @Test
    fun aBranchToTheReturnGoesThroughTheHook() {
        val context = PatchContexts.of(listOf(parser()))

        context.emptyExplorePages(context.findExploreParser())

        val code = context.mutableClassDefBy(PARSER).methods.single { it.name == "unsafeParseFromJson" }
            .implementation!!.instructions.toList()
        val addresses = code.runningFold(0) { at, instruction -> at + instruction.codeUnits }
        val branch = code.indexOfFirst { it.opcode == Opcode.IF_EQZ }
        val target = addresses.indexOf(addresses[branch] + (code[branch] as OffsetInstruction).codeOffset)
        assertEquals(Opcode.IGET_OBJECT, code[target].opcode)
        assertEquals(Opcode.INVOKE_STATIC, code[target + 1].opcode)
        assertEquals(HIDE_GRID, (code[target + 1] as ReferenceInstruction).reference.toString())
    }

    @Test
    fun noParserFailsThePatch() {
        val context = PatchContexts.of(listOf(parser(pagingToken = "next_max_id")))
        assertThrows(PatchException::class.java) { context.findExploreParser() }
    }

    @Test
    fun twoParsersFailThePatch() {
        val context = PatchContexts.of(listOf(parser(), parser(type = "Lfixture/OtherExploreParser;")))
        assertThrows(PatchException::class.java) { context.findExploreParser() }
    }

    /** A flag read into anything but a boolean on the page is an update the patch hasn't seen. */
    @Test
    fun aFlagReadIntoSomethingElseFailsThePatch() {
        val context = PatchContexts.of(listOf(parser(moreAvailableType = "I")))
        assertThrows(PatchException::class.java) { context.findExploreParser() }
    }

    @Test
    fun theExtensionIsLeftAlone() {
        val own = parser(type = "Lapp/hushgram/extension/instagram/explore/Probe;")
        val context = PatchContexts.of(listOf(own, parser()))

        assertEquals(PARSER, context.findExploreParser().type)
    }

    /**
     * A key Redex asks a string pool for by number, as some builds do with auto_load_more_enabled,
     * is read back through the pool, and its flag is still turned off (#77).
     */
    @Test
    fun aPooledKeyIsReadThroughItsPool() {
        val context = PatchContexts.of(listOf(parser(pooledAutoLoad = true), pool()))

        val found = context.findExploreParser()
        context.emptyExplorePages(found)

        assertEquals("A0A", found.autoLoadMore.name)
        assertEmptiedBeforeReturn("pooled", context.mutableClassDefBy(PARSER).methods.single { it.name == "unsafeParseFromJson" })
    }

    /** A pooled key whose pool isn't there can't be told, and the patch fails. */
    @Test
    fun aPooledKeyWithoutItsPoolFailsThePatch() {
        val context = PatchContexts.of(listOf(parser(pooledAutoLoad = true)))
        val failure = assertThrows(PatchException::class.java) { context.findExploreParser() }
        assertTrue(failure.message!!, failure.message!!.contains("doesn't read $AUTO_LOAD_MORE"))
    }

    /**
     * 451's 385713109 and 385713111 ask a string pool for sectional_items, so the parser holds only
     * its paging token. It's still the one parser, read through the pool, and its page is emptied.
     */
    @Test
    fun aParserAskingAPoolForItsSectionsIsFound() {
        val context = PatchContexts.of(listOf(parser(pooledSections = true), pool(SECTIONS)))

        val found = context.findExploreParser()
        context.emptyExplorePages(found)

        assertEquals("A06", found.sections.name)
        assertEmptiedBeforeReturn("pooled sections", context.mutableClassDefBy(PARSER).methods.single { it.name == "unsafeParseFromJson" })
    }

    /** Without the pool, the pooled sections can't be told, so no parser is found. */
    @Test
    fun pooledSectionsWithoutTheirPoolFailThePatch() {
        val context = PatchContexts.of(listOf(parser(pooledSections = true)))
        val failure = assertThrows(PatchException::class.java) { context.findExploreParser() }
        assertTrue(failure.message!!, failure.message!!.contains("expected one Explore page parser holding $SECTIONS and $PAGING_TOKEN, found 0"))
    }

    /**
     * In each declared build there's one topical Explore parser, its page fields are found, and after
     * the patch its return goes past the extension. On 451's 385713073 that's LX/0BZm.
     */
    @Test
    fun eachDeclaredBuildEmptiesTheExplorePage() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                emptiesTheExplorePage(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /**
     * #985: in each declared build, Explore's layout enum (the one enum whose names include the
     * server's "one_by_two_left"; 457's LX/066K) still names the three wide layouts Hide wide videos
     * in Explore takes out, and the extension asks for exactly those names.
     */
    @Test
    fun eachDeclaredBuildNamesTheWideLayouts() {
        val wide = setOf("FULL_WIDTH", "TWO_BY_ONE_LEFT", "TWO_BY_ONE_RIGHT")
        val extension = ExtensionDex.classDef(HIDE_GRID.substringBefore("->")).methods
            .flatMap { method -> wide.filter { method.holds(it) } }.toSet()
        assertEquals("the extension's wide layouts", wide, extension)

        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                val enums = mutableListOf<String>()
                val names = mutableSetOf<String>()
                FixtureDex.forEach(bundle) { dex ->
                    for (classDef in dex.classes) {
                        if (classDef.superclass != "Ljava/lang/Enum;") continue
                        val init = classDef.methods.firstOrNull { it.name == "<clinit>" } ?: continue
                        if (!init.holds("one_by_two_left")) continue
                        enums += classDef.type
                        init.implementation?.instructions?.forEach {
                            ((it as? ReferenceInstruction)?.reference as? StringReference)?.string?.let(names::add)
                        }
                    }
                }
                assertEquals("${bundle.name}: one layout enum, $enums", 1, enums.size)
                assertTrue("${bundle.name}: ${enums.single()} names ${names.sorted()}", names.containsAll(wide))
                assertTrue("${bundle.name}: the nested full width layout stays apart", "FULL_WIDTH_WITH_NESTED" in names)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /**
     * #985: the item bridges are written from the two parsers: the section content's type, its grid
     * items' list and its ad's place, the item's post, and Media's getters for what the extension
     * judges a wide video by. Each goes in ahead of the stub's own null return.
     */
    @Test
    fun theItemBridgesAreWrittenFromTheParsers() {
        val context = PatchContexts.of(items())
        val write = context.exploreItemBridges(PATCH_NAME)
        assertNotNull("the item bridges weren't found", write)
        write!!()

        assertEquals(listOf("const-class $CONTENT", "return-object"), context.bridge(EXPLORE_MODEL, "contentType").take(2))
        assertEquals(
            listOf("check-cast $CONTENT", "iget-object $CONTENT->A0D:Ljava/util/List;", "return-object"),
            context.bridge(EXPLORE_MODEL, "items").take(3),
        )
        assertEquals(
            listOf("check-cast $CONTENT", "iget-object $CONTENT->A0B:Ljava/lang/Integer;", "return-object"),
            context.bridge(EXPLORE_MODEL, "adSlot").take(3),
        )
        assertEquals(
            listOf("check-cast $CONTENT", "iput-object $CONTENT->A0B:Ljava/lang/Integer;", "return-void"),
            context.bridge(EXPLORE_MODEL, "setAdSlot").take(3),
        )
        assertEquals(
            listOf("check-cast $ITEM", "iget-object $ITEM->A09:$MEDIA", "return-object"),
            context.bridge(EXPLORE_MODEL, "media").take(3),
        )
        for ((bridge, getter) in MEDIA_GETTERS) {
            assertEquals(
                bridge,
                listOf("check-cast $MEDIA", "invoke-virtual $MEDIA->${getter.first}()${getter.second}", "move-result-object", "return-object"),
                context.bridge(INSTAGRAM_MEDIA, bridge).take(4),
            )
        }
    }

    /**
     * #985: 386314341 has a second parser reading an ad's post and a post into a Media of a type it
     * makes. The grid's item parser is the one the content parser asks for each of its items.
     */
    @Test
    fun theGridsItemParserIsTheOneItsContentParserAsks() {
        val context = PatchContexts.of(items(otherItemParsers = 2))
        val found = context.findExploreItems()
        assertEquals(ITEM, found.item)
        assertEquals("A09", found.media.name)
        val write = context.exploreItemBridges(PATCH_NAME)
        assertNotNull("the item bridges weren't found", write)
        write!!()
        assertEquals(
            listOf("check-cast $ITEM", "iget-object $ITEM->A09:$MEDIA", "return-object"),
            context.bridge(EXPLORE_MODEL, "media").take(3),
        )
    }

    /**
     * #985: 458 reads the content's keys in a static method beside the parser, which makes the
     * content and hands it over, and stores each list where its loop ends, after the other keys'
     * code. The items are found there, through the item parser the key's own code asks.
     */
    @Test
    fun aContentReadBesideItsParserIsFoundToo() {
        val context = PatchContexts.of(items(reader = "beside", otherItemParsers = 2))
        val found = context.findExploreItems()
        assertEquals(CONTENT, found.content)
        assertEquals("A0D", found.items.name)
        assertEquals("A0B", found.adSlot.name)
        assertEquals(ITEM, found.item)
        assertEquals("A09", found.media.name)
        val write = context.exploreItemBridges(PATCH_NAME)
        assertNotNull("the item bridges weren't found", write)
        write!!()
        assertEquals(
            listOf("check-cast $CONTENT", "iget-object $CONTENT->A0D:Ljava/util/List;", "return-object"),
            context.bridge(EXPLORE_MODEL, "items").take(3),
        )
    }

    /**
     * #985: a build whose items can't be told exactly leaves every bridge as built, so the rest of
     * the patch goes in and Hide wide videos in Explore takes out whole sections only.
     */
    @Test
    fun aBuildWhoseItemsCantBeToldKeepsTheBridgesAsBuilt() {
        val cases = mapOf(
            "two Integers on the content" to items(adSlots = 2),
            "no Integer on the content" to items(adSlots = 0),
            "items not read by the item parser" to items(itemsReadByParser = false),
            "content not public" to items(publicContent = false),
            "no original_width getter" to items(widthGetter = false),
            "two content parsers" to items(contentParsers = 2),
            "the content parser asks two item parsers" to items(otherItemParsers = 1, othersAsked = true),
            "a key reader its parser never calls" to items(reader = "uncalled"),
            "a key reader storing a list made before the key" to items(reader = "another list"),
        )
        for ((case, classes) in cases) {
            val context = PatchContexts.of(classes)
            assertNull(case, context.exploreItemBridges(PATCH_NAME))
            assertEquals(case, listOf("const/4", "return-object"), context.bridge(EXPLORE_MODEL, "items"))
            assertEquals(case, listOf("const/4", "return-object"), context.bridge(INSTAGRAM_MEDIA, "originalHeight"))
        }
    }

    /**
     * #985: in each declared build the section content's parser and the item's parser are found and
     * the item bridges written. On 457's 386314341 that's LX/087B making LX/087C (its List A0D and
     * Integer A0B) and LX/087D making LX/087G (its Media A09).
     */
    @Test
    fun eachDeclaredBuildReadsTheGridsItems() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                val MEDIA = FixtureDex.models(bundle).media
                val parsers = FixtureDex.classesLoadingAny(bundle, setOf(TALL_REEL_ITEMS, ITEM_AD)) { it.type == MEDIA }
                val have = parsers.mapTo(HashSet()) { it.type }
                val made = parsers.filter { it.type != MEDIA }.flatMap { classDef ->
                    classDef.methods.flatMap { method ->
                        method.implementation?.instructions?.filter { it.opcode == Opcode.NEW_INSTANCE }
                            ?.map { ((it as ReferenceInstruction).reference as TypeReference).type } ?: emptyList()
                    }
                }.filterTo(HashSet()) { it !in have }
                val context = PatchContexts.of(
                    parsers + FixtureDex.classes(bundle, made).values +
                        ExtensionDex.classDef(EXPLORE_MODEL) + ExtensionDex.classDef(INSTAGRAM_MEDIA),
                )

                val found = context.findExploreItems()
                assertEquals("${bundle.name}: the grid's items", "Ljava/util/List;", found.items.type)
                assertEquals("${bundle.name}: the ad's place", "Ljava/lang/Integer;", found.adSlot.type)
                assertEquals("${bundle.name}: the item's post", MEDIA, found.media.type)
                val write = context.exploreItemBridges(PATCH_NAME)
                assertNotNull("${bundle.name}: the item bridges weren't found", write)
                write!!()
                for (stub in listOf("items", "adSlot", "setAdSlot", "media")) {
                    assertTrue("${bundle.name} $stub", context.bridge(EXPLORE_MODEL, stub).first().startsWith("check-cast "))
                }
                for (bridge in MEDIA_GETTERS.keys) {
                    assertEquals("${bundle.name} $bridge", "check-cast $MEDIA", context.bridge(INSTAGRAM_MEDIA, bridge).first())
                }
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /** A bridge's code as smali mnemonics with what each instruction names, as the assertions above spell it. */
    private fun BytecodePatchContext.bridge(type: String, name: String): List<String> =
        mutableClassDefBy(type).methods.single { it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) }
            .implementation!!.instructions.map { instruction ->
                listOfNotNull(instruction.opcode.name, referenceText(instruction)).joinToString(" ") // opcode-name-ok
            }

    private fun referenceText(instruction: Instruction): String? = when (val reference = (instruction as? ReferenceInstruction)?.reference) {
        is MethodReference -> "${reference.definingClass}->${reference.name}(${reference.parameterTypes.joinToString("")})${reference.returnType}"
        is TypeReference -> reference.type
        is FieldReference -> "${reference.definingClass}->${reference.name}:${reference.type}"
        else -> null
    }

    /** The same in the other builds of each declared version; 451's 385713109 and 385713111 pool the sections key (#77). */
    @Test
    fun eachOtherBuildEmptiesTheExplorePage() {
        for (apk in Fixtures.otherBuilds()) emptiesTheExplorePage(apk, apk.parentFile.name)
    }

    private fun emptiesTheExplorePage(bundle: File, label: String) {
        val holders = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                if (classDef.methods.any { it.holds(SECTIONS) || it.holds(PAGING_TOKEN) }) holders += ImmutableClassDef.of(classDef)
            }
        }
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, holders))

        val found = context.findExploreParser()
        context.emptyExplorePages(found)

        assertEquals("$label: the page's sections", "Ljava/util/List;", found.sections.type)
        assertEmptiedBeforeReturn(
            "$label ${found.type}",
            context.mutableClassDefBy(found.type).methods.single { it.name == "unsafeParseFromJson" },
        )
    }

    private fun Method.holds(string: String): Boolean = implementation?.instructions?.any {
        ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == string
    } == true

    /**
     * Right before the page's return: the sections are handed to the hook, and on a yes a new list
     * and two falses are written to the page.
     */
    private fun assertEmptiedBeforeReturn(what: String, method: Method) {
        val code = method.implementation!!.instructions.toList()
        val call = code.indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString() == HIDE_GRID }
        assertTrue("$what never asks the extension", call > 0)
        assertEquals("$what: one hook", 1, code.count { (it as? ReferenceInstruction)?.reference?.toString() == HIDE_GRID })
        val ret = (call until code.size).first { code[it].opcode == Opcode.RETURN_OBJECT }
        val page = (code[ret] as OneRegisterInstruction).registerA
        val read = code[call - 1]
        assertEquals("$what: the sections are read", Opcode.IGET_OBJECT, read.opcode)
        assertEquals("$what: from the page", page, (read as TwoRegisterInstruction).registerB)
        val writes = code.subList(call, ret).filter { it.opcode == Opcode.IPUT_OBJECT || it.opcode == Opcode.IPUT_BOOLEAN }
        assertEquals(
            "$what: writes",
            listOf(Opcode.IPUT_OBJECT, Opcode.IPUT_BOOLEAN, Opcode.IPUT_BOOLEAN),
            writes.map { it.opcode },
        )
        assertTrue("$what: on the page", writes.all { (it as TwoRegisterInstruction).registerB == page })
        assertEquals(
            "$what: the new sections",
            "Ljava/util/ArrayList;",
            code.subList(call, ret).single { it.opcode == Opcode.NEW_INSTANCE }.let { (it as ReferenceInstruction).reference.toString() },
        )
        assertTrue("$what: the flags are falses", code.subList(call, ret).any { it.opcode == Opcode.CONST_4 })
        val fields = writes.map { ((it as ReferenceInstruction).reference as FieldReference).type }
        assertEquals("$what: field types", listOf("Ljava/util/List;", "Z", "Z"), fields)
    }

    private companion object {
        const val PARSER = "Lfixture/ExploreParser;"
        const val PAGE = "Lfixture/ExplorePage;"
        const val JSON = "Lfixture/JsonParser;"
        const val POOL = "Lfixture/Strings;"
        const val POOLED = 7
        const val PATCH_NAME = "Hide the Explore grid"

        /** A section's content and its parser, and an item and its parser, named as on no build. */
        const val CONTENT = "Lfixture/SectionContent;"
        const val CONTENT_PARSER = "Lfixture/SectionContentParser;"
        const val ITEM = "Lfixture/SectionItem;"
        const val ITEM_PARSER = "Lfixture/SectionItemParser;"

        /** Each media bridge, with the field its getter reads and what that answers. */
        val MEDIA_FIELDS = mapOf(
            "mediaType" to ("media_type" to "Ljava/lang/Integer;"),
            "originalWidth" to ("original_width" to "Ljava/lang/Integer;"),
            "originalHeight" to ("original_height" to "Ljava/lang/Integer;"),
            "productType" to ("product_type" to "Ljava/lang/String;"),
            "longformTitle" to ("longform_title" to "Ljava/lang/String;"),
            "videoDuration" to ("video_duration" to "Ljava/lang/Double;"),
        )

        /** Each media bridge, with the stand-in getter's name and what it answers. */
        val MEDIA_GETTERS = MEDIA_FIELDS.mapValues { (bridge, field) -> "get${bridge.replaceFirstChar(Char::uppercaseChar)}" to field.second }

        /**
         * Stand-ins shaped like 457's: a content parser that makes the content and reads the grid's
         * items into a List, each through the item parser, and a tall reel's items into another; an
         * item parser that makes the item and reads an ad's post and then the post into two Media
         * fields; the content with [adSlots] Integers; Media's getters; and the extension's bridges.
         * With a [reader] the content's keys are read as on 458, in a static method beside the parser
         * that stores each list after the other keys' code: "beside" as the build has it, "uncalled"
         * when the parser never hands it the content, "another list" when it stores one made before
         * the key.
         */
        fun items(
            adSlots: Int = 1,
            itemsReadByParser: Boolean = true,
            publicContent: Boolean = true,
            widthGetter: Boolean = true,
            contentParsers: Int = 1,
            otherItemParsers: Int = 0,
            othersAsked: Boolean = false,
            reader: String = "",
        ): List<ClassDef> {
            val public = AccessFlags.PUBLIC.value
            val final = AccessFlags.FINAL.value
            fun field(type: String, name: String, fieldType: String) = ImmutableField(type, name, fieldType, public, null, null, null)
            fun parser(type: String, body: String) = ImmutableClassDef(
                type, public or final, "Ljava/lang/Object;", null, null, null, null,
                listOf(code(type, "parse", listOf(JSON), "Ljava/lang/Object;", public or final, 6, body)),
            )
            // Other parsers reading an ad's post and a post into a Media of their own type, as 386314341 has.
            val otherParsers = (1..otherItemParsers).map { "Lfixture/OtherItemParser$it;" }
            val others = otherParsers.flatMap { otherParser ->
                val otherItem = otherParser.replace("Parser", "")
                listOf(
                    parser(
                        otherParser,
                        """
                            new-instance v2, $otherItem
                            invoke-direct { v2 }, $otherItem-><init>()V
                            const-string v0, "$ITEM_AD"
                            const/4 v0, 0x0
                            iput-object v0, v2, $otherItem->A00:$MEDIA
                            const-string v0, "$ITEM_MEDIA"
                            iput-object v0, v2, $otherItem->A01:$MEDIA
                            return-object v2
                        """.trimIndent(),
                    ),
                    ImmutableClassDef(
                        otherItem, public or final, "Ljava/lang/Object;", null, null, null,
                        listOf(field(otherItem, "A00", MEDIA), field(otherItem, "A01", MEDIA)), emptyList(),
                    ),
                )
            }
            val asks = (
                listOf(if (itemsReadByParser) "sget-object v0, $ITEM_PARSER->A00:$ITEM_PARSER" else "const/4 v0, 0x0") +
                    (if (othersAsked) otherParsers.map { "sget-object v0, $it->A00:$it" } else emptyList())
                ).joinToString("\n                        ")
            fun besideParser(type: String) = ImmutableClassDef(
                type, public or final, "Ljava/lang/Object;", null, null, null, null,
                listOf(
                    code(
                        type, "parse", listOf(JSON), "Ljava/lang/Object;", public or final, 6,
                        listOf(
                            "new-instance v2, $CONTENT",
                            "invoke-direct { v2 }, $CONTENT-><init>()V",
                            "const/4 v0, 0x0",
                            if (reader == "uncalled") "nop" else "invoke-static { v2, p1, v0 }, $type->read($CONTENT${JSON}Ljava/lang/String;)V",
                            "return-object v2",
                        ).joinToString("\n"),
                    ),
                    code(
                        type, "read", listOf(CONTENT, JSON, "Ljava/lang/String;"), "V", public or AccessFlags.STATIC.value, 7,
                        listOf(
                            if (reader == "another list") "new-instance v3, Ljava/util/ArrayList;" else "nop",
                            "const-string v0, \"$GRID_ITEMS\"",
                            if (reader == "another list") "nop" else "new-instance v3, Ljava/util/ArrayList;",
                            "invoke-direct { v3 }, Ljava/util/ArrayList;-><init>()V",
                            asks,
                            "if-eqz v0, :items",
                            "return-void",
                            "const-string v0, \"$TALL_REEL_ITEMS\"",
                            "new-instance v3, Ljava/util/ArrayList;",
                            "invoke-direct { v3 }, Ljava/util/ArrayList;-><init>()V",
                            "if-eqz v0, :tall",
                            "return-void",
                            ":tall",
                            "iput-object v3, p0, $CONTENT->A0F:Ljava/util/List;",
                            "return-void",
                            ":items",
                            "iput-object v3, p0, $CONTENT->A0D:Ljava/util/List;",
                            "return-void",
                        ).joinToString("\n"),
                    ),
                ),
            )
            val contentParsersFound = (1..contentParsers).map { n ->
                val type = if (n == 1) CONTENT_PARSER else CONTENT_PARSER.replace(";", "$n;")
                if (reader.isNotEmpty()) return@map besideParser(type)
                parser(
                    type,
                    """
                        new-instance v2, $CONTENT
                        invoke-direct { v2 }, $CONTENT-><init>()V
                        const-string v0, "$GRID_ITEMS"
                        new-instance v3, Ljava/util/ArrayList;
                        invoke-direct { v3 }, Ljava/util/ArrayList;-><init>()V
                        $asks
                        iput-object v3, v2, $CONTENT->A0D:Ljava/util/List;
                        const-string v0, "$TALL_REEL_ITEMS"
                        iput-object v3, v2, $CONTENT->A0F:Ljava/util/List;
                        return-object v2
                    """.trimIndent(),
                )
            }
            val itemParser = parser(
                ITEM_PARSER,
                """
                    new-instance v2, $ITEM
                    invoke-direct { v2 }, $ITEM-><init>()V
                    const-string v0, "$ITEM_AD"
                    const/4 v0, 0x0
                    iput-object v0, v2, $ITEM->A0A:$MEDIA
                    const-string v0, "$ITEM_MEDIA"
                    iput-object v0, v2, $ITEM->A09:$MEDIA
                    return-object v2
                """.trimIndent(),
            )
            val content = ImmutableClassDef(
                CONTENT, if (publicContent) public or final else final, "Ljava/lang/Object;", null, null, null,
                listOf(field(CONTENT, "A0D", "Ljava/util/List;"), field(CONTENT, "A0F", "Ljava/util/List;")) +
                    (0 until adSlots).map { field(CONTENT, if (it == 0) "A0B" else "A0C$it", "Ljava/lang/Integer;") },
                emptyList(),
            )
            val item = ImmutableClassDef(
                ITEM, public or final, "Ljava/lang/Object;", null, null, null,
                listOf(field(ITEM, "A09", MEDIA), field(ITEM, "A0A", MEDIA)), emptyList(),
            )
            val getters = MEDIA_FIELDS.filter { widthGetter || it.key != "originalWidth" }.map { (bridge, field) ->
                code(
                    MEDIA, MEDIA_GETTERS.getValue(bridge).first, emptyList(), field.second, public or final, 2,
                    "const v0, ${field.first.hashCode()}\nconst/4 v0, 0x0\nreturn-object v0",
                )
            }
            val media = ImmutableClassDef(MEDIA, public, "Ljava/lang/Object;", null, null, null, null, getters)
            return contentParsersFound + others + listOf(
                itemParser, content, item, media, ExtensionDex.classDef(EXPLORE_MODEL), ExtensionDex.classDef(INSTAGRAM_MEDIA),
            )
        }

        fun code(type: String, name: String, parameters: List<String>, returns: String, flags: Int, registers: Int, body: String): Method =
            ImmutableMethod.of(
                MutableMethod(
                    ImmutableMethod(
                        type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                        ImmutableMethodImplementation(registers, emptyList(), null, null),
                    ),
                ).apply { addInstructionsWithLabels(0, body) },
            )

        /**
         * Shaped like 449's: a new page, a branch to the return as the parser's loop has, then each
         * key followed by the write of its value into the page. [pooledAutoLoad] and [pooledSections]
         * ask [pool] for that key by number instead, three instructions and four more code units each
         * where the branch skips.
         */
        fun parser(
            type: String = PARSER,
            pagingToken: String = PAGING_TOKEN,
            moreAvailableType: String = "Z",
            pooledAutoLoad: Boolean = false,
            pooledSections: Boolean = false,
        ): ClassDef {
            fun string(key: String) = ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(key))
            fun put(opcode: Opcode, value: Int, name: String, fieldType: String) =
                ImmutableInstruction22c(opcode, value, 3, ImmutableFieldReference(PAGE, name, fieldType))
            val moreOpcode = if (moreAvailableType == "Z") Opcode.IPUT_BOOLEAN else Opcode.IPUT
            fun key(key: String, pooled: Boolean) = if (!pooled) listOf(string(key)) else listOf(
                ImmutableInstruction21s(Opcode.CONST_16, 0, POOLED),
                ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 0, 0, 0, 0, 0, ImmutableMethodReference(POOL, "A00", listOf("I"), "Ljava/lang/String;")),
                ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0),
            )
            val autoLoad = key(AUTO_LOAD_MORE, pooledAutoLoad)
            val code = listOf<Instruction>(
                ImmutableInstruction21c(Opcode.NEW_INSTANCE, 3, ImmutableTypeReference(PAGE)),
                ImmutableInstruction35c(Opcode.INVOKE_DIRECT, 1, 3, 0, 0, 0, 0, ImmutableMethodReference(PAGE, "<init>", emptyList(), "V")),
                ImmutableInstruction21t(Opcode.IF_EQZ, 5, 20 + listOf(pooledAutoLoad, pooledSections).count { it } * 4),
                string("next_max_id"),
                put(Opcode.IPUT_OBJECT, 2, "A03", "Ljava/lang/String;"),
            ) + key(SECTIONS, pooledSections) + listOf(
                put(Opcode.IPUT_OBJECT, 2, "A06", "Ljava/util/List;"),
                string(MORE_AVAILABLE),
                put(moreOpcode, 1, "A09", moreAvailableType),
            ) + autoLoad + listOf(
                put(Opcode.IPUT_BOOLEAN, 1, "A0A", "Z"),
                string(pagingToken),
                ImmutableInstruction11x(Opcode.RETURN_OBJECT, 3),
            )
            return ImmutableClassDef(
                type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, null,
                listOf(
                    ImmutableMethod(
                        type, "unsafeParseFromJson", listOf(ImmutableMethodParameter(JSON, null, null)), "Ljava/lang/Object;",
                        AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null,
                        ImmutableMethodImplementation(6, code, null, null),
                    ),
                ),
            )
        }

        /**
         * A Redex string pool: a packed switch from [POOLED] to [key], anything else null.
         *   0 packed-switch p0, +8   3 const/4 v0   4 return-object   5 const-string   7 return-object   8 payload
         */
        fun pool(key: String = AUTO_LOAD_MORE): ClassDef = ImmutableClassDef(
            POOL, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, null,
            listOf(
                ImmutableMethod(
                    POOL, "A00", listOf(ImmutableMethodParameter("I", null, null)), "Ljava/lang/String;",
                    AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null,
                    ImmutableMethodImplementation(2, listOf(
                        ImmutableInstruction31t(Opcode.PACKED_SWITCH, 1, 8),
                        ImmutableInstruction11n(Opcode.CONST_4, 0, 0),
                        ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
                        ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(key)),
                        ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
                        ImmutablePackedSwitchPayload(listOf(ImmutableSwitchElement(POOLED, 5))),
                    ), null, null),
                ),
            ),
        )
    }
}
