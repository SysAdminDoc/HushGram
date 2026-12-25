/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.captions

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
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
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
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
 * of the method stays as it was, and a build without it gets Expand captions without the switch.
 */
class CaptionInPlaceHookTest {
    /** The hook is in the CaptionInPlace the bundle ships, public and static, and the status is there to rewrite. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(CAPTION_IN_PLACE.substringBefore("->")).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$CAPTION_IN_PLACE is not in the extension: $declared", CAPTION_IN_PLACE.substringAfter("->") in declared)
        val status = ExtensionDex.classDef(SETTINGS_STATUS).methods.single { it.name == CAPTION_IN_PLACE_STATUS }
        assertEquals("Z", status.returnType)
        assertTrue(status.parameterTypes.isEmpty())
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
        val site = PatchContexts.of(listOf(tap())).findCaptionInPlace()
        assertEquals(TAP_TYPE, site.type)
        assertEquals("A0B", site.name)
        assertEquals("p1 of five locals", 6, site.surface)
        assertEquals("p8 of five locals", 13, site.inPlace)
    }

    @Test
    fun theStandInIsHookedAtItsStart() {
        val context = PatchContexts.of(listOf(tap()))
        val stock = context.classDefBy(TAP_TYPE).methods.single { it.name == "A0B" }.code()
        context.writeCaptionInPlace(context.findCaptionInPlace())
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
        assertNull(PatchContexts.of(listOf(tap(limit = 0x899))).findCaptionInPlaceOrWarn())
    }

    private fun refused(why: String, classDef: ClassDef) {
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(listOf(classDef)).findCaptionInPlace() }
        assertTrue(failure.message!!, failure.message!!.contains(why))
    }

    private fun check(bundle: File) {
        val label = bundle.name
        // What scripts/injected-mutation-contracts.txt picks the hooked method by: a static void method of
        // the rules' shape holding itas-android and the length limit, alone in the whole build.
        val shaped = FixtureDex.methodsWhere(bundle, { true }) { method -> method.hasRuleShape() }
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
        val site = context.findCaptionInPlace()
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
        context.writeCaptionInPlace(site)
        val patched = context.mutableClassDefBy(type).methods.single { it.name == site.name && isCaptionTap(type, it) }.code()
        assertHooked(label, patched, stock, site.surface, site.inPlace)
        val asking = context.mutableClassDefBy(type).methods.filter { method -> method.code().any { it.method()?.toString() == CAPTION_IN_PLACE } }
        assertEquals("$label: only the tap asks", listOf(site.name), asking.map { it.name })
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

        /** CaptionLength.FEEDS in the extension: the surfaces Open captions on the post answers for. */
        val FEEDS = listOf(
            "MAIN_FEED", "EXPLORE_FEED", "EXPLORE_VIDEO_FEED", "HASHTAG_PAGE", "LOCATION_PAGE", "SAVE_FEED",
            "SAVE_HOME", "SERP", "SINGLE_MEDIA_FEED", "LIKED_FEED", "MEDIA_CONTEXTUAL_FEED",
        )

        /**
         * The tap the way 460 has it, cut down: five locals and eleven parameters, the schema name, the
         * length limit, and a first branch on [branchOn], p8 unless a variant says otherwise.
         */
        fun tap(limit: Int = LONGEST_IN_PLACE, own: String = TAP_TYPE, branchOn: String = "v13"): ClassDef {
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
            method.addInstructionsWithLabels(
                0,
                """
                    const/4 v3, 0x0
                    const-string v1, "Required value was null."
                    if-eqz $branchOn, :sheet
                    const-string v2, "$CAPTION_TAP_SCHEMA"
                    const/16 v0, $limit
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
    }
}
