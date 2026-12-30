/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.suggested

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.theme.isViewCreated
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Clear all button in notifications (#1291): the list builder's row skip and session, and the page, in each declared build. */
class ClearedNotificationsHookTest {
    /** The hooks the patch writes are in the ClearedNotifications the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(CLEARED_NOTIFICATIONS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(SKIPS_CLEARED_ROW, BUILDING_NOTIFICATIONS, NOTIFICATIONS_PAGE_SHOWN, MORE_NOTIFICATION_PAGES)) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    /**
     * In each declared build the list builder (LX/0BUg.A00 on 386614099) hands its session to the extension first
     * thing, then for each row runs the Featured skip and the clear skip, both going to the loop's Iterator.hasNext()
     * on a yes, ahead of its own Featured test. After the rows, its read of whether there are more pages (LX/0BT3.A03,
     * index 891) goes through the extension before its own test, ahead of the loading row (S22 pass 7: a cleared list
     * ended on a spinner). The Notifications page hands itself and its view over right before its onViewCreated
     * returns, on the return's own label.
     */
    @Test
    fun eachDeclaredBuildTakesTheSkipTheSessionAndThePage() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every 460 build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val label = if (bundle.extension == "apks") bundle.name else bundle.parentFile.name
            val builders = FixtureDex.classesLoading(bundle, FEATURED_ROWS_KEY)
            val page = FixtureDex.classes(bundle, setOf(NOTIFICATIONS_PAGE)).values
            val context = PatchContexts.of((builders + page).map { ImmutableClassDef.of(it) }.distinctBy { it.type })

            val rows = findFeaturedRowSkip()
            val sites = findClearSites(rows)
            val before = rows.method.code()
            val shownBefore = sites.page.code()
            val paging = before[sites.pages.at].fieldReference()
            assertTrue("$label: the more-pages flag is read off a parameter: $paging",
                rows.method.parameterTypes.any { it.toString() == paging?.definingClass })
            val loading = before.indexOfFirst { made ->
                ((made as? ReferenceInstruction)?.reference as? MethodReference)?.let { it.name == "<init>" && it.parameterTypes.joinToString("") == "ZI" } == true
            }
            assertTrue("$label: the loading row comes after the read", loading > sites.pages.at)
            holdClearedPages(sites)
            skipClearedRows(sites)
            skipFeaturedRows(rows)
            noteNotificationsBuilder(sites)
            showClearAllButton(sites)

            val built = context.mutableClassDefBy(rows.type).methods.single {
                it.name == rows.method.name && it.parameterTypes == rows.method.parameterTypes
            }
            val code = built.code()
            assertEquals("$label: one entry call, the four-instruction Featured skip, the three-instruction clear skip and the two-instruction pages answer",
                before.size + 1 + 4 + 3 + 2, code.size)

            val pages = code.indexOfFirst { it.referenceText() == MORE_NOTIFICATION_PAGES }
            assertEquals("$label: one pages answer", 1, code.count { it.referenceText() == MORE_NOTIFICATION_PAGES })
            assertEquals("$label: right after the more-pages read, past the three earlier inserts", sites.pages.at + 1 + 1 + 4 + 3, pages)
            assertEquals("$label: the read is the builder's own", Opcode.IGET_BOOLEAN, code[pages - 1].opcode)
            assertEquals(paging, code[pages - 1].fieldReference())
            val asked = code[pages] as RegisterRangeInstruction
            assertEquals("$label: the read's own register goes in", sites.pages.register, asked.startRegister)
            assertEquals(1, asked.registerCount)
            assertEquals(Opcode.MOVE_RESULT, code[pages + 1].opcode)
            assertEquals("$label: and the answer comes back to it", sites.pages.register, (code[pages + 1] as OneRegisterInstruction).registerA)
            assertTrue("$label: the builder's own test reads the answer", code[pages + 2].opcode == Opcode.IF_EQZ || code[pages + 2].opcode == Opcode.IF_NEZ)
            assertEquals(sites.pages.register, (code[pages + 2] as OneRegisterInstruction).registerA)
            val pageBranches = built.implementation!!.instructions.filterIsInstance<BuilderOffsetInstruction>().map { it.target.location.index }
            assertTrue("$label: nothing jumps into the pages answer: $pageBranches", pages !in pageBranches && pages + 1 !in pageBranches)
            val entry = code[0] as RegisterRangeInstruction
            assertEquals("$label: the session goes in first", BUILDING_NOTIFICATIONS, code[0].referenceText())
            assertEquals("$label: the session's own register", built.parameterRegisterNumber(sites.session), entry.startRegister)
            assertEquals(1, entry.registerCount)

            val featured = code.indexOfFirst { it.referenceText() == SKIPS_FEATURED_ROW }
            val skip = code.indexOfFirst { it.referenceText() == SKIPS_CLEARED_ROW }
            assertEquals("$label: one clear skip", 1, code.count { it.referenceText() == SKIPS_CLEARED_ROW })
            assertEquals("$label: the Featured skip starts where the Featured test was", rows.at + 1, featured - 1)
            assertEquals("$label: the clear skip comes right after it", featured + 3, skip)
            val call = code[skip] as RegisterRangeInstruction
            assertEquals("$label: the row goes in", rows.row, call.startRegister)
            assertEquals(1, call.registerCount)
            assertEquals(Opcode.MOVE_RESULT, code[skip + 1].opcode)
            assertEquals("$label: the answer lands in the tag's free register", rows.tag, (code[skip + 1] as OneRegisterInstruction).registerA)
            assertEquals(Opcode.IF_NEZ, code[skip + 2].opcode)
            val target = built.targetOf(skip + 2)
            assertEquals("$label: a cleared row goes to the next row", "hasNext", (code[target].reference() as MethodReference).name)
            assertEquals("$label: the Featured skip goes to the same place", target, built.targetOf(featured + 2))
            assertEquals("$label: the builder's own test follows", FEATURED_ROWS_KEY, code[skip + 3].string())
            val branches = built.implementation!!.instructions.filterIsInstance<BuilderOffsetInstruction>().map { it.target.location.index }
            assertTrue("$label: nothing jumps past the Featured skip into the clear skip: $branches", skip !in branches)

            val shown = context.mutableClassDefBy(NOTIFICATIONS_PAGE).methods.single { it.isViewCreated() }
            val shownCode = shown.code()
            assertEquals("$label: one call goes in before the page's one return", shownBefore.size + 1, shownCode.size)
            val hand = shownCode.indexOfFirst { it.referenceText() == NOTIFICATIONS_PAGE_SHOWN }
            assertEquals("$label: right before the return", Opcode.RETURN_VOID, shownCode[hand + 1].opcode)
            val handed = shownCode[hand] as RegisterRangeInstruction
            assertEquals("$label: the page and its view", shown.implementation!!.registerCount - 3, handed.startRegister)
            assertEquals(2, handed.registerCount)
        }
    }

    private fun MutableMethod.targetOf(index: Int): Int =
        (implementation!!.instructions[index] as BuilderOffsetInstruction).target.location.index

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.reference() = (this as ReferenceInstruction).reference

    private fun Instruction.referenceText(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.toString()

    private fun Instruction.string(): String? = ((this as? ReferenceInstruction)?.reference as? StringReference)?.string

    private fun Instruction.fieldReference(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference
}
