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
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Swipe through liked reels (#1143): the Likes grid's open hands the extension its viewer's builder
 * right before building it, with the activity and the Bloks context, and builds what comes back; the
 * list viewer bridge makes TAGGED_MEDIA_VIEWER's builder with the session, every field the open set
 * and the reels.
 */
class SwipeLikedReelsHookTest {
    private val session = "Lcom/instagram/common/session/UserSession;"
    private val branches = setOf(
        Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32, Opcode.IF_EQ, Opcode.IF_NE, Opcode.IF_LT, Opcode.IF_GE, Opcode.IF_GT,
        Opcode.IF_LE, Opcode.IF_EQZ, Opcode.IF_NEZ, Opcode.IF_LTZ, Opcode.IF_GEZ, Opcode.IF_GTZ, Opcode.IF_LEZ,
    )
    private val reads = setOf(
        Opcode.IGET, Opcode.IGET_OBJECT, Opcode.IGET_BOOLEAN, Opcode.IGET_BYTE, Opcode.IGET_CHAR, Opcode.IGET_SHORT,
    )
    private val writes = setOf(
        Opcode.IPUT, Opcode.IPUT_OBJECT, Opcode.IPUT_BOOLEAN, Opcode.IPUT_BYTE, Opcode.IPUT_CHAR, Opcode.IPUT_SHORT,
    )

    /** The hook and the bridges the patch writes are in the LikedReels the bundle ships, public and static. */
    @Test
    fun theHookAndBridgesAreInTheExtension() {
        val declared = ExtensionDex.classDef(LIKED_REELS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        val wanted = listOf(
            LIKED_REELS_OPENED.substringAfter("->"),
            "viewerMediaId(Ljava/lang/Object;)Ljava/lang/String;",
            "likedViewer(Ljava/lang/Object;Ljava/util/List;)Ljava/lang/Object;",
        )
        for (hook in wanted) assertTrue("$hook is not in the extension: $declared", hook in declared)
    }

    @Test
    fun aBuildWithoutTheLikesOpenFailsBeforeAnythingChanges() {
        val context = PatchContexts.of(listOf(ImmutableClassDef.of(ExtensionDex.classDef(LIKED_REELS))))
        val failure = assertThrows(PatchException::class.java) { context.findLikedReelsOpen() }
        assertTrue(failure.message, failure.message!!.contains("0 methods load \"$REEL_TYPE\""))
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
     * The classes loading [PHOTO_THUMBNAIL] with everything the finder reads: the classes their
     * methods make (the builder among them), the viewer's config and source, ImmutableList, and the
     * string pools they ask.
     */
    private fun opens(bundle: File, label: String) {
        val loading = FixtureDex.classesLoading(bundle, PHOTO_THUMBNAIL)
        val made = loading.flatMap { it.methods }.flatMap { method ->
            method.implementation?.instructions?.toList().orEmpty().filter { it.opcode == Opcode.NEW_INSTANCE }
                .map { ((it as ReferenceInstruction).reference as TypeReference).type }
        }.filter { it.startsWith("L") }.toSet()
        val named = FixtureDex.classes(bundle, made + setOf(VIEWER_CONFIG, VIEWER_SOURCE, IMMUTABLE_LIST))
        val slice = (loading + named.values).distinctBy { it.type }
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, slice) + ImmutableClassDef.of(ExtensionDex.classDef(LIKED_REELS)))

        val found = context.findLikedReelsOpen()
        val open = found.open
        val stock = open.implementation!!.instructions.toList()
        assertCrossChecks(label, context, found, stock)

        context.hookLikedReelsOpen(found)
        val takes = open.parameterTypes.map(Any::toString)
        val hooked = context.mutableClassDefBy(open.definingClass).methods
            .single { it.name == open.name && it.parameterTypes.map(Any::toString) == takes }
        val code = hooked.implementation!!.instructions.toList()

        val asks = code.indices.filter { code[it].text() == LIKED_REELS_OPENED }
        assertEquals("$label: asked once, where the build was", listOf(found.build), asks)
        assertEquals("$label: a static call", Opcode.INVOKE_STATIC, code[found.build].opcode)
        val ask = code[found.build] as FiveRegisterInstruction
        assertEquals("$label: handed the builder, the activity and the Bloks context",
            listOf(found.builderRegister, found.activity, found.bloks), listOf(ask.registerC, ask.registerD, ask.registerE).take(ask.registerCount))
        assertEquals("$label: its answer", Opcode.MOVE_RESULT_OBJECT, code[found.build + 1].opcode)
        assertEquals("$label: replaces the builder", found.builderRegister, (code[found.build + 1] as OneRegisterInstruction).registerA)
        assertEquals("$label: cast back", Opcode.CHECK_CAST, code[found.build + 2].opcode)
        assertEquals("$label: to the builder", found.builder, code[found.build + 2].text())
        assertEquals("$label: on the builder", found.builderRegister, (code[found.build + 2] as OneRegisterInstruction).registerA)
        assertEquals("$label: then built", stock[found.build].text(), code[found.build + 3].text())
        assertEquals("$label: the answer is what's built", found.builderRegister, (code[found.build + 3] as FiveRegisterInstruction).registerC)
        val targets = code.filterIsInstance<BuilderOffsetInstruction>().filter { it.opcode in branches }.map { it.target.location.index }
        assertTrue("$label: no jump skips the hook", targets.none { it in found.build + 1..found.build + 3 })
        val added = setOf(found.build, found.build + 1, found.build + 2)
        assertEquals("$label: Instagram's code is kept", stock.map { it.kind() }, code.filterIndexed { at, _ -> at !in added }.map { it.kind() })

        assertBridges(label, context, found)
    }

    /**
     * What the finder read is what Instagram's own code says: the open makes its builder from
     * FEED_LIKED, sets the reel and not the list, and opens the config over an activity; the list
     * source is TAGGED_MEDIA_VIEWER. On 386421780 every name is pinned to the dex.
     */
    private fun assertCrossChecks(label: String, context: BytecodePatchContext, found: LikedReelsOpen, stock: List<Instruction>) {
        val strings = stock.mapNotNull { it.text() }
        for (loaded in listOf(REEL_TYPE, PHOTO_THUMBNAIL, VIDEO_THUMBNAIL)) assertTrue("$label: loads $loaded", loaded in strings)
        val built = stock[found.build].text()!!
        assertTrue("$label: builds the builder: $built", built.startsWith("${found.builder}->") && built.endsWith(")$VIEWER_CONFIG"))
        val sources = context.classDefBy(VIEWER_SOURCE)
        val made = stock.indexOfFirst { it.text() == "${found.builder}-><init>($VIEWER_SOURCE$session)V" }
        assertTrue("$label: makes the builder from a source and a session", made > 0)
        val source = stock.subList(0, made).last { it.opcode == Opcode.SGET_OBJECT && it.text()!!.startsWith("$VIEWER_SOURCE->") }.text()!!
        assertEquals("$label: opened as a liked reel", LIKED_SOURCE,
            enumConstantName(sources, ImmutableFieldReference(VIEWER_SOURCE, source.substringAfter("->").substringBefore(':'), VIEWER_SOURCE)))
        val list = found.listSource.substringAfter("->").substringBefore(':')
        assertEquals("$label: the list viewer", LIST_SOURCE, enumConstantName(sources, ImmutableFieldReference(VIEWER_SOURCE, list, VIEWER_SOURCE)))
        assertTrue("$label: the open sets the reel", stock.any { it.opcode == Opcode.IPUT_OBJECT && it.text() == found.mediaId })
        assertTrue("$label: and not the list", stock.none { it.text() == found.mediaIds })
        assertTrue("$label: the reels are a list", found.mediaIds.endsWith(":$IMMUTABLE_LIST"))
        assertTrue("$label: the builder's session", found.session.startsWith("${found.builder}->") && found.session.endsWith(":$session"))
        assertTrue("$label: a launch over the activity", stock[found.build + 2].text()!!.contains("(Landroidx/fragment/app/FragmentActivity;"))
        if ("386421780" in label) {
            val builder = found.builder
            assertEquals("LX/0OtG;->A00", "${found.open.definingClass}->${found.open.name}")
            assertEquals("LX/04YX;", builder)
            assertEquals(listOf(0, 2, 9), listOf(found.builderRegister, found.activity, found.bloks))
            assertEquals(listOf("$builder->A1n:Ljava/lang/String;", "$builder->A0B:$IMMUTABLE_LIST", "$builder->A3l:$session"),
                listOf(found.mediaId, found.mediaIds, found.session))
            assertEquals(listOf("$builder->A1n:Ljava/lang/String;", "$builder->A35:Z"), found.copied)
            assertEquals("$VIEWER_SOURCE->A3D:$VIEWER_SOURCE", found.listSource)
        }
    }

    /** The bridges read the tapped reel and make the list viewer with what the finder found. */
    private fun assertBridges(label: String, context: BytecodePatchContext, found: LikedReelsOpen) {
        val bridges = context.mutableClassDefBy(LIKED_REELS).methods.associateBy { it.name }
        assertEquals("$label: the tapped reel", listOf(found.builder, found.mediaId),
            bridges.getValue("viewerMediaId").visible().mapNotNull { it.text() })

        val method = bridges.getValue("likedViewer")
        val liked = method.visible()
        assertEquals(
            "$label: a new builder from the list source and the old one's session, with what the open set, paging the reels",
            listOf(found.builder, found.builder, found.listSource, found.session, "${found.builder}-><init>($VIEWER_SOURCE$session)V") +
                found.copied.flatMap { listOf(it, it) } + listOf("$IMMUTABLE_LIST->copyOf(Ljava/util/Collection;)$IMMUTABLE_LIST", found.mediaIds),
            liked.mapNotNull { it.text() },
        )
        val made = (liked.first { it.opcode == Opcode.NEW_INSTANCE } as OneRegisterInstruction).registerA
        for (field in found.copied) {
            val (read, write) = liked.filter { it.text() == field }
            assertTrue("$label: $field read from the old builder", read.opcode in reads)
            assertTrue("$label: $field written to the new one", write.opcode in writes)
            assertEquals("$label: $field into the new builder", made, (write as TwoRegisterInstruction).registerB)
            assertEquals("$label: $field copied as it is", (read as TwoRegisterInstruction).registerA, write.registerA)
            if (field.endsWith(":Z")) assertEquals("$label: $field is a boolean", Opcode.IPUT_BOOLEAN, write.opcode)
        }
        val copy = liked.single { it.text()?.contains("->copyOf(") == true } as FiveRegisterInstruction
        val handed = method.implementation!!.registerCount - 1
        assertEquals("$label: copies the reels handed in", listOf(handed), listOf(copy.registerC).take(copy.registerCount))
        val kept = liked.single { it.text() == found.mediaIds } as TwoRegisterInstruction
        val result = liked[liked.indexOf(copy as Instruction) + 1]
        assertEquals("$label: the copy's answer", Opcode.MOVE_RESULT_OBJECT, result.opcode)
        assertEquals("$label: the copy is what's kept", (result as OneRegisterInstruction).registerA, kept.registerA)
        assertEquals("$label: in the new builder", made, kept.registerB)
        assertEquals("$label: answered", Opcode.RETURN_OBJECT, liked.last().opcode)
        assertEquals("$label: the new builder", made, (liked.last() as OneRegisterInstruction).registerA)
    }

    private fun Instruction.kind(): Opcode = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode

    private fun Instruction.text(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Method.visible(): List<Instruction> = implementation!!.instructions.filter { it.opcode != Opcode.NOP }
}
