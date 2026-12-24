/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.origin

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.PatchLogCapture
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.reachingWrites
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import app.morphe.patches.instagram.misc.extension.NAMED_USER as POST_AUTHOR
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA_HELPERS as AUTHOR_LOOKUPS
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA as MEDIA

/**
 * Find the reel you came from, for a reel in the feed (#795): its author's profile opens from the
 * post's header, so the header tap hands the post's media to the extension right after reading it,
 * on every build, and nothing else of Instagram's changes.
 */
class FeedReelHeaderHookTest {
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(REEL_ORIGIN).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("not in the extension: $declared", FEED_OPENING.substringAfter("->") in declared)
    }

    /**
     * The header tap's read of its post's media is hooked, and a method that loads the same string
     * and reads a Media but looks no author up by it is left alone.
     */
    @Test
    fun theHeaderTapsReadIsHooked() {
        val context = PatchContexts.of(listOf(tap(), tap(type = OTHER, lookup = false), extension()))
        val before = tap().methods.single().code()

        val taps = context.findFeedHeaderTaps()
        assertEquals("one tap", listOf(TAP), taps.map { it.type })
        assertEquals("the read", READ, taps.single().read)
        assertEquals("its register", 0, taps.single().register)
        context.hookFeedHeaderTap(taps.single())

        assertHooked("stand-in", before, context.mutableClassDefBy(TAP).methods.single().code(), taps.single())
        assertTrue("the other method was written", context.mutableClassDefBy(OTHER).methods.single().code().none { it.referenceText() == FEED_OPENING })
    }

    /**
     * A merged tap that builds the post's media from a tree and looks the author up by MediaExtKt's
     * own Media of it (456.1's 0BRD.A08, 457's 08Zy.A0O) reads no media out of a tap's event, so it's
     * left alone, as it always was.
     */
    @Test
    fun aTapBuildingItsMediaIsLeftAlone() {
        val context = PatchContexts.of(listOf(tap(), tap(type = OTHER, built = true), extension()))

        assertEquals("one tap", listOf(TAP), context.findFeedHeaderTaps().map { it.type })
    }

    /**
     * A build the patch can't read fails at patch time, saying what it found, before anything is
     * written, and the patch goes on for reels opened from Reels with the log saying why.
     */
    @Test
    fun aTapThePatchCantReadFailsBeforeAnythingChanges() {
        val cases = listOf(
            listOf(tap(key = "source_media_username"), extension()) to "no method loading",
            listOf(tap(lookup = false), extension()) to "no method loading",
            listOf(tap(twice = true), extension()) to "2 times, not once",
            listOf(tap(jumpPast = true), extension()) to "jumps to just past",
            listOf(tap()) to "extension has no public static openingFromFeed",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(expected, PatchException::class.java) { context.findFeedHeaderTaps() }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            val warnings = PatchLogCapture.warnings { assertTrue("$expected: found some", context.findFeedHeaderTapsOrWarn().isEmpty()) }
            assertEquals("$expected: $warnings", 1, warnings.size)
            assertTrue(warnings.single(), warnings.single().endsWith("$REEL_ORIGIN_PATCH goes in for reels opened from Reels alone."))
            assertTrue("$expected: something was written", context.mutableClassDefBy(TAP).methods.single().code().none { it.referenceText() == FEED_OPENING })
        }
    }

    @Test
    fun eachDeclaredBuildHooksBothFeedsHeaderTaps() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                // The main feed's tap, which puts the profile on the feed's tab, and the other feeds', which open it in an activity.
                assertEquals("${bundle.name}: header taps", 2, builds(bundle, bundle.name))
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildHooksAHeaderTapToo() {
        for (base in Fixtures.otherBuilds()) assertTrue("${base.parentFile.name}: no header tap", builds(base, base.parentFile.name) >= 1)
    }

    /**
     * A tap on a feed post's name opens the profile through Instagram's labelled profile open, so each
     * one hands its Media parameter over first, the static one and one past a wide parameter included.
     */
    @Test
    fun theProfileOpensHandTheirMediaOverFirst() {
        val context = PatchContexts.of(listOf(opens(), extension()))
        val before = opens().methods.associate { it.name to it.code() }

        val found = context.findFeedProfileOpens()
        assertEquals("both opens", setOf("A06", "A04"), found.map { it.name }.toSet())
        assertEquals("the instance one's media", 1, found.single { it.name == "A06" }.media)
        assertEquals("the static one's media, past a long", 2, found.single { it.name == "A04" }.media)
        for (open in found) context.hookFeedProfileOpen(open)

        for (open in found) {
            val method = context.mutableClassDefBy(OPENS).methods.single { it.name == open.name }
            assertOpenHooked(open.name, before.getValue(open.name), method)
        }
    }

    /** A build whose profile open the patch can't read changes nothing there, and the log says why. */
    @Test
    fun aProfileOpenThePatchCantReadIsLeftAlone() {
        val cases = listOf(
            listOf(opens(label = "DefaultMediaHeaderViewBinderDelegateImpl.gotoHashtag"), extension()) to "no method loads",
            listOf(opens(twoMedia = true), extension()) to "takes 2 of",
            listOf(opens()) to "extension has no public static openingFromFeed",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(expected, PatchException::class.java) { context.findFeedProfileOpens() }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            val warnings = PatchLogCapture.warnings { assertTrue("$expected: found some", context.findFeedProfileOpensOrWarn().isEmpty()) }
            assertEquals("$expected: $warnings", 1, warnings.size)
            assertTrue(warnings.single(), warnings.single().endsWith("$REEL_ORIGIN_PATCH goes in without the feed's name taps."))
            assertTrue("$expected: something was written", context.mutableClassDefBy(OPENS).methods.all { m -> m.code().none { it.referenceText() == FEED_OPENING } })
        }
    }

    /**
     * 459's labelled profile opens take no Media (06cR.A07 a tree model, 06cR.A01 a part of the
     * post's tree on 386513489), so each of their callers hands the post's media over right before
     * the call: 06cR's taps from their Media parameter, 0Cdl.A0E from the Media field it keeps.
     */
    @Test
    fun aProfileOpenTakingNoMediaIsHookedWhereItsCalled() {
        val context = PatchContexts.of(handOffs() + extension())
        val before = handOffs().flatMap { it.methods }.associate { "${it.definingClass}->${it.name}" to it.code() }

        val found = context.findFeedProfileOpens()
        val byCaller = found.associateBy { "${it.type}->${it.name}" }
        assertEquals("both callers", setOf("$OPENS->FAU", "$ROW->A0E"), byCaller.keys)
        assertEquals("two opens", 2, found.size)
        val tapOpen = byCaller.getValue("$OPENS->FAU")
        val rowOpen = byCaller.getValue("$ROW->A0E")
        assertEquals("the tap's Media parameter, past its locals", 5, tapOpen.media)
        assertEquals("what the tap calls", "$OPENS->A07(${FEED_ITEM}Ljava/lang/String;IZ)V", tapOpen.before)
        assertEquals("the row's Media field, read into v0", 0, rowOpen.media)
        assertEquals("what the row calls", "$OPENS->A01(${FEED_ITEM}Ljava/lang/String;)V", rowOpen.before)
        for (open in found) context.hookFeedProfileOpen(open)

        for (open in found) {
            val method = context.mutableClassDefBy(open.type).methods.single { it.name == open.name }
            assertCallsHooked(open.name, before.getValue("${open.type}->${open.name}"), method, listOf(open))
        }
        val tap = context.mutableClassDefBy(OPENS).methods.single { it.name == "FAU" }.implementation!!.instructions.toList()
        val jump = tap.single { it.opcode == Opcode.IF_EQZ } as BuilderOffsetInstruction
        assertEquals("the tap's jump onto the call goes through the hook", tap.indexOfFirst { it.referenceText() == FEED_OPENING }, jump.target.location.index)
        assertTrue("a labelled open was written", context.mutableClassDefBy(OPENS).methods.filter { it.name.startsWith("A0") }.all { m -> m.code().none { it.referenceText() == FEED_OPENING } })
    }

    /**
     * 460's row (0ZDT.A0J on 386614099) puts a key in the media's register before the call, so the
     * media is handed over right after the row's read of it. A caller with no Media at all, 460's
     * sponsor tap (06bR.FHj), is passed over.
     */
    @Test
    fun aRowReusingItsMediasRegisterHandsItOverAsItReadsIt() {
        val classes = handOffs(rowReuses = true, sponsor = true)
        val context = PatchContexts.of(classes + extension())
        val before = classes.flatMap { it.methods }.single { it.definingClass == ROW }.code()

        val found = context.findFeedProfileOpens()
        assertEquals("the sponsor tap is passed over", setOf("$OPENS->FAU", "$ROW->A0E"), found.map { "${it.type}->${it.name}" }.toSet())
        val row = found.single { it.type == ROW }
        assertTrue("hooked at the read", row.atRead)
        assertEquals("the register it reads into", 0, row.media)
        assertTrue("the tap still holds its media at the call", !found.single { it.type == OPENS }.atRead)
        context.hookFeedProfileOpen(row)
        assertReadHooked("the row", before, context.mutableClassDefBy(ROW).methods.single(), row, MEDIA)
    }

    /** A labelled open taking no Media that nothing calls, or a caller holding no one Media there, changes nothing, and the log says why. */
    @Test
    fun aProfileOpenTakingNoMediaThePatchCantFollowIsLeftAlone() {
        val cases = listOf(
            handOffs(called = false) to "takes no $MEDIA, and nothing calls it",
            handOffs(tapReuses = true) to "$OPENS->FAU calls $OPENS->A07 holding no one $MEDIA",
            handOffs(rowReadsTwo = true) to "$ROW->A0E calls $OPENS->A01 holding no one $MEDIA",
            handOffs(rowReuses = true, rowSkipsRead = true) to "$ROW->A0E calls $OPENS->A01 holding no one $MEDIA",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes + extension())
            val failure = assertThrows(expected, PatchException::class.java) { context.findFeedProfileOpens() }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            val warnings = PatchLogCapture.warnings { assertTrue("$expected: found some", context.findFeedProfileOpensOrWarn().isEmpty()) }
            assertEquals("$expected: $warnings", 1, warnings.size)
            assertTrue(warnings.single(), warnings.single().endsWith("$REEL_ORIGIN_PATCH goes in without the feed's name taps."))
            val written = classes.map { it.type }.flatMap { context.mutableClassDefBy(it).methods }.filter { m -> m.code().any { it.referenceText() == FEED_OPENING } }
            assertTrue("$expected: something was written", written.isEmpty())
        }
    }

    /**
     * On each declared build every labelled profile open hands the post's media over: one taking the
     * post's Media first, and one taking none (all of 459's) right before each of its calls, from a
     * register holding the caller's Media parameter or a Media it read from a field, or right after
     * that read where the register is put to other use before the call. Only a caller with no Media
     * anywhere has no hook.
     */
    @Test
    fun eachDeclaredBuildHooksEveryProfileOpen() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                val media = FixtureDex.models(bundle).media
                val holders = FixtureDex.classesLoading(bundle, FEED_PROFILE_OPEN)
                val byType = holders.associateBy { it.type }
                val handOffs = holders.flatMap { it.methods }
                    .filter { m -> FixtureDex.loads(m, FEED_PROFILE_OPEN, byType) && m.parameterTypes.none { it.toString() == media } }
                    .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }.toSet()
                val callers = if (handOffs.isEmpty()) emptyList() else {
                    FixtureDex.methodsWhere(bundle, { dex -> dex.methodSection.any { it.toString() in handOffs } }) { m -> m.code().any { it.referenceText() in handOffs } }
                }
                val holding = callers.filter { m -> m.parameterTypes.any { it.toString() == media } || m.code().any { it.fieldRead() == media } }
                assertTrue("${bundle.name}: at most the sponsor's tap has no Media", callers.size - holding.size <= 1)
                val callerClasses = FixtureDex.classes(bundle, callers.map { it.definingClass }.toSet() - byType.keys).values
                val context = PatchContexts.of(FixtureDex.withStringPools(bundle, holders + callerClasses) + ExtensionDex.classDef(REEL_ORIGIN))
                val found = context.findFeedProfileOpens()
                assertTrue("${bundle.name}: profile opens $found", found.size >= 2)
                assertEquals("${bundle.name}: calls of a labelled open taking no Media", holding.sumOf { m -> m.code().count { it.referenceText() in handOffs } }, found.count { it.before != null })
                for (open in found.filter { it.before == null }) {
                    val method = context.mutableClassDefBy(open.type).methods.single { it.name == open.name && it.parameterTypes.map(Any::toString) == open.parameters }
                    val before = method.code()
                    context.hookFeedProfileOpen(open)
                    assertOpenHooked("${bundle.name}: ${open.type}->${open.name}", before, method, media)
                }
                for ((key, group) in found.filter { it.before != null }.groupBy { Triple(it.type, it.name, it.parameters) }) {
                    val label = "${bundle.name}: ${key.first}->${key.second}"
                    val method = context.mutableClassDefBy(key.first).methods.single { it.name == key.second && it.parameterTypes.map(Any::toString) == key.third }
                    val before = method.code()
                    if (group.any { it.atRead }) {
                        val open = group.single()
                        context.hookFeedProfileOpen(open)
                        assertReadHooked(label, before, method, open, media)
                        continue
                    }
                    for (open in group) assertHoldsMedia(label, method, before, open, media)
                    for (open in group) context.hookFeedProfileOpen(open)
                    assertCallsHooked(label, before, method, group)
                }
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    /** The hook sits right after the method's one read of a Media field, ahead of the call, and hands over the register it read into. */
    private fun assertReadHooked(label: String, before: List<Instruction>, method: Method, open: FeedProfileOpen, media: String) {
        val read = before.indices.single { before[it].fieldRead() == media }
        assertTrue("$label: read ahead of the call", read < before.indexOfFirst { it.referenceText() == open.before })
        val after = method.code()
        val call = after[read + 1]
        assertEquals("$label: the hook right after the read", FEED_OPENING, call.referenceText())
        assertEquals("$label: what it's handed", (before[read] as TwoRegisterInstruction).registerA, (call as RegisterRangeInstruction).startRegister)
        assertEquals("$label: one register", 1, call.registerCount)
        assertEquals("$label: called once", 1, after.count { it.referenceText() == FEED_OPENING })
        assertEquals("$label: Instagram's own code is kept", before.filter { it.opcode != Opcode.NOP }.map { it.kind() },
            after.filterIndexed { index, it -> index != read + 1 && it.opcode != Opcode.NOP }.map { it.kind() })
    }

    /** The class of the object field this reads, or null. */
    private fun Instruction.fieldRead(): String? =
        if (opcode == Opcode.IGET_OBJECT) ((this as ReferenceInstruction).reference as FieldReference).type else null

    /** Where [open] calls its labelled open, its register holds [media]: the method's own Media parameter, or a read of a Media field on every way there. */
    private fun assertHoldsMedia(label: String, method: Method, code: List<Instruction>, open: FeedProfileOpen, media: String) {
        val at = code.indices.filter { code[it].referenceText() == open.before }[open.nth]
        val writes = reachingWrites(method, code, open.media, at)
        if (writes.isEmpty()) {
            val parameter = method.parameterTypes.indices.filter { method.parameterTypes[it].toString() == media }
            assertEquals("$label: v${open.media} is its Media parameter", listOf(open.media), parameter.map { method.parameterRegisterNumber(it) })
        } else {
            for (write in writes) {
                assertEquals("$label: v${open.media} at $write is read from a field", Opcode.IGET_OBJECT, code[write].opcode)
                assertEquals("$label: v${open.media} at $write holds a Media", media, ((code[write] as ReferenceInstruction).reference as FieldReference).type)
            }
        }
    }

    /**
     * Each of [opens]' calls of its labelled open has the hook right before it, handing over only the
     * register holding the post's media, and Instagram's own code is kept around them.
     */
    private fun assertCallsHooked(label: String, before: List<Instruction>, method: Method, opens: List<FeedProfileOpen>) {
        val after = method.code()
        val hooks = after.indices.filter { after[it].referenceText() == FEED_OPENING }
        assertEquals("$label: one hook a call", opens.size, hooks.size)
        for (open in opens) {
            val at = after.indices.filter { after[it].referenceText() == open.before }[open.nth]
            val call = after[at - 1]
            assertEquals("$label: the hook right before call ${open.nth}", FEED_OPENING, call.referenceText())
            assertEquals("$label: the call", Opcode.INVOKE_STATIC_RANGE, call.opcode)
            assertEquals("$label: what it's handed", open.media, (call as RegisterRangeInstruction).startRegister)
            assertEquals("$label: one register", 1, call.registerCount)
        }
        assertEquals("$label: Instagram's own code is kept", before.filter { it.opcode != Opcode.NOP }.map { it.kind() },
            after.filterIndexed { index, it -> index !in hooks && it.opcode != Opcode.NOP }.map { it.kind() })
    }

    /**
     * Stand-ins for 459's labelled profile opens taking no Media: a tap of [OPENS] calling the instance
     * one with its Media parameter in hand, past a jump onto the call, and a feed row calling the
     * static one with a Media it read from its field. [called] false drops both callers, [tapReuses]
     * has the tap write over its Media parameter first, and [rowReadsTwo] has the row read two Media.
     * [rowReuses] has the row put a key in its Media's register before the call, [rowSkipsRead] go
     * around its read of the Media on one way there, and [sponsor] adds a tap with no Media.
     */
    private fun handOffs(
        called: Boolean = true,
        tapReuses: Boolean = false,
        rowReadsTwo: Boolean = false,
        rowReuses: Boolean = false,
        rowSkipsRead: Boolean = false,
        sponsor: Boolean = false,
    ): List<ClassDef> {
        fun method(type: String, name: String, parameters: List<String>, static: Boolean, registers: Int, body: String): ImmutableMethod {
            val flags = (if (static) AccessFlags.STATIC.value else AccessFlags.FINAL.value) or AccessFlags.PUBLIC.value
            val method = MutableMethod(
                ImmutableMethod(
                    type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, "V", flags, null, null,
                    ImmutableMethodImplementation(registers, emptyList(), null, null),
                ),
            )
            method.addInstructionsWithLabels(0, body)
            return ImmutableMethod.of(method)
        }
        val labelled = "const-string v0, \"$FEED_PROFILE_OPEN\"\nreturn-void"
        val tap = listOf(
            "const/4 v0, 0x0",
            "const/4 v1, 0x1",
            if (tapReuses) "const/4 p1, 0x0" else "move-object v2, p1",
            "if-eqz v1, :call",
            "const/4 v3, 0x0",
            ":call",
            "invoke-virtual { p0, p2, v0, p3, v1 }, $OPENS->A07(${FEED_ITEM}Ljava/lang/String;IZ)V",
            "return-void",
        ).joinToString("\n")
        val row = listOfNotNull(
            if (rowSkipsRead) "if-eqz p0, :skipped" else null,
            "iget-object v0, p0, $ROW->A00:$MEDIA",
            if (rowSkipsRead) "nop" else null,
            if (rowSkipsRead) ":skipped" else null,
            if (rowReuses) "const v0, 0x36ebcb" else null,
            if (rowReadsTwo) "iget-object v3, p0, $ROW->A01:$MEDIA" else null,
            "iget-object v1, p0, $ROW->item:$FEED_ITEM",
            "const-string v2, \"feed_timeline\"",
            "invoke-static { v1, v2 }, $OPENS->A01(${FEED_ITEM}Ljava/lang/String;)V",
            "return-void",
        ).joinToString("\n")
        val opens = listOfNotNull(
            method(OPENS, "A07", listOf(FEED_ITEM, "Ljava/lang/String;", "I", "Z"), static = false, registers = 6, body = labelled),
            method(OPENS, "A01", listOf(FEED_ITEM, "Ljava/lang/String;"), static = true, registers = 3, body = labelled),
            if (called) method(OPENS, "FAU", listOf(MEDIA, FEED_ITEM, "I"), static = false, registers = 8, body = tap) else null,
            if (sponsor) method(
                OPENS, "FHj", listOf(FEED_ITEM, "I"), static = false, registers = 5,
                body = "const/4 v0, 0x0\nconst/4 v1, 0x1\ninvoke-virtual { p0, p1, v0, p2, v1 }, $OPENS->A07(${FEED_ITEM}Ljava/lang/String;IZ)V\nreturn-void",
            ) else null,
        )
        val flags = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
        return listOfNotNull(
            ImmutableClassDef(OPENS, flags, "Ljava/lang/Object;", null, null, null, null, opens),
            if (called) ImmutableClassDef(ROW, flags, "Ljava/lang/Object;", null, null, null, null, listOf(method(ROW, "A0E", emptyList(), static = false, registers = 5, body = row))) else null,
        )
    }

    /**
     * The call comes first, hands over only the Media parameter's register, and Instagram's own code follows it unchanged.
     * [mediaType] is the post's class: the stand-ins' Media, or the build's own (LX/05uN; on 458).
     */
    private fun assertOpenHooked(label: String, before: List<Instruction>, method: Method, mediaType: String = MEDIA) {
        val after = method.code()
        val call = after.first()
        assertEquals("$label: the call", Opcode.INVOKE_STATIC_RANGE, call.opcode)
        assertEquals("$label: the hook", FEED_OPENING, call.referenceText())
        val types = method.parameterTypes.map(Any::toString)
        val media = types.indexOf(mediaType)
        assertTrue("$label: takes $mediaType", media >= 0)
        val first = method.implementation!!.registerCount - (if (AccessFlags.STATIC.isSet(method.accessFlags)) 0 else 1) -
            types.sumOf { if (it == "J" || it == "D") 2 else 1 }
        val expected = first + (if (AccessFlags.STATIC.isSet(method.accessFlags)) 0 else 1) + types.take(media).sumOf { if (it == "J" || it == "D") 2 else 1 }
        assertEquals("$label: what it's handed", expected, (call as RegisterRangeInstruction).startRegister)
        assertEquals("$label: one register", 1, call.registerCount)
        assertEquals("$label: called once", 1, after.count { it.referenceText() == FEED_OPENING })
        assertEquals("$label: Instagram's own code is kept", before.filter { it.opcode != Opcode.NOP }.map { it.kind() },
            after.drop(1).filter { it.opcode != Opcode.NOP }.map { it.kind() })
    }

    /**
     * Stand-ins for Instagram's labelled profile opens: an instance one taking the post's Media first,
     * and a static one taking a long before it.
     */
    private fun opens(label: String = FEED_PROFILE_OPEN, twoMedia: Boolean = false): ClassDef {
        fun open(name: String, parameters: List<String>, static: Boolean): ImmutableMethod {
            val flags = (if (static) AccessFlags.STATIC.value else AccessFlags.FINAL.value) or AccessFlags.PRIVATE.value
            val method = MutableMethod(
                ImmutableMethod(
                    OPENS, name, parameters.map { ImmutableMethodParameter(it, null, null) }, "V", flags, null, null,
                    ImmutableMethodImplementation(9, emptyList(), null, null),
                ),
            )
            method.addInstructionsWithLabels(0, "const-string v0, \"$label\"\nconst/4 v1, 0x0\nreturn-void")
            return ImmutableMethod.of(method)
        }
        val instance = listOf(MEDIA, "Lfixture/FeedItem;", "Ljava/lang/String;", "I", "Z")
        val static = if (twoMedia) listOf(MEDIA, MEDIA) else listOf("J", MEDIA, "Lfixture/FeedItem;")
        val methods = listOf(open("A06", instance, static = false), open("A04", static, static = true))
        return ImmutableClassDef(OPENS, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, null, methods)
    }

    /** On a real build each tap reads the post's media once, beside the event's User, and only those reads are hooked, once each. */
    private fun builds(bundle: File, label: String): Int {
        val MEDIA = FixtureDex.models(bundle).media
        val holders = FixtureDex.classesLoading(bundle, FEED_HEADER)
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, holders) + ExtensionDex.classDef(REEL_ORIGIN))
        val taps = context.findFeedHeaderTaps()
        for (tap in taps) {
            val method = context.mutableClassDefBy(tap.type).methods.single { it.name == tap.name && it.parameterTypes.map(Any::toString) == tap.parameters }
            val before = method.code()
            val field = (before[tap.read] as ReferenceInstruction).reference as FieldReference
            assertEquals("$label: ${tap.type} reads the post's media", MEDIA, field.type)
            context.hookFeedHeaderTap(tap)
            assertHooked(label, before, method.code(), tap)
        }
        assertEquals(
            "$label: methods hooked", taps.size,
            holders.map { it.type }.distinct().sumOf { type -> context.mutableClassDefBy(type).methods.count { m -> m.code().any { it.referenceText() == FEED_OPENING } } },
        )
        return taps.size
    }

    /** The call sits right after the read, hands over only the register the read wrote, and Instagram's own code is kept. */
    private fun assertHooked(label: String, before: List<Instruction>, after: List<Instruction>, tap: FeedHeaderTap) {
        assertEquals("$label: the read", before[tap.read].opcode, after[tap.read].opcode)
        val call = after[tap.read + 1]
        assertEquals("$label: the call", Opcode.INVOKE_STATIC_RANGE, call.opcode)
        assertEquals("$label: the hook", FEED_OPENING, call.referenceText())
        assertEquals("$label: what it's handed", tap.register, (call as RegisterRangeInstruction).startRegister)
        assertEquals("$label: one register", 1, call.registerCount)
        assertEquals("$label: called once", 1, after.count { it.referenceText() == FEED_OPENING })
        val kept = (after.take(tap.read + 1) + after.drop(tap.read + 2)).filter { it.opcode != Opcode.NOP }.map { it.kind() }
        assertEquals("$label: Instagram's own code is kept", before.filter { it.opcode != Opcode.NOP }.map { it.kind() }, kept)
    }

    /**
     * A stand-in for a feed post's header tap: it reads the post's media out of the tap's event, hands
     * it to MediaExtKt's look-up of the author, reads the event's User, and names the entry point.
     * [built] builds the media from the event instead and looks the author up by MediaExtKt's own
     * Media of it, as the merged main feed tap does.
     */
    private fun tap(
        type: String = TAP,
        key: String = FEED_HEADER,
        lookup: Boolean = true,
        twice: Boolean = false,
        jumpPast: Boolean = false,
        built: Boolean = false,
    ): ClassDef {
        val read = if (built) "invoke-static { p1 }, $EVENT->tree(Ljava/lang/Object;)$MEDIA\nmove-result-object v0" else "iget-object v0, p1, $EVENT->media:$MEDIA"
        val shown = if (built) "invoke-static { v1, v0 }, $AUTHOR_LOOKUPS->A0G($SESSION$MEDIA)$MEDIA\nmove-result-object v4\n" else ""
        val asked = if (built) "v4" else "v0"
        val look = if (lookup) "${shown}invoke-static { v1, $asked }, $LOOKUP" else "invoke-static { v1, v0 }, $AUTHOR_LOOKUPS->A0H($SESSION$MEDIA)$MEDIA"
        val body = listOfNotNull(
            "check-cast p1, $EVENT",
            if (jumpPast) "if-eqz p1, :past" else "nop",
            read,
            if (jumpPast) ":past" else null,
            "iget-object v1, p0, $type->session:$SESSION",
            look,
            "move-result-object v2",
            if (twice) read else null,
            if (twice) look else null,
            if (twice) "move-result-object v2" else null,
            "iget-object v3, p1, $EVENT->author:$POST_AUTHOR",
            "const-string v4, \"$key\"",
            "return-void",
        ).joinToString("\n")
        val method = MutableMethod(
            ImmutableMethod(
                type, "Fhr", listOf(ImmutableMethodParameter("Ljava/lang/Object;", null, null)), "V",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, ImmutableMethodImplementation(7, emptyList(), null, null),
            ),
        )
        method.addInstructionsWithLabels(0, body)
        return ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, null, listOf(ImmutableMethod.of(method)))
    }

    /** The extension's ReelOrigin as far as the patch reads it: openingFromFeed. */
    private fun extension(): ClassDef {
        val method = MutableMethod(
            ImmutableMethod(
                REEL_ORIGIN, "openingFromFeed", listOf(ImmutableMethodParameter("Ljava/lang/Object;", null, null)), "V",
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, ImmutableMethodImplementation(1, emptyList(), null, null),
            ),
        )
        method.addInstructionsWithLabels(0, "return-void")
        return ImmutableClassDef(REEL_ORIGIN, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, null, listOf(ImmutableMethod.of(method)))
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    private fun Instruction.referenceText(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.toString()

    /** An instruction's kind, a widened goto read as the goto it was. */
    private fun Instruction.kind(): Opcode = when (opcode) {
        Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
        else -> opcode
    }

    private companion object {
        const val TAP = "Lfixture/HeaderTap;"
        const val OTHER = "Lfixture/OtherTap;"
        const val OPENS = "Lfixture/MediaHeaderDelegate;"
        const val ROW = "Lfixture/FeedRow;"
        const val FEED_ITEM = "Lfixture/FeedItem;"
        const val EVENT = "Lfixture/HeaderEvent;"
        const val SESSION = "Lcom/instagram/common/session/UserSession;"
        const val LOOKUP = "$AUTHOR_LOOKUPS->A0h($SESSION$MEDIA)$POST_AUTHOR"

        /** Where the stand-in reads the post's media: check-cast, nop, then the read. */
        const val READ = 2
    }
}
