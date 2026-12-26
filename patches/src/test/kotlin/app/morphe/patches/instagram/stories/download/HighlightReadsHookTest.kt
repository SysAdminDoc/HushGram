/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.download

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.download.story.HIGHLIGHT_COVER
import app.morphe.patches.instagram.download.story.HIGHLIGHT_COVER_SIZE
import app.morphe.patches.instagram.download.story.HIGHLIGHT_RESPONSE
import app.morphe.patches.instagram.download.story.PANDO_HIGHLIGHT_COVER
import app.morphe.patches.instagram.download.story.PANDO_HIGHLIGHT_RESPONSE
import app.morphe.patches.instagram.download.story.REEL_ITEM
import app.morphe.patches.instagram.download.story.STORY_HIGHLIGHT_READER
import app.morphe.patches.instagram.download.story.STORY_REEL_READER
import app.morphe.patches.instagram.download.story.findHighlightReads
import app.morphe.patches.instagram.download.story.findStoryButton
import app.morphe.patches.instagram.download.story.highlightReads
import app.morphe.patches.instagram.download.story.highlightResponsePath
import app.morphe.patches.instagram.stories.seen.StorySeenHookTest
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue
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
 * the reel on screen through the reel the viewer's model holds, then the cover, its two sizes, the
 * count and the two dates through the interfaces Instagram declares them on. A build where any of
 * it can't be told leaves the stubs as they are and the rest of the patch goes in.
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
        highlightReads(REEL)()

        assertWalk(context, "stand-ins", REEL, listOf("$REEL->A0b:$HELD_REEL", "$HELD_REEL->A0T:$HIGHLIGHT_RESPONSE"))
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
        highlightReads(REEL)()
        val sizes = STUBS.keys.associateWith { stub(context, it).code().size }
        highlightReads(REEL)()
        assertEquals(sizes, STUBS.keys.associateWith { stub(context, it).code().size })
    }

    /** A highlight's three-dot menu (#1035): the menu's class holds the model of the reel it opened on, which menuReel reads. */
    @Test
    fun theStoryMenuReadsTheModelItOpenedOn() {
        val context = PatchContexts.of(standIns(menu = true))
        highlightReads(REEL, MENU)()
        val code = stub(context, "menuReel").code()
        assertEquals(Opcode.CHECK_CAST, code[0].opcode)
        assertEquals(MENU, (code[0] as ReferenceInstruction).reference.toString())
        assertEquals(Opcode.IGET_OBJECT, code[1].opcode)
        assertEquals("$MENU->A0D:$REEL", (code[1] as ReferenceInstruction).reference.toString())
        assertEquals(Opcode.RETURN_OBJECT, code[2].opcode)
    }

    /** A menu without the model leaves only View the cover out of the menu: the Download button's reads go in. */
    @Test
    fun aMenuWithoutTheModelLeavesOnlyItsRowOut() {
        val context = PatchContexts.of(standIns(menu = true, menuField = false))
        highlightReads(REEL, MENU)()
        assertTrue("menuReel was written", stub(context, "menuReel").code().none { it.opcode == Opcode.CHECK_CAST })
        assertEquals(Opcode.CHECK_CAST, stub(context, "cover").code().first().opcode)
    }

    /** A model that holds the response itself is read in one field, with no null test. */
    @Test
    fun aModelHoldingTheResponseItselfIsReadInOneField() {
        val context = PatchContexts.of(standIns(direct = true))
        highlightReads(REEL)()
        assertWalk(context, "direct", REEL, listOf("$REEL->A0U:$HIGHLIGHT_RESPONSE"))
    }

    /** The story's own response field is that story's, so the walk never goes through the story. */
    @Test
    fun theStorysOwnResponseIsNeverTheReels() {
        val path = PatchContexts.of(standIns()).let { _ -> highlightResponsePath(REEL) }
        assertEquals(listOf(REEL, HELD_REEL), path.map { it.definingClass })
        assertTrue(path.none { it.type == REEL_ITEM || it.definingClass == REEL_ITEM })
        assertSoftlyRefused(standIns(field = false), "found 0 such reels")
    }

    @Test
    fun aModelWithoutTheResponseLeavesTheRestOfThePatch() {
        assertSoftlyRefused(standIns(field = false), "expected one $HIGHLIGHT_RESPONSE field in $REEL")
    }

    @Test
    fun aSecondReelHoldingAResponseLeavesTheRestOfThePatch() {
        assertSoftlyRefused(standIns(secondReel = true), "found 2 such reels")
    }

    @Test
    fun aReelTheExtensionCantReadLeavesTheRestOfThePatch() {
        assertSoftlyRefused(standIns(publicReel = false), "$REEL->A0b isn't public, so the extension can't read it")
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
        val extension = listOf(STORY_DOWNLOAD_BUTTON_TYPE, STORY_REEL_READER, STORY_HIGHLIGHT_READER)
        fun slice(more: Collection<ClassDef>): List<ClassDef> {
            val build = seen + (kept.values + more).filter { k -> seen.none { it.type == k.type } }
            return build.distinctBy { it.type } + extension.map { ImmutableClassDef.of(ExtensionDex.classDef(it)) }
        }
        // The model's own classes come with the story binder. What it holds is read from the build too.
        val model = PatchContexts.of(slice(emptyList())).let { _ -> findStoryButton("$REEL_ITEM->media:Lfixture/Media;") }.reelClass
        val heldTypes = seen.single { it.type == model }.fields.map { it.type }.filter { it.startsWith("L") }.toSet()
        // The story menu's class, by the name its build keeps, holds the model a highlight's menu reads (#1035).
        val menu = FixtureDex.classesHolding(bundle, "story_highlight_action_sheet").single { found ->
            found.fields.any {
                it.name == "__redex_internal_original_name" && (it.initialValue as? StringEncodedValue)?.value == "ReelOptionsOverflowHelper"
            }
        }
        val context = PatchContexts.of(slice(FixtureDex.classes(bundle, heldTypes).values + menu))
        val reel = PatchContexts.on(context) { findStoryButton("$REEL_ITEM->media:Lfixture/Media;") }.reelClass
        assertEquals(label, model, reel)
        val write = PatchContexts.on(context) { findHighlightReads(reel, menu.type) }
        assertNotNull("$label: Highlight cover and details was left out", write)
        write!!()
        val fromMenu = stub(context, "menuReel").code()
        assertEquals("$label: menuReel casts to the story menu", menu.type, (fromMenu[0] as ReferenceInstruction).reference.toString())
        val held = (fromMenu[1] as ReferenceInstruction).reference as FieldReference
        assertEquals("$label: the story menu's own field", menu.type, held.definingClass)
        assertEquals("$label: the menu holds the model the button reads", reel, held.type)
        assertEquals(label, Opcode.RETURN_OBJECT, fromMenu[2].opcode)

        val path = PatchContexts.on(context) { highlightResponsePath(reel) }
        assertEquals("$label: the model holds the reel, and the reel what Instagram sent", 2, path.size)
        assertEquals("$label: the walk starts at the model", reel, path.first().definingClass)
        assertEquals("$label: the reel is read off the model", path[0].type, path[1].definingClass)
        assertTrue("$label: the story's own response isn't the reel's", path.none { it.type == REEL_ITEM })
        assertEquals(label, HIGHLIGHT_RESPONSE, path.last().type)
        assertWalk(context, label, reel, path.map { "${it.definingClass}->${it.name}:${it.type}" })
        for ((name, receiver) in RECEIVERS) {
            val code = stub(context, name).code()
            assertEquals("$label: $name casts first", Opcode.CHECK_CAST, code[0].opcode)
            assertEquals("$label: $name casts to $receiver", receiver, (code[0] as ReferenceInstruction).reference.toString())
            assertEquals("$label: $name reads through the interface", Opcode.INVOKE_INTERFACE, code[1].opcode)
            val call = (code[1] as ReferenceInstruction).reference as MethodReference
            assertEquals(label, receiver, call.definingClass)
            assertEquals(label, CALL_RETURNS.getValue(name), call.returnType)
            assertTrue("$label: $receiver declares ${call.name}", context.classDefBy(receiver).methods.any {
                it.name == call.name && it.parameterTypes.isEmpty() && it.returnType == call.returnType
            })
        }
    }

    private fun assertSoftlyRefused(classes: List<ClassDef>, reason: String) {
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(classes).let { _ -> highlightReads(REEL) } }
        assertTrue(failure.message, failure.message!!.contains(reason))
        val context = PatchContexts.of(classes)
        assertNull(findHighlightReads(REEL))
        for (name in STUBS.keys) {
            assertTrue("$name was written", stub(context, name).code().none { it.opcode == Opcode.CHECK_CAST })
        }
    }

    /**
     * The response stub casts to [receiver], reads [fields] in order with a null test between two,
     * and returns. Each null test leaves for the stub's own code, which answers null.
     */
    private fun assertWalk(context: BytecodePatchContext, label: String, receiver: String, fields: List<String>) {
        val code = stub(context, "response").code()
        assertEquals(label, Opcode.CHECK_CAST, code[0].opcode)
        assertEquals(label, receiver, (code[0] as ReferenceInstruction).reference.toString())
        val written = 2 * fields.size + 1
        fields.forEachIndexed { at, field ->
            val read = 1 + 2 * at
            assertEquals("$label: read $at", Opcode.IGET_OBJECT, code[read].opcode)
            assertEquals("$label: read $at", field, (code[read] as ReferenceInstruction).reference.toString())
            if (at < fields.lastIndex) {
                assertEquals("$label: a null holder after read $at", Opcode.IF_EQZ, code[read + 1].opcode)
                assertEquals(
                    "$label: a null holder leaves for the stub's own null",
                    written, (code[read + 1] as BuilderOffsetInstruction).target.location.index,
                )
            }
        }
        assertEquals(label, Opcode.RETURN_OBJECT, code[written - 1].opcode)
        assertEquals("$label: the stub's own answer follows", listOf(Opcode.CONST_4, Opcode.RETURN_OBJECT), code.drop(written).map { it.opcode })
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
        const val HELD_REEL = "Lfixture/HeldReel;"
        const val OTHER_REEL = "Lfixture/OtherReel;"
        const val MENU = "Lfixture/StoryMenu;"
        const val STORY_DOWNLOAD_BUTTON_TYPE = "Lapp/hushgram/extension/instagram/stories/StoryDownloadButton;"

        /** Each stub and what it answers. */
        val STUBS = linkedMapOf(
            "response" to OBJECT, "cover" to OBJECT, "croppedCover" to OBJECT, "fullCover" to OBJECT,
            "coverUrl" to STRING, "coverWidth" to "I", "coverHeight" to "I",
            "storyCount" to INTEGER, "madeAt" to INTEGER, "newestAt" to LONG,
        )

        /**
         * What each getter a stub calls is declared to return. The three object stubs answer Object, but
         * the getter they call returns the cover's own interface, which the build declares.
         */
        val CALL_RETURNS = linkedMapOf(
            "cover" to HIGHLIGHT_COVER, "croppedCover" to HIGHLIGHT_COVER_SIZE, "fullCover" to HIGHLIGHT_COVER_SIZE,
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

        fun field(owner: String, name: String, type: String, public: Boolean = true) =
            ImmutableField(owner, name, type, if (public) AccessFlags.PUBLIC.value else 0, null, null, null)

        /**
         * The viewer's model of a reel, the reel and the story it holds, what Instagram sent for the
         * reel, its cover and a cover size, each option breaking one thing. The story has a response
         * field of its own, as Instagram's has. With [direct] the model holds the response itself.
         */
        fun standIns(
            field: Boolean = true,
            publicField: Boolean = true,
            url: Boolean = true,
            countKey: Boolean = true,
            coverDeclared: Boolean = true,
            direct: Boolean = false,
            secondReel: Boolean = false,
            publicReel: Boolean = true,
            menu: Boolean = false,
            menuField: Boolean = true,
        ): List<ClassDef> {
            val interfaceFlags = AccessFlags.PUBLIC.value or AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value
            val reel = type(
                REEL, null, AccessFlags.PUBLIC.value,
                listOfNotNull(
                    if (direct && field) field(REEL, "A0U", HIGHLIGHT_RESPONSE, publicField) else null,
                    if (!direct) field(REEL, "A0b", HELD_REEL, publicReel) else null,
                    if (secondReel) field(REEL, "A0d", OTHER_REEL) else null,
                    field(REEL, "A0c", REEL_ITEM),
                ),
                emptyList(),
            )
            val heldReel = type(
                HELD_REEL, null, AccessFlags.PUBLIC.value,
                if (field && !direct) listOf(field(HELD_REEL, "A0T", HIGHLIGHT_RESPONSE, publicField)) else emptyList(),
                emptyList(),
            )
            val otherReel = type(OTHER_REEL, null, AccessFlags.PUBLIC.value, listOf(field(OTHER_REEL, "A00", HIGHLIGHT_RESPONSE)), emptyList())
            val story = type(REEL_ITEM, null, AccessFlags.PUBLIC.value, listOf(field(REEL_ITEM, "A0F", HIGHLIGHT_RESPONSE)), emptyList())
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
            // The class running a story's menu, holding the story and the model of the reel it opened on.
            val storyMenu = type(
                MENU, null, AccessFlags.PUBLIC.value,
                listOfNotNull(field(MENU, "A0C", REEL_ITEM), if (menuField) field(MENU, "A0D", REEL) else null),
                emptyList(),
            )
            return listOfNotNull(
                reel, heldReel, otherReel, story, response, pandoResponse, cover, pandoCover, size,
                if (menu) storyMenu else null,
                ImmutableClassDef.of(ExtensionDex.classDef(STORY_HIGHLIGHT_READER)),
            )
        }
    }
}
