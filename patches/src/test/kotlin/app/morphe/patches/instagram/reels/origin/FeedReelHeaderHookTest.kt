/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.origin

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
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

        val taps = findFeedHeaderTaps()
        assertEquals("one tap", listOf(TAP), taps.map { it.type })
        assertEquals("the read", READ, taps.single().read)
        assertEquals("its register", 0, taps.single().register)
        hookFeedHeaderTap(taps.single())

        assertHooked("stand-in", before, context.mutableClassDefBy(TAP).methods.single().code(), taps.single())
        assertTrue("the other method was written", context.mutableClassDefBy(OTHER).methods.single().code().none { it.referenceText() == FEED_OPENING })
    }

    /**
     * A merged tap that builds the post's media from a tree and looks the author up by MediaExtKt's
     * own Media of it reads no media out of a tap's event, so it's left alone.
     */
    @Test
    fun aTapBuildingItsMediaIsLeftAlone() {
        val context = PatchContexts.of(listOf(tap(), tap(type = OTHER, built = true), extension()))

        assertEquals("one tap", listOf(TAP), findFeedHeaderTaps().map { it.type })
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
            val failure = assertThrows(expected, PatchException::class.java) { findFeedHeaderTaps() }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            val warnings = PatchLogCapture.notes { assertTrue("$expected: found some", findFeedHeaderTapsOrWarn().isEmpty()) }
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
     * 460's labelled profile opens take no Media (06bR.A07 a tree model, the static 06bR.A02 a part of
     * the post's tree on 386614099), so each of their callers hands the post's media over right before
     * the call: 06bR's taps from their Media parameter, 0ZDT.A0J from the Media field it keeps.
     */
    @Test
    fun aProfileOpenIsHookedWhereItsCalled() {
        val context = PatchContexts.of(handOffs() + extension())
        val before = handOffs().flatMap { it.methods }.associate { "${it.definingClass}->${it.name}" to it.code() }

        val found = findFeedProfileOpens()
        val byCaller = found.associateBy { "${it.type}->${it.name}" }
        assertEquals("both callers", setOf("$OPENS->FHU", "$ROW->A0J"), byCaller.keys)
        assertEquals("two opens", 2, found.size)
        val tapOpen = byCaller.getValue("$OPENS->FHU")
        val rowOpen = byCaller.getValue("$ROW->A0J")
        assertEquals("the tap's Media parameter, past its locals", 5, tapOpen.media)
        assertEquals("what the tap calls", "$OPENS->A07(${FEED_ITEM}Ljava/lang/String;IZ)V", tapOpen.before)
        assertEquals("the row's Media field, read into v0", 0, rowOpen.media)
        assertEquals("what the row calls", "$OPENS->A02(${FEED_ITEM}Ljava/lang/String;)V", rowOpen.before)
        for (open in found) hookFeedProfileOpen(open)

        for (open in found) {
            val method = context.mutableClassDefBy(open.type).methods.single { it.name == open.name }
            assertCallsHooked(open.name, before.getValue("${open.type}->${open.name}"), method, listOf(open))
        }
        val tap = context.mutableClassDefBy(OPENS).methods.single { it.name == "FHU" }.implementation!!.instructions.toList()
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

        val found = findFeedProfileOpens()
        assertEquals("the sponsor tap is passed over", setOf("$OPENS->FHU", "$ROW->A0J"), found.map { "${it.type}->${it.name}" }.toSet())
        val row = found.single { it.type == ROW }
        assertTrue("hooked at the read", row.atRead)
        assertEquals("the register it reads into", 0, row.media)
        assertTrue("the tap still holds its media at the call", !found.single { it.type == OPENS }.atRead)
        hookFeedProfileOpen(row)
        assertReadHooked("the row", before, context.mutableClassDefBy(ROW).methods.single(), row, MEDIA)
    }

    /**
     * No labelled open, no openingFromFeed in the extension, a labelled open nothing calls, or a caller
     * holding no one Media there changes nothing, and the log says why.
     */
    @Test
    fun aProfileOpenThePatchCantFollowIsLeftAlone() {
        val cases = listOf(
            handOffs(label = "DefaultMediaHeaderViewBinderDelegateImpl.gotoHashtag") + extension() to "no method loads",
            handOffs() to "extension has no public static openingFromFeed",
            handOffs(called = false) + extension() to "takes no $MEDIA, and nothing calls it",
            handOffs(tapReuses = true) + extension() to "$OPENS->FHU calls $OPENS->A07 holding no one $MEDIA",
            handOffs(rowReadsTwo = true) + extension() to "$ROW->A0J calls $OPENS->A02 holding no one $MEDIA",
            handOffs(rowReuses = true, rowSkipsRead = true) + extension() to "$ROW->A0J calls $OPENS->A02 holding no one $MEDIA",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(expected, PatchException::class.java) { findFeedProfileOpens() }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            val warnings = PatchLogCapture.notes { assertTrue("$expected: found some", findFeedProfileOpensOrWarn().isEmpty()) }
            assertEquals("$expected: $warnings", 1, warnings.size)
            assertTrue(warnings.single(), warnings.single().endsWith("$REEL_ORIGIN_PATCH goes in without the feed's name taps."))
            val written = classes.map { it.type }.flatMap { context.mutableClassDefBy(it).methods }.filter { m -> m.code().any { it.referenceText() == FEED_OPENING } }
            assertTrue("$expected: something was written", written.isEmpty())
        }
    }

    /**
     * On each declared build every labelled profile open takes no Media and hands the post's media
     * over right before each of its calls, from a register holding the caller's Media parameter or a
     * Media it read from a field, or right after that read where the register is put to other use
     * before the call. Only a caller with no Media anywhere has no hook.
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
                val labelled = holders.flatMap { it.methods }.filter { m -> FixtureDex.loads(m, FEED_PROFILE_OPEN, byType) }
                assertTrue("${bundle.name}: a labelled open takes the post's Media", labelled.all { m -> m.parameterTypes.none { it.toString() == media } })
                val handOffs = labelled.map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }.toSet()
                val callers = if (handOffs.isEmpty()) emptyList() else {
                    FixtureDex.methodsWhere(bundle, { dex -> dex.methodSection.any { it.toString() in handOffs } }) { m -> m.code().any { it.referenceText() in handOffs } }
                }
                val holding = callers.filter { m -> m.parameterTypes.any { it.toString() == media } || m.code().any { it.fieldRead() == media } }
                assertTrue("${bundle.name}: at most the sponsor's tap has no Media", callers.size - holding.size <= 1)
                val callerClasses = FixtureDex.classes(bundle, callers.map { it.definingClass }.toSet() - byType.keys).values
                val context = PatchContexts.of(FixtureDex.withStringPools(bundle, holders + callerClasses) + ExtensionDex.classDef(REEL_ORIGIN))
                val found = findFeedProfileOpens()
                assertTrue("${bundle.name}: profile opens $found", found.size >= 2)
                assertEquals("${bundle.name}: calls of a labelled open", holding.sumOf { m -> m.code().count { it.referenceText() in handOffs } }, found.size)
                for ((key, group) in found.groupBy { Triple(it.type, it.name, it.parameters) }) {
                    val label = "${bundle.name}: ${key.first}->${key.second}"
                    val method = context.mutableClassDefBy(key.first).methods.single { it.name == key.second && it.parameterTypes.map(Any::toString) == key.third }
                    val before = method.code()
                    if (group.any { it.atRead }) {
                        val open = group.single()
                        hookFeedProfileOpen(open)
                        assertReadHooked(label, before, method, open, media)
                        continue
                    }
                    for (open in group) assertHoldsMedia(label, method, before, open, media)
                    for (open in group) hookFeedProfileOpen(open)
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
     * Stand-ins for 460's labelled profile opens, which take no Media: a tap of [OPENS] calling the
     * instance one with its Media parameter in hand, past a jump onto the call, and a feed row calling
     * the static one with a Media it read from its field. [label] is what both open with, [called]
     * false drops both callers, [tapReuses] has the tap write over its Media parameter first, and
     * [rowReadsTwo] has the row read two Media. [rowReuses] has the row put a key in its Media's
     * register before the call, [rowSkipsRead] go around its read of the Media on one way there, and
     * [sponsor] adds a tap with no Media.
     */
    private fun handOffs(
        label: String = FEED_PROFILE_OPEN,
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
            method.addInstructions(0, body)
            return ImmutableMethod.of(method)
        }
        val labelled = "const-string v0, \"$label\"\nreturn-void"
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
            "invoke-static { v1, v2 }, $OPENS->A02(${FEED_ITEM}Ljava/lang/String;)V",
            "return-void",
        ).joinToString("\n")
        val opens = listOfNotNull(
            method(OPENS, "A07", listOf(FEED_ITEM, "Ljava/lang/String;", "I", "Z"), static = false, registers = 6, body = labelled),
            method(OPENS, "A02", listOf(FEED_ITEM, "Ljava/lang/String;"), static = true, registers = 3, body = labelled),
            if (called) method(OPENS, "FHU", listOf(MEDIA, FEED_ITEM, "I"), static = false, registers = 8, body = tap) else null,
            if (sponsor) method(
                OPENS, "FHj", listOf(FEED_ITEM, "I"), static = false, registers = 5,
                body = "const/4 v0, 0x0\nconst/4 v1, 0x1\ninvoke-virtual { p0, p1, v0, p2, v1 }, $OPENS->A07(${FEED_ITEM}Ljava/lang/String;IZ)V\nreturn-void",
            ) else null,
        )
        val flags = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
        return listOfNotNull(
            ImmutableClassDef(OPENS, flags, "Ljava/lang/Object;", null, null, null, null, opens),
            if (called) ImmutableClassDef(ROW, flags, "Ljava/lang/Object;", null, null, null, null, listOf(method(ROW, "A0J", emptyList(), static = false, registers = 5, body = row))) else null,
        )
    }

    /** On a real build each tap reads the post's media once, beside the event's User, and only those reads are hooked, once each. */
    private fun builds(bundle: File, label: String): Int {
        val MEDIA = FixtureDex.models(bundle).media
        val holders = FixtureDex.classesLoading(bundle, FEED_HEADER)
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, holders) + ExtensionDex.classDef(REEL_ORIGIN))
        val taps = findFeedHeaderTaps()
        for (tap in taps) {
            val method = context.mutableClassDefBy(tap.type).methods.single { it.name == tap.name && it.parameterTypes.map(Any::toString) == tap.parameters }
            val before = method.code()
            val field = (before[tap.read] as ReferenceInstruction).reference as FieldReference
            assertEquals("$label: ${tap.type} reads the post's media", MEDIA, field.type)
            hookFeedHeaderTap(tap)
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
        method.addInstructions(0, body)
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
        method.addInstructions(0, "return-void")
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
