/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.following

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.misc.flags.answerFlagReads
import app.morphe.patches.instagram.misc.flags.findFlagReads
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Start Home on Favorites (#643). Instagram 457 takes a saved feed for Home only when it's For you
 * or Following, so Favorites goes through Home's page for Following instead: on every build its
 * onCreate hands the feed it settled on through the extension and keeps the answer, and the
 * extension's stub switches the page back with the page's own method.
 */
class FavoritesStartHookTest {
    @Test
    fun theHookAndStubAreInTheExtension() {
        val declared = ExtensionDex.classDef(FOLLOWING_FEED_CLASS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(FOLLOWING_PAGE, HEADER_ON_FAVORITES).map { it.substringAfter("->") } + "$SHOW_PAGE(Ljava/lang/Object;Ljava/lang/Object;)V") {
            assertTrue("$hook is not in the extension: $declared", hook in declared)
        }
    }

    /** A build without the page as the patch knows it warns, and Start Home on Favorites opens Following. */
    @Test
    fun aBuildWithoutThePageOnlyWarns() {
        val none = PatchContexts.of(listOf(ExtensionDex.classDef(FOLLOWING_FEED_CLASS)))
        val failure = assertThrows(PatchException::class.java) { none.findFollowingPage() }
        assertTrue(failure.message, failure.message!!.startsWith("Start Home on Favorites: "))
        assertFalse(none.favoritesStartOrWarn())
    }

    /** A build without Home's header setup as the patch knows it warns, and the header keeps the logo over Favorites. */
    @Test
    fun aBuildWithoutTheHeaderSetupOnlyWarns() {
        val title = TitleLabel(TITLE_SWITCHER, "A07", listOf("Z", "Ljava/lang/String;"), "A06", 0)
        val none = PatchContexts.of(listOf(ExtensionDex.classDef(FOLLOWING_FEED_CLASS)))
        val failure = assertThrows(PatchException::class.java) { none.findHeaderFollowingTest(title) }
        assertTrue(failure.message, failure.message!!.startsWith("Favorites in Home's header: "))
        assertFalse(none.favoritesHeaderOrWarn(title))
    }

    /**
     * #643 on the S22 (2026-12-13): with Home started on Favorites, the picker's check sat on
     * Favorites but Home's header kept Instagram's logo. Home's header setup names the picker's feed
     * only for Following (and For you, later), since Instagram opens a picked Favorites as a page of
     * its own. On every build the hook goes right before its test of Following, a yes takes the
     * Following side, and that side reads the picker's feed again for the name it shows with the
     * arrow, so the name is Favorites'.
     */
    @Test
    fun eachBuildHasHomesHeaderNameFavoritesAsItNamesFollowing() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("the declared build and the others", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) header(bundle, "${bundle.parentFile.name}/${bundle.name}")
    }

    private fun header(bundle: File, label: String) {
        val holders = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                if (classDef.type == TITLE_SWITCHER || classDef.methods.any { it.loadsAFeedFlag() || it.holds(FOR_YOU_FEED) }) {
                    holders += ImmutableClassDef.of(classDef)
                }
            }
        }
        val context = PatchContexts.of(holders + ExtensionDex.classDef(FOLLOWING_FEED_CLASS))
        // As the patch runs: the header setup's flag reads are answered before its test is found.
        context.answerFlagReads(context.findFlagReads("test", FEED_PICKER_FLAGS), FEED_FLAG)
        val title = context.findTitleLabel()
        val name = "${title.type}->${title.name}(ZLjava/lang/String;)V"

        val header = context.findHeaderFollowingTest(title)
        val method = header.method
        assertTrue("$label: a static", AccessFlags.STATIC.isSet(method.accessFlags))
        assertEquals("$label: taking Home's header first", MAIN_FEED_BAR, method.parameterTypes.first().toString())
        val stock = method.implementation!!.instructions.toList()
        val call = stock.indexOfFirst { it.referenceText() == name }
        assertTrue("$label: the test comes before the name", header.testAt < call)
        assertTrue("$label: and the Following side after it", header.following in header.testAt + 1..call)
        assertTrue("$label: the answer stays in a local", header.free < method.localRegisterCount())
        assertNameReadsThePickersFeed(label, stock, call)

        // What scripts/injected-mutation-contracts.txt picks for the hook.
        val picked = holders.flatMap { it.methods }.filter { candidate ->
            AccessFlags.STATIC.isSet(candidate.accessFlags) && candidate.returnType == "V" && candidate.parameterTypes.size == 3 &&
                candidate.parameterTypes.first().toString() == MAIN_FEED_BAR &&
                candidate.implementation?.instructions?.let { code ->
                    code.any { it.referenceText() == "$TITLE_SWITCHER->setInitialTitleLocked(Z)V" } &&
                        FEED_PICKER_FLAGS.all { flag -> code.any { (it as? WideLiteralInstruction)?.wideLiteral == flag } }
                } == true
        }.map { "${it.definingClass}->${it.name}" }
        assertEquals("$label: the contract rule picks the header setup alone", listOf("${method.definingClass}->${method.name}"), picked)

        header.write()

        val written = method.implementation!!.instructions.toList()
        val at = header.testAt
        val ask = written[at] as RegisterRangeInstruction
        assertEquals("$label: the hook", HEADER_ON_FAVORITES, written[at].referenceText())
        assertEquals("$label: handed the picker's feed", listOf(header.feed, 1), listOf(ask.startRegister, ask.registerCount))
        assertEquals("$label: the answer", header.free, (written[at + 1] as OneRegisterInstruction).registerA)
        assertEquals("$label: a yes", Opcode.IF_NEZ, written[at + 2].opcode)
        assertEquals("$label: tested", header.free, (written[at + 2] as OneRegisterInstruction).registerA)
        assertEquals("$label: goes to the Following side", header.following + 3, written.targetOf(at + 2))
        assertTrue("$label: and a no to the stock test", stock[at] === written[at + 3])
        assertEquals("$label: the rest untouched", stock.map { it.describe() }, (written.take(at) + written.drop(at + 3)).map { it.describe() })
        assertEquals("$label: asked once", 1, written.count { it.referenceText() == HEADER_ON_FAVORITES })
    }

    /**
     * The name shown from the Following side is the picker's feed's, read again: the String handed
     * to the name is a getString of an int field of the feed type, read off a feed the code reads
     * from a field, not the Following constant the test compared.
     */
    private fun assertNameReadsThePickersFeed(label: String, code: List<Instruction>, call: Int) {
        fun writerOf(register: Int, before: Int): Int =
            (before - 1 downTo 0).first { (code[it] as? OneRegisterInstruction)?.registerA == register && code[it].opcode.setsRegister() }
        val text = (code[call] as FiveRegisterInstruction).registerE
        val result = writerOf(text, call)
        assertEquals("$label: the name is an answer", Opcode.MOVE_RESULT_OBJECT, code[result].opcode)
        assertEquals("$label: of getString", "Landroid/content/Context;->getString(I)Ljava/lang/String;", code[result - 1].referenceText())
        val id = (code[result - 1] as FiveRegisterInstruction).registerD
        val idAt = writerOf(id, result - 1)
        val idRead = code[idAt]
        assertEquals("$label: the string's id is read", Opcode.IGET, idRead.opcode)
        val feedType = ((idRead as ReferenceInstruction).reference as FieldReference).definingClass
        val feed = code[writerOf((idRead as TwoRegisterInstruction).registerB, idAt)]
        assertEquals("$label: off a feed read from a field", Opcode.IGET_OBJECT, feed.opcode)
        assertEquals("$label: of the feed type", feedType, ((feed as ReferenceInstruction).reference as FieldReference).type)
    }

    private fun Method.loadsAFeedFlag() =
        implementation?.instructions?.any { (it as? WideLiteralInstruction)?.wideLiteral in FEED_PICKER_FLAGS } == true

    private fun Method.holds(string: String) =
        implementation?.instructions?.any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == string } == true

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Instruction.describe(): String = "${opcode.name} ${referenceText().orEmpty()}"

    /** The index of the instruction the branch at [at] jumps to. */
    private fun List<Instruction>.targetOf(at: Int): Int {
        val addresses = runningFold(0) { address, instruction -> address + instruction.codeUnits }
        return addresses.indexOf(addresses[at] + (this[at] as OffsetInstruction).codeOffset)
    }

    @Test
    fun eachBuildHandsThePagesFeedThroughTheExtension() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("the declared build and the others", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) builds(bundle, "${bundle.parentFile.name}/${bundle.name}")
    }

    private fun builds(bundle: File, label: String) {
        val loading = FixtureDex.classesLoadingAny(bundle, setOf(PAGE_FOLLOWING_KEY, PAGE_SELECTED_KEY, FOR_YOU_FEED, FEED_TYPE_KEY))
        val context = PatchContexts.of(loading + ExtensionDex.classDef(FOLLOWING_FEED_CLASS))

        val page = context.findFollowingPage()
        val type = page.field.definingClass
        val stock = page.onCreate.implementation!!.instructions.toList()
        assertEquals("$label: the page's feed is an enum constant", "Ljava/lang/Enum;", context.classDefBy(page.field.type).superclass)
        // 386314340 loads this key with const-string/jumbo and asks Redex's string pool for FEED_TYPE_KEY.
        val restored = stock.indices.firstOrNull { context.stringLoadedAt(stock, it) == PAGE_SELECTED_KEY } ?: -1
        assertTrue("$label: the page reads its saved feed before it stores one", restored in 0 until page.storeAt)

        page.write()

        val written = page.onCreate.implementation!!.instructions.toList()
        val at = page.storeAt + 1
        assertEquals("$label: the stock store stays", stock[page.storeAt].toString(), written[page.storeAt].toString())
        assertEquals("$label: reads the feed back", Opcode.IGET_OBJECT, written[at].opcode)
        assertEquals("$label: that field", page.field.toString(), (written[at] as ReferenceInstruction).reference.toString())
        val call = written[at + 1] as FiveRegisterInstruction
        assertEquals("$label: the hook", FOLLOWING_PAGE, (written[at + 1] as ReferenceInstruction).reference.toString())
        val self = page.onCreate.implementation!!.registerCount - 2
        assertEquals("$label: with the page", self, call.registerC)
        assertEquals("$label: its feed", page.register, call.registerD)
        assertEquals("$label: and its saved state", self + 1, call.registerE)
        assertEquals("$label: the answer", page.register, (written[at + 2] as OneRegisterInstruction).registerA)
        assertEquals("$label: cast back", Opcode.CHECK_CAST, written[at + 3].opcode)
        assertEquals("$label: stored", Opcode.IPUT_OBJECT, written[at + 4].opcode)
        assertEquals("$label: into the field", page.field.toString(), (written[at + 4] as ReferenceInstruction).reference.toString())
        assertEquals("$label: from the answer", page.register, (written[at + 4] as TwoRegisterInstruction).registerA)
        assertEquals("$label: then the stock code", stock[page.storeAt + 1].toString(), written[at + 5].toString())

        val stub = context.mutableClassDefBy(FOLLOWING_FEED_CLASS).methods.single { it.name == SHOW_PAGE }
            .implementation!!.instructions.toList()
        assertEquals("$label: the stub stores the feed", Opcode.IPUT_OBJECT, stub[2].opcode)
        assertEquals("$label: in the page's field", page.field.toString(), (stub[2] as ReferenceInstruction).reference.toString())
        assertEquals("$label: and shows it", "$type->${page.show.name}($type)V", (stub[3] as ReferenceInstruction).reference.toString())
        assertEquals("$label: and is done", Opcode.RETURN_VOID, stub[4].opcode)
        val shown = page.show.implementation!!.instructions.mapNotNull { ((it as? ReferenceInstruction)?.reference)?.toString() }
        assertTrue("$label: the switch makes Home's feed fragment", shown.any { it.endsWith("-><init>()V") })
        assertTrue("$label: names it by the feed", context.loadsString(page.show, FEED_TYPE_KEY))
    }

    private companion object {
        /** The argument the page's switch hands Home's feed fragment, naming its feed. */
        const val FEED_TYPE_KEY = "main_feed_feed_switcher_feed_type"
    }
}
