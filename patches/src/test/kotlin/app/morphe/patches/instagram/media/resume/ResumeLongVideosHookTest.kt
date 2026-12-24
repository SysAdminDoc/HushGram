/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.media.resume

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.media.taptoplay.CLIPS_VIEWER_CONFIG
import app.morphe.patches.instagram.media.taptoplay.PLAY_INTERNAL
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ResumeLongVideosHookTest {
    private val player = "Lfixture/VideoPlayer;"
    private val holder = "Lfixture/PlayerVideo;"
    private val source = "Lfixture/VideoSource;"
    private val dumper = "Lfixture/SourceLogger;"
    private val request = "Lfixture/HeroRequest;"
    private val prefetch = "Lfixture/PrefetchLogger;"
    private val builder = "Lfixture/RequestBuilder;"
    private val manager = "Lfixture/SessionManager;"
    private val logger = "Lfixture/VideoLogger;"
    private val clipsLogger = "Lfixture/ClipsVideoLogger;"
    private val string = "Ljava/lang/String;"
    private val hooks = setOf(STARTED, STOPPED, REBOUND, ENDED, SEEKING, SESSION_ENDED)

    /** Every hook the patch writes is in the extension the bundle ships, public and static, and so is every stub. */
    @Test
    fun theHooksAndStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(RESUME_PLAYBACK).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        val stubs = listOf(
            "position(Ljava/lang/Object;)I", "duration(Ljava/lang/Object;)I",
            "videoSource(Ljava/lang/Object;)Ljava/lang/Object;", "videoId(Ljava/lang/Object;)Ljava/lang/String;",
            "productType(Ljava/lang/Object;)Ljava/lang/Object;", "sponsored(Ljava/lang/Object;)Z",
            "seekPlayer(Ljava/lang/Object;IZZ)Z", "playerSession(Ljava/lang/Object;)Ljava/lang/Object;",
            "sessionUserId(Ljava/lang/Object;)Ljava/lang/String;", "sessionLoggedOut(Ljava/lang/Object;)Z",
            "reelsViewer(Ljava/lang/Object;)I",
        )
        for (member in hooks.map { it.substringAfter("->") } + stubs) {
            assertTrue("$member is not in the extension: $declared", member in declared)
        }
    }

    /**
     * Each hook goes first in its method with the player, and the seek's position, in the range
     * form; the pause the seek calls is hooked and the other (String) method isn't; each stub reads
     * what it's named for.
     */
    @Test
    fun eachHookGoesFirstAndEachStubIsFilled() {
        val context = PatchContexts.of(classes())

        context.resumeLongVideos()

        for ((name, hook) in listOf("GMo" to STARTED, "A0b" to REBOUND, "F9i" to ENDED, "FcE" to ENDED)) {
            val first = context.method(player, name).code()[0]
            assertEquals(name, hook, first.referenceText())
            assertEquals("$name: the player alone", 1, (first as RegisterRangeInstruction).registerCount)
        }
        for (name in listOf("A0c", "A0g")) {
            val first = context.method(player, name).code()[0]
            assertEquals(name, STOPPED, first.referenceText())
            assertEquals("$name: the player and the reason", 2, (first as RegisterRangeInstruction).registerCount)
        }
        val seek = context.method(player, "A0X").code()[0] as RegisterRangeInstruction
        assertEquals(SEEKING, (seek as Instruction).referenceText())
        assertEquals("the player and the position", 2, seek.registerCount)
        assertTrue("the seek's other (String) call", context.method(player, "A0K").code().none { it.referenceText() in hooks })
        assertTrue("a start with another log line", context.method(player, "GMp").code().none { it.referenceText() in hooks })

        fun stub(name: String) = context.stub(name)
        assertEquals(listOf(player, "$player->BrK()I"), stub("position"))
        assertEquals(listOf(player, "$player->A0N()I"), stub("duration"))
        assertEquals(listOf(player, "$player->A0K:$holder", "$holder->A0A:$source"), stub("videoSource"))
        assertEquals(listOf(source, "$source->A0J:$string"), stub("videoId"))
        assertEquals(listOf(source, "$source->A0A:$PRODUCT_TYPE"), stub("productType"))
        assertEquals(listOf(source, "$source->A0e:Z"), stub("sponsored"))
        assertEquals(listOf(player, "$player->A0Z(IZZ)V"), stub("seekPlayer"))
        assertTrue("the seek the stub calls", context.method(player, "A0Z").code().none { it.referenceText() in hooks })
        assertEquals(listOf(player, "$player->A0t:$RESUME_SESSION"), stub("playerSession"))
        assertEquals(listOf(RESUME_SESSION, "$RESUME_SESSION->userId:$string"), stub("sessionUserId"))
        assertEquals(listOf(RESUME_SESSION, "$RESUME_SESSION->isLoggedOut:Z"), stub("sessionLoggedOut"))
        // Keep your place in feed videos tells the Reels viewer's players by their video logger.
        assertEquals(listOf(player, "$player->A0r:$logger", clipsLogger), stub("reelsViewer"))

        // The session's end tells the extension first, with the session alone.
        val ending = context.method(RESUME_SESSION, RESUME_END_SESSION).code()
        assertEquals(SESSION_ENDED, ending[0].referenceText())
        assertEquals("the session alone", 1, (ending[0] as RegisterRangeInstruction).registerCount)
        assertEquals("Instagram's own end follows", "$RESUME_SESSION->sessionState:$string", ending[1].referenceText())
        assertTrue("the other session method", context.method(RESUME_SESSION, "endSessionAndBroadcast").code()
            .none { it.referenceText() in hooks })
    }

    /**
     * Without the Reels viewer's logger, Resume long videos still goes in whole, and the
     * reelsViewer stub keeps its own answer, which leaves Keep your place in feed videos inert.
     */
    @Test
    fun noReelsLoggerStillHooksAndLeavesTheReelsStubAlone() {
        val context = PatchContexts.of(classes(reelsLogger = false))

        context.resumeLongVideos()

        assertEquals(STARTED, context.method(player, "GMo").code()[0].referenceText())
        assertEquals(listOf(player, "$player->BrK()I"), context.stub("position"))
        assertEquals("the stub's own answer", emptyList<String>(), context.stub("reelsViewer"))
    }

    /** A logger field the extension can't read leaves the reelsViewer stub alone too. */
    @Test
    fun aHiddenLoggerFieldLeavesTheReelsStubAlone() {
        val context = PatchContexts.of(classes(privateLogger = true))

        context.resumeLongVideos()

        assertEquals(STARTED, context.method(player, "GMo").code()[0].referenceText())
        assertEquals("the stub's own answer", emptyList<String>(), context.stub("reelsViewer"))
    }

    @Test
    fun twoFieldsReadBeforeALabelFailBeforeAnythingChanges() {
        assertFailsUntouched(classes(productReadTwice = true), "before \"$PRODUCT_TYPE_LABEL\"")
    }

    /** Two of the source's flags reaching the request's sponsored copy leave the flag unknown. */
    @Test
    fun twoSourceFlagsHandedToTheSponsoredCopyFailBeforeAnythingChanges() {
        assertFailsUntouched(classes(secondFlag = true), "flag handed to $request's $request->A0c:Z, found 2")
    }

    @Test
    fun aFieldTheExtensionCantReadFailsBeforeAnythingChanges() {
        assertFailsUntouched(classes(privateSponsored = true), "isn't a public instance field")
    }

    @Test
    fun aSecondWayToTheVideoFailsBeforeAnythingChanges() {
        assertFailsUntouched(classes(secondPath = true), "one way from $player")
    }

    @Test
    fun aPlayerWithTwoSessionsFailsBeforeAnythingChanges() {
        assertFailsUntouched(classes(secondSession = true), "one $RESUME_SESSION field")
    }

    @Test
    fun aSessionWithoutAUserIdFailsBeforeAnythingChanges() {
        assertFailsUntouched(classes(userId = false), "has no userId")
    }

    @Test
    fun aSessionWithoutItsEndFailsBeforeAnythingChanges() {
        assertFailsUntouched(classes(sessionEnd = false), "has no completeEndSession()V")
    }

    /**
     * 454 inlined completeEndSession into the session manager's end: the hook goes in at the last
     * read of the session's state before a listener gets the sign-out flag, with the session's register.
     */
    @Test
    fun anInlinedSessionEndIsHookedWhereItStarts() {
        val context = PatchContexts.of(classes(sessionEnd = false, inlinedEnd = true))

        context.resumeLongVideos()

        val ending = context.method(manager, "A02").code()
        val hook = ending[4] as RegisterRangeInstruction
        assertEquals(SESSION_ENDED, (hook as Instruction).referenceText())
        assertEquals("the session alone", 1 to 3, hook.registerCount to hook.startRegister)
        assertEquals("Instagram's own end follows", "$RESUME_SESSION->sessionState:$string", ending[5].referenceText())
        assertEquals("one hook", 1, ending.count { it.referenceText() == SESSION_ENDED })
    }

    @Test
    fun anInlinedSessionEndSomethingJumpsOntoFailsBeforeAnythingChanges() {
        val classes = classes(sessionEnd = false, inlinedEnd = true, endJumpedOnto = true)
        assertFailsUntouched(classes, "jumps onto the session's end at 4")
    }

    @Test
    fun aSessionWithoutItsSignOutFlagFailsBeforeAnythingChanges() {
        assertFailsUntouched(classes(loggedOut = false), "has no isLoggedOut:Z")
    }

    @Test
    fun aSeekThatPausesNothingFailsBeforeAnythingChanges() {
        assertFailsUntouched(classes(seekPauses = false), "pause the seek calls")
    }

    /**
     * In each declared build, IgVideoPlayerImpl's hooked methods, its readers and seek, and
     * IgVideoSource's fields are each found once, and each hook goes in first.
     */
    @Test
    fun eachDeclaredBuildHooksItsPlayer() {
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

    /** The same checks on every other build of the version, each compiled on its own. */
    @Test
    fun eachOtherBuildHooksItsPlayerToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: File, label: String) {
        val players = FixtureDex.classesHolding(bundle, PLAY_INTERNAL)
        val dumps = FixtureDex.classesHolding(bundle, SOURCE_TYPE)
        val sources = dumps.flatMap { it.methods }
            .filter { method -> SOURCE_DUMP.all { label -> method.code().any { it.stringText() == label } } }
            .mapNotNull { it.parameterTypes.singleOrNull()?.toString() }
        // The hero player's request, whose sponsored copy its prefetch log labels, and the classes making one.
        val prefetch = FixtureDex.classesHolding(bundle, IS_SPONSORED)
        val requests = prefetch.flatMap { it.methods }.flatMap { method ->
            val code = method.code()
            code.indices.filter { code[it].stringText() == IS_SPONSORED }.mapNotNull { at ->
                code.subList(maxOf(0, at - 3), at).lastOrNull { it.opcode == Opcode.IGET_BOOLEAN }
            }
        }.map { ((it as ReferenceInstruction).reference as FieldReference).definingClass }.toSet()
        val builders = FixtureDex.classesCreating(bundle, requests)
        val fieldTypes = players.flatMap { it.fields }.map { it.type }
        val extra = FixtureDex.classes(bundle, (sources + fieldTypes + requests).toSet()).values
        // The Reels viewer's video logger, made with its config, for Keep your place in feed videos.
        val madeWithConfig = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            dex.classes.filterTo(madeWithConfig) { classDef ->
                classDef.methods.any { it.name == "<init>" && it.parameterTypes.firstOrNull()?.toString() == CLIPS_VIEWER_CONFIG }
            }
        }
        // Where a build inlined the session's end: the classes handing listeners the sign-out flag.
        val enders = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            if (dex.stringSection.none { it == RESUME_WILL_END }) return@forEach
            dex.classes.filterTo(enders) { classDef ->
                classDef.methods.any { method -> method.code().any { it.methodName() == RESUME_WILL_END } }
            }
        }
        val context = PatchContexts.of(
            (players + dumps + prefetch + builders + extra + madeWithConfig.map(ImmutableClassDef::of) +
                enders.map(ImmutableClassDef::of) + ExtensionDex.classDef(RESUME_PLAYBACK)).distinctBy { it.type },
        )
        val found = context.findResumePlayer()
        assertEquals("$label: the holder is the player's", found.player.type, found.holder.definingClass)
        assertEquals("$label: the source is the holder's", found.holder.type, found.source.definingClass)
        assertEquals("$label: the product type", PRODUCT_TYPE, found.productType.type)
        for (field in listOf(found.mediaId, found.productType, found.sponsored)) {
            assertEquals("$label: $field is the source's", found.source.type, field.definingClass)
        }
        assertEquals("$label: the media ID", "Ljava/lang/String;", found.mediaId.type)
        assertEquals("$label: the sponsored flag", "Z", found.sponsored.type)
        assertTrue("$label: the position and length readers differ", found.position != found.length)
        assertEquals("$label: the player's session", found.player.type, found.session.definingClass)
        assertEquals("$label: the session's user ID", "$RESUME_SESSION->userId:$string", found.userId.toString())
        val end = found.sessionEnd
        val stock = end.method.code()
        assertEquals("$label: the session's end reads its state", "$RESUME_SESSION->$RESUME_SESSION_STATE",
            stock[end.index].referenceText()?.substringBefore(":"))
        assertEquals("$label: the sign-out flag", "$RESUME_SESSION->isLoggedOut:Z", found.loggedOut.toString())
        val reels = found.reelsLogger
        assertTrue("$label: the Reels viewer's video logger", reels != null)
        assertEquals("$label: the logger field is the player's", found.player.type, reels!!.field.definingClass)

        context.resumeLongVideos()

        fun after(method: Method) = context.classDefBy(method.definingClass).methods.first {
            it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
        }.code()
        for ((method, hook) in listOf(found.started to STARTED, found.pause to STOPPED, found.stop to STOPPED,
            found.bind to REBOUND, found.seek to SEEKING, found.completed to ENDED, found.looping to ENDED)) {
            assertEquals("$label: ${method.name}", hook, after(method)[0].referenceText())
        }
        assertEquals("$label: the reels stub", listOf(found.player.type, reels.field.toString(), reels.type), context.stub("reelsViewer"))
        val ending = after(end.method)
        assertEquals("$label: the session's end", SESSION_ENDED, ending[end.index].referenceText())
        assertEquals("$label: Instagram's own end follows", stock[end.index].referenceText(), ending[end.index + 1].referenceText())
        assertEquals("$label: nothing else changed", stock.count { it.opcode != Opcode.NOP },
            ending.count { it.opcode != Opcode.NOP } - 1)
    }

    private fun Instruction.methodName(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.name

    private fun assertFailsUntouched(classes: List<ClassDef>, message: String) {
        val context = PatchContexts.of(classes)
        val failure = assertThrows(PatchException::class.java) { context.resumeLongVideos() }
        assertTrue(failure.message!!, failure.message!!.contains(message))
        for (method in context.classDefBy(player).methods + context.classDefBy(RESUME_SESSION).methods) {
            assertTrue("${method.name} changed", method.code().none { it.referenceText() in hooks })
        }
        for (method in context.classDefBy(RESUME_PLAYBACK).methods) {
            assertTrue("the stub ${method.name} was filled", method.code().none { reference ->
                reference.referenceText()?.let { it.startsWith(player) || it.startsWith(source) || it.startsWith(RESUME_SESSION) } == true
            })
        }
    }

    private fun BytecodePatchContext.method(type: String, name: String): Method = classDefBy(type).methods.first { it.name == name }

    /** What a filled stub does before its first return; its own body stays behind it, unreached. */
    private fun BytecodePatchContext.stub(name: String): List<String> = method(RESUME_PLAYBACK, name).code()
        .let { code -> code.take(code.indexOfFirst { it.opcode.name.startsWith("return") } + 1) }
        .mapNotNull { it.referenceText() }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Instruction.stringText(): String? = ((this as? ReferenceInstruction)?.reference as? StringReference)?.string

    // ---- stand-ins shaped like Instagram 449's -------------------------------------------------

    private fun classes(
        productReadTwice: Boolean = false,
        secondFlag: Boolean = false,
        privateSponsored: Boolean = false,
        secondPath: Boolean = false,
        seekPauses: Boolean = true,
        secondSession: Boolean = false,
        userId: Boolean = true,
        sessionEnd: Boolean = true,
        loggedOut: Boolean = true,
        inlinedEnd: Boolean = false,
        endJumpedOnto: Boolean = false,
        reelsLogger: Boolean = true,
        privateLogger: Boolean = false,
    ): List<ClassDef> {
        val open = AccessFlags.PUBLIC.value
        val videoPlayer = classDef(
            player,
            listOfNotNull(
                method(player, "A0J", listOf(player, string, "Z", "Z"), "V", 5, static = true, body = """
                    const-string v0, "$PLAY_INTERNAL"
                    return-void
                """),
                method(player, "GMo", listOf("J", "J"), "V", 6, body = """
                    const-string v0, "$PLAYBACK_STARTED"
                    return-void
                """),
                method(player, "GMp", listOf("J", "J"), "V", 6, body = """
                    const-string v0, "Playback stalled "
                    return-void
                """),
                method(player, "F9i", listOf("Ljava/lang/Object;"), "V", 3, body = """
                    const-string v0, "$PLAYBACK_COMPLETED"
                    return-void
                """),
                method(player, "FcE", emptyList(), "V", 2, body = """
                    const-string v0, "$PLAYBACK_LOOPING"
                    return-void
                """),
                method(player, "A0b", listOf("Ljava/lang/Object;"), "V", 3, body = """
                    const-string v0, "$PREPARE_VIDEO"
                    return-void
                """),
                // 460 hands a seek on with an empty tag.
                method(player, "A0Z", listOf("I", "Z", "Z"), "V", 5, body = """
                    const-string v0, ""
                    invoke-virtual { p0, p1, v0, p2, p3 }, $player->A0X(ILjava/lang/String;ZZ)V
                    return-void
                """),
                method(player, "A0X", listOf("I", string, "Z", "Z"), "V", 7, body = """
                    const-string v0, "clips_viewer"
                    const-string v0, "resume"
                    ${if (seekPauses) "invoke-virtual { p0, v0 }, $player->A0c(Ljava/lang/String;)V" else ""}
                    return-void
                """),
                method(player, "A0c", listOf(string), "V", 3, body = "return-void"),
                method(player, "A0K", listOf(string), "V", 3, body = "return-void"),
                method(player, "A0g", listOf(string, "Z"), "V", 4, body = """
                    const-string v0, "clips_pip"
                    const-string v0, "ig_text"
                    return-void
                """),
                method(player, "BrK", emptyList(), "I", 2, body = """
                    const v0, 0x5265c00
                    return v0
                """),
                method(player, "A0N", emptyList(), "I", 3, body = """
                    const-wide/16 v0, 0x0
                    long-to-int v0, v0
                    return v0
                """),
                idReader("DrU"),
                if (secondPath) idReader("DrV", field = "A0L") else null,
            ),
            listOfNotNull(
                ImmutableField(player, "A0K", holder, open, null, null, null),
                if (secondPath) ImmutableField(player, "A0L", holder, open, null, null, null) else null,
                ImmutableField(player, "A0t", RESUME_SESSION, open or AccessFlags.FINAL.value, null, null, null),
                ImmutableField(player, "A0r", logger, (if (privateLogger) AccessFlags.PRIVATE.value else open) or AccessFlags.FINAL.value,
                    null, null, null),
                if (secondSession) ImmutableField(player, "A0u", RESUME_SESSION, open, null, null, null) else null,
            ),
        )
        // Shaped like 450's: the end checks the state, tells each listener the sign-out flag, and
        // moves the state on; endSessionAndBroadcast starts the end and isn't hooked.
        val session = classDef(
            RESUME_SESSION,
            listOfNotNull(
                if (sessionEnd) {
                    method(RESUME_SESSION, RESUME_END_SESSION, emptyList(), "V", 4, body = """
                        iget-object v1, p0, $RESUME_SESSION->sessionState:$string
                        iget-boolean v0, p0, $RESUME_SESSION->isLoggedOut:Z
                        return-void
                    """)
                } else {
                    null
                },
                method(RESUME_SESSION, "endSessionAndBroadcast", listOf(string), "V", 3, body = """
                    iget-boolean v0, p0, $RESUME_SESSION->isLoggedOut:Z
                    return-void
                """),
            ),
            listOfNotNull(
                if (userId) ImmutableField(RESUME_SESSION, "userId", string, open or AccessFlags.FINAL.value, null, null, null) else null,
                ImmutableField(RESUME_SESSION, "token", string, open or AccessFlags.FINAL.value, null, null, null),
                if (loggedOut) ImmutableField(RESUME_SESSION, "isLoggedOut", "Z", open, null, null, null) else null,
                ImmutableField(RESUME_SESSION, "sessionState", string, open, null, null, null),
            ),
        )
        val playerVideo = classDef(holder, emptyList(), listOf(ImmutableField(holder, "A0A", source, open, null, null, null)))
        val videoSource = classDef(
            source,
            emptyList(),
            listOf(
                ImmutableField(source, "A0J", string, open, null, null, null),
                ImmutableField(source, "A0C", string, open, null, null, null),
                ImmutableField(source, "A0A", PRODUCT_TYPE, open, null, null, null),
                ImmutableField(source, "A0e", "Z", if (privateSponsored) AccessFlags.PRIVATE.value else open, null, null, null),
                ImmutableField(source, "A0f", "Z", open, null, null, null),
            ),
        )
        // Shaped like 459's: the log takes the source alone, and an empty string stands in for a
        // missing product type between its read and its label.
        val sourceLogger = classDef(
            dumper,
            listOf(
                method(dumper, "Gw4", listOf(source), "V", 4, body = """
                    const-string v0, "unrelated"
                    iget-object v1, p1, $source->A0J:$string
                    const-string v0, "$VIDEO_ID"
                    iget-object v1, p1, $source->A0C:$string
                    const-string v0, "$SOURCE_TYPE"
                    iget-object v1, p1, $source->A0A:$PRODUCT_TYPE
                    ${if (productReadTwice) "iget-object v1, p1, $source->A0J:$string" else ""}
                    const-string v1, ""
                    const-string v0, "$PRODUCT_TYPE_LABEL"
                    const-string v0, "IS_DASH"
                    return-void
                """),
            ),
        )
        // The hero player's request: its constructor stores the sponsored flag from its last
        // parameter, the copy constructor from another request, and the prefetch log labels it.
        val heroRequest = classDef(
            request,
            listOf(
                method(request, "<init>", listOf(string, "Z", "Z"), "V", 5, body = """
                    invoke-direct { p0 }, Ljava/lang/Object;-><init>()V
                    move v0, p3
                    iput-boolean v0, p0, $request->A0c:Z
                    iput-boolean p2, p0, $request->A0d:Z
                    return-void
                """),
                method(request, "<init>", listOf(request), "V", 3, body = """
                    invoke-direct { p0 }, Ljava/lang/Object;-><init>()V
                    iget-boolean v0, p1, $request->A0c:Z
                    iput-boolean v0, p0, $request->A0c:Z
                    return-void
                """),
            ),
            listOf(
                ImmutableField(request, "A0c", "Z", open, null, null, null),
                ImmutableField(request, "A0d", "Z", open, null, null, null),
            ),
        )
        val prefetchLogger = classDef(
            prefetch,
            listOf(
                method(prefetch, "A0P", listOf(request), "V", 4, body = """
                    iget-boolean v0, p1, $request->A0d:Z
                    invoke-static { v0 }, Ljava/lang/Boolean;->valueOf(Z)Ljava/lang/Boolean;
                    move-result-object v1
                    const-string v0, "FORMAT_TYPE"
                    iget-boolean v0, p1, $request->A0c:Z
                    invoke-static { v0 }, Ljava/lang/Boolean;->valueOf(Z)Ljava/lang/Boolean;
                    move-result-object v1
                    const-string v0, "$IS_SPONSORED"
                    return-void
                """),
                // Another log labels a flag it was handed, before boxing it.
                method(prefetch, "A04", listOf("Z"), "V", 3, body = """
                    const-string v0, "$IS_SPONSORED"
                    invoke-static { p1 }, Ljava/lang/Boolean;->valueOf(Z)Ljava/lang/Boolean;
                    move-result-object v1
                    return-void
                """),
            ),
        )
        // Shaped like 459's LX/06vk;->A03: the source's flag is read, moved along and handed over in
        // the range form. The other caller hands on flags it was given.
        val requestBuilder = classDef(
            builder,
            listOfNotNull(
                method(builder, "A03", listOf(source), request, 9, static = true, body = """
                    iget-boolean v0, p0, $source->A0e:Z
                    move/from16 v7, v0
                    iget-boolean v6, p0, $source->A0f:Z
                    iget-object v5, p0, $source->A0J:$string
                    new-instance v4, $request
                    invoke-direct/range { v4 .. v7 }, $request-><init>(Ljava/lang/String;ZZ)V
                    return-object v4
                """),
                method(builder, "A0e", listOf(string, "Z", "Z"), "V", 5, body = """
                    new-instance v0, $request
                    invoke-direct { v0, p1, p2, p3 }, $request-><init>(Ljava/lang/String;ZZ)V
                    return-void
                """),
                if (secondFlag) {
                    method(builder, "A05", listOf(source), request, 4, static = true, body = """
                        iget-boolean v0, p0, $source->A0f:Z
                        iget-object v2, p0, $source->A0J:$string
                        new-instance v1, $request
                        invoke-direct { v1, v2, v0, v0 }, $request-><init>(Ljava/lang/String;ZZ)V
                        return-object v1
                    """)
                } else {
                    null
                },
            ),
        )
        // Shaped like 454's: the manager's end checks the state once, then reads it again where
        // completeEndSession began and tells each listener the sign-out flag.
        val sessionManager = classDef(
            manager,
            listOf(
                method(manager, "A02", listOf(manager, RESUME_SESSION, string), "V", 7, static = true, body = """
                    move-object v3, p1
                    iget-object v1, v3, $RESUME_SESSION->sessionState:$string
                    if-eqz v1, ${if (endJumpedOnto) ":start" else ":done"}
                    const/4 v1, 0x0
                    :start
                    iget-object v1, v3, $RESUME_SESSION->sessionState:$string
                    const/4 v2, 0x0
                    iget-boolean v0, v3, $RESUME_SESSION->isLoggedOut:Z
                    invoke-interface { v2, v0 }, Lfixture/SessionListener;->$RESUME_WILL_END(Z)V
                    :done
                    return-void
                """),
            ),
        )
        // The feed's video logger and the Reels viewer's, made with the viewer's config.
        val videoLogger = classDef(logger, emptyList())
        val reelsViewerLogger = ImmutableClassDef(
            clipsLogger, open, logger, null, null, null,
            listOf(ImmutableField(clipsLogger, "config", CLIPS_VIEWER_CONFIG, open or AccessFlags.FINAL.value, null, null, null)),
            listOf(
                method(clipsLogger, "<init>", listOf(CLIPS_VIEWER_CONFIG, RESUME_SESSION), "V", 3, body = """
                    invoke-direct { p0 }, $logger-><init>()V
                    iput-object p1, p0, $clipsLogger->config:$CLIPS_VIEWER_CONFIG
                    return-void
                """),
            ),
        )
        return listOfNotNull(videoPlayer, playerVideo, videoSource, sourceLogger, heroRequest, prefetchLogger, requestBuilder, session,
            if (inlinedEnd) sessionManager else null, videoLogger, if (reelsLogger) reelsViewerLogger else null,
            ExtensionDex.classDef(RESUME_PLAYBACK))
    }

    /** A media ID reader: the player's field, its IgVideoSource, the ID, each checked for null. */
    private fun idReader(name: String, field: String = "A0K") = method(player, name, emptyList(), string, 2, body = """
        iget-object v0, p0, $player->$field:$holder
        if-eqz v0, :none
        iget-object v0, v0, $holder->A0A:$source
        if-eqz v0, :none
        iget-object v0, v0, $source->A0J:$string
        return-object v0
        :none
        const/4 v0, 0x0
        return-object v0
    """)

    private fun method(
        owner: String,
        name: String,
        parameters: List<String>,
        returns: String,
        registers: Int,
        static: Boolean = false,
        body: String,
    ): Method {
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

    private fun classDef(type: String, methods: List<Method>, fields: List<ImmutableField> = emptyList()): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, fields, methods)
}
