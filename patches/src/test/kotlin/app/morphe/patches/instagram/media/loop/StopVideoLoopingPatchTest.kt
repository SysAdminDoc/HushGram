/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.media.loop

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.media.background.RESUME
import app.morphe.patches.instagram.media.resume.PLAYBACK_COMPLETED
import app.morphe.patches.instagram.media.resume.PRODUCT_TYPE_LABEL
import app.morphe.patches.instagram.media.resume.SOURCE_DUMP
import app.morphe.patches.instagram.media.resume.SOURCE_TYPE
import app.morphe.patches.instagram.media.resume.VIDEO_ID
import app.morphe.patches.instagram.media.taptoplay.CLIPS_VIEWER_CONFIG
import app.morphe.patches.instagram.media.taptoplay.PLAY_INTERNAL
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StopVideoLoopingPatchTest {
    private val player = "Lfixture/VideoPlayer;"
    private val groot = "Lfixture/GrootPlayer;"
    private val core = "Lfixture/HeavisideManager;"
    private val logger = "Lfixture/VideoLogger;"
    private val reelsLogger = "Lfixture/ClipsVideoLogger;"
    private val string = "Ljava/lang/String;"
    private val objectType = "Ljava/lang/Object;"
    private val session = "Lcom/instagram/common/session/UserSession;"
    private val setLooping = "$groot->A0d(Z)V"
    private val holder = "Lfixture/VideoSettings;"
    private val source = "Lfixture/VideoSource;"
    private val dump = "Lfixture/VideoSourceDump;"
    private val playback = "Lfixture/GrootPlayback;"
    private val view = "Landroid/view/View;"

    /**
     * playInternal and the player's setter each hand the engine's setLooping the loop flag through
     * the hook first, with the player, and the engine reads the hook's answer from the flag's own
     * register. A branch onto the call passes through the hook. The engine's other (boolean) method,
     * which never reaches the core, is left alone.
     */
    @Test
    fun eachLoopFlagGoesThroughTheHook() {
        val context = PatchContexts.of(classes())
        assertNull(context.stopVideoLooping())

        val internal = context.method(player, "A0I").code()
        val hook = internal.indexOfFirst { it.referenceText() == LOOP }
        assertEquals("playInternal hooks once", 1, internal.count { it.referenceText() == LOOP })
        assertEquals("with the player and the flag", listOf(2, 1), internal[hook].registers())
        assertEquals("the answer goes back in the flag", 1, (internal[hook + 1] as OneRegisterInstruction).registerA)
        assertEquals(setLooping, internal[hook + 2].referenceText())
        assertEquals("the engine reads the answer", listOf(0, 1), internal[hook + 2].registers())
        val branch = internal.indexOfFirst { it.opcode == Opcode.IF_NEZ }
        assertEquals("the branch onto the call runs the hook", hook, internal.target(branch))

        val setter = context.method(player, "A0i").code()
        val setterHook = setter.indexOfFirst { it.referenceText() == LOOP }
        assertEquals("with this and the flag", listOf(1, 2), setter[setterHook].registers())
        assertEquals(setLooping, setter[setterHook + 2].referenceText())
        assertEquals("the setter keeps Instagram's flag for itself", Opcode.IPUT_BOOLEAN, setter.first().opcode)

        assertTrue("the other (boolean) call stays as it was", context.method(player, "A0b").code().none { it.referenceText() == LOOP })
    }

    /** StopLooping.reels answers whether a player was made with the Reels viewer's video logger. */
    @Test
    fun reelsReadsThePlayersLogger() {
        val context = PatchContexts.of(classes())
        assertNull(context.stopVideoLooping())
        val reels = context.method(STOP_LOOPING, "reels").code()
        assertEquals(
            "a player, cast, its logger, the Reels viewer's",
            listOf(player, player, "$player->logger:$logger", reelsLogger),
            reels.mapNotNull { it.referenceText() },
        )
        assertEquals(Opcode.RETURN, reels.last().opcode)
    }

    /**
     * StopLooping.videoId reads the media ID of what a player plays the way the player's own reader
     * does, through its settings and their IgVideoSource, answering null for anything else (#610).
     */
    @Test
    fun videoIdReadsThePlayersMediaId() {
        val context = PatchContexts.of(classes())
        assertNull(context.stopVideoLooping())
        val videoId = context.method(STOP_LOOPING, "videoId").code()
        assertEquals(
            "a player, cast, its settings, their source, the media ID",
            listOf(player, player, "$player->settings:$holder", "$holder->source:$source", "$source->mediaId:$string"),
            videoId.mapNotNull { it.referenceText() },
        )
        assertEquals("each null step answers null", 3, videoId.count { it.opcode == Opcode.IF_EQZ })
        val none = videoId.indexOfLast { it.opcode == Opcode.CONST_4 }
        for (branch in videoId.indices.filter { videoId[it].opcode == Opcode.IF_EQZ }) {
            assertEquals("the branch at $branch", none, videoId.target(branch))
        }
        assertEquals(listOf(Opcode.CONST_4, Opcode.RETURN_OBJECT), videoId.takeLast(2).map { it.opcode })
    }

    /**
     * StopLooping.reloop hands a player the flag its setter already keeps, so the hook answers
     * again for the video playing and a loop chosen from a menu takes at once (#610).
     */
    @Test
    fun reloopHandsTheSetterItsOwnFlag() {
        val context = PatchContexts.of(classes())
        assertNull(context.stopVideoLooping())
        val reloop = context.method(STOP_LOOPING, "reloop").code()
        assertEquals(
            "a player, cast, its kept flag, its setter",
            listOf(player, player, "$player->looping:Z", "$player->A0i(Z)V"),
            reloop.mapNotNull { it.referenceText() },
        )
        val flag = reloop.single { it.opcode == Opcode.IGET_BOOLEAN } as OneRegisterInstruction
        val call = reloop.single { it.opcode == Opcode.INVOKE_VIRTUAL }
        assertEquals("the setter gets the flag it kept", flag.registerA, call.registers()[1])
        assertEquals("anything else isn't touched", reloop.size - 1, reloop.target(reloop.indexOfFirst { it.opcode == Opcode.IF_EQZ }))
    }

    /**
     * StopLooping.position and length ask the player's own readers, and StopLooping.restart seeks
     * the player to the start and plays it the way Instagram resumes a video, so a video that ended
     * plays again when it's looped from its menu (#610).
     */
    @Test
    fun restartSeeksToTheStartAndPlays() {
        val context = PatchContexts.of(classes())
        assertNull(context.stopVideoLooping())
        for ((name, reader) in listOf("position" to "BxZ", "length" to "A0L")) {
            val stub = context.method(STOP_LOOPING, name).code()
            assertEquals(name, listOf(player, player, "$player->$reader()I"), stub.mapNotNull { it.referenceText() })
            val none = stub[stub.size - 2] as NarrowLiteralInstruction
            assertEquals("$name answers -1 for anything else", -1, none.narrowLiteral)
            assertEquals(stub.size - 2, stub.target(stub.indexOfFirst { it.opcode == Opcode.IF_EQZ }))
        }
        val seek = "$player->A0U(IZZ)V"
        val play = "$player->A0c(Ljava/lang/String;Z)V"
        val restart = context.method(STOP_LOOPING, "restart").code()
        assertEquals(
            "a player, cast, the seek, the reason, the play",
            listOf(player, player, seek, RESUME, play),
            restart.mapNotNull { it.referenceText() },
        )
        val seekAt = restart.indexOfFirst { it.referenceText() == seek }
        val zero = restart[seekAt - 1]
        assertEquals(0, (zero as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("to the start, neither logged nor exact", List(3) { (zero as OneRegisterInstruction).registerA }, restart[seekAt].registers().drop(1))
        val playAt = restart.indexOfFirst { it.referenceText() == play }
        assertEquals("played as a resume, not after a seek", 0, (restart[playAt - 1] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("anything else isn't touched", restart.size - 1, restart.target(restart.indexOfFirst { it.opcode == Opcode.IF_EQZ }))
    }

    /** Without a seek it can call the loop still goes in, and an ended video looped from its menu just stays put. */
    @Test
    fun withoutASeekTheLoopStillGoesIn() {
        val context = PatchContexts.of(classes(Variant(noSeek = true)))
        assertNull(context.stopVideoLooping())
        assertTrue("the setter is hooked", context.method(player, "A0i").code().any { it.referenceText() == LOOP })
        assertEquals("reloop was filled", "$player->A0i(Z)V", context.method(STOP_LOOPING, "reloop").code().mapNotNull { it.referenceText() }.last())
        assertEquals("restart stays empty", 1, context.method(STOP_LOOPING, "restart").code().size)
        assertEquals("position stays empty", 2, context.method(STOP_LOOPING, "position").code().size)
        assertEquals("length stays empty", 2, context.method(STOP_LOOPING, "length").code().size)
    }

    /**
     * Replay button at the end (#1071): the player's callback for a video that played to its end
     * tells StopLooping.playedToEnd the player right before its return, a branch onto the return
     * runs the call too, and StopLooping.view asks the player's own View getter. The switch is
     * offered.
     */
    @Test
    fun theEndCallbackTellsPlayedToEndAndViewAsksTheGetter() {
        var offered = 0
        val context = PatchContexts.of(classes())
        assertNull(context.stopVideoLooping { offered++ })
        assertEquals("the switch is offered once", 1, offered)

        val ended = context.method(player, "FP5").code()
        val hook = ended.indexOfFirst { it.referenceText() == PLAYED_TO_END }
        assertEquals("once", 1, ended.count { it.referenceText() == PLAYED_TO_END })
        assertEquals("as a range", Opcode.INVOKE_STATIC_RANGE, ended[hook].opcode)
        val range = ended[hook] as RegisterRangeInstruction
        assertEquals("of this, past the two locals", 2, range.startRegister)
        assertEquals("alone", 1, range.registerCount)
        assertEquals("right before the return", Opcode.RETURN_VOID, ended[hook + 1].opcode)
        assertEquals("the branch onto the return runs it", hook, ended.target(ended.indexOfFirst { it.opcode == Opcode.IF_EQZ }))
        assertEquals("Instagram's own code stays first", Opcode.IGET_OBJECT, ended.first().opcode)

        val getter = context.method(STOP_LOOPING, "view").code()
        assertEquals("a player, cast, its getter", listOf(player, player, "$player->E4z()$view"), getter.mapNotNull { it.referenceText() })
        assertEquals("anything else answers null", getter.size - 2, getter.target(getter.indexOfFirst { it.opcode == Opcode.IF_EQZ }))
        assertEquals(listOf(Opcode.CONST_4, Opcode.RETURN_OBJECT), getter.takeLast(2).map { it.opcode })
    }

    /**
     * Without the end callback, a View getter, `this` kept to the callback's return, or the seek
     * a replay needs, the loop still goes in, nothing tells playedToEnd and the switch isn't offered.
     */
    @Test
    fun withoutTheEndOrTheViewTheLoopGoesInWithoutTheButton() {
        for (variant in listOf(Variant(noEnder = true), Variant(noView = true), Variant(enderOverwritesThis = true), Variant(noSeek = true))) {
            var offered = 0
            val context = PatchContexts.of(classes(variant))
            assertNull("$variant", context.stopVideoLooping { offered++ })
            assertEquals("$variant: the switch isn't offered", 0, offered)
            assertTrue("$variant: the loop is in", context.method(player, "A0i").code().any { it.referenceText() == LOOP })
            for (method in context.classDefBy(player).methods) {
                assertTrue("$variant: ${method.name} tells playedToEnd", method.code().none { it.referenceText() == PLAYED_TO_END })
            }
            assertEquals("$variant: view stays empty", 2, context.method(STOP_LOOPING, "view").code().size)
        }
    }

    /** Each shape the patch can't place the hook in safely leaves every class as it was and says why. */
    @Test
    fun refusesAndChangesNothing() {
        for ((variant, why) in listOf(
            Variant(coreString = false) to "no instance (boolean)void loads",
            Variant(secondWrapper = true) to "expected one (boolean)void",
            Variant(twoCallsInPlayInternal = true) to "2 times, expected once",
            Variant(flagReadAfter = true) to "reads the loop flag",
            Variant(playerOverwritten = true) to "writes over parameter 0",
            Variant(hiddenLogger = true) to "not public",
            Variant(rangeCall = true) to "expected a plain invoke",
            Variant(noMediaIdReader = true) to "media ID",
            Variant(hiddenFlag = true) to "keeps its flag in a public field",
        )) {
            val context = PatchContexts.of(classes(variant))
            val reason = context.stopVideoLooping()
            assertTrue("$variant: $reason", reason != null && why in reason)
            for (method in context.classDefBy(player).methods) {
                assertTrue("$variant: ${method.name} changed", method.code().none { it.referenceText() == LOOP })
            }
            assertEquals("$variant: the stub was filled", 2, context.method(STOP_LOOPING, "reels").code().size)
            assertEquals("$variant: videoId was filled", 2, context.method(STOP_LOOPING, "videoId").code().size)
            assertEquals("$variant: reloop was filled", 1, context.method(STOP_LOOPING, "reloop").code().size)
            assertEquals("$variant: restart was filled", 1, context.method(STOP_LOOPING, "restart").code().size)
            assertEquals("$variant: view was filled", 2, context.method(STOP_LOOPING, "view").code().size)
            assertTrue("$variant: the end callback changed", context.method(player, "FP5").code().none { it.referenceText() == PLAYED_TO_END })
        }
    }

    /**
     * In each declared build the engine's setLooping is found and IgVideoPlayerImpl calls it three
     * times, in playInternal, in its setter and where it takes a new engine, and every call gets the
     * hook.
     */
    @Test
    fun eachDeclaredBuildHooksEveryCall() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    /** The same on every other build of the version. */
    @Test
    fun eachOtherBuildHooksEveryCallToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: File, label: String) {
        val players = FixtureDex.classesHolding(bundle, PLAY_INTERNAL)
        // The engines the player calls, and the core holding the setLooping log line.
        val engines = FixtureDex.classes(
            bundle,
            players.flatMap { it.methods }.flatMap { it.code() }.mapNotNull { it.methodReference() }
                .filter { it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("Z") }.map { it.definingClass }.toSet(),
        ).values.toList()
        val madeWithConfig = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            dex.classes.filterTo(madeWithConfig) { classDef ->
                classDef.methods.any { it.name == "<init>" && it.parameterTypes.firstOrNull() == CLIPS_VIEWER_CONFIG }
            }
        }
        // classesLoading carries the pools Redex moved the string into.
        val cores = FixtureDex.classesLoading(bundle, SET_LOOPING)
        // IgVideoSource's log, the source, and the classes of the player's fields, for videoId.
        val dumps = FixtureDex.classesHolding(bundle, SOURCE_TYPE)
        val sources = dumps.flatMap { it.methods }.filter { method ->
            SOURCE_DUMP.all { label -> method.code().any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == label } }
        }.mapNotNull { it.parameterTypes.firstOrNull()?.toString() }
        val extra = FixtureDex.classes(bundle, (sources + players.flatMap { it.fields }.map { it.type }).toSet()).values
        val classes = (players + engines + madeWithConfig + cores + dumps + extra + ExtensionDex.classDef(STOP_LOOPING))
            .distinctBy { it.type }
        val context = PatchContexts.of(classes)
        val sites = context.findLoopSites()
        assertEquals("$label: the player", players.single().type, sites.player)
        // playInternal, the setter, and the step 458 added, which takes the engine it is handed and sets the kept flag on it.
        assertEquals("$label: the methods calling setLooping", 3, sites.sites.size)
        assertEquals("$label: once each", listOf(1, 1, 1), sites.sites.map { it.second.size })
        // Static up to 458, an instance method taking the flag first from 459.
        assertEquals("$label: one is playInternal", 1, sites.sites.count { site ->
            site.first.code().any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == PLAY_INTERNAL }
        })
        val setters = sites.sites.map { it.first }.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(Any::toString) == listOf("Z") }
        assertEquals("$label: one is the setter", 1, setters.size)

        assertNull("$label", context.stopVideoLooping())
        var hooks = 0
        for (method in context.classDefBy(sites.player).methods) {
            val code = method.code()
            code.forEachIndexed { index, instruction ->
                if (instruction.referenceText() != LOOP) return@forEachIndexed
                hooks++
                val flag = instruction.registers()[1]
                assertEquals("$label ${method.name}: the answer goes back in the flag", flag, (code[index + 1] as OneRegisterInstruction).registerA)
                assertEquals("$label ${method.name}: then the engine's setLooping", sites.setLooping, code[index + 2].methodReference()?.key())
                assertEquals("$label ${method.name}: with the answer", flag, code[index + 2].registers()[1])
            }
        }
        assertEquals("$label: hooks", 3, hooks)

        val videoId = context.method(STOP_LOOPING, "videoId").code().mapNotNull { it.referenceText() }
        assertEquals("$label: videoId reads three fields from the player on", 5, videoId.size)
        assertTrue("$label: from the player's own field, $videoId", videoId[2].startsWith("${sites.player}->"))
        assertTrue("$label: ending on a String, $videoId", videoId[4].endsWith(":Ljava/lang/String;"))
        val reloop = context.method(STOP_LOOPING, "reloop").code().mapNotNull { it.referenceText() }
        val setter = setters.single()
        assertEquals("$label: reloop calls the setter", "${sites.player}->${setter.name}(Z)V", reloop.last())
        assertTrue("$label: with the player's own flag, $reloop", reloop[2].startsWith("${sites.player}->") && reloop[2].endsWith(":Z"))

        val reads = listOf("position", "length").map { name ->
            context.method(STOP_LOOPING, name).code().mapNotNull { it.methodReference()?.key() }.single()
        }
        assertTrue("$label: two of the player's int readers, $reads", reads.distinct().size == 2 && reads.all { it.startsWith("${sites.player}->") && it.endsWith("()I") })
        val restart = context.method(STOP_LOOPING, "restart").code().mapNotNull { it.methodReference()?.key() }
        assertEquals("$label: restart seeks, then plays", 2, restart.size)
        assertTrue("$label: the player's seek, $restart", restart[0].startsWith("${sites.player}->") && restart[0].endsWith("(IZZ)V"))
        assertTrue("$label: the player's play, $restart", restart[1].startsWith("${sites.player}->") && restart[1].endsWith("(Ljava/lang/String;Z)V"))

        // Replay button at the end (#1071): the end callback tells playedToEnd before each return.
        val enders = context.classDefBy(sites.player).methods.filter { method -> method.code().any { it.referenceText() == PLAYED_TO_END } }
        assertEquals("$label: one callback tells playedToEnd", 1, enders.size)
        val ender = enders.single()
        assertTrue("$label: the one holding \"$PLAYBACK_COMPLETED\"", ender.code().any { (it as? ReferenceInstruction)?.reference.let { r -> r is StringReference && r.string == PLAYBACK_COMPLETED } })
        val code = ender.code()
        val calls = code.indices.filter { code[it].referenceText() == PLAYED_TO_END }
        assertEquals("$label: one call per return", code.count { it.opcode == Opcode.RETURN_VOID }, calls.size)
        val self = ender.implementation!!.registerCount - 2
        for (at in calls) {
            assertEquals("$label: a range", Opcode.INVOKE_STATIC_RANGE, code[at].opcode)
            assertEquals("$label: of this", self, (code[at] as RegisterRangeInstruction).startRegister)
            assertEquals("$label: right before a return", Opcode.RETURN_VOID, code[at + 1].opcode)
        }
        for (jump in ender.implementation!!.instructions.filterIsInstance<BuilderOffsetInstruction>()) {
            assertTrue("$label: a jump skips the call to land on a return", code[jump.target.location.index].opcode != Opcode.RETURN_VOID)
        }
        val getter = context.method(STOP_LOOPING, "view").code().mapNotNull { it.methodReference()?.key() }.single()
        assertTrue("$label: the player's View getter, $getter", getter.startsWith("${sites.player}->") && getter.endsWith("()$view"))
    }

    private data class Variant(
        val coreString: Boolean = true,
        val secondWrapper: Boolean = false,
        val twoCallsInPlayInternal: Boolean = false,
        val flagReadAfter: Boolean = false,
        val playerOverwritten: Boolean = false,
        val hiddenLogger: Boolean = false,
        val rangeCall: Boolean = false,
        val noMediaIdReader: Boolean = false,
        val hiddenFlag: Boolean = false,
        val noSeek: Boolean = false,
        val noEnder: Boolean = false,
        val noView: Boolean = false,
        val enderOverwritesThis: Boolean = false,
    )

    private fun classes(v: Variant = Variant()): List<ClassDef> {
        val call = if (v.rangeCall) "invoke-virtual/range { v0 .. v1 }, $setLooping" else "invoke-virtual { v0, v1 }, $setLooping"
        // playInternal: static (player, reason, playAfterSeek, fromPrepare), two locals, so p0 is v2.
        val internal = method(player, "A0I", listOf(player, string, "Z", "Z"), "V", 6, static = true, body = """
            const-string v0, "$PLAY_INTERNAL"
            iget-object v0, p0, $player->engine:$groot
            if-eqz v0, :end
            iget-boolean v1, p0, $player->looping:Z
            ${if (v.playerOverwritten) "move-object p0, v0" else ""}
            if-nez p2, :call
            const/4 v1, 0x0
            :call
            $call
            ${if (v.twoCallsInPlayInternal) "invoke-virtual { v0, v1 }, $setLooping" else ""}
            :end
            return-void
        """)
        // The setter: this is v1, the flag p1 is v2.
        val setter = method(player, "A0i", listOf("Z"), "V", 3, static = false, body = """
            iput-boolean p1, p0, $player->looping:Z
            iget-object v0, p0, $player->engine:$groot
            if-eqz v0, :done
            invoke-virtual { v0, p1 }, $setLooping
            ${if (v.flagReadAfter) "iput-boolean p1, p0, $player->looping:Z" else ""}
            :done
            return-void
        """)
        val other = method(player, "A0b", listOf("Z"), "V", 3, static = false, body = """
            iget-object v0, p0, $player->engine:$groot
            invoke-virtual { v0, p1 }, $groot->A0b(Z)V
            return-void
        """)
        // The player's media ID reader: its settings, their IgVideoSource, the ID.
        val reader = method(player, "A0K", emptyList(), string, 2, static = false, body = """
            iget-object v0, p0, $player->settings:$holder
            iget-object v0, v0, $holder->source:$source
            iget-object v0, v0, $source->mediaId:$string
            return-object v0
        """)
        // Where it is, answering 0 past a day, and how long the video is, narrowed from a long.
        val position = method(player, "BxZ", emptyList(), "I", 3, static = false, body = """
            iget v0, p0, $player->at:I
            const v1, 0x5265c00
            if-gt v0, v1, :past
            return v0
            :past
            const/4 v0, 0x0
            return v0
        """)
        val length = method(player, "A0L", emptyList(), "I", 3, static = false, body = """
            iget-wide v0, p0, $player->duration:J
            long-to-int v0, v0
            return v0
        """)
        // The seek (position, log it, exact), which hands an empty tag on to the one that seeks, and the
        // play (reason, playAfterSeek) Instagram resumes through.
        val tagged = method(player, "A0T", listOf("I", string, "Z", "Z"), "V", 6, static = false, body = """
            const-string v0, "clips_viewer"
            const-string v0, "$RESUME"
            iput p1, p0, $player->at:I
            return-void
        """)
        val seek = method(player, "A0U", listOf("I", "Z", "Z"), "V", 5, static = false, body = """
            const-string v0, ""
            invoke-virtual { p0, p1, v0, p2, p3 }, $player->A0T(I${string}ZZ)V
            return-void
        """)
        val play = method(player, "A0c", listOf(string, "Z"), "V", 5, static = false, body = """
            const-string v0, "$RESUME"
            const/4 v1, 0x0
            invoke-static { p0, p1, p2, v1 }, $player->A0I($player${string}ZZ)V
            return-void
        """)
        // The callback for a video that played to its end, two locals so this is v2, its log line
        // set past a branch onto the return; and the getter of the view the video draws in.
        val ender = method(player, "FP5", listOf(playback), "V", 4, static = false, body = """
            iget-object v0, p0, $player->engine:$groot
            if-eqz v0, :end
            const-string v1, "$PLAYBACK_COMPLETED"
            ${if (v.enderOverwritesThis) "move-object p0, v0" else ""}
            :end
            return-void
        """)
        val getter = method(player, "E4z", emptyList(), view, 2, static = false, body = """
            const/4 v0, 0x0
            return-object v0
        """)
        val loggerFlags = if (v.hiddenLogger) AccessFlags.FINAL.value else AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
        val videoPlayer = classDef(
            player,
            listOfNotNull(
                internal, setter, other, reader.takeUnless { v.noMediaIdReader }, position, length, tagged, seek.takeUnless { v.noSeek }, play,
                ender.takeUnless { v.noEnder }, getter.takeUnless { v.noView },
            ),
            listOf(
                ImmutableField(player, "engine", groot, AccessFlags.PUBLIC.value, null, null, null),
                ImmutableField(player, "looping", "Z", if (v.hiddenFlag) 0 else AccessFlags.PUBLIC.value, null, null, null),
                ImmutableField(player, "logger", logger, loggerFlags, null, null, null),
                ImmutableField(player, "settings", holder, AccessFlags.PUBLIC.value, null, null, null),
            ),
        )
        val videoSource = listOf(
            classDef(holder, emptyList(), listOf(ImmutableField(holder, "source", source, AccessFlags.PUBLIC.value, null, null, null))),
            classDef(source, emptyList(), listOf(ImmutableField(source, "mediaId", string, AccessFlags.PUBLIC.value, null, null, null))),
            classDef(dump, listOf(method(dump, "A00", listOf(source), "V", 2, static = true, body = """
                iget-object v0, p0, $source->mediaId:$string
                const-string v0, "$VIDEO_ID"
                const-string v0, "$SOURCE_TYPE"
                const-string v0, "$PRODUCT_TYPE_LABEL"
                return-void
            """))),
        )
        val engine = classDef(
            groot,
            listOf(
                method(groot, "A0d", listOf("Z"), "V", 3, static = false, body = """
                    iget-object v0, p0, $groot->core:$core
                    invoke-virtual { v0, p1 }, $core->A0W(Z)V
                    return-void
                """),
                method(groot, "A0b", listOf("Z"), "V", 3, static = false, body = if (v.secondWrapper) """
                    iget-object v0, p0, $groot->core:$core
                    invoke-virtual { v0, p1 }, $core->A0W(Z)V
                    return-void
                """ else """
                    return-void
                """),
            ),
            listOf(ImmutableField(groot, "core", core, AccessFlags.PUBLIC.value, null, null, null)),
        )
        val heaviside = classDef(core, listOf(method(core, "A0W", listOf("Z"), "V", 3, static = false, body = """
            const-string v0, "${if (v.coreString) SET_LOOPING else "setMuted: %s"}"
            return-void
        """)))
        val loggers = listOf(
            classDef(logger, emptyList()),
            classDef(
                reelsLogger,
                listOf(
                    method(reelsLogger, "<init>", listOf(CLIPS_VIEWER_CONFIG, session), "V", 3, static = false, body = """
                        invoke-direct { p0 }, $logger-><init>()V
                        iput-object p1, p0, $reelsLogger->config:$CLIPS_VIEWER_CONFIG
                        return-void
                    """),
                ),
                listOf(ImmutableField(reelsLogger, "config", CLIPS_VIEWER_CONFIG, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null)),
                superclass = logger,
            ),
        )
        return listOf(videoPlayer, engine, heaviside) + loggers + videoSource + ExtensionDex.classDef(STOP_LOOPING)
    }

    private fun BytecodePatchContext.method(type: String, name: String): Method = classDefBy(type).methods.first { it.name == name }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Instruction.methodReference() = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun MethodReference.key() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

    private fun Instruction.registers(): List<Int> {
        val call = this as FiveRegisterInstruction
        return listOf(call.registerC, call.registerD, call.registerE, call.registerF, call.registerG).take(call.registerCount)
    }

    /** The index the branch at [index] lands on. */
    private fun List<Instruction>.target(index: Int): Int {
        val address = IntArray(size + 1)
        forEachIndexed { i, instruction -> address[i + 1] = address[i] + instruction.codeUnits }
        return address.indexOf(address[index] + (this[index] as OffsetInstruction).codeOffset)
    }

    private fun method(owner: String, name: String, parameters: List<String>, returns: String, registers: Int, static: Boolean, body: String): Method {
        val flags = AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0)
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(registers, emptyList(), null, null),
            ),
        )
        mutable.addInstructionsWithLabels(0, body.trimIndent())
        return ImmutableMethod.of(mutable)
    }

    private fun classDef(type: String, methods: List<Method>, fields: List<ImmutableField> = emptyList(), superclass: String = objectType): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value, superclass, null, null, null, fields, methods)
}
