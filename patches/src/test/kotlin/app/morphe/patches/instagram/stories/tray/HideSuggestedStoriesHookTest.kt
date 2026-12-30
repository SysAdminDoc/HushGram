/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.tray

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.NeutralNativePath
import app.morphe.patches.instagram.misc.extension.HELD_GETTER_PREFIX
import app.morphe.patches.instagram.misc.extension.LIVE_TREE
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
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
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction31i
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HideSuggestedStoriesHookTest {
    /** Both hooks the patch writes are in the StoriesTray the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        for (hook in listOf(HIDE_TRAY, FLOAT_TRAY, TRAY_FILTER, TRAY_REMAINING_FILTER, TRAY_LIVE_FILTER, VIEWER_NEXT_REEL, TRAY_CACHE_FILTER)) {
            val declared = ExtensionDex.classDef(hook.substringBefore("->")).methods
                .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
                .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    /** The row build asks the extension first, and on a yes returns before adding its row. */
    @Test
    fun theTrayRowIsGuarded() {
        val context = PatchContexts.of(listOf(trayRows()))

        guardTray(findTrayRowBuild())

        assertGuardedFirst("stand-in", context.mutableClassDefBy(ROWS).methods.single { it.name == "buildRowViewTypes" })
    }

    /**
     * The floating tray's show asks the extension first, and on a yes returns before moving the tray
     * over the feed (#88), with the hook that also answers Keep the Stories tray in the feed (#357).
     * It hands over why the tray is shown, so a return can keep it in the feed (#1163).
     */
    @Test
    fun theFloatingTrayIsGuarded() {
        val context = PatchContexts.of(listOf(floatingTray()))

        guardFloatingTray(findFloatingTrayShow())

        val show = context.mutableClassDefBy(FLOATING).methods.single { it.name == "A0V" }
        assertGuardedFirst("stand-in", show, FLOAT_TRAY)
        assertHandsTheReason("stand-in", show)
    }

    @Test
    fun twoFloatingTrayShowsFailThePatch() {
        val context = PatchContexts.of(listOf(floatingTray(), floatingTray(type = "Lfixture/OtherFloatingTray;")))
        assertThrows(PatchException::class.java) { findFloatingTrayShow() }
    }

    /** A show that's static, takes something else or answers something is an update the patch hasn't seen. */
    @Test
    fun aFloatingTrayShowOfAnotherShapeFailsThePatch() {
        val shapes = mapOf(
            "static" to floatingTray(static = true),
            "parameters" to floatingTray(parameters = listOf("Landroid/view/View;", "Ljava/lang/String;", "I")),
            "answer" to floatingTray(returns = "Z"),
        )
        for ((what, shape) in shapes) {
            val context = PatchContexts.of(listOf(shape))
            assertThrows(what, PatchException::class.java) { findFloatingTrayShow() }
        }
    }

    @Test
    fun aFloatingTrayShowWithoutARegisterFailsThePatch() {
        val context = PatchContexts.of(listOf(floatingTray(registers = 5)))
        val failure = assertThrows(PatchException::class.java) { findFloatingTrayShow() }
        assertTrue(failure.message, failure.message!!.contains("no register of its own"))
    }

    @Test
    fun twoRowBuildsFailThePatch() {
        val context = PatchContexts.of(listOf(trayRows(), trayRows(type = "Lfixture/OtherTrayRows;")))
        assertThrows(PatchException::class.java) { findTrayRowBuild() }
    }

    /** A row build that no longer adds a row through its builder is an update the patch hasn't seen. */
    @Test
    fun aRowBuildAddingNoRowFailsThePatch() {
        val context = PatchContexts.of(listOf(trayRows(adds = false)))
        assertThrows(PatchException::class.java) { findTrayRowBuild() }
    }

    /** Each tray item goes past the extension right after it's read, ahead of the parser's null test. */
    @Test
    fun eachTrayItemIsFiltered() {
        val context = PatchContexts.of(trayClasses())

        filterTrayItems(findTrayItemParse())

        assertFilteredBeforeTheTest("stand-in", context.mutableClassDefBy(TRAY).methods.single { it.name == "unsafeParseFromJson" })
    }

    /** The ids of the reels the tray fetches after its items go past the extension right after they're read. */
    @Test
    fun theReelsLeftToFetchGoPastTheExtension() {
        val context = PatchContexts.of(trayClasses())
        val parse = findTrayItemParse()

        hookTrayParser(parse, findTrayRemaining(parse.site))

        val method = context.mutableClassDefBy(TRAY).methods.single { it.name == "unsafeParseFromJson" }
        assertTrimmedAfterTheRead("stand-in", method)
        assertFilteredBeforeTheTest("stand-in", method)
    }

    /**
     * Each live broadcast goes past the extension right after it's read, ahead of the parser's null
     * test, alongside the tray item and reels-left hooks (#886).
     */
    @Test
    fun eachLiveBroadcastIsFiltered() {
        val context = PatchContexts.of(trayClasses())
        val parse = findTrayItemParse()
        val live = findTrayLiveParse(parse.site)

        hookTrayParser(parse, findTrayRemaining(parse.site), live)

        val method = context.mutableClassDefBy(TRAY).methods.single { it.name == "unsafeParseFromJson" }
        assertFilteredBeforeTheTest("stand-in", method, TRAY_LIVE_FILTER)
        assertFilteredBeforeTheTest("stand-in", method)
        assertTrimmedAfterTheRead("stand-in", method)
    }

    /** A tray parser reading no broadcasts leaves the live filter out and the rest of the patch in. */
    @Test
    fun aTrayParserWithoutBroadcastsLeavesTheLiveFilterOut() {
        val context = PatchContexts.of(trayClasses(broadcasts = false))
        val parse = findTrayItemParse()
        assertThrows(PatchException::class.java) { findTrayLiveParse(parse.site) }
        assertNull(findTrayLiveParseOrWarn(parse.site))

        hookTrayParser(parse, findTrayRemaining(parse.site), null)

        val method = context.mutableClassDefBy(TRAY).methods.single { it.name == "unsafeParseFromJson" }
        assertFilteredBeforeTheTest("stand-in", method)
        assertTrimmedAfterTheRead("stand-in", method)
    }

    @Test
    fun aBroadcastReadWithoutTheNullTestFailsTheLiveFilter() {
        val context = PatchContexts.of(trayClasses(broadcastTested = false))
        val site = findTrayItemParse().site
        assertThrows(PatchException::class.java) { findTrayLiveParse(site) }
    }

    @Test
    fun aBroadcastNotABroadcastFailsTheLiveFilter() {
        val context = PatchContexts.of(trayClasses(broadcastInterface = "Lfixture/SomethingElse;"))
        val site = findTrayItemParse().site
        assertThrows(PatchException::class.java) { findTrayLiveParse(site) }
    }

    @Test
    fun aTrayParserNotReadingTheReelsLeftFailsThePatch() {
        val context = PatchContexts.of(trayClasses(remaining = false))
        val site = findTrayItemParse().site
        assertThrows(PatchException::class.java) { findTrayRemaining(site) }
    }

    @Test
    fun aTrayParserWithoutTheNullTestFailsThePatch() {
        val context = PatchContexts.of(trayClasses(tested = false))
        assertThrows(PatchException::class.java) { findTrayItemParse() }
    }

    /** Items of another kind of reel have no reel type naming the suggested ones, which the extension couldn't read. */
    @Test
    fun anItemWithoutTheSuggestedReelTypesFailsThePatch() {
        val context = PatchContexts.of(trayClasses(reelTypes = listOf("USER_REEL", "HIGHLIGHT_REEL")))
        assertThrows(PatchException::class.java) { findTrayItemParse() }
    }

    /** A reel type without a rewind or a recap kind a switch takes out fails too: that switch would do nothing. */
    @Test
    fun anItemWithoutARewindOrRecapTypeFailsThePatch() {
        for (gone in MADE_REELS) {
            val context = PatchContexts.of(trayClasses(reelTypes = listOf("USER_REEL") + SUGGESTED_REELS + (MADE_REELS - gone)))
            assertThrows(gone, PatchException::class.java) { findTrayItemParse() }
        }
    }

    @Test
    fun anItemNotATrayItemFailsThePatch() {
        val context = PatchContexts.of(trayClasses(itemInterface = "Lfixture/SomethingElse;"))
        assertThrows(PatchException::class.java) { findTrayItemParse() }
    }

    /**
     * Filter the Stories tray by verified accounts reads the tray item's owner through the item
     * interface's one User getter, and that User's is_verified and id getters (#340): each of
     * StoriesTray's three stubs casts its argument and answers the getter's result. User has no
     * is_verified getter on 460, so the patch writes one reading the holder.
     */
    @Test
    fun theTrayOwnerStubsReadTheOwnersBadgeAndId() {
        val context = PatchContexts.of(ownerClasses() + ExtensionDex.classDef(STORIES_TRAY))

        val found = findTrayOwner()
        val verified = "${HELD_GETTER_PREFIX}is_verified"
        assertEquals("Dtu", found.owner.name)
        assertEquals(verified, found.verified.name)
        assertEquals("A0D", found.id.name)
        fillTrayOwnerStubs(found)

        val user = context.mutableClassDefBy(USER).methods.single { it.name == verified }
        assertEquals("the written getter reads the holder's is_verified",
            listOf("$USER->A08:$USER_FIELDS", "$USER_FIELDS->A4e:Ljava/lang/Boolean;"),
            user.implementation!!.instructions.mapNotNull { ((it as? ReferenceInstruction)?.reference as? FieldReference)?.toString() })
        val tray = context.mutableClassDefBy(STORIES_TRAY)
        for ((stub, call) in listOf(
            "trayOwner" to "$TRAY_ITEM_INTF->Dtu()$USER",
            "userVerified" to "$USER->$verified()Ljava/lang/Boolean;",
            "userId" to "$USER->A0D()Ljava/lang/String;",
        )) {
            val code = tray.methods.single { it.name == stub }.implementation!!.instructions.toList()
            assertEquals("$stub: the cast", Opcode.CHECK_CAST, code[0].opcode)
            assertEquals("$stub: the cast type", call.substringBefore("->"), (code[0] as ReferenceInstruction).reference.toString())
            assertEquals("$stub: the call", call, (code[1] as ReferenceInstruction).reference.toString())
            assertEquals("$stub: the answer", Opcode.MOVE_RESULT_OBJECT, code[2].opcode)
            assertEquals("$stub: the return", Opcode.RETURN_OBJECT, code[3].opcode)
        }
    }

    /** An item interface with no User getter, or two, leaves the filter out and the rest of the patch in. */
    @Test
    fun aTrayItemWithoutOneOwnerLeavesTheBadgeFilterOut() {
        for (owners in listOf(emptyList(), listOf("Dtu", "Dtv"))) {
            val context = PatchContexts.of(ownerClasses(owners) + ExtensionDex.classDef(STORIES_TRAY))
            assertThrows("$owners", PatchException::class.java) { findTrayOwner() }
            assertNull("$owners", findTrayOwnerOrWarn())
        }
    }

    /** A User whose refresh doesn't copy is_verified into its holder leaves the filter out too. */
    @Test
    fun aUserNotHoldingIsVerifiedLeavesTheBadgeFilterOut() {
        val context = PatchContexts.of(ownerClasses(verified = false) + ExtensionDex.classDef(STORIES_TRAY))
        assertNull(findTrayOwnerOrWarn())
    }

    @Test
    fun theExtensionIsLeftAlone() {
        val own = trayRows(type = "Lapp/hushgram/extension/instagram/stories/Probe;")
        val context = PatchContexts.of(listOf(own, trayRows()))

        assertEquals(ROWS, findTrayRowBuild().type)
    }

    /**
     * In each declared build the tray's row build, its floating show and its item read are found,
     * and after the patch all three go through the extension. On 386614099 that's LX/03zZ, LX/04pE
     * and LX/04sd.
     */
    @Test
    fun eachDeclaredBuildGuardsTheTrayAndFiltersItsItems() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    @Test
    fun eachOtherBuildGuardsTheTrayAndFiltersItsItemsToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: File, label: String) {
        val USER = FixtureDex.models(bundle).user
        val holders = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                val keep = classDef.superclass == "Ljava/lang/Enum;" || TRAY_ITEM_INTF in classDef.interfaces ||
                    TRAY_BROADCAST_INTF in classDef.interfaces ||
                    classDef.type == TRAY_ITEM_INTF || classDef.type == USER ||
                    classDef.methods.any {
                        it.name == "parseFromJsonParser" || it.holds(TRAY_ROWS) || it.holds(TRAY_REMAINING) || it.holds(FLOATING_TRAY)
                    }
                if (keep) holders += ImmutableClassDef.of(classDef)
            }
        }
        // A show may ask a Redex string pool for the floating tray's strings by number (LX/0005;->A00 holds them on 386614099).
        val kept = holders.mapTo(HashSet()) { it.type }
        holders += FixtureDex.classesLoading(bundle, FLOATING_TRAY).filter { kept.add(it.type) }
        val context = PatchContexts.of(holders + ExtensionDex.classDef(STORIES_TRAY))

        val rows = findTrayRowBuild()
        val floating = findFloatingTrayShow()
        val parse = findTrayItemParse()
        val remaining = findTrayRemaining(parse.site)
        val live = findTrayLiveParse(parse.site)
        val guarded = { site: MethodSite ->
            context.mutableClassDefBy(site.type).methods.single { it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters }
        }
        val owner = findTrayOwner()
        val stock = listOf(rows, floating).map { NeutralNativePath(guarded(it)) }
        guardTray(rows)
        guardFloatingTray(floating)
        hookTrayParser(parse, remaining, live)
        fillTrayOwnerStubs(owner)
        assertEquals("$label: the owner's is_verified getter", "Ljava/lang/Boolean;", owner.verified.returnType)
        // 460's User holds is_verified with no getter of its own and hashes the id getter A0D's reads inline.
        assertEquals("$label: the owner's is_verified getter is written", "${HELD_GETTER_PREFIX}is_verified", owner.verified.name)
        assertEquals("$label: the owner's id getter", "A0D", owner.id.name)

        for ((site, original) in listOf(rows, floating).zip(stock)) {
            val what = "${label} ${site.type}->${site.name}"
            assertGuardedFirst(what, guarded(site), if (site == floating) FLOAT_TRAY else HIDE_TRAY)
            if (site == floating) assertHandsTheReason(what, guarded(site))
            // The guard's call, answer, test, return and the nop its label lands on.
            original.assertPreserved(what, guarded(site), (0..4).toSet())
        }
        val parser = context.mutableClassDefBy(parse.site.type).methods.single { it.name == "unsafeParseFromJson" && it.parameterTypes.size == 1 }
        assertFilteredBeforeTheTest("${label} ${parse.site.type}", parser)
        assertFilteredBeforeTheTest("${label} ${parse.site.type} lives", parser, TRAY_LIVE_FILTER)
        assertTrimmedAfterTheRead("${label} ${parse.site.type}", parser)
    }

    /**
     * On every 460 build the tray Instagram stores on the phone is read back in ReelResponseCache.A00,
     * which casts what the store answers to a List both when it answers at once and when the read
     * resumes after waiting. On every declared build that list goes through StoriesTray.stored()
     * right after the cast, so a cold start that shows the stored tray, the one a paused start kept,
     * loses what the switches take out (#991).
     */
    @Test
    fun eachDeclaredBuildFiltersTheTrayStoredOnThePhone() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                val read = storedTrayFiltered(bundle, bundle.name)
                if (version == "460.0.0.45.74") assertEquals("${bundle.name}: the read", "A00", read.site.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildFiltersTheStoredTrayToo() {
        for (base in Fixtures.otherBuilds()) storedTrayFiltered(base, base.parentFile.name)
    }

    /**
     * A second run finds its own call and refuses, and a store whose entries the extension can't
     * read an item from leaves the read as Instagram wrote it, with the patch going on without it.
     */
    @Test
    fun aStoredTrayTheExtensionCantReadChangesNothing() {
        val bundle = Fixtures.files { it.extension == "apks" && it.name.contains("-${Fixtures.VERSION}-") }.first()
        val all = storedTrayClasses(bundle)
        val twice = PatchContexts.of(all)
        filterStoredTray(findTrayCacheRead())
        val again = assertThrows(PatchException::class.java) { findTrayCacheRead() }
        assertTrue(again.message, again.message!!.contains("already calls $TRAY_CACHE_FILTER"))
        assertNull(findTrayCacheReadOrWarn())

        val entries = storedEntryTypes(all.single { it.type == TRAY_CACHE })
        assertEquals("the store's one kind of entry", 1, entries.size)
        val entry = all.single { it.type == entries.single() }
        // The extension reads the item from the entry's one field typed as what items answer to.
        assertEquals("the entry's item fields", 1, entry.fields.count {
            !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == TRAY_ITEM_INTF
        })
        val cases = listOf(
            all.filter { it.type !in entries } to "holds no fields of $TRAY_ITEM_INTF",
            all.filter { it.type != TRAY_CACHE } to "there's no $TRAY_CACHE",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val before = classes.associate { c -> c.type to c.methods.sumOf { it.code().size } }
            val failure = assertThrows(expected, PatchException::class.java) { findTrayCacheRead() }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            assertNull(expected, findTrayCacheReadOrWarn())
            val after = classes.associate { c -> c.type to context.classDefBy(c.type).methods.sumOf { it.code().size } }
            assertEquals("$expected: something was written", before, after)
        }
    }

    /**
     * What scripts/injected-mutation-contracts.txt picks the stored tray's read by, the instance
     * (List, continuation, int) method loading ReelResponseCache.get, is that one method's alone.
     */
    @Test
    fun theContractRulePicksTheStoredTraysReadAlone() {
        val bundle = Fixtures.files { it.extension == "apks" && it.name.contains("-${Fixtures.VERSION}-") }.first()
        val holders = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, TRAY_CACHE_READ))
        val context = PatchContexts.of(holders)
        val loading = holders.flatMap { c ->
            c.methods.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && loadsString(it, TRAY_CACHE_READ) }
                .map { "${c.type}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        }
        assertEquals(1, loading.size)
        val read = loading.single()
        assertTrue(read, read.startsWith("$TRAY_CACHE->A00(Ljava/util/List;L") && read.endsWith(";I)Ljava/lang/Object;"))
    }

    /** The store, the class of its entries (built from a tray item and a time), any string pools they ask, and the extension. */
    private fun storedTrayClasses(bundle: File): List<ClassDef> {
        val cache = FixtureDex.classes(bundle, setOf(TRAY_CACHE)).values.single()
        val entries = storedEntryTypes(cache)
        assertTrue("${bundle.name}: $TRAY_CACHE makes no entry from a tray item and a time", entries.isNotEmpty())
        val found = listOf(cache) + FixtureDex.classes(bundle, entries).values
        return (FixtureDex.withStringPools(bundle, found) + ExtensionDex.classDef(STORIES_TRAY)).distinctBy { it.type }
    }

    /**
     * The classes [cache] builds from a tray item and a time, the way the patch finds them. The item
     * is typed as the interface items answer to (LX/07Ab; on 386614099).
     */
    private fun storedEntryTypes(cache: ClassDef): Set<String> = cache.methods.flatMap { method ->
        method.code().mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
            .filter { it.name == "<init>" && it.parameterTypes.map(CharSequence::toString) == listOf(TRAY_ITEM_INTF, "J") }
            .map { it.definingClass }
    }.toSet()

    /**
     * Finds the stored tray's read in [bundle] and writes its hook: right after the one cast of what
     * the store answered to a List, both ways in reach the cast, the list goes to the extension and
     * comes back in the same register, only the cast leads into the call, and the rest is Instagram's.
     */
    private fun storedTrayFiltered(bundle: File, label: String): TrayCacheRead {
        val classes = storedTrayClasses(bundle)
        val context = PatchContexts.of(classes)
        val read = findTrayCacheRead()
        val what = "$label ${read.site.type}->${read.site.name}"
        fun Method.isRead() = name == read.site.name && parameterTypes.map(CharSequence::toString) == read.site.parameters
        val stock = classes.single { it.type == TRAY_CACHE }.methods.single { it.isRead() }
        assertEquals("$what: a suspend read answering an Object", "Ljava/lang/Object;", stock.returnType)
        val stockFlow = ControlFlow.of(stock)
        val into = stock.code().indices.filter { read.cast in stockFlow.normal[it] }
        assertTrue("$what: the store answering at once and the read resuming both reach the cast, found $into", into.size >= 2)

        val original = NeutralNativePath(context.mutableClassDefBy(TRAY_CACHE).methods.single { it.isRead() })
        PatchContexts.on(context) { filterStoredTray(read) }
        val patched = context.mutableClassDefBy(TRAY_CACHE).methods.single { it.isRead() }
        val code = patched.code()
        assertEquals("$what: hooks", listOf(read.cast + 1), code.indices.filter { code[it].reference() == TRAY_CACHE_FILTER })
        assertEquals("$what: the cast", Opcode.CHECK_CAST, code[read.cast].opcode)
        assertEquals("$what: the cast's register", read.register, (code[read.cast] as OneRegisterInstruction).registerA)
        assertEquals("$what: the call", Opcode.INVOKE_STATIC_RANGE, code[read.cast + 1].opcode)
        assertEquals("$what: the list handed over", read.register, (code[read.cast + 1] as RegisterRangeInstruction).startRegister)
        assertEquals("$what: one register handed over", 1, (code[read.cast + 1] as RegisterRangeInstruction).registerCount)
        assertEquals("$what: the answer", Opcode.MOVE_RESULT_OBJECT, code[read.cast + 2].opcode)
        assertEquals("$what: the answer's register", read.register, (code[read.cast + 2] as OneRegisterInstruction).registerA)
        val flow = ControlFlow.of(patched)
        assertEquals("$what: ways into the call", listOf(read.cast), code.indices.filter { read.cast + 1 in flow.normal[it] })
        original.assertPreserved(what, patched, setOf(read.cast + 1, read.cast + 2))
        return read
    }

    /**
     * On 460.0.0.45.74 (386614099) the story viewer's next-page step is ReelViewerFragment.F0y: it
     * reads the next reel from its list (A2C's D7z) and, when that's missing or a suggested account's
     * with no stories (03h0.A0b's A1R), closes with next_reel_suggested_user_forward. The ask lands where both checks
     * jump, and an index back goes on through Instagram's own step to that reel (#991).
     */
    @Test
    fun theDeclaredBuildAsksBeforeTheViewerClosesOnAReelWithNoStories() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                val found = viewerStepHooked(bundle, bundle.name)
                if (version == "460.0.0.45.74") {
                    assertEquals(
                        "${bundle.name}: the step, the list, its read, the reel's model and its check",
                        listOf("$REEL_VIEWER->F0y", "$REEL_VIEWER->A2C", "D7z", "A0b", "A1R"),
                        listOf("${found.site.type}->${found.site.name}", "${found.list.definingClass}->${found.list.name}",
                            found.reelAt.name, found.model.name, found.empty.name),
                    )
                }
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildAsksThereToo() {
        for (base in Fixtures.otherBuilds()) viewerStepHooked(base, base.parentFile.name)
    }

    /** A second run finds its own call and refuses, and the patch goes on without it. */
    @Test
    fun aSecondViewerHookRefuses() {
        val bundle = Fixtures.files { it.extension == "apks" && it.name.contains("-${Fixtures.VERSION}-") }.first()
        val context = PatchContexts.of(viewerClasses(bundle))
        hookViewerNextReel(findViewerNextReel())
        val failure = assertThrows(PatchException::class.java) { findViewerNextReel() }
        assertTrue(failure.message, failure.message!!.contains("already calls $VIEWER_NEXT_REEL"))
        assertNull(findViewerNextReelOrWarn())
    }

    /** A build the step can't be read on, or an extension without the stubs, fails before anything is written. */
    @Test
    fun aViewerStepTheExtensionCantReachChangesNothing() {
        val bundle = Fixtures.files { it.extension == "apks" && it.name.contains("-${Fixtures.VERSION}-") }.first()
        val all = viewerClasses(bundle)
        val found = PatchContexts.of(all).let { _ -> findViewerNextReel() }
        val cases = listOf(
            all.filter { it.type != STORIES_TRAY } to "the extension has no $STORIES_TRAY",
            all.filter { it.type != found.empty.definingClass } to "the extension can't reach",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val before = classes.associate { c -> c.type to c.methods.sumOf { it.code().size } }
            val failure = assertThrows(expected, PatchException::class.java) { findViewerNextReel() }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            assertNull(expected, findViewerNextReelOrWarn())
            val after = classes.associate { c -> c.type to context.classDefBy(c.type).methods.sumOf { it.code().size } }
            assertEquals("$expected: something was written", before, after)
        }
    }

    private fun viewerStepHooked(bundle: File, label: String): ViewerNextReel {
        val classes = viewerClasses(bundle)
        val context = PatchContexts.of(classes)
        val found = findViewerNextReel()
        val stock = classes.single { it.type == found.site.type }.methods.single {
            it.name == found.site.name && it.parameterTypes.map(Any::toString) == found.site.parameters
        }
        val stockCode = stock.code()
        val flow = ControlFlow.of(stock)
        val at = found.close
        val checks = listOf(found.advance - 5, found.advance - 1)

        // Instagram's own: both checks of the next reel jump to the close, which logs the mark, and the step sits between.
        for (check in checks) assertEquals("$label: the check at $check jumps to the close", at, flow.normal[check].first())
        assertEquals("$label: the step reads the reel the checks read", found.reel, (stockCode[found.advance - 6] as OneRegisterInstruction).registerA)
        val mark = stockCode.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == VIEWER_SUGGESTED_STOP }
        if (mark >= 0) assertTrue("$label: the close logs $VIEWER_SUGGESTED_STOP", mark > at)

        hookViewerNextReel(found)
        val hooked = context.mutableClassDefBy(found.site.type).methods.single {
            it.name == found.site.name && it.parameterTypes.map(Any::toString) == found.site.parameters
        }
        val code = hooked.code()
        assertEquals("$label: ${found.site.name} asks once", 1, code.count { it.reference() == VIEWER_NEXT_REEL })
        val ask = code[at] as FiveRegisterInstruction
        assertEquals("$label: the ask is where the close was", VIEWER_NEXT_REEL, code[at].reference())
        assertEquals("$label: with the viewer and the next index", listOf(found.viewer, found.next), listOf(ask.registerC, ask.registerD))
        assertEquals("$label: two registers", 2, ask.registerCount)
        assertEquals("$label: the answer", Opcode.MOVE_RESULT, code[at + 1].opcode)
        assertEquals("$label: into the free register", found.scratch, (code[at + 1] as OneRegisterInstruction).registerA)
        assertEquals("$label: -1 closes", Opcode.IF_LTZ, code[at + 2].opcode)
        assertEquals("$label: the index taken", Opcode.MOVE, code[at + 3].opcode)
        assertEquals("$label: as the next one", listOf(found.next, found.scratch),
            (code[at + 3] as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) })
        assertEquals("$label: the list read", "${found.list.definingClass}->${found.list.name}:${found.list.type}", code[at + 4].reference())
        assertEquals("$label: off the viewer", found.viewer, (code[at + 4] as TwoRegisterInstruction).registerB)
        assertEquals("$label: no list closes", Opcode.IF_EQZ, code[at + 5].opcode)
        val read = code[at + 6] as FiveRegisterInstruction
        assertEquals("$label: the reel read as Instagram reads it", code[found.advance - 7].reference(), code[at + 6].reference())
        assertEquals("$label: at the index answered", listOf(found.scratch, found.next), listOf(read.registerC, read.registerD))
        assertEquals("$label: into the reel's register", found.reel, (code[at + 7] as OneRegisterInstruction).registerA)
        assertEquals("$label: a reel goes on", Opcode.IF_NEZ, code[at + 8].opcode)
        assertEquals("$label: through Instagram's step", found.advance, (code[at + 8] as BuilderOffsetInstruction).target.location.index)
        for (close in listOf(at + 2, at + 5)) {
            assertEquals("$label: the branch at $close closes as before", at + 9, (code[close] as BuilderOffsetInstruction).target.location.index)
        }
        assertEquals("$label: where the close follows", Opcode.NOP, code[at + 9].opcode)
        for (check in checks) {
            assertEquals("$label: the check at $check lands on the ask", at, (code[check] as BuilderOffsetInstruction).target.location.index)
        }
        assertTrue("$label: registers in reach", maxOf(found.viewer, found.next, found.reel, found.scratch) <= 15)

        // Everything else is Instagram's, in its order, and every other branch lands where it did.
        val injected = (at until at + 10).toSet()
        assertEquals("$label: ${found.site.name} keeps its code",
            stockCode.filter { it.opcode != Opcode.NOP }.map { it.kind() },
            code.filterIndexed { index, _ -> index !in injected }.filter { it.opcode != Opcode.NOP }.map { it.kind() })
        fun toStock(index: Int) = when {
            index < at -> index
            index < at + 10 -> at
            else -> index - 10
        }
        for ((index, instruction) in code.withIndex()) {
            if (index in injected || instruction !is BuilderOffsetInstruction || instruction.opcode in TABLES) continue
            assertEquals("$label: the branch at $index", flow.normal[toStock(index)].first(), toStock(instruction.target.location.index))
        }

        // The stubs read the same list, reel model and check.
        val tray = context.mutableClassDefBy(STORIES_TRAY).methods
        val count = tray.single { it.name == "viewerReelCount" }.code()
        assertEquals("$label: viewerReelCount takes only the viewer", found.list.definingClass, (count.first() as ReferenceInstruction).reference.toString())
        assertTrue("$label: and reads its list", count.any { it.reference() == "${found.list.definingClass}->${found.list.name}:${found.list.type}" })
        assertEquals("$label: and counts it", listOf("${found.count.definingClass}->${found.count.name}()I"),
            count.filter { it.opcode == Opcode.INVOKE_INTERFACE || it.opcode == Opcode.INVOKE_VIRTUAL }.map { it.reference() })
        val reelAt = tray.single { it.name == "viewerReelAt" }.code()
        assertEquals("$label: viewerReelAt reads the reel as Instagram does", listOf(code[found.advance - 7].reference()),
            reelAt.filter { it.opcode == Opcode.INVOKE_INTERFACE || it.opcode == Opcode.INVOKE_VIRTUAL }.map { it.reference() })
        assertEquals("$label: and answers it", Opcode.RETURN_OBJECT, reelAt[reelAt.indexOfFirst { it.opcode == Opcode.MOVE_RESULT_OBJECT } + 1].opcode)
        val empty = tray.single { it.name == "emptySuggestedReel" }.code()
        assertEquals("$label: emptySuggestedReel takes only a reel", found.model.definingClass, (empty.first() as ReferenceInstruction).reference.toString())
        assertTrue("$label: reads its model", empty.any { it.reference() == "${found.model.definingClass}->${found.model.name}:${found.model.type}" })
        assertEquals("$label: and asks it", listOf(code[found.advance - 3].reference()),
            empty.filter { it.opcode == Opcode.INVOKE_INTERFACE || it.opcode == Opcode.INVOKE_VIRTUAL }.map { it.reference() })
        return found
    }

    /**
     * The classes loading [VIEWER_SUGGESTED_STOP] with their string pools, every class their
     * (boolean) methods name, so the patch can check what the extension reaches, and StoriesTray.
     */
    private fun viewerClasses(bundle: File): List<ClassDef> {
        val holders = FixtureDex.classesLoading(bundle, VIEWER_SUGGESTED_STOP)
        val named = holders.flatMap { it.methods }.filter { it.parameterTypes.map(Any::toString) == listOf("Z") }.flatMap { it.code() }
            .flatMap { instruction ->
                when (val reference = (instruction as? ReferenceInstruction)?.reference) {
                    is FieldReference -> listOf(reference.definingClass, reference.type)
                    is MethodReference -> listOf(reference.definingClass, reference.returnType)
                    else -> emptyList()
                }
            }.filter { it.startsWith("L") }.toSet()
        val models = FixtureDex.classes(bundle, named)
        return (FixtureDex.withStringPools(bundle, (holders + models.values).distinctBy { it.type }) +
            ExtensionDex.classDef(STORIES_TRAY)).distinctBy { it.type }
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    /** An instruction's opcode, with a goto dexlib2 widened past an insert read as the goto it was. */
    private fun Instruction.kind(): Opcode = when (opcode) {
        Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
        else -> opcode
    }

    private fun Instruction.reference(): String? = (this as? ReferenceInstruction)?.reference?.let {
        when (it) {
            is MethodReference -> "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}"
            is FieldReference -> "${it.definingClass}->${it.name}:${it.type}"
            else -> it.toString()
        }
    }

    private fun Method.holds(string: String): Boolean = implementation?.instructions?.any {
        ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == string
    } == true

    /** The method opens with the extension call, its answer, a test of it and a return-void; one call in all. */
    private fun assertGuardedFirst(what: String, method: Method, hook: String = HIDE_TRAY) {
        val code = method.implementation!!.instructions.toList()
        val guards = listOf(HIDE_TRAY, FLOAT_TRAY)
        assertEquals("$what: hooks", 1, code.count { (it as? ReferenceInstruction)?.reference?.toString() in guards })
        assertEquals("$what: the call", hook, (code[0] as ReferenceInstruction).reference.toString())
        assertEquals("$what: the answer", Opcode.MOVE_RESULT, code[1].opcode)
        assertEquals("$what: the test", Opcode.IF_EQZ, code[2].opcode)
        assertEquals("$what: the tested register", (code[1] as OneRegisterInstruction).registerA, (code[2] as OneRegisterInstruction).registerA)
        assertEquals("$what: the early return", Opcode.RETURN_VOID, code[3].opcode)
    }

    /** The floating tray guard's call hands over the show's third parameter, why the tray is shown, and nothing else. */
    private fun assertHandsTheReason(what: String, method: Method) {
        val call = method.implementation!!.instructions.first()
        assertEquals("$what: the call", Opcode.INVOKE_STATIC_RANGE, call.opcode)
        call as RegisterRangeInstruction
        assertEquals("$what: one register", 1, call.registerCount)
        // The registers end with this, the screen, the tray, the reason and the number.
        assertEquals("$what: the reason", method.implementation!!.registerCount - 2, call.startRegister)
    }

    /** The item's read is followed by the extension call on its register, the answer back in it, and the null test; one call in all. */
    private fun assertFilteredBeforeTheTest(what: String, method: Method, filter: String = TRAY_FILTER) {
        val code = method.implementation!!.instructions.toList()
        val hooks = code.indices.filter { (code[it] as? ReferenceInstruction)?.reference?.toString() == filter }
        assertEquals("$what: hooks", 1, hooks.size)
        val hook = hooks.single()
        assertEquals("$what: the read", "parseFromJsonParser", (code[hook - 2] as ReferenceInstruction).reference.toString().substringAfter("->").substringBefore("("))
        val register = (code[hook - 1] as OneRegisterInstruction).registerA
        assertEquals("$what: the read's result", Opcode.MOVE_RESULT_OBJECT, code[hook - 1].opcode)
        assertEquals("$what: the call", Opcode.INVOKE_STATIC_RANGE, code[hook].opcode)
        assertEquals("$what: the answer", Opcode.MOVE_RESULT_OBJECT, code[hook + 1].opcode)
        assertEquals("$what: the register", register, (code[hook + 1] as OneRegisterInstruction).registerA)
        assertEquals("$what: the test", Opcode.IF_EQZ, code[hook + 2].opcode)
        assertEquals("$what: the tested register", register, (code[hook + 2] as OneRegisterInstruction).registerA)
    }

    /** The reel id read is followed by the extension call on its register and the answer back in it; one call in all. */
    private fun assertTrimmedAfterTheRead(what: String, method: Method) {
        val code = method.implementation!!.instructions.toList()
        val hooks = code.indices.filter { (code[it] as? ReferenceInstruction)?.reference?.toString() == TRAY_REMAINING_FILTER }
        assertEquals("$what: hooks", 1, hooks.size)
        val hook = hooks.single()
        assertEquals("$what: the read", "Ljava/util/ArrayList;", (code[hook - 2] as ReferenceInstruction).reference.toString().substringAfterLast(")"))
        val register = (code[hook - 1] as OneRegisterInstruction).registerA
        assertEquals("$what: the read's result", Opcode.MOVE_RESULT_OBJECT, code[hook - 1].opcode)
        assertEquals("$what: the call", Opcode.INVOKE_STATIC_RANGE, code[hook].opcode)
        assertEquals("$what: the answer", Opcode.MOVE_RESULT_OBJECT, code[hook + 1].opcode)
        assertEquals("$what: the register", register, (code[hook + 1] as OneRegisterInstruction).registerA)
    }

    private companion object {
        const val ROWS = "Lfixture/StoryTrayRows;"
        const val FLOATING = "Lfixture/FloatingTray;"
        const val BUILDER = "Lfixture/RowBuilder;"
        const val TRAY = "Lfixture/TrayResponseParser;"
        const val PARSER = "Lfixture/ReelItemParser;"
        const val BASE = "Lfixture/JsonParserBase;"
        const val ITEM = "Lfixture/ReelItem;"
        const val LIVE_PARSER = "Lfixture/BroadcastParser;"
        const val BROADCAST = "Lfixture/Broadcast;"
        const val REEL_TYPE = "Lfixture/ReelType;"
        const val JSON = "Lfixture/Json;"
        const val USER = "Lcom/instagram/user/model/User;"
        const val USER_FIELDS = "Lfixture/UserFields;"
        const val STORIES_TRAY = "Lapp/hushgram/extension/instagram/stories/StoriesTray;"
        const val REEL_VIEWER = "Linstagram/features/stories/fragment/ReelViewerFragment;"
        val TABLES = setOf(Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH, Opcode.FILL_ARRAY_DATA)

        val INSTANCE = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value

        fun string(register: Int, value: String) = ImmutableInstruction21c(Opcode.CONST_STRING, register, ImmutableStringReference(value))

        fun classOf(type: String, methods: List<ImmutableMethod>, superclass: String = "Ljava/lang/Object;", interfaces: List<String>? = null, fields: List<ImmutableField>? = null) =
            ImmutableClassDef(type, INSTANCE, superclass, interfaces, null, null, fields, methods)

        /**
         * Shaped like 460's tray item interface and User (LX/02ha on 386614099): the interface's User getters
         * [owners]; User keeping its fields in a holder, its hashCode running its id getter A0D's code inline
         * (the holder's strong_id__, or its other id field when that's null), and its refresh copying a field
         * out of the tree into the holder, is_verified when [verified] and another field when not. No getter
         * of User's own loads is_verified's hash, so the patch writes one.
         */
        fun ownerClasses(owners: List<String> = listOf("Dtu"), verified: Boolean = true): List<ClassDef> {
            val abstract = AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value
            val items = ImmutableClassDef(
                TRAY_ITEM_INTF, abstract or AccessFlags.INTERFACE.value, "Ljava/lang/Object;", null, null, null, null,
                owners.map { ImmutableMethod(TRAY_ITEM_INTF, it, null, USER, abstract, null, null, null) },
            )
            fun userMethod(name: String, returns: String, code: List<Instruction>, registers: Int, parameters: List<String> = emptyList(), flags: Int = INSTANCE) =
                ImmutableMethod(USER, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                    ImmutableMethodImplementation(registers, code, null, null))
            fun field(opcode: Opcode, value: Int, holder: Int, owner: String, name: String, type: String) =
                ImmutableInstruction22c(opcode, value, holder, ImmutableFieldReference(owner, name, type))
            val idReads = listOf(
                field(Opcode.IGET_OBJECT, 1, 2, USER, "A08", USER_FIELDS),
                field(Opcode.IGET_OBJECT, 0, 1, USER_FIELDS, "A7D", "Ljava/lang/String;"),
                ImmutableInstruction21t(Opcode.IF_NEZ, 0, 4),
                field(Opcode.IGET_OBJECT, 0, 1, USER_FIELDS, "A7x", "Ljava/lang/String;"),
            )
            val hash = userMethod("hashCode", "I", idReads + listOf(
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 0, 0, 0, 0, 0, ImmutableMethodReference("Ljava/lang/String;", "hashCode", null, "I")),
                ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
                ImmutableInstruction11x(Opcode.RETURN, 0),
            ), registers = 3)
            val id = userMethod("A0D", "Ljava/lang/String;", idReads + ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0), registers = 3)
            val refresh = userMethod("A06", "V", listOf(
                field(Opcode.IGET_OBJECT, 0, 3, USER, "A08", USER_FIELDS),
                field(Opcode.IGET_OBJECT, 1, 3, USER, "A06", LIVE_TREE),
                ImmutableInstruction31i(Opcode.CONST, 2, (if (verified) "is_verified" else "is_private").hashCode()),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 1, 2, 0, 0, 0,
                    ImmutableMethodReference(LIVE_TREE, "getOptionalBooleanValueByHashCode", listOf("I"), "Ljava/lang/Boolean;")),
                ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1),
                field(Opcode.IPUT_OBJECT, 1, 0, USER_FIELDS, "A4e", "Ljava/lang/Boolean;"),
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            ), registers = 5, parameters = listOf(USER, "[I"), flags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value)
            val fields = listOf(
                ImmutableField(USER, "A08", USER_FIELDS, INSTANCE, null, null, null),
                ImmutableField(USER, "A06", LIVE_TREE, INSTANCE, null, null, null),
            )
            return listOf(items, classOf(USER, listOf(hash, id, refresh), fields = fields))
        }

        /** Shaped like 460's MainFeedStoryTrayBinderGroup.buildRowViewTypes (LX/03zZ on 386614099): its trace name, then a row type added through the builder. */
        fun trayRows(type: String = ROWS, adds: Boolean = true): ClassDef {
            val code = listOfNotNull<Instruction>(
                string(0, TRAY_ROWS),
                ImmutableInstruction11n(Opcode.CONST_4, 1, 3),
                if (adds) {
                    ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 2, 3, 1, 0, 0, 0, ImmutableMethodReference(BUILDER, "ANA", listOf("I"), "V"))
                } else {
                    null
                },
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            )
            val parameters = listOf(BUILDER, "Ljava/lang/Object;", "Ljava/lang/Object;").map { ImmutableMethodParameter(it, null, null) }
            return classOf(
                type,
                listOf(ImmutableMethod(type, "buildRowViewTypes", parameters, "V", INSTANCE, null, null, ImmutableMethodImplementation(6, code, null, null))),
            )
        }

        /**
         * Shaped like 460's floating tray show (LX/04pE;->A0W on 386614099): why it's shown, the overlay's tag and the reason it
         * logs when there's no overlay, in an instance method taking the screen, the tray, a reason
         * and a number.
         */
        fun floatingTray(
            type: String = FLOATING,
            static: Boolean = false,
            parameters: List<String> = listOf("Landroid/view/View;", "Landroid/view/View;", "Ljava/lang/String;", "I"),
            returns: String = "V",
            registers: Int = 9,
        ): ClassDef {
            val code = listOf<Instruction>(
                string(0, "dropdown"),
                string(0, FLOATING_TRAY),
                string(0, FLOATING_TRAY_FAILED),
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            )
            val flags = if (static) INSTANCE or AccessFlags.STATIC.value else INSTANCE
            val show = ImmutableMethod(
                type, "A0V", parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(registers, code, null, null),
            )
            return classOf(type, listOf(show))
        }

        /**
         * Shaped like 460's tray response parser (LX/04sd on 386614099) and what it reads with: its keys, a tray item read
         * through the item parser's singleton, a null test skipping it, and the next key. The item
         * parser casts to the item, which keeps its reel type in an enum field.
         */
        fun trayClasses(
            tested: Boolean = true,
            remaining: Boolean = true,
            reelTypes: List<String> = listOf("USER_REEL") + SUGGESTED_REELS + MADE_REELS,
            itemInterface: String = TRAY_ITEM_INTF,
            broadcasts: Boolean = true,
            broadcastTested: Boolean = true,
            broadcastInterface: String = TRAY_BROADCAST_INTF,
        ): List<ClassDef> {
            // 460's live broadcasts: their key, a read through the broadcast parser's singleton and a null test skipping it.
            val lives = if (!broadcasts) {
                emptyList()
            } else {
                listOfNotNull<Instruction>(
                    string(0, TRAY_BROADCASTS),
                    ImmutableInstruction21c(Opcode.SGET_OBJECT, 1, ImmutableFieldReference(LIVE_PARSER, "A00", LIVE_PARSER)),
                    ImmutableInstruction35c(
                        Opcode.INVOKE_VIRTUAL, 2, 1, 3, 0, 0, 0,
                        ImmutableMethodReference(BASE, "parseFromJsonParser", listOf(JSON), "Ljava/lang/Object;"),
                    ),
                    ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1),
                    if (broadcastTested) ImmutableInstruction21t(Opcode.IF_EQZ, 1, 5) else null,
                    ImmutableInstruction35c(
                        Opcode.INVOKE_VIRTUAL, 2, 2, 1, 0, 0, 0,
                        ImmutableMethodReference("Ljava/util/ArrayList;", "add", listOf("Ljava/lang/Object;"), "Z"),
                    ),
                )
            }
            val tray = listOfNotNull<Instruction>(
                ImmutableInstruction21c(Opcode.NEW_INSTANCE, 2, ImmutableTypeReference("Ljava/util/ArrayList;")),
                string(0, TRAY_REMAINING),
                if (remaining) {
                    ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 3, 0, 0, 0, 0, ImmutableMethodReference(JSON, "A0B", listOf(JSON), "Ljava/util/ArrayList;"))
                } else {
                    null
                },
                if (remaining) ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0) else null,
                string(0, TRAY_TOKEN),
                string(0, TRAY_ITEMS),
                ImmutableInstruction21c(Opcode.SGET_OBJECT, 1, ImmutableFieldReference(PARSER, "A00", PARSER)),
                ImmutableInstruction35c(
                    Opcode.INVOKE_VIRTUAL, 2, 1, 3, 0, 0, 0,
                    ImmutableMethodReference(BASE, "parseFromJsonParser", listOf(JSON), "Ljava/lang/Object;"),
                ),
                ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1),
                if (tested) ImmutableInstruction21t(Opcode.IF_EQZ, 1, 5) else null,
                ImmutableInstruction35c(
                    Opcode.INVOKE_VIRTUAL, 2, 2, 1, 0, 0, 0,
                    ImmutableMethodReference("Ljava/util/ArrayList;", "add", listOf("Ljava/lang/Object;"), "Z"),
                ),
            ) + lives + listOf(
                string(0, "personalization_features"),
                ImmutableInstruction11x(Opcode.RETURN_OBJECT, 2),
            )
            val json = listOf(ImmutableMethodParameter(JSON, null, null))
            val parse = listOf<Instruction>(
                ImmutableInstruction35c(Opcode.INVOKE_SUPER, 2, 1, 2, 0, 0, 0, ImmutableMethodReference(BASE, "parseFromJsonParser", listOf(JSON), "Ljava/lang/Object;")),
                ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0),
                ImmutableInstruction21c(Opcode.CHECK_CAST, 0, ImmutableTypeReference(ITEM)),
                ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
            )
            val names = reelTypes.map { string(0, it) } + ImmutableInstruction10x(Opcode.RETURN_VOID)
            val static = AccessFlags.STATIC.value or AccessFlags.CONSTRUCTOR.value
            return listOf(
                classOf(TRAY, listOf(ImmutableMethod(TRAY, "unsafeParseFromJson", json, "Ljava/lang/Object;", INSTANCE, null, null, ImmutableMethodImplementation(4, tray, null, null)))),
                classOf(
                    PARSER,
                    listOf(ImmutableMethod(PARSER, "parseFromJsonParser", json, "Ljava/lang/Object;", INSTANCE, null, null, ImmutableMethodImplementation(3, parse, null, null))),
                    superclass = BASE,
                ),
                classOf(ITEM, emptyList(), interfaces = listOf(itemInterface), fields = listOf(ImmutableField(ITEM, "A03", REEL_TYPE, INSTANCE, null, null, null))),
                classOf(
                    LIVE_PARSER,
                    listOf(
                        ImmutableMethod(
                            LIVE_PARSER, "parseFromJsonParser", json, "Ljava/lang/Object;", INSTANCE, null, null,
                            ImmutableMethodImplementation(
                                3,
                                parse.map {
                                    if (it.opcode == Opcode.CHECK_CAST) ImmutableInstruction21c(Opcode.CHECK_CAST, 0, ImmutableTypeReference(BROADCAST)) else it
                                },
                                null,
                                null,
                            ),
                        ),
                    ),
                    superclass = BASE,
                ),
                classOf(BROADCAST, emptyList(), interfaces = listOf(broadcastInterface)),
                classOf(REEL_TYPE, listOf(ImmutableMethod(REEL_TYPE, "<clinit>", null, "V", static, null, null, ImmutableMethodImplementation(1, names, null, null))), superclass = "Ljava/lang/Enum;"),
            )
        }
    }
}
