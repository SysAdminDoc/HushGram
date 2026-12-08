/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download.story

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.stories.seen.StorySeenHookTest
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Highlight cover and details (#1035): the stubs of StoryHighlightReader read what Instagram sent for
 * the reel on screen through the field of the viewer's model holding it, then the cover, its two
 * sizes, the count and the two dates through the interfaces Instagram declares them on. A build
 * where any of it can't be told leaves the stubs as they are and the rest of the patch goes in.
 */
class HighlightReadsHookTest {
    @Test
    fun theStubsAreInTheExtension() {
        val stubs = ExtensionDex.classDef(STORY_HIGHLIGHT_READER).methods
        for ((name, returns) in STUBS) {
            assertTrue("$name($OBJECT)$returns", stubs.any {
                it.name == name && it.returnType == returns && AccessFlags.STATIC.isSet(it.accessFlags) &&
                    it.parameterTypes.map(Any::toString) == listOf(OBJECT)
            })
        }
    }

    @Test
    fun eachStubReadsThroughWhatInstagramDeclares() {
        val context = PatchContexts.of(standIns())
        context.highlightReads(REEL)()

        assertField(context, "stand-ins", REEL, "$REEL->A0U:$HIGHLIGHT_RESPONSE")
        assertCall(context, "stand-ins", "cover", HIGHLIGHT_RESPONSE, "$HIGHLIGHT_RESPONSE->Bh8()$HIGHLIGHT_COVER")
        assertCall(context, "stand-ins", "croppedCover", HIGHLIGHT_COVER, "$HIGHLIGHT_COVER->BiZ()$HIGHLIGHT_COVER_SIZE")
        assertCall(context, "stand-ins", "fullCover", HIGHLIGHT_COVER, "$HIGHLIGHT_COVER->CAq()$HIGHLIGHT_COVER_SIZE")
        assertCall(context, "stand-ins", "coverUrl", HIGHLIGHT_COVER_SIZE, "$HIGHLIGHT_COVER_SIZE->getUrl()$STRING")
        assertCall(context, "stand-ins", "coverWidth", HIGHLIGHT_COVER_SIZE, "$HIGHLIGHT_COVER_SIZE->getWidth()I")
        assertCall(context, "stand-ins", "coverHeight", HIGHLIGHT_COVER_SIZE, "$HIGHLIGHT_COVER_SIZE->getHeight()I")
        assertCall(context, "stand-ins", "storyCount", HIGHLIGHT_RESPONSE, "$HIGHLIGHT_RESPONSE->Cec()$INTEGER")
        assertCall(context, "stand-ins", "madeAt", HIGHLIGHT_RESPONSE, "$HIGHLIGHT_RESPONSE->BhS()$INTEGER")
        assertCall(context, "stand-ins", "newestAt", HIGHLIGHT_RESPONSE, "$HIGHLIGHT_RESPONSE->CWh()$LONG")
    }

    @Test
    fun aSecondWriteLeavesTheStubsAsTheyAre() {
        val context = PatchContexts.of(standIns())
        context.highlightReads(REEL)()
        val sizes = STUBS.keys.associateWith { stub(context, it).code().size }
        context.highlightReads(REEL)()
        assertEquals(sizes, STUBS.keys.associateWith { stub(context, it).code().size })
    }

    @Test
    fun aModelWithoutTheResponseLeavesTheRestOfThePatch() {
        assertSoftlyRefused(standIns(field = false), "expected one $HIGHLIGHT_RESPONSE field in $REEL")
    }

    @Test
    fun aResponseTheExtensionCantReadLeavesTheRestOfThePatch() {
        assertSoftlyRefused(standIns(publicField = false), "isn't public, so the extension can't read it")
    }

    @Test
    fun aCoverSizeWithoutItsAddressLeavesTheRestOfThePatch() {
        assertSoftlyRefused(standIns(url = false), "$HIGHLIGHT_COVER_SIZE has no getUrl()$STRING")
    }

    @Test
    fun aGetterNoLongerHoldingItsKeyLeavesTheRestOfThePatch() {
        assertSoftlyRefused(standIns(countKey = false), "media_count")
    }

    @Test
    fun aGetterTheInterfaceDoesntDeclareLeavesTheRestOfThePatch() {
        assertSoftlyRefused(standIns(coverDeclared = false), "doesn't declare")
    }

    /** On each declared build the stubs read through the build's own names. */
    @Test
    fun eachDeclaredBuildReadsTheHighlight() {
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

    @Test
    fun eachOtherBuildReadsTheHighlightToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: File, label: String) {
        val kept = FixtureDex.classes(
            bundle,
            setOf(HIGHLIGHT_RESPONSE, PANDO_HIGHLIGHT_RESPONSE, HIGHLIGHT_COVER, PANDO_HIGHLIGHT_COVER, HIGHLIGHT_COVER_SIZE),
        )
        assertEquals("$label: Instagram's highlight classes", 5, kept.size)
        val seen = StorySeenHookTest().fixtureClasses(bundle)
        val classes = (seen + kept.values.filter { k -> seen.none { it.type == k.type } }) +
            ImmutableClassDef.of(ExtensionDex.classDef(STORY_DOWNLOAD_BUTTON_TYPE)) +
            ImmutableClassDef.of(ExtensionDex.classDef(STORY_REEL_READER)) +
            ImmutableClassDef.of(ExtensionDex.classDef(STORY_HIGHLIGHT_READER))
        val context = PatchContexts.of(classes)
        val reel = context.findStoryButton("$REEL_ITEM->media:Lfixture/Media;").reelClass
        val write = context.findHighlightReads(reel)
        assertNotNull("$label: Highlight cover and details was left out", write)
        write!!()

        val response = stub(context, "response").code()
        val field = (response[1] as ReferenceInstruction).reference as FieldReference
        assertEquals("$label: the response is read off the reel", reel, field.definingClass)
        assertEquals(HIGHLIGHT_RESPONSE, field.type)
        for ((name, receiver) in RECEIVERS) {
            val code = stub(context, name).code()
            assertEquals("$label: $name casts first", Opcode.CHECK_CAST, code[0].opcode)
            assertEquals("$label: $name casts to $receiver", receiver, (code[0] as ReferenceInstruction).reference.toString())
            assertEquals("$label: $name reads through the interface", Opcode.INVOKE_INTERFACE, code[1].opcode)
            val call = (code[1] as ReferenceInstruction).reference as MethodReference
            assertEquals(label, receiver, call.definingClass)
            assertEquals(label, STUBS.getValue(name), call.returnType)
            assertTrue("$label: $receiver declares ${call.name}", context.classDefBy(receiver).methods.any {
                it.name == call.name && it.parameterTypes.isEmpty() && it.returnType == call.returnType
            })
        }
    }

    private fun assertSoftlyRefused(classes: List<ClassDef>, reason: String) {
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(classes).highlightReads(REEL) }
        assertTrue(failure.message, failure.message!!.contains(reason))
        val context = PatchContexts.of(classes)
        assertNull(context.findHighlightReads(REEL))
        for (name in STUBS.keys) {
            assertTrue("$name was written", stub(context, name).code().none { it.opcode == Opcode.CHECK_CAST })
        }
    }

    private fun assertField(context: BytecodePatchContext, label: String, receiver: String, field: String) {
        val code = stub(context, "response").code()
        assertEquals(label, Opcode.CHECK_CAST, code[0].opcode)
        assertEquals(label, receiver, (code[0] as ReferenceInstruction).reference.toString())
        assertEquals(label, Opcode.IGET_OBJECT, code[1].opcode)
        assertEquals(label, field, (code[1] as ReferenceInstruction).reference.toString())
        assertEquals(label, Opcode.RETURN_OBJECT, code[2].opcode)
    }

    private fun assertCall(context: BytecodePatchContext, label: String, name: String, receiver: String, call: String) {
        val code = stub(context, name).code()
        assertEquals("$label: $name", Opcode.CHECK_CAST, code[0].opcode)
        assertEquals("$label: $name", receiver, (code[0] as ReferenceInstruction).reference.toString())
        assertEquals("$label: $name", Opcode.INVOKE_INTERFACE, code[1].opcode)
        assertEquals("$label: $name", call, (code[1] as ReferenceInstruction).reference.toString())
        val primitive = STUBS.getValue(name) == "I"
        assertEquals("$label: $name", if (primitive) Opcode.MOVE_RESULT else Opcode.MOVE_RESULT_OBJECT, code[2].opcode)
        assertEquals("$label: $name", if (primitive) Opcode.RETURN else Opcode.RETURN_OBJECT, code[3].opcode)
    }

    private fun stub(context: BytecodePatchContext, name: String): Method =
        context.mutableClassDefBy(STORY_HIGHLIGHT_READER).methods.single { it.name == name }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private companion object {
        const val OBJECT = "Ljava/lang/Object;"
        const val STRING = "Ljava/lang/String;"
        const val INTEGER = "Ljava/lang/Integer;"
        const val LONG = "Ljava/lang/Long;"
        const val REEL = "Lfixture/HighlightReel;"
        const val STORY_DOWNLOAD_BUTTON_TYPE = "Lapp/hushgram/extension/instagram/stories/StoryDownloadButton;"

        /** Each stub and what it answers. */
        val STUBS = linkedMapOf(
            "response" to OBJECT, "cover" to OBJECT, "croppedCover" to OBJECT, "fullCover" to OBJECT,
            "coverUrl" to STRING, "coverWidth" to "I", "coverHeight" to "I",
            "storyCount" to INTEGER, "madeAt" to INTEGER, "newestAt" to LONG,
        )

        /** Each stub that calls a getter, and the interface it calls it through. */
        val RECEIVERS = linkedMapOf(
            "cover" to HIGHLIGHT_RESPONSE, "croppedCover" to HIGHLIGHT_COVER, "fullCover" to HIGHLIGHT_COVER,
            "coverUrl" to HIGHLIGHT_COVER_SIZE, "coverWidth" to HIGHLIGHT_COVER_SIZE, "coverHeight" to HIGHLIGHT_COVER_SIZE,
            "storyCount" to HIGHLIGHT_RESPONSE, "madeAt" to HIGHLIGHT_RESPONSE, "newestAt" to HIGHLIGHT_RESPONSE,
        )

        fun javaHash(text: String): Int = text.hashCode()

        /** A public abstract getter of [owner], an interface. */
        fun declared(owner: String, name: String, returns: String) = ImmutableMethod(
            owner, name, emptyList<ImmutableMethodParameter>(), returns,
            AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, null, null, null,
        )

        /** A getter of the tree-backed [owner] loading the key [field], as Instagram's do, and answering null or 0. */
        fun getter(owner: String, name: String, returns: String, field: String): ImmutableMethod {
            val answer = if (returns == "I") "return v0" else "const/4 v0, 0x0\nreturn-object v0"
            return ImmutableMethod.of(
                ImmutableMethod(
                    owner, name, emptyList<ImmutableMethodParameter>(), returns, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                    null, null, ImmutableMethodImplementation(2, emptyList(), null, null),
                ).toMutable().apply { addInstructions(0, "const v0, ${javaHash(field)}\n$answer") },
            )
        }

        fun type(type: String, interfaces: List<String>?, flags: Int, fields: List<ImmutableField>, methods: List<ImmutableMethod>) =
            ImmutableClassDef(type, flags, OBJECT, interfaces, null, null, fields, methods)

        /** The viewer's model of a reel, what Instagram sent for it, its cover and a cover size, each option breaking one thing. */
        fun standIns(
            field: Boolean = true,
            publicField: Boolean = true,
            url: Boolean = true,
            countKey: Boolean = true,
            coverDeclared: Boolean = true,
        ): List<ClassDef> {
            val interfaceFlags = AccessFlags.PUBLIC.value or AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value
            val reel = type(
                REEL, null, AccessFlags.PUBLIC.value,
                if (field) listOf(ImmutableField(REEL, "A0U", HIGHLIGHT_RESPONSE, if (publicField) AccessFlags.PUBLIC.value else 0, null, null, null))
                else emptyList(),
                emptyList(),
            )
            val response = type(
                HIGHLIGHT_RESPONSE, null, interfaceFlags, emptyList(),
                listOf(
                    declared(HIGHLIGHT_RESPONSE, if (coverDeclared) "Bh8" else "Bh9", HIGHLIGHT_COVER),
                    declared(HIGHLIGHT_RESPONSE, "Cec", INTEGER),
                    declared(HIGHLIGHT_RESPONSE, "BhS", INTEGER),
                    declared(HIGHLIGHT_RESPONSE, "CWh", LONG),
                ),
            )
            val pandoResponse = type(
                PANDO_HIGHLIGHT_RESPONSE, listOf(HIGHLIGHT_RESPONSE), AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, emptyList(),
                listOf(
                    getter(PANDO_HIGHLIGHT_RESPONSE, "Bh8", HIGHLIGHT_COVER, "cover_media"),
                    getter(PANDO_HIGHLIGHT_RESPONSE, "Cec", INTEGER, if (countKey) "media_count" else "media_counts"),
                    getter(PANDO_HIGHLIGHT_RESPONSE, "BhS", INTEGER, "created_at"),
                    getter(PANDO_HIGHLIGHT_RESPONSE, "CWh", LONG, "latest_reel_media"),
                ),
            )
            val cover = type(
                HIGHLIGHT_COVER, null, interfaceFlags, emptyList(),
                listOf(declared(HIGHLIGHT_COVER, "BiZ", HIGHLIGHT_COVER_SIZE), declared(HIGHLIGHT_COVER, "CAq", HIGHLIGHT_COVER_SIZE)),
            )
            val pandoCover = type(
                PANDO_HIGHLIGHT_COVER, listOf(HIGHLIGHT_COVER), AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, emptyList(),
                listOf(
                    getter(PANDO_HIGHLIGHT_COVER, "BiZ", HIGHLIGHT_COVER_SIZE, "cropped_image_version"),
                    getter(PANDO_HIGHLIGHT_COVER, "CAq", HIGHLIGHT_COVER_SIZE, "full_image_version"),
                ),
            )
            val size = type(
                HIGHLIGHT_COVER_SIZE, null, interfaceFlags, emptyList(),
                listOfNotNull(
                    if (url) declared(HIGHLIGHT_COVER_SIZE, "getUrl", STRING) else null,
                    declared(HIGHLIGHT_COVER_SIZE, "getWidth", "I"),
                    declared(HIGHLIGHT_COVER_SIZE, "getHeight", "I"),
                ),
            )
            return listOf(reel, response, pandoResponse, cover, pandoCover, size, ImmutableClassDef.of(ExtensionDex.classDef(STORY_HIGHLIGHT_READER)))
        }
    }
}
