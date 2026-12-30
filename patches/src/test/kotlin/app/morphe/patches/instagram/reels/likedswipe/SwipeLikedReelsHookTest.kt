/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.likedswipe

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.direct.reels.VIEWER_CONFIG
import app.morphe.patches.instagram.direct.reels.VIEWER_SOURCE
import app.morphe.patches.instagram.feed.back.enumConstantName
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Swipe through liked reels (#1143): both of Instagram's opens of a reel from Likes, the Likes grid's
 * Bloks open and Your activity's own, hand the extension their viewer's builder right before building
 * it, with the activity and the Bloks context, and build what comes back. The bridges read the
 * builder's reel and screen, and the list viewer bridge makes TAGGED_MEDIA_VIEWER's builder with the
 * session, the reel and the reels.
 */
class SwipeLikedReelsHookTest {
    private val session = "Lcom/instagram/common/session/UserSession;"
    private val branches = setOf(
        Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32, Opcode.IF_EQ, Opcode.IF_NE, Opcode.IF_LT, Opcode.IF_GE, Opcode.IF_GT,
        Opcode.IF_LE, Opcode.IF_EQZ, Opcode.IF_NEZ, Opcode.IF_LTZ, Opcode.IF_GEZ, Opcode.IF_GTZ, Opcode.IF_LEZ,
    )
    private val constants = setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST, Opcode.CONST_HIGH16)

    /** The hook and the bridges the patch writes are in the LikedReels the bundle ships, public and static. */
    @Test
    fun theHookAndBridgesAreInTheExtension() {
        val declared = ExtensionDex.classDef(LIKED_REELS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        val wanted = listOf(
            LIKED_REELS_OPENED.substringAfter("->"),
            "viewerMediaId(Ljava/lang/Object;)Ljava/lang/String;",
            "otherScreen(Ljava/lang/Object;)I",
            "likedViewer(Ljava/lang/Object;Ljava/util/List;)Ljava/lang/Object;",
        )
        for (hook in wanted) assertTrue("$hook is not in the extension: $declared", hook in declared)
    }

    @Test
    fun aBuildWithoutTheLikesOpensFailsBeforeAnythingChanges() {
        val context = PatchContexts.of(listOf(ImmutableClassDef.of(ExtensionDex.classDef(LIKED_REELS))))
        val bloks = assertThrows(PatchException::class.java) { findLikedReelsOpen() }
        assertTrue(bloks.message, bloks.message!!.contains("0 methods load \"$REEL_TYPE\""))
        val activity = assertThrows(PatchException::class.java) { findActivityLikesOpen() }
        assertTrue(activity.message, activity.message!!.contains("0 methods load \"$ACTIVITY_CENTER_EMPTY\""))
    }

    @Test
    fun eachDeclaredBuildOpensLikedReelsAsAList() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                opens(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildOpensLikedReelsAsAListToo() {
        for (base in Fixtures.otherBuilds()) opens(base, base.parentFile.name)
    }

    /**
     * The classes loading [PHOTO_THUMBNAIL] or [ACTIVITY_CENTER_EMPTY] with everything the finders
     * read: the classes their methods make (the builder among them), the classes of the builder's
     * fields (the Your activity screen among them), the viewer's config and source, ImmutableList, and
     * the string pools they ask.
     */
    private fun opens(bundle: File, label: String) {
        val loading = (FixtureDex.classesLoading(bundle, PHOTO_THUMBNAIL) + FixtureDex.classesLoading(bundle, ACTIVITY_CENTER_EMPTY))
            .distinctBy { it.type }
        val instructions = loading.flatMap { it.methods }.flatMap { it.implementation?.instructions?.toList().orEmpty() }
        val calls = instructions.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        // 386614100 makes the Bloks open's builder in a static of its own (LX/0BUB;->A0g), 386614101 the activity's (LX/0248;->A0L).
        val made = (instructions.filter { it.opcode == Opcode.NEW_INSTANCE }.map { ((it as ReferenceInstruction).reference as TypeReference).type } +
            calls.filter { it.parameterTypes.map(Any::toString) == listOf(VIEWER_SOURCE, session) }.map { it.returnType })
            .filter { it.startsWith("L") }.toSet()
        val named = FixtureDex.classes(bundle, made + setOf(VIEWER_CONFIG, VIEWER_SOURCE, IMMUTABLE_LIST))
        val builders = named.values.filter { kept ->
            kept.methods.any { it.name == "<init>" && it.parameterTypes.map(Any::toString) == listOf(VIEWER_SOURCE, session) }
        }
        val builderTypes = builders.map { it.type }.toSet()
        val held = FixtureDex.classes(bundle, builders.flatMap { it.fields }.map { it.type }.filter { it.startsWith("L") }.toSet())
        // And the statics making a builder or building and opening one (LX/0252;->A13 on 386513440).
        val outlined = FixtureDex.classes(bundle, calls.filter { call ->
            call.returnType in builderTypes || call.parameterTypes.any { it.toString() in builderTypes }
        }.map { it.definingClass }.toSet() - builderTypes)
        val slice = (loading + named.values + held.values + outlined.values).distinctBy { it.type }
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, slice) + ImmutableClassDef.of(ExtensionDex.classDef(LIKED_REELS)))

        val bloks = findLikedReelsOpen()
        val activity = findActivityLikesOpen()
        assertEquals("$label: both opens build the same viewer", bloks.viewer, activity.viewer)
        assertCrossChecks(label, context, bloks, LIKED_SOURCE)
        assertCrossChecks(label, context, activity, ACTIVITY_CENTER_SOURCE)
        assertTrue("$label: the Bloks open loads what its tiles hand it",
            listOf(REEL_TYPE, PHOTO_THUMBNAIL, VIDEO_THUMBNAIL).all { it in bloks.open.texts() })
        assertTrue("$label: Your activity's open is the fetch's callback", ACTIVITY_CENTER_EMPTY in activity.open.texts())
        assertTrue("$label: Your activity's open sets the screen the reel came from",
            activity.open.implementation!!.instructions.any { it.opcode == Opcode.IPUT_OBJECT && it.text() == activity.viewer.screen })
        if ("386614099" in label) {
            val builder = bloks.viewer.builder
            assertEquals("LX/0qRx;->Aql", "${bloks.open.definingClass}->${bloks.open.name}")
            assertEquals(listOf(0, 2, 9), listOf(bloks.builderRegister, bloks.activity, bloks.context))
            assertNull(bloks.contextField)
            assertEquals("LX/0HXr;->A0F", "${activity.open.definingClass}->${activity.open.name}")
            assertEquals(listOf(6, 2, 0, 11), listOf(activity.builderRegister, activity.activity, activity.context, activity.self))
            assertEquals("LX/0HXr;->A00:LX/058J;", activity.contextField)
            assertEquals(
                LikedViewer(
                    builder = "LX/09C2;",
                    session = "$builder->A3n:$session",
                    mediaId = "$builder->A1n:Ljava/lang/String;",
                    mediaIds = "$builder->A0B:$IMMUTABLE_LIST",
                    screen = "$builder->A0T:LX/0lHT;",
                    likes = "LX/0lHT;->A06:LX/0lHT;",
                    listSource = "$VIEWER_SOURCE->A3E:$VIEWER_SOURCE",
                ),
                bloks.viewer,
            )
        }

        for (found in listOf(bloks, activity)) assertHooked(label, context, found)
        writeLikedReelsBridges(bloks.viewer)
        assertBridges(label, context, bloks.viewer)
    }

    /**
     * What the finder read off [found] is what Instagram's own code says: the open makes its builder
     * from [source], sets the reel and not the list, builds it and opens the config over an activity it
     * read from the Bloks context; the list source is TAGGED_MEDIA_VIEWER and the screen's Likes
     * constant is LIKES.
     */
    private fun assertCrossChecks(label: String, context: BytecodePatchContext, found: LikedReelsOpen, source: String) {
        val where = "$label, ${found.open.definingClass}->${found.open.name}"
        val viewer = found.viewer
        val stock = found.open.implementation!!.instructions.toList()
        val built = stock[found.build].text()!!
        val opener = (stock[found.build] as ReferenceInstruction).reference as MethodReference
        // Every Bloks open but 386614101's hands the builder to a static that builds it and opens the config (LX/0248;->A1A on 386614099).
        val outlined = !built.startsWith("${viewer.builder}->")
        val builderAt = if (outlined) opener.parameterTypes.indexOfFirst { it.toString() == viewer.builder } else 0
        if (outlined) {
            assertTrue("$where: hands the builder to a static opening it over an activity: $built",
                stock[found.build].opcode == Opcode.INVOKE_STATIC && opener.parameterTypes.first().toString() == "Landroidx/fragment/app/FragmentActivity;" && builderAt > 0)
            val body = context.classDefBy(opener.definingClass).methods.single {
                it.name == opener.name && it.parameterTypes.map(Any::toString) == opener.parameterTypes.map(Any::toString)
            }.implementation!!.instructions.toList()
            val buildIn = body.indexOfFirst { it.text()?.let { text -> text.startsWith("${viewer.builder}->") && text.endsWith("()$VIEWER_CONFIG") } == true }
            assertTrue("$where: which builds it: $opener", buildIn >= 0)
            val launchIn = (buildIn + 2 until body.size).map { body[it] }.first { it.opcode !in constants }
            assertTrue("$where: and opens the config over its activity", launchIn.text()!!.contains("(Landroidx/fragment/app/FragmentActivity;"))
            assertEquals("$where: the activity the open takes", found.activity, stock[found.build].registers().first())
        } else {
            assertTrue("$where: builds the builder: $built", built.endsWith(")$VIEWER_CONFIG"))
        }
        assertEquals("$where: from the builder's register", found.builderRegister, stock[found.build].registers()[builderAt])
        val sources = context.classDefBy(VIEWER_SOURCE)
        // 386614100's Bloks open and 386614101's activity open make it in a static of their own (LX/0BUB;->A0g, LX/0248;->A0L).
        val made = stock.indexOfFirst {
            it.text() == "${viewer.builder}-><init>($VIEWER_SOURCE$session)V" ||
                it.opcode == Opcode.INVOKE_STATIC && it.text()?.endsWith("($VIEWER_SOURCE$session)${viewer.builder}") == true
        }
        assertTrue("$where: makes the builder from a source and a session", made > 0)
        val sourceRead = stock.subList(0, made).last { it.opcode == Opcode.SGET_OBJECT && it.text()!!.startsWith("$VIEWER_SOURCE->") }.text()!!
        assertEquals("$where: opened as $source", source,
            enumConstantName(sources, ImmutableFieldReference(VIEWER_SOURCE, sourceRead.substringAfter("->").substringBefore(':'), VIEWER_SOURCE)))
        val list = viewer.listSource.substringAfter("->").substringBefore(':')
        assertEquals("$where: the list viewer", LIST_SOURCE, enumConstantName(sources, ImmutableFieldReference(VIEWER_SOURCE, list, VIEWER_SOURCE)))
        assertTrue("$where: the open sets the reel", stock.any { it.opcode == Opcode.IPUT_OBJECT && it.text() == viewer.mediaId })
        assertTrue("$where: and not the list", stock.none { it.text() == viewer.mediaIds })
        assertTrue("$where: the reels are a list", viewer.mediaIds.endsWith(":$IMMUTABLE_LIST"))
        assertTrue("$where: the builder's session", viewer.session.startsWith("${viewer.builder}->") && viewer.session.endsWith(":$session"))
        val screen = viewer.screen.substringAfter(':')
        assertTrue("$where: the builder's screen", viewer.screen.startsWith("${viewer.builder}->"))
        assertTrue("$where: and its Likes", viewer.likes.startsWith("$screen->") && viewer.likes.endsWith(":$screen"))
        assertEquals("$where: the screen's Likes", LIKES_SCREEN, enumConstantName(context.classDefBy(screen),
            ImmutableFieldReference(screen, viewer.likes.substringAfter("->").substringBefore(':'), screen)))

        if (!outlined) {
            val launch = (found.build + 2 until stock.size).map { stock[it] }.first { it.opcode !in constants }
            assertTrue("$where: a launch over the activity", launch.text()!!.contains("(Landroidx/fragment/app/FragmentActivity;"))
            assertEquals("$where: the activity the launch takes", found.activity, launch.registers().first())
        }
        val activityAt = (0 until found.build).last { (stock[it] as? OneRegisterInstruction)?.registerA == found.activity &&
            stock[it].opcode == Opcode.MOVE_RESULT_OBJECT }
        val read = stock[activityAt - 1]
        assertTrue("$where: read from the Bloks context", read.text()!!.endsWith(")Landroidx/fragment/app/FragmentActivity;"))
        val handed = (read as FiveRegisterInstruction).registerC
        val field = found.contextField
        if (field == null) {
            assertEquals("$where: the context is the parameter it was read from", handed, found.context)
            assertTrue("$where: a parameter", found.context >= found.open.implementation!!.registerCount - found.open.parameterTypes.size)
        } else {
            val fieldRead = stock.subList(0, activityAt - 1).last { (it as? TwoRegisterInstruction)?.registerA == handed }
            assertEquals("$where: the context was read from the open's own field", Opcode.IGET_OBJECT, fieldRead.opcode)
            assertEquals("$where: that field", field, fieldRead.text())
            assertEquals("$where: of this", found.self, (fieldRead as TwoRegisterInstruction).registerB)
            assertEquals("$where: this", found.open.implementation!!.registerCount - found.open.parameterTypes.size - 1, found.self)
        }
    }

    /**
     * After the hook, the open asks [LIKED_REELS_OPENED] once, right where it built the builder, with
     * the builder, the activity and the context, read again first when it came from a field, and builds
     * what comes back, cast to the builder. Nothing jumps into the hook, and Instagram's code is kept.
     */
    private fun assertHooked(label: String, context: BytecodePatchContext, found: LikedReelsOpen) {
        val open = found.open
        val where = "$label, ${open.definingClass}->${open.name}"
        val stock = open.implementation!!.instructions.toList()
        PatchContexts.on(context) { hookLikedReelsOpen(found) }
        val takes = open.parameterTypes.map(Any::toString)
        val hooked = context.mutableClassDefBy(open.definingClass).methods
            .single { it.name == open.name && it.parameterTypes.map(Any::toString) == takes }
        val code = hooked.implementation!!.instructions.toList()

        val read = if (found.contextField != null) 1 else 0
        val at = found.build + read
        val asks = code.indices.filter { code[it].text() == LIKED_REELS_OPENED }
        assertEquals("$where: asked once, where the build was", listOf(at), asks)
        if (read == 1) {
            val again = code[found.build]
            assertEquals("$where: the context read again", Opcode.IGET_OBJECT, again.opcode)
            assertEquals("$where: from the open's field", found.contextField, again.text())
            assertEquals("$where: into the free local", found.context, (again as TwoRegisterInstruction).registerA)
            assertEquals("$where: of this", found.self, again.registerB)
        }
        assertEquals("$where: a static call", Opcode.INVOKE_STATIC, code[at].opcode)
        val ask = code[at] as FiveRegisterInstruction
        assertEquals("$where: handed the builder, the activity and the Bloks context",
            listOf(found.builderRegister, found.activity, found.context), listOf(ask.registerC, ask.registerD, ask.registerE).take(ask.registerCount))
        assertEquals("$where: its answer", Opcode.MOVE_RESULT_OBJECT, code[at + 1].opcode)
        assertEquals("$where: replaces the builder", found.builderRegister, (code[at + 1] as OneRegisterInstruction).registerA)
        assertEquals("$where: cast back", Opcode.CHECK_CAST, code[at + 2].opcode)
        assertEquals("$where: to the builder", found.viewer.builder, code[at + 2].text())
        assertEquals("$where: on the builder", found.builderRegister, (code[at + 2] as OneRegisterInstruction).registerA)
        assertEquals("$where: then built", stock[found.build].text(), code[at + 3].text())
        assertEquals("$where: the answer is what's built", stock[found.build].registers(), code[at + 3].registers())
        assertTrue("$where: the builder's register", found.builderRegister in code[at + 3].registers())
        val targets = code.filterIsInstance<BuilderOffsetInstruction>().filter { it.opcode in branches }.map { it.target.location.index }
        assertTrue("$where: no jump skips into the hook", targets.none { it in found.build + 1..at + 3 })
        val added = (found.build until at + 3).toSet()
        assertEquals("$where: Instagram's code is kept", stock.map { it.kind() }, code.filterIndexed { index, _ -> index !in added }.map { it.kind() })
    }

    /** The bridges read the tapped reel and the screen, and make the list viewer, with what the finders found. */
    private fun assertBridges(label: String, context: BytecodePatchContext, viewer: LikedViewer) {
        val bridges = context.mutableClassDefBy(LIKED_REELS).methods.associateBy { it.name }
        assertEquals("$label: the tapped reel", listOf(viewer.builder, viewer.mediaId),
            bridges.getValue("viewerMediaId").visible().mapNotNull { it.text() })

        val screen = bridges.getValue("otherScreen")
        val asked = screen.implementation!!.instructions.toList()
        assertEquals("$label: the builder's screen against Likes", listOf(viewer.builder, viewer.screen, viewer.likes), asked.mapNotNull { it.text() })
        assertEquals(
            "$label: no screen or Likes answers 0, another screen 1",
            listOf(
                Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.IF_EQZ, Opcode.SGET_OBJECT, Opcode.IF_EQ,
                Opcode.CONST_4, Opcode.RETURN, Opcode.CONST_4, Opcode.RETURN,
            ),
            asked.map { it.opcode },
        )
        val read = (asked[1] as TwoRegisterInstruction).registerA
        assertEquals("$label: the screen read is what's checked for none", read, (asked[2] as OneRegisterInstruction).registerA)
        val compared = asked[4] as TwoRegisterInstruction
        assertEquals("$label: and against Likes", listOf(read, (asked[3] as OneRegisterInstruction).registerA),
            listOf(compared.registerA, compared.registerB))
        assertEquals("$label: both land on the 0", listOf(7, 7), listOf(asked[2], asked[4]).map { (it as BuilderOffsetInstruction).target.location.index })
        assertEquals("$label: another screen, then Likes or none", listOf(1, 0), listOf(asked[5], asked[7]).map { (it as NarrowLiteralInstruction).narrowLiteral })
        assertEquals("$label: each returned", listOf(asked[5], asked[7]).map { (it as OneRegisterInstruction).registerA },
            listOf(asked[6], asked[8]).map { (it as OneRegisterInstruction).registerA })

        val method = bridges.getValue("likedViewer")
        val liked = method.visible()
        assertEquals(
            "$label: a new builder from the list source and the old one's session, with its reel, paging the reels",
            listOf(viewer.builder, viewer.builder, viewer.listSource, viewer.session, "${viewer.builder}-><init>($VIEWER_SOURCE$session)V",
                viewer.mediaId, viewer.mediaId, "$IMMUTABLE_LIST->copyOf(Ljava/util/Collection;)$IMMUTABLE_LIST", viewer.mediaIds),
            liked.mapNotNull { it.text() },
        )
        val made = (liked.first { it.opcode == Opcode.NEW_INSTANCE } as OneRegisterInstruction).registerA
        val handedBuilder = method.implementation!!.registerCount - 2
        val (reelRead, reelWrite) = liked.filter { it.text() == viewer.mediaId }.map { it as TwoRegisterInstruction }
        assertEquals("$label: the reel read and written", listOf(Opcode.IGET_OBJECT, Opcode.IPUT_OBJECT), listOf(reelRead.opcode, reelWrite.opcode))
        assertEquals("$label: from the old builder", handedBuilder, reelRead.registerB)
        assertEquals("$label: into the new one", made, reelWrite.registerB)
        assertEquals("$label: as it is", reelRead.registerA, reelWrite.registerA)
        val copy = liked.single { it.text()?.contains("->copyOf(") == true } as FiveRegisterInstruction
        val handed = method.implementation!!.registerCount - 1
        assertEquals("$label: copies the reels handed in", listOf(handed), listOf(copy.registerC).take(copy.registerCount))
        val kept = liked.single { it.text() == viewer.mediaIds } as TwoRegisterInstruction
        val result = liked[liked.indexOf(copy as Instruction) + 1]
        assertEquals("$label: the copy's answer", Opcode.MOVE_RESULT_OBJECT, result.opcode)
        assertEquals("$label: the copy is what's kept", (result as OneRegisterInstruction).registerA, kept.registerA)
        assertEquals("$label: in the new builder", made, kept.registerB)
        assertEquals("$label: answered", Opcode.RETURN_OBJECT, liked.last().opcode)
        assertEquals("$label: the new builder", made, (liked.last() as OneRegisterInstruction).registerA)
    }

    private fun Instruction.kind(): Opcode = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode

    private fun Instruction.text(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Instruction.registers(): List<Int> = when (this) {
        is RegisterRangeInstruction -> List(registerCount) { startRegister + it }
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        else -> emptyList()
    }

    private fun Method.texts(): List<String> = implementation!!.instructions.mapNotNull { it.text() }

    private fun Method.visible(): List<Instruction> = implementation!!.instructions.filter { it.opcode != Opcode.NOP }
}
