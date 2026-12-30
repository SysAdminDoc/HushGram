/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download.story

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.download.FLATTENED_MUSIC_INFO
import app.morphe.patches.instagram.download.INSTAGRAM_MEDIA
import app.morphe.patches.instagram.download.PANDO_FLATTENED_MUSIC_INFO
import app.morphe.patches.instagram.download.stickerMusicBridges
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Save stories with their song (#1112): the story editor's render and its gallery save's callback, in each declared build. */
class StorySongSaveHookTest {
    /** The hooks the patch writes are in the StorySongSave the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(STORY_SONG_SAVE).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(SONG_SAVING, SONG_SAVED)) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    /**
     * In each declared build the editor's render (LX/042P.A07 on 386614099) hands its composition to the extension
     * first thing, from the composition's own register, and the gallery save's callback (LX/0NNq.onSuccess) hands
     * the saved file's path over first thing. The rest of both bodies is Instagram's, and the four music bridges
     * read the sticker's song through its interface.
     */
    @Test
    fun eachDeclaredBuildTakesTheRenderAndTheGallerySave() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every 460 build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val label = if (bundle.extension == "apks") bundle.name else bundle.parentFile.name
            val editors = FixtureDex.classesLoading(bundle, PHOTO_EDITOR_STRING)
            val used = editors.flatMap { it.usedTypes() }.toSet() + setOf(FLATTENED_MUSIC_INFO, PANDO_FLATTENED_MUSIC_INFO)
            val slice = editors + FixtureDex.classes(bundle, used).values
            val context = PatchContexts.of(
                (FixtureDex.withStringPools(bundle, slice.distinctBy { it.type }) + ExtensionDex.classDef(INSTAGRAM_MEDIA))
                    .map { ImmutableClassDef.of(it) }.distinctBy { it.type },
            )

            val sites = findStorySongSites()
            assertEquals("$label: the render takes the story's Bitmap first", "Landroid/graphics/Bitmap;", sites.save.parameterTypes.first().toString())
            assertEquals("$label: the saved file's path", listOf("Ljava/lang/String;"), sites.saved.parameterTypes.map(Any::toString))
            val renderBefore = sites.save.code()
            val savedBefore = sites.saved.code()
            val writeBridges = stickerMusicBridges("test")
            writeBridges()
            saveStoriesWithTheirSong(sites)

            val render = context.mutableClassDefBy(sites.save.definingClass).methods.single {
                it.name == sites.save.name && it.parameterTypes.map(Any::toString) == sites.save.parameterTypes.map(Any::toString)
            }
            val renderCode = render.code()
            assertEquals("$label: one call goes in", renderBefore.size + 1, renderCode.size)
            assertEquals("$label: the composition goes in first", SONG_SAVING, renderCode[0].referenceText())
            val handed = renderCode[0] as RegisterRangeInstruction
            assertEquals("$label: the composition's own register", render.parameterRegisterNumber(sites.composition), handed.startRegister)
            assertEquals(1, handed.registerCount)
            assertEquals("$label: Instagram's render follows as it was", renderBefore.map { it.opcode }, renderCode.drop(1).map { it.opcode })

            val saved = context.mutableClassDefBy(sites.saved.definingClass).methods.single {
                it.name == "onSuccess" && it.parameterTypes.map(Any::toString) == sites.saved.parameterTypes.map(Any::toString)
            }
            val savedCode = saved.code()
            assertEquals("$label: one call goes in", savedBefore.size + 1, savedCode.size)
            assertEquals("$label: the path goes in first", SONG_SAVED, savedCode[0].referenceText())
            val path = savedCode[0] as RegisterRangeInstruction
            assertEquals("$label: the path's own register", saved.parameterRegisterNumber(0), path.startRegister)
            assertEquals(1, path.registerCount)
            assertEquals("$label: Instagram's callback follows as it was", savedBefore.map { it.opcode }, savedCode.drop(1).map { it.opcode })

            for (bridge in listOf("stickerMusicUrl", "stickerMusicFastStartUrl", "stickerMusicStartMs", "stickerMusicLengthMs")) {
                val stub = context.mutableClassDefBy(INSTAGRAM_MEDIA).methods.single { it.name == bridge }.code()
                assertEquals("$label: $bridge casts to the sticker's song", Opcode.CHECK_CAST, stub[0].opcode)
                assertEquals("$label: $bridge", FLATTENED_MUSIC_INFO, ((stub[0] as ReferenceInstruction).reference as TypeReference).type)
                val call = (stub[1] as ReferenceInstruction).reference as MethodReference
                assertEquals("$label: $bridge reads through the interface", Opcode.INVOKE_INTERFACE, stub[1].opcode)
                assertEquals("$label: $bridge", FLATTENED_MUSIC_INFO, call.definingClass)
            }
        }
    }

    /** The types an editor's methods take and create: its composition, the callbacks and their interfaces. */
    private fun ClassDef.usedTypes(): Set<String> = methods.flatMap { method ->
        method.parameterTypes.map(Any::toString).filter { it.startsWith("L") } +
            method.code().filter { it.opcode == Opcode.NEW_INSTANCE }.map { ((it as ReferenceInstruction).reference as TypeReference).type }
    }.toSet()

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.referenceText(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.toString()
}
