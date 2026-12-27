/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download.reel

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.download.INSTAGRAM_MEDIA
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Transcript in the reel menu (#993) on every build of the declared version: the player's loader of a
 * whole file (Media3's SingleSampleMediaPeriod, which reads a reel's caption file) hands the bytes it
 * read, how many, and its request's address to the extension right before its end of a load returns,
 * and the bridge reads the address of a reel's caption file off its Media. Nothing else is touched.
 */
class ReelTranscriptHookTest {
    @Test
    fun theHookAndTheBridgeAreInTheExtension() {
        val hooks = ExtensionDex.classDef(REEL_TRANSCRIPT).methods
            .filter { AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$REEL_TRANSCRIPT has no public static loaded: $hooks", TRANSCRIPT_LOADED.substringAfter("->") in hooks)
        val bridges = ExtensionDex.classDef(INSTAGRAM_MEDIA).methods.map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$INSTAGRAM_MEDIA has no subtitlesUri bridge", "subtitlesUri(Ljava/lang/Object;)Ljava/lang/String;" in bridges)
        assertTrue("$SETTINGS_STATUS has no $REEL_TRANSCRIPT_STATUS", ExtensionDex.classDef(SETTINGS_STATUS).methods.any { it.name == REEL_TRANSCRIPT_STATUS })
    }

    @Test
    fun eachDeclaredBuildHandsOverTheCaptionFileItsPlayerRead() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                answers(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    /** The same in the other builds of each declared version, which Redex compiled on their own. */
    @Test
    fun eachOtherBuildHandsItOverToo() {
        val builds = Fixtures.otherBuilds()
        for (apk in builds) answers(apk, apk.parentFile.name)
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, builds.size)
    }

    /**
     * A build whose loader moved goes in without the transcript: nothing calls the hook, the bridge
     * stays as built, and the switch isn't offered.
     */
    @Test
    fun aBuildWithoutTheLoaderGoesInWithoutTheTranscript() {
        val classes = DECLARED.filter { holder -> holder.methods.none { m -> m.code().any { it.string() == SINGLE_SAMPLE_FAILED } } }
        assertTrue("the slice holds the loader", classes.size < DECLARED.size)
        val context = PatchContexts.of(classes)
        addTranscriptWhereItFits()
        for (holder in classes.filter { it.type != REEL_TRANSCRIPT }) {
            val calls = context.mutableClassDefBy(holder.type).methods.filter { m -> m.code().any { it.referenceText() == TRANSCRIPT_LOADED } }
            assertTrue("${holder.type}: nothing calls the hook", calls.isEmpty())
        }
        val bridge = context.mutableClassDefBy(INSTAGRAM_MEDIA).methods.single { it.name == "subtitlesUri" }.code()
        assertTrue("the bridge stays as built", bridge.none { it.opcode == Opcode.CHECK_CAST })
        assertEquals("the switch isn't offered", 0, statusAnswer(context))
    }

    /** Finds and writes one build, then reads back the hand-over, the bridge and the status. */
    private fun answers(bundle: File, label: String) {
        val context = PatchContexts.of(slice(bundle))
        val sites = findTranscriptSites()
        val loader = sites.completed.definingClass
        val what = "$label $loader->${sites.completed.name}"
        assertEquals("$what: the bytes read", "[B", sites.bytes.type)
        assertEquals("$what: how many", "I", sites.size.type)
        assertEquals("$what: the request is the loader's", loader, sites.spec.definingClass)
        assertEquals("$what: its address", "Landroid/net/Uri;", sites.uri.type)
        assertEquals("$what: on the request's class", sites.spec.type, sites.uri.definingClass)
        val stock = sites.completed.code()
        assertEquals("$what: right before the return", Opcode.RETURN_VOID, stock[sites.at].opcode)
        assertTrue("$what: after the bytes are kept", stock.subList(0, sites.at).any { it.opcode == Opcode.IPUT_OBJECT && it.referenceText() == sites.bytes.toString() })
        assertTrue("$what: and how many", stock.subList(0, sites.at).any { it.opcode == Opcode.IPUT && it.referenceText() == sites.size.toString() })

        addTranscriptWhereItFits()
        assertEquals("$what: the switch is offered", 1, statusAnswer(context))

        val written = context.mutableClassDefBy(loader).methods.single { it.same(sites.completed) }.code()
        assertEquals("$what: six steps go in", stock.size + 6, written.size)
        val hook = written.subList(sites.at, sites.at + 7)
        assertEquals(
            "$what: the hand-over",
            listOf(Opcode.MOVE_OBJECT_FROM16, Opcode.IGET_OBJECT, Opcode.IGET, Opcode.IGET_OBJECT, Opcode.IGET_OBJECT, Opcode.INVOKE_STATIC, Opcode.RETURN_VOID),
            hook.map { it.opcode },
        )
        assertEquals(
            "$what: reading the bytes, how many, the request and its address",
            listOf(sites.bytes, sites.size, sites.spec, sites.uri).map(Any::toString),
            hook.subList(1, 5).map { it.referenceText() },
        )
        assertEquals("$what: into the hook", TRANSCRIPT_LOADED, hook[5].referenceText())
        val call = hook[5] as FiveRegisterInstruction
        assertEquals("$what: the bytes, the count, the address", listOf(0, 1, 2), listOf(call.registerC, call.registerD, call.registerE))
        val remaining = written.subList(0, sites.at) + written.subList(sites.at + 6, written.size)
        assertEquals("$what: the rest stays", stock.map { it.opcode }, remaining.map { it.opcode })

        val media = FixtureDex.models(bundle).media
        val bridge = context.mutableClassDefBy(INSTAGRAM_MEDIA).methods.single { it.name == "subtitlesUri" }.code()
        assertEquals("$what: the bridge casts to Media", media, (bridge[0].reference() as TypeReference).type)
        val getter = bridge[1].reference() as MethodReference
        assertEquals("$what: and calls its getter", media, getter.definingClass)
        val body = context.mutableClassDefBy(media).methods.single {
            it.name == getter.name && it.returnType == getter.returnType && it.parameterTypes.isEmpty()
        }.code()
        assertTrue(
            "$what: ${getter.name} doesn't load video_subtitles_uri",
            body.any { (it as? NarrowLiteralInstruction)?.narrowLiteral == "video_subtitles_uri".hashCode() },
        )
    }

    /** What SettingsStatus.reelTranscript() answers: 1 once the patch turned it on, else 0. */
    private fun statusAnswer(context: BytecodePatchContext): Int {
        val code = context.mutableClassDefBy(SETTINGS_STATUS).methods.single { it.name == REEL_TRANSCRIPT_STATUS }.code()
        return (code.first { it is NarrowLiteralInstruction } as NarrowLiteralInstruction).narrowLiteral
    }

    /**
     * The loader logging [SINGLE_SAMPLE_FAILED] with the classes of its fields, Media and the classes
     * it holds its fields in, their string pools, and the extension's ReelTranscript, InstagramMedia
     * and SettingsStatus.
     */
    private fun slice(bundle: File): List<ClassDef> {
        val loaders = FixtureDex.classesLoading(bundle, SINGLE_SAMPLE_FAILED)
        assertTrue("${bundle.name}: a class loading $SINGLE_SAMPLE_FAILED", loaders.isNotEmpty())
        val models = FixtureDex.models(bundle)
        val wanted = loaders.flatMap { it.fields }.map { it.type }.filter { it.startsWith("L") }.toSet() + models.media + models.holders
        val more = FixtureDex.classes(bundle, wanted - loaders.map { it.type }.toSet()).values
        return FixtureDex.withStringPools(bundle, (loaders + more).distinctBy { it.type }).distinctBy { it.type } +
            ExtensionDex.classDef(REEL_TRANSCRIPT) + ExtensionDex.classDef(INSTAGRAM_MEDIA) + ExtensionDex.classDef(SETTINGS_STATUS)
    }

    private fun Method.same(other: Method) = name == other.name && returnType == other.returnType &&
        parameterTypes.map(Any::toString) == other.parameterTypes.map(Any::toString)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()
    private fun Instruction.reference() = (this as ReferenceInstruction).reference
    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.let {
        if (it is FieldReference || it is MethodReference) it.toString() else null
    }
    private fun Instruction.string(): String? =
        ((this as? ReferenceInstruction)?.reference as? com.android.tools.smali.dexlib2.iface.reference.StringReference)?.string

    private companion object {
        /** The declared bundle's slice, read once for the tests that only need one build. */
        val DECLARED: List<ClassDef> by lazy {
            val bundle = Fixtures.files { it.extension == "apks" && it.name.contains("-${Fixtures.VERSION}-") }.first()
            ReelTranscriptHookTest().slice(bundle)
        }
    }
}
