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
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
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
        for (hook in listOf(FOLLOWING_PAGE.substringAfter("->"), "$SHOW_PAGE(Ljava/lang/Object;Ljava/lang/Object;)V")) {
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
