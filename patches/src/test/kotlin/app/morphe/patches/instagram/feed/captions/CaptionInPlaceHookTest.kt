/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.captions

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Open captions on the post (discussion #1168): in each build the one method both caption spans call
 * when tapped hands its surface and its first boolean to the extension first thing, and the answer goes
 * back into that boolean, which picks the caption opened on the post over the comments sheet. The rest
 * of the method stays as it was, and a build without it gets Expand captions without the switch. Open
 * captions on the reel: the reel caption tap's method hands its surface and its delegate over the same
 * way, the answer going back into the delegate, and so does the method where the caption's screen hears
 * both caption events, which the feed's caption spans on a reel reach without that tap.
 */
class CaptionInPlaceHookTest {
    /** The hook is in the CaptionInPlace the bundle ships, public and static, and the status is there to rewrite. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(CAPTION_IN_PLACE.substringBefore("->")).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$CAPTION_IN_PLACE is not in the extension: $declared", CAPTION_IN_PLACE.substringAfter("->") in declared)
        assertTrue("$REEL_CAPTION_IN_PLACE is not in the extension: $declared", REEL_CAPTION_IN_PLACE.substringAfter("->") in declared)
        assertTrue("$REEL_CAPTION_EVENT is not in the extension: $declared", REEL_CAPTION_EVENT.substringAfter("->") in declared)
        for (name in listOf(CAPTION_IN_PLACE_STATUS, REEL_CAPTION_IN_PLACE_STATUS)) {
            val status = ExtensionDex.classDef(SETTINGS_STATUS).methods.single { it.name == name }
            assertEquals("Z", status.returnType)
            assertTrue(status.parameterTypes.isEmpty())
        }
    }

    /** Every declared build: the one caption tap, its surface in p1 and its first boolean in p8, both low enough, hooked at its start. */
    @Test
    fun eachBuildAsksBeforeTheCaptionTapPicks() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) check(bundle)
    }

    @Test
    fun theStandInIsFound() {
        val site = PatchContexts.of(listOf(tap())).let { _ -> findCaptionInPlace() }
        assertEquals(TAP_TYPE, site.type)
        assertEquals("A0B", site.name)
        assertEquals("p1 of five locals", 6, site.surface)
        assertEquals("p8 of five locals", 13, site.inPlace)
    }

    @Test
    fun theStandInIsHookedAtItsStart() {
        val context = PatchContexts.of(listOf(tap()))
        val stock = context.classDefBy(TAP_TYPE).methods.single { it.name == "A0B" }.code()
        writeCaptionInPlace(findCaptionInPlace())
        assertHooked("stand-in", context.mutableClassDefBy(TAP_TYPE).methods.single { it.name == "A0B" }.code(), stock, 6, 13)
    }

    @Test
    fun aTapWithoutTheLengthLimitIsNotTaken() = refused("found 0", tap(limit = 0x899))

    @Test
    fun aTapOfAnotherShapeIsNotTaken() = refused("found 0", tap(own = "Lfixture/Other;"))

    @Test
    fun aFirstBranchOnAnotherBooleanIsRefused() = refused("doesn't test its first boolean", tap(branchOn = "v14"))

    /** A build without the tap gets the rest of Expand captions: nothing found, a warning, nothing thrown. */
    @Test
    fun withoutTheTapTheRestStillGoesIn() {
        assertNull(PatchContexts.of(listOf(tap(limit = 0x899))).let { _ -> findCaptionInPlaceOrWarn() })
    }

    /**
     * The reel caption tap the way 460 has it, cut down: found by the event the feed's tap makes and the
     * delegate it takes, and hooked first thing with its surface (p2) and its delegate (p3), the answer
     * cast back into the delegate. One taking another delegate isn't it, and the feed's half still goes in.
     * Nor is an event the app doesn't define: the events are the app's own classes the feed's tap makes.
     */
    @Test
    fun theReelStandInIsFoundAndHookedAtItsStart() {
        val context = PatchContexts.of(listOf(tap(event = EVENT), reelTap(), event()))
        val site = findReelCaptionTap(findCaptionInPlace())
        assertEquals(REEL_TYPE, site.type)
        assertEquals("A04", site.name)
        assertEquals("p2 of two locals", 4, site.surface)
        assertEquals("p3 of two locals", 5, site.delegate)
        val stock = context.classDefBy(REEL_TYPE).methods.single { it.name == "A04" }.code()
        writeReelCaptionTap(site)
        assertReelHooked("stand-in", context.mutableClassDefBy(REEL_TYPE).methods.single { it.name == "A04" }.code(), stock, site)

        PatchContexts.of(listOf(tap(event = EVENT), reelTap(delegate = "Lfixture/Other;"), event()))
        assertNull(findReelCaptionTapOrWarn(findCaptionInPlace()))

        PatchContexts.of(listOf(tap(event = EVENT), reelTap()))
        assertNull(findReelCaptionTapOrWarn(findCaptionInPlace()))
    }

    /**
     * Discussion #1168, S22 pass 8: the caption's screen hearing both caption events, the way 460 has it
     * (04gB.A00 on 386614099), cut down: found from the feed's tap by its first four parameters, the two
     * strings and the screen's own delegate, and hooked first thing with its surface (p1), its delegate (p2)
     * and that own delegate read off p6, the answer going back into p2. Without see_more it isn't taken, and
     * the rest still goes in.
     */
    @Test
    fun theEventsStandInIsFoundAndHookedAtItsStart() {
        val context = PatchContexts.of(listOf(tap(), screen(), ownDelegate()))
        val site = findReelCaptionEvents(findCaptionInPlace())
        assertEquals(SCREEN_TYPE, site.type)
        assertEquals("A00", site.name)
        assertEquals("p1 of twenty-one locals", 22, site.surface)
        assertEquals("p2 of twenty-one locals", 23, site.delegate)
        assertEquals("p6 of twenty-one locals", 27, site.owner)
        assertEquals("$SCREEN_TYPE->A07:$OWN_TYPE", site.own)
        assertEquals("Lfixture/Delegate;", site.ownType)
        val stock = context.classDefBy(SCREEN_TYPE).methods.single { it.name == "A00" }.code()
        writeReelCaptionEvents(site)
        assertEventsHooked("stand-in", context.mutableClassDefBy(SCREEN_TYPE).methods.single { it.name == "A00" }.code(), stock, site)

        PatchContexts.of(listOf(tap(), screen(seeMore = "see_less"), ownDelegate()))
        assertNull(findReelCaptionEventsOrWarn(findCaptionInPlace()))
    }

    private fun refused(why: String, classDef: ClassDef) {
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(listOf(classDef)).let { _ -> findCaptionInPlace() } }
        assertTrue(failure.message!!, failure.message!!.contains(why))
    }

    private fun check(bundle: File) {
        val label = bundle.name
        // What scripts/injected-mutation-contracts.txt picks the hooked method by: a static void method of
        // the rules' shape holding itas-android and the length limit, alone in the whole build.
        // The reel caption tap's rules pick it by its shape alone (see checkReel), so one walk finds both.
        val found = FixtureDex.methodsWhere(bundle, { true }) { method ->
            method.hasRuleShape() || method.hasReelRuleShape() || method.hasEventsRuleShape()
        }
        val shaped = found.filter { it.hasRuleShape() }
        val poolTypes = shaped.flatMap { it.code() }.mapNotNull { it.method() }
            .filter { it.returnType == STRING && it.parameterTypes.map(Any::toString) == listOf("I") }
            .mapTo(HashSet()) { it.definingClass }
        val pools = FixtureDex.classes(bundle, poolTypes)
        val picked = shaped.filter { method ->
            FixtureDex.loads(method, CAPTION_TAP_SCHEMA, pools) && method.code().any { it.literal() == LONGEST_IN_PLACE }
        }
        assertEquals("$label: the rules pick one method: ${picked.map { "${it.definingClass}->${it.name}" }}", 1, picked.size)
        val tap = picked.single()
        val type = tap.definingClass

        val classes = FixtureDex.withStringPools(bundle, FixtureDex.classes(bundle, setOf(type)).values)
        val context = PatchContexts.of(classes)
        val site = findCaptionInPlace()
        assertEquals(label, type, site.type)
        assertEquals(label, tap.name, site.name)
        val registers = tap.implementation!!.registerCount
        assertEquals("$label: the surface is p1", registers - 10, site.surface)
        assertEquals("$label: the first boolean is p8", registers - 3, site.inPlace)
        assertTrue("$label: both fit a plain invoke: v${site.surface}, v${site.inPlace}", site.surface <= 15 && site.inPlace <= 15)

        // The surface is Instagram's caption surface enum, which names every feed the extension opens captions on.
        val surfaceType = tap.parameterTypes[1].toString()
        val surface = FixtureDex.classes(bundle, setOf(surfaceType)).getValue(surfaceType)
        assertEquals("$label: the surface is an enum", "Ljava/lang/Enum;", surface.superclass)
        val surfaceClasses = FixtureDex.withStringPools(bundle, listOf(surface)).associateBy { it.type }
        for (name in FEEDS) {
            assertTrue("$label: $name is one of the surfaces", surface.methods.any { FixtureDex.loads(it, name, surfaceClasses) })
        }

        val stock = tap.code()
        writeCaptionInPlace(site)
        val patched = context.mutableClassDefBy(type).methods.single { it.name == site.name && isCaptionTap(type, it) }.code()
        assertHooked(label, patched, stock, site.surface, site.inPlace)
        val asking = context.mutableClassDefBy(type).methods.filter { method -> method.code().any { it.method()?.toString() == CAPTION_IN_PLACE } }
        assertEquals("$label: only the tap asks", listOf(site.name), asking.map { it.name })

        checkReel(bundle, tap, found.filter { it.hasReelRuleShape() }, surface)
        checkEvents(bundle, tap, found.filter { it.hasEventsRuleShape() })
    }

    /**
     * The caption events' method in [bundle]: the one method of the events rules' shape holding itas-android
     * and see_more, taking the feed's [tap]'s first four parameters, with one field holding a delegate of its
     * own, hooked at its start.
     */
    private fun checkEvents(bundle: File, tap: Method, shaped: List<Method>) {
        val label = "${bundle.name} events"
        val poolTypes = shaped.flatMap { it.code() }.mapNotNull { it.method() }
            .filter { it.returnType == STRING && it.parameterTypes.map(Any::toString) == listOf("I") }
            .mapTo(HashSet()) { it.definingClass }
        val pools = FixtureDex.classes(bundle, poolTypes)
        val picked = shaped.filter { FixtureDex.loads(it, CAPTION_TAP_SCHEMA, pools) && FixtureDex.loads(it, CAPTION_SEE_MORE, pools) }
        assertEquals("$label: the rules pick one method: ${picked.map { "${it.definingClass}->${it.name}" }}", 1, picked.size)
        val events = picked.single()
        assertEquals("$label: the feed tap's first four", tap.parameterTypes.take(4).map(Any::toString), events.parameterTypes.take(4).map(Any::toString))
        val owner = FixtureDex.classes(bundle, setOf(events.definingClass)).getValue(events.definingClass)
        val types = setOf(tap.definingClass, events.definingClass) + owner.fields.map { it.type }.filter { it.startsWith("LX/") }
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, FixtureDex.classes(bundle, types).values))
        val site = findReelCaptionEvents(findCaptionInPlace())
        assertEquals(label, events.definingClass, site.type)
        assertEquals(label, events.name, site.name)
        val registers = events.implementation!!.registerCount
        assertEquals("$label: the surface is p1", registers - 10, site.surface)
        assertEquals("$label: the delegate is p2", registers - 9, site.delegate)
        assertEquals("$label: the screen is p6", registers - 5, site.owner)
        val stock = events.code()
        writeReelCaptionEvents(site)
        val patched = context.mutableClassDefBy(site.type).methods.single {
            it.name == site.name && it.parameterTypes.map(Any::toString) == site.parameters
        }.code()
        assertEventsHooked(label, patched, stock, site)
    }

    /** The surface, the delegate and the screen copied down, the own delegate read, the hook, its answer cast and copied back, then the method's own code. */
    private fun assertEventsHooked(what: String, code: List<Instruction>, stock: List<Instruction>, site: ReelCaptionEventSite) {
        assertEquals("$what: eight instructions more", stock.size + 8, code.size)
        for ((at, register) in listOf(site.surface, site.delegate, site.owner).withIndex()) {
            assertEquals("$what: $at copies down", Opcode.MOVE_OBJECT_FROM16, code[at].opcode)
            assertEquals("$what: $at into v$at", at, (code[at] as TwoRegisterInstruction).registerA)
            assertEquals("$what: $at from v$register", register, (code[at] as TwoRegisterInstruction).registerB)
        }
        assertEquals("$what: the own delegate read", Opcode.IGET_OBJECT, code[3].opcode)
        assertEquals("$what: off the screen", site.own, (code[3] as ReferenceInstruction).reference.toString())
        assertEquals("$what: then the hook", REEL_CAPTION_EVENT, code[4].method().toString())
        val call = code[4] as FiveRegisterInstruction
        assertEquals("$what: with all three", listOf(0, 1, 2), listOf(call.registerC, call.registerD, call.registerE).take(call.registerCount))
        assertEquals("$what: its answer", Opcode.MOVE_RESULT_OBJECT, code[5].opcode)
        assertEquals("$what: cast back", site.ownType, (code[6] as ReferenceInstruction).reference.toString())
        assertEquals("$what: copied back", Opcode.MOVE_OBJECT_FROM16, code[7].opcode)
        assertEquals("$what: into the delegate", site.delegate, (code[7] as TwoRegisterInstruction).registerA)
        assertEquals("$what: from the answer", 1, (code[7] as TwoRegisterInstruction).registerB)
        for (at in stock.indices) assertEquals("$what: $at as it was", stock[at].text(), code[at + 8].text())
    }

    private fun Method.hasEventsRuleShape(): Boolean {
        if (!AccessFlags.STATIC.isSet(accessFlags) || returnType != "V" || implementation == null) return false
        val parameters = parameterTypes.map(Any::toString)
        return parameters.size == 11 && parameters.subList(0, 5).all { it.startsWith("LX/") } && parameters[5] == SEARCH_CONTEXT &&
            parameters[6] == definingClass && parameters[7] == "Ljava/lang/Integer;" && parameters[8] == HASH_MAP &&
            parameters.subList(9, 11) == listOf("Z", "Z")
    }

    /**
     * The reel caption tap in [bundle]: the one method of the reel rules' shape, found from the feed's
     * [tap], taking the same surface enum, which names both reel surfaces, and hooked at its start.
     */
    private fun checkReel(bundle: File, tap: Method, shaped: List<Method>, surface: ClassDef) {
        val label = "${bundle.name} reels"
        assertEquals("$label: the rules pick one method: ${shaped.map { "${it.definingClass}->${it.name}" }}", 1, shaped.size)
        val reel = shaped.single()
        // The events the feed's tap makes come along, since the finder follows only the ones the app defines.
        val events = tap.code().filter { it.opcode == Opcode.NEW_INSTANCE }.map { ((it as ReferenceInstruction).reference as TypeReference).type }
        val types = setOf(tap.definingClass, reel.definingClass) + events
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, FixtureDex.classes(bundle, types).values))
        val site = findReelCaptionTap(findCaptionInPlace())
        assertEquals(label, reel.definingClass, site.type)
        assertEquals(label, reel.name, site.name)
        val registers = reel.implementation!!.registerCount
        assertEquals("$label: the surface is p2", registers - 9, site.surface)
        assertEquals("$label: the delegate is p3", registers - 8, site.delegate)
        assertEquals("$label: the feed's surface enum", surface.type, reel.parameterTypes[2].toString())
        val surfaceClasses = FixtureDex.withStringPools(bundle, listOf(surface)).associateBy { it.type }
        for (name in REELS) {
            assertTrue("$label: $name is one of the surfaces", surface.methods.any { FixtureDex.loads(it, name, surfaceClasses) })
        }
        val stock = reel.code()
        writeReelCaptionTap(site)
        val patched = context.mutableClassDefBy(site.type).methods.single {
            it.name == site.name && it.parameterTypes.map(Any::toString) == site.parameters
        }.code()
        assertReelHooked(label, patched, stock, site)
    }

    /** The reel hook, its answer and the cast back to the delegate's type in front, then the method's own code. */
    private fun assertReelHooked(what: String, code: List<Instruction>, stock: List<Instruction>, site: ReelCaptionTapSite) {
        assertEquals("$what: three instructions more", stock.size + 3, code.size)
        assertEquals("$what: a static call first", Opcode.INVOKE_STATIC, code[0].opcode)
        assertEquals("$what: to the hook", REEL_CAPTION_IN_PLACE, code[0].method().toString())
        val call = code[0] as FiveRegisterInstruction
        assertEquals("$what: with the surface and the delegate", listOf(site.surface, site.delegate), listOf(call.registerC, call.registerD).take(call.registerCount))
        assertEquals("$what: its answer", Opcode.MOVE_RESULT_OBJECT, code[1].opcode)
        assertEquals("$what: into the delegate", site.delegate, (code[1] as OneRegisterInstruction).registerA)
        assertEquals("$what: cast back", Opcode.CHECK_CAST, code[2].opcode)
        assertEquals("$what: to the delegate's type", site.parameters[3], (code[2] as ReferenceInstruction).reference.toString())
        assertEquals("$what: in its register", site.delegate, (code[2] as OneRegisterInstruction).registerA)
        for (at in stock.indices) assertEquals("$what: $at as it was", stock[at].text(), code[at + 3].text())
    }

    private fun Method.hasReelRuleShape(): Boolean {
        if (!AccessFlags.STATIC.isSet(accessFlags) || returnType != "V" || implementation == null) return false
        val parameters = parameterTypes.map(Any::toString)
        return parameters.size == 11 && parameters[0] == SIGNED_IN && parameters.subList(1, 6).all { it.startsWith("LX/") } &&
            parameters[6] == SEARCH_CONTEXT && parameters[7] == HASH_MAP && parameters.subList(8, 11) == listOf("Z", "Z", "Z")
    }

    /** The hook and its answer in front, then the method's own code as it was. */
    private fun assertHooked(what: String, code: List<Instruction>, stock: List<Instruction>, surface: Int, inPlace: Int) {
        assertEquals("$what: two instructions more", stock.size + 2, code.size)
        assertEquals("$what: a static call first", Opcode.INVOKE_STATIC, code[0].opcode)
        assertEquals("$what: to the hook", CAPTION_IN_PLACE, code[0].method().toString())
        val call = code[0] as FiveRegisterInstruction
        assertEquals("$what: with the surface and the boolean", listOf(surface, inPlace), listOf(call.registerC, call.registerD).take(call.registerCount))
        assertEquals("$what: its answer", Opcode.MOVE_RESULT, code[1].opcode)
        assertEquals("$what: into the boolean", inPlace, (code[1] as OneRegisterInstruction).registerA)
        for (at in stock.indices) assertEquals("$what: $at as it was", stock[at].text(), code[at + 2].text())
    }

    private fun Method.hasRuleShape(): Boolean {
        if (!AccessFlags.STATIC.isSet(accessFlags) || returnType != "V" || implementation == null) return false
        val parameters = parameterTypes.map(Any::toString)
        return parameters.size == 11 && parameters.subList(0, 4).all { it.startsWith("LX/") } &&
            parameters[4] == SEARCH_CONTEXT && parameters[5].startsWith("LX/") && parameters[6].startsWith("LX/") &&
            parameters[7] == HASH_MAP && parameters.subList(8, 11) == listOf("Z", "Z", "Z")
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.method(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.literal(): Int? =
        if (opcode == Opcode.CONST_16 || opcode == Opcode.CONST) (this as NarrowLiteralInstruction).narrowLiteral else null

    private fun Instruction.text(): String = buildString {
        append(opcode)
        if (this@text is ReferenceInstruction) append(' ').append(reference)
        if (this@text is OneRegisterInstruction) append(" v").append(registerA)
        if (this@text is NarrowLiteralInstruction) append(' ').append(narrowLiteral)
    }

    private companion object {
        const val TAP_TYPE = "Lfixture/CaptionTap;"
        const val SEARCH_CONTEXT = "Lcom/instagram/search/common/analytics/SearchContext;"
        const val HASH_MAP = "Ljava/util/HashMap;"
        const val STRING = "Ljava/lang/String;"
        const val SIGNED_IN = "Lcom/instagram/common/session/UserSession;"
        const val REEL_TYPE = "Lfixture/ReelCaptionTap;"
        const val EVENT = "LX/OpenCaption;"
        const val SCREEN_TYPE = "Lfixture/CaptionScreen;"
        const val OWN_TYPE = "Lfixture/OwnDelegate;"

        /** CaptionLength.REELS in the extension: the surfaces Open captions on the reel answers for. */
        val REELS = listOf("CLIPS_VIEWER", "CLIPS_REMIX_ATTRIBUTION_FEED")

        /** CaptionLength.FEEDS in the extension: the surfaces Open captions on the post answers for. */
        val FEEDS = listOf(
            "MAIN_FEED", "EXPLORE_FEED", "EXPLORE_VIDEO_FEED", "HASHTAG_PAGE", "LOCATION_PAGE", "SAVE_FEED",
            "SAVE_HOME", "SERP", "SINGLE_MEDIA_FEED", "LIKED_FEED", "MEDIA_CONTEXTUAL_FEED",
        )

        /**
         * The tap the way 460 has it, cut down: five locals and eleven parameters, the schema name, the
         * length limit, and a first branch on [branchOn], p8 unless a variant says otherwise, making
         * [event] where it opens the caption on the post when one is given.
         */
        fun tap(limit: Int = LONGEST_IN_PLACE, own: String = TAP_TYPE, branchOn: String = "v13", event: String? = null): ClassDef {
            val parameters = listOf(
                "Lfixture/Media;", "Lfixture/Surface;", "Lfixture/Delegate;", "Lfixture/Extras;", SEARCH_CONTEXT, own,
                "Lfixture/Caption;", HASH_MAP, "Z", "Z", "Z",
            )
            val method = MutableMethod(
                ImmutableMethod(
                    TAP_TYPE, "A0B", parameters.map { ImmutableMethodParameter(it, null, null) }, "V",
                    AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value, null, null,
                    ImmutableMethodImplementation(16, emptyList(), null, null),
                ),
            )
            method.addInstructions(
                0,
                """
                    const/4 v3, 0x0
                    const-string v1, "Required value was null."
                    if-eqz $branchOn, :sheet
                    const-string v2, "$CAPTION_TAP_SCHEMA"
                    const/16 v0, $limit
                    ${if (event == null) "" else "new-instance v4, $event"}
                    return-void
                    :sheet
                    return-void
                """.trimIndent(),
            )
            return ImmutableClassDef(
                TAP_TYPE, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, null,
                listOf(ImmutableMethod.of(method)),
            )
        }

        /**
         * The caption's screen the way 460 has it (04gB.A00 on 386614099), cut down: a field holding its own
         * delegate, and the events' method with twenty-one locals and eleven parameters, the schema name and
         * [seeMore], then one ask of the delegate.
         */
        fun screen(seeMore: String = CAPTION_SEE_MORE): ClassDef {
            val parameters = listOf(
                "Lfixture/Media;", "Lfixture/Surface;", "Lfixture/Delegate;", "Lfixture/Extras;", "Lfixture/Cursor;",
                SEARCH_CONTEXT, SCREEN_TYPE, "Ljava/lang/Integer;", HASH_MAP, "Z", "Z",
            )
            val method = MutableMethod(
                ImmutableMethod(
                    SCREEN_TYPE, "A00", parameters.map { ImmutableMethodParameter(it, null, null) }, "V",
                    AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value, null, null,
                    ImmutableMethodImplementation(32, emptyList(), null, null),
                ),
            )
            method.addInstructions(
                0,
                """
                    const/4 v5, 0x0
                    move-object/from16 v2, v21
                    move-object/from16 v21, v26
                    const-string v3, "$CAPTION_TAP_SCHEMA"
                    const-string v4, "$seeMore"
                    move-object/from16 v6, v23
                    invoke-interface { v6, v2, v5 }, Lfixture/Delegate;->FED(Lfixture/Media;Z)V
                    return-void
                """.trimIndent(),
            )
            val own = ImmutableField(SCREEN_TYPE, "A07", OWN_TYPE, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null)
            return ImmutableClassDef(
                SCREEN_TYPE, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null,
                listOf(own), listOf(ImmutableMethod.of(method)),
            )
        }

        /** The event that opens a caption on the post, as the app defines it: only that it's there matters. */
        fun event(): ClassDef = ImmutableClassDef(
            EVENT, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, null, null,
        )

        /** The screen's own delegate: only its interface matters. */
        fun ownDelegate(): ClassDef = ImmutableClassDef(
            OWN_TYPE, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", listOf("Lfixture/Delegate;"),
            null, null, null, null,
        )

        /**
         * The reel caption tap the way 460 has it (0Jf2.A04 on 386614099), cut down: two locals and eleven
         * parameters taking [delegate] fourth, a null check on the session, then the closing event when the
         * caption is open and [EVENT] when it isn't.
         */
        fun reelTap(delegate: String = "Lfixture/Delegate;"): ClassDef {
            val parameters = listOf(
                SIGNED_IN, "Lfixture/Media;", "Lfixture/Surface;", delegate, "Lfixture/Extras;", "Lfixture/Cursor;",
                SEARCH_CONTEXT, HASH_MAP, "Z", "Z", "Z",
            )
            val method = MutableMethod(
                ImmutableMethod(
                    REEL_TYPE, "A04", parameters.map { ImmutableMethodParameter(it, null, null) }, "V",
                    AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value, null, null,
                    ImmutableMethodImplementation(13, emptyList(), null, null),
                ),
            )
            method.addInstructions(
                0,
                """
                    invoke-static { v2 }, Lfixture/Checks;->A0X(Ljava/lang/Object;)V
                    if-eqz v10, :open
                    new-instance v1, LX/CloseCaption;
                    return-void
                    :open
                    new-instance v1, $EVENT
                    return-void
                """.trimIndent(),
            )
            return ImmutableClassDef(
                REEL_TYPE, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, null,
                listOf(ImmutableMethod.of(method)),
            )
        }
    }
}
