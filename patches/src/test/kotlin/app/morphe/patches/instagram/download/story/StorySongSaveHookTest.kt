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
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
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
        for (hook in listOf(SONG_SAVING, SONG_SAVED, STILL_SAVED)) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    /**
     * In each declared build the editor's render (LX/042P.A07 on 386614099) hands its composition to the extension
     * first thing, from the composition's own register, and the gallery save's callback (LX/0NNq.onSuccess) hands
     * the saved file's path over first thing, as each still callback (LX/0Nf1.GDT, LX/0NfU.GIP) does with whether
     * it saved and the still's path. The rest of each body is Instagram's, and the four music bridges read the
     * sticker's song through its interface.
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

            // What scripts/injected-mutation-contracts.txt picks each method by: the one instance void method
            // taking a Bitmap first that loads the screenshot string, and the one instance (String)V method of
            // the one class loading the conversion failure string and the save marker between its methods.
            val byType = editors.associateBy { it.type }
            val renders = editors.flatMap { it.methods }.filter { m ->
                !AccessFlags.STATIC.isSet(m.accessFlags) && m.returnType == "V" &&
                    m.parameterTypes.firstOrNull()?.toString() == "Landroid/graphics/Bitmap;" && FixtureDex.loads(m, PHOTO_EDITOR_STRING, byType)
            }
            assertEquals("$label: the render's rule", listOf("${sites.save.definingClass}->${sites.save.name}"), renders.map { "${it.definingClass}->${it.name}" })
            val marked = FixtureDex.classesHolding(bundle, CONVERSION_FAILED).filter { holder ->
                holder.methods.any { m -> m.code().any { (it as? NarrowLiteralInstruction)?.narrowLiteral == SAVE_MARKER } }
            }
            assertEquals("$label: the callback's rule", listOf(sites.saved.definingClass), marked.map { it.type })
            val shaped = marked.single().methods.filter { m ->
                !AccessFlags.STATIC.isSet(m.accessFlags) && m.implementation != null && m.returnType == "V" &&
                    m.parameterTypes.map(Any::toString) == listOf("Ljava/lang/String;")
            }
            assertEquals("$label: the callback's one (String)V method", listOf(sites.saved.name), shaped.map { it.name })

            // A photo story's Save renders a still on 460 and reports it to one of the gallery save's two other
            // callbacks, each by its one (boolean, String) method: the photo's (LX/0Nf1.GDT on 386614099), whose class
            // loads save_to_gallery_failed, and a still with a camera effect's (LX/0NfU.GIP), save_screenshot_failed.
            // Each rule picks the class loading its string and the save marker between its methods.
            val stillNames = sites.stills.map { "${it.definingClass}->${it.name}" }.toSet()
            assertEquals("$label: two still callbacks: $stillNames", 2, stillNames.size)
            val picked = listOf(GALLERY_FAILED, SCREENSHOT_FAILED).map { failure ->
                val holders = FixtureDex.classesHolding(bundle, failure).filter { holder ->
                    holder.methods.any { m -> m.code().any { (it as? NarrowLiteralInstruction)?.narrowLiteral == SAVE_MARKER } }
                }
                val holder = holders.singleOrNull() ?: throw AssertionError("$label: $failure's rule picks ${holders.map { it.type }}")
                val stillShaped = holder.methods.filter { m ->
                    !AccessFlags.STATIC.isSet(m.accessFlags) && m.implementation != null && m.returnType == "V" &&
                        m.parameterTypes.map(Any::toString) == listOf("Z", "Ljava/lang/String;")
                }
                assertEquals("$label: $failure's class has one (boolean, String) method", 1, stillShaped.size)
                "${holder.type}->${stillShaped.single().name}"
            }.toSet()
            assertEquals("$label: the still rules pick the still callbacks", stillNames, picked)

            val renderBefore = sites.save.code()
            val savedBefore = sites.saved.code()
            val stillsBefore = sites.stills.associate { "${it.definingClass}->${it.name}" to it.code() }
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

            for (still in sites.stills) {
                val name = "${still.definingClass}->${still.name}"
                val hooked = context.mutableClassDefBy(still.definingClass).methods.single {
                    it.name == still.name && it.parameterTypes.map(Any::toString) == still.parameterTypes.map(Any::toString)
                }
                val stillCode = hooked.code()
                val before = stillsBefore.getValue(name)
                assertEquals("$label: one call goes in $name", before.size + 1, stillCode.size)
                assertEquals("$label: whether it saved and the path go in first in $name", STILL_SAVED, stillCode[0].referenceText())
                val handed = stillCode[0] as RegisterRangeInstruction
                assertEquals("$label: from the two parameters' own registers in $name", hooked.parameterRegisterNumber(0), handed.startRegister)
                assertEquals("$label: $name", 2, handed.registerCount)
                assertEquals("$label: Instagram's $name follows as it was", before.map { it.opcode }, stillCode.drop(1).map { it.opcode })
            }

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

    private companion object {
        /** What the gallery save's callback reports when the photo can't become a video, in its failure callback. */
        const val CONVERSION_FAILED = "photo_to_video_conversion_failed"

        /** The marker the gallery save's callback ends in both its success and its failure callback. */
        const val SAVE_MARKER = 0x1212289

        /** What the still save's callback reports when the photo isn't saved, and the camera effect's when its still isn't. */
        const val GALLERY_FAILED = "save_to_gallery_failed"
        const val SCREENSHOT_FAILED = "save_screenshot_failed"
    }
}
