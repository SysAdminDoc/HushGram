/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 *
 * Most of these tests are jizzy002's, from PR #1040:
 * https://github.com/SysAdminDoc/HushGram/pull/1040
 */
package app.morphe.patches.instagram.download.direct

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.direct.keep.MEDIA_ITEM_KEY
import app.morphe.patches.instagram.direct.keep.SENT_BY_VIEWER
import app.morphe.patches.instagram.direct.keep.VIEW_MODE
import app.morphe.patches.instagram.direct.keep.VISUAL_MEDIA_KEY
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA as MEDIA
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Save chat photos and videos: the extension holds its offer hook and bridge stubs, the patch
 * fills the plain-media and visual-media bridges from Instagram's parser, and missing anchors fail
 * before anything changes. No view mode is read: a view mode can't tell a photo sent to be viewed
 * once from one Keep in chat kept.
 */
class SaveDmMediaHookTest {
    @Test
    fun theOfferHookAndStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(DM_MEDIA_SAVE).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (method in listOf(
            OFFER_DM_MEDIA,
            "$DM_MEDIA_SAVE->hasPlainMedia(Ljava/lang/Object;)Z",
            "$DM_MEDIA_SAVE->visualMedia(Ljava/lang/Object;)Ljava/lang/Object;",
            "$DM_MEDIA_SAVE->plainMedia(Ljava/lang/Object;)Ljava/lang/Object;",
            "$DM_MEDIA_SAVE->save(Landroid/content/Context;Ljava/lang/Object;)Z",
        )) {
            assertTrue("$method is not in the extension: $declared", method in declared)
        }
        assertTrue("the extension still reads a view mode: $declared", declared.none { "ViewMode" in it })
    }

    @Test
    fun theStubsReadWhatTheMessageAndVisualMediaParsersWrite() {
        val context = context()
        context.applyDmMediaReads(context.findDmMediaReads())

        val hasPlain = context.method(DM_MEDIA_SAVE, "hasPlainMedia").instructions()
        assertTrue(hasPlain.any { it.opcode == Opcode.INSTANCE_OF && it.referenceText() == MESSAGE })
        assertEquals(listOf("$MESSAGE->media:$MEDIA"), hasPlain.filter { it.opcode == Opcode.IGET_OBJECT }.map { it.referenceText() })

        val visual = context.method(DM_MEDIA_SAVE, "visualMedia").instructions()
        assertTrue(visual.any { it.opcode == Opcode.INSTANCE_OF && it.referenceText() == MESSAGE })
        assertEquals(
            listOf("$MESSAGE->visual:$VISUAL_MEDIA", "$MESSAGE->item:$VISUAL_MEDIA"),
            visual.filter { it.opcode == Opcode.IGET_OBJECT }.map { it.referenceText() },
        )

        // The photo or video itself, which a chat folder's save fetches (#1264).
        val plain = context.method(DM_MEDIA_SAVE, "plainMedia").instructions()
        assertTrue(plain.any { it.opcode == Opcode.INSTANCE_OF && it.referenceText() == MESSAGE })
        assertEquals(listOf("$MESSAGE->media:$MEDIA"), plain.filter { it.opcode == Opcode.IGET_OBJECT }.map { it.referenceText() })
        assertEquals(Opcode.RETURN_OBJECT, plain.last().opcode)
    }

    @Test
    fun aMissingOrMismatchedPlainMediaFieldFailsThePatch() {
        refuses("doesn't load \"media\" once") {
            context(includePlainMedia = false).findDmMediaReads()
        }
        refuses("isn't $MEDIA") {
            context(plainMediaType = "Ljava/lang/String;").findDmMediaReads()
        }
    }

    @Test
    fun eachDeclaredBuildFindsDmMediaReadsAndHooksMenuOnce() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                val MEDIA = FixtureDex.models(bundle).media
                val holding = (
                    listOf(MESSAGE_MENU, SAVE_ACTION, "url_expire_at_secs").flatMap { FixtureDex.classesHolding(bundle, it) } +
                        FixtureDex.classesLoading(bundle, MEDIA_ITEM_KEY) + FixtureDex.classesLoading(bundle, "seen_user_ids") +
                        FixtureDex.classesLoading(bundle, "is_sent_by_viewer")
                    ).distinctBy { it.type }
                val actions = holding.flatMap { it.methods }
                    .filter { m -> m.instructions().any { (it.reference() as? StringReference)?.string == MESSAGE_MENU } }
                    .flatMap { it.instructions() }
                    .filter { it.opcode == Opcode.SGET_OBJECT }
                    .mapNotNull { (it.reference() as? FieldReference)?.takeIf { f -> f.definingClass == f.type }?.type }
                    .filter { type -> holding.none { it.type == type } }
                    .toSet()
                val held = FixtureDex.withStringPools(bundle, holding + FixtureDex.classes(bundle, actions).values).distinctBy { it.type }
                val dmExtension = ExtensionDex.classDef(DM_MEDIA_SAVE)
                val menuExtension = ExtensionDex.classDef(DIRECT_SAVE_MENU)
                val (messageType, flag) = PatchContexts.of(held + dmExtension + menuExtension).findSaveFlag()
                val model = flag.definingClass
                val builders = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it == model } }) { method ->
                    method.instructions().any { it.opcode == Opcode.NEW_INSTANCE && (it.reference() as TypeReference).type == model }
                }.map { it.definingClass }.distinct()
                val ancestors = generateSequence(messageType) { type ->
                    FixtureDex.classes(bundle, setOf(type)).values.singleOrNull()?.superclass?.takeIf { it != "Ljava/lang/Object;" }
                }.toList()
                val extra = FixtureDex.classes(bundle, (builders + model + ancestors).toSet()).values
                val context = PatchContexts.of((held + extra).distinctBy { it.type } + dmExtension + menuExtension)

                val reads = context.findDmMediaReads()
                context.hookDirectSaveMenu()
                context.hookDirectSaveMenu() // Idempotent when both voice and DM media patches run.
                context.applyDmMediaReads(reads)

                val hookedCount = builders.sumOf { builderType ->
                    context.mutableClassDefBy(builderType).methods.sumOf { m ->
                        m.instructions().count { it.referenceText() == OFFER_DIRECT_SAVE }
                    }
                }
                assertEquals("${bundle.name}: offer hook added once", 1, hookedCount)
                assertEquals("${bundle.name}: plainMedia type", MEDIA, reads.plainMedia.type)
                assertTrue("${bundle.name}: hasPlainMedia patched",
                    context.method(DM_MEDIA_SAVE, "hasPlainMedia").instructions().any { it.opcode == Opcode.IGET_OBJECT })
                assertTrue("${bundle.name}: visualMedia patched",
                    context.method(DM_MEDIA_SAVE, "visualMedia").instructions().any { it.opcode == Opcode.IGET_OBJECT })
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    private fun refuses(reason: String, block: () -> Unit) {
        val refusal = assertThrows(PatchException::class.java) { block() }
        assertTrue("refused for another reason: ${refusal.message}", refusal.message.orEmpty().contains(reason))
    }

    private fun BytecodePatchContext.method(type: String, name: String): Method =
        mutableClassDefBy(type).methods.single { it.name == name }

    private fun Method.instructions(): List<Instruction> = implementation?.instructions?.toList().orEmpty()
    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference
    private fun Instruction.referenceText(): String? = reference()?.toString()

    private companion object {
        const val MENU = "Lfixture/ThreadFragment;"
        const val ACTION = "Lfixture/SaveMediaAction;"
        const val MODEL = "Lfixture/MenuModel;"
        const val MESSAGE = "Lfixture/Message;"
        const val VISUAL_MEDIA = "Lfixture/VisualMedia;"
        const val VISUAL_PARSER = "Lfixture/VisualMediaParser;"
        const val MESSAGE_PARSER = "Lfixture/MessageParser;"
        const val READER = "Lfixture/JsonReader;"
        const val PUBLIC_FINAL = 0x0011
        const val PUBLIC_STATIC = 0x0009

        fun context(includePlainMedia: Boolean = true, plainMediaType: String = MEDIA) = PatchContexts.of(
            listOf(
                menu(),
                action(),
                model(),
                visualMediaParser(),
                messageParser(includePlainMedia, plainMediaType),
                ExtensionDex.classDef(DM_MEDIA_SAVE),
            ),
        )

        fun menu(): ClassDef {
            val body = """
                const-string v1, "$MESSAGE_MENU"
                invoke-virtual { v2, v1 }, Lfixture/Cache;->find(Ljava/lang/String;)$MESSAGE
                move-result-object v3
                iget-boolean v0, p2, $MODEL->canSave:Z
                if-eqz v0, :end
                sget-object v1, $ACTION->INSTANCE:$ACTION
                invoke-static { v1 }, Lfixture/Rows;->add(Ljava/lang/Object;)V
                :end
                return-void
            """
            return ImmutableClassDef(
                MENU, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null,
                listOf(method(MENU, "show", listOf("Landroid/graphics/PointF;", MODEL), 6, body, PUBLIC_FINAL)),
            )
        }

        fun action(): ClassDef = ImmutableClassDef(
            ACTION, PUBLIC_FINAL, "Ljava/lang/Object;", null, null, null,
            listOf(ImmutableField(ACTION, "INSTANCE", ACTION, PUBLIC_STATIC or AccessFlags.FINAL.value, null, null, null)),
            listOf(method(ACTION, "toString", emptyList(), 2, "const-string v0, \"$SAVE_ACTION\"\nreturn-object v0", PUBLIC_FINAL, "Ljava/lang/String;")),
        )

        fun model(): ClassDef = ImmutableClassDef(
            MODEL, PUBLIC_FINAL, "Ljava/lang/Object;", null, null, null,
            listOf(ImmutableField(MODEL, "canSave", "Z", PUBLIC_FINAL, null, null, null)),
            emptyList(),
        )

        fun visualMediaParser(): ClassDef {
            val body = """
                const-string v0, "seen_count"
                const-string v0, "url_expire_at_secs"
                const-string v0, "expiring_media_action_summary"
                const-string v0, "seen_user_ids"
                const-string v0, "$VIEW_MODE"
                invoke-virtual { p1 }, $READER->text()Ljava/lang/String;
                move-result-object v1
                new-instance v2, $VISUAL_MEDIA
                invoke-direct { v2 }, $VISUAL_MEDIA-><init>()V
                iput-object v1, v2, $VISUAL_MEDIA->viewMode:Ljava/lang/String;
                return-object v2
            """
            return ImmutableClassDef(
                VISUAL_PARSER, PUBLIC_FINAL, "Ljava/lang/Object;", null, null, null, null,
                listOf(method(VISUAL_PARSER, "parse", listOf(READER), 4, body, PUBLIC_STATIC, "Ljava/lang/Object;")),
            )
        }

        fun messageParser(includePlainMedia: Boolean, plainMediaType: String): ClassDef {
            val plain = if (includePlainMedia) {
                """
                const-string v0, "media"
                invoke-virtual { p1 }, $READER->obj()Ljava/lang/Object;
                move-result-object v1
                iput-object v1, v2, $MESSAGE->media:$plainMediaType
                """
            } else {
                ""
            }
            val body = """
                new-instance v2, $MESSAGE
                invoke-direct { v2 }, $MESSAGE-><init>()V
                const-string v0, "raven_media"
                const-string v0, "$SENT_BY_VIEWER"
                const-string v0, "$VISUAL_MEDIA_KEY"
                invoke-virtual { p1 }, $READER->obj()Ljava/lang/Object;
                move-result-object v1
                iput-object v1, v2, $MESSAGE->visual:$VISUAL_MEDIA
                const-string v0, "$MEDIA_ITEM_KEY"
                invoke-virtual { p1 }, $READER->obj()Ljava/lang/Object;
                move-result-object v1
                iput-object v1, v2, $MESSAGE->item:$VISUAL_MEDIA
                $plain
                return-object v2
            """
            return ImmutableClassDef(
                MESSAGE_PARSER, PUBLIC_FINAL, "Ljava/lang/Object;", null, null, null, null,
                listOf(method(MESSAGE_PARSER, "parse", listOf(READER), 4, body, PUBLIC_STATIC, "Ljava/lang/Object;")),
            )
        }

        fun method(
            type: String,
            name: String,
            parameters: List<String>,
            registers: Int,
            body: String,
            access: Int,
            returns: String = "V",
        ): Method {
            val mutable = MutableMethod(
                ImmutableMethod(
                    type,
                    name,
                    parameters.map { ImmutableMethodParameter(it, null, null) },
                    returns,
                    access,
                    null,
                    null,
                    ImmutableMethodImplementation(registers, emptyList(), null, null),
                ),
            ).apply { addInstructionsWithLabels(0, body.trimIndent()) }
            return ImmutableMethod.of(mutable)
        }
    }
}
