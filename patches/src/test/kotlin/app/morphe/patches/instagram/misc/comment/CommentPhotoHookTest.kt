/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.comment

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.NeutralNativePath
import app.morphe.patches.instagram.download.IMAGE_INFO
import app.morphe.patches.instagram.download.IMAGE_URL
import app.morphe.patches.instagram.download.INSTAGRAM_MEDIA
import app.morphe.patches.instagram.misc.extension.HELD_GETTER_PREFIX
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA as MEDIA
import app.morphe.patches.instagram.download.PANDO_IMAGE_INFO
import app.morphe.patches.instagram.misc.extension.NAMED_USER as USER
import app.morphe.patches.instagram.misc.extension.PatchLogCapture
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class CommentPhotoHookTest {
    private val private = AccessFlags.PRIVATE.value

    @Test fun renamedModelsResolveTheCommentsOwnPhotoAndOnlyTheRendererChanges() {
        for ((salt, pooled) in listOf("First" to false, "Renamed" to true)) {
            val native = CommentWorld.nativeClasses(salt, photo = PhotoWorld(pooledSave = pooled))
            val patch = PatchContexts.of(native + extension())
            val plan = patch.findCommentPhoto()
            assertEquals(listOf("gif", "info", "media", "kind", "gif", "videos", "duration"),
                listOf(plan.gif, plan.info, plan.media, plan.kind, plan.mediaGif, plan.videoVersions, plan.videoDuration).map { it.name })
            assertEquals("Ltest/${salt}Raw;", plan.info.definingClass)
            assertEquals(MEDIA, plan.kind.definingClass)
            assertEquals(1, plan.photo)
            assertEquals(0x7f080789, plan.icon)
            assertEquals(0x7f130789, plan.label)
            val gif = plan.gifModel ?: error("$salt: the comment GIF's model wasn't read")
            assertEquals(GIF_READS, gif.reads.map { it.first })
            assertEquals(GIF_KEYS.map { "${salt}_$it" }, gif.reads.map { it.second.name })
            val unchangedTypes = native.map { it.type }.filter { it != plan.surface.renderer.definingClass }
            val unchanged = CommentWorld.snapshot(patch, unchangedTypes)
            patch.applyCommentPhoto(plan)
            assertPhotoWiring(patch, plan)
            assertEquals("Copy's bridges stay as the extension wrote them", stubs(patch, COMMENT_NATIVE),
                stubs(PatchContexts.of(native + extension()), COMMENT_NATIVE))
            assertEquals("stock models, parsers and actions stay intact", unchanged, CommentWorld.snapshot(patch, unchangedTypes))
        }
    }

    @Test fun copyAndPhotoShareTheRenderersOneCallInEitherOrder() {
        for (copyFirst in listOf(true, false)) {
            val patch = PatchContexts.of(CommentWorld.nativeClasses("Both", photo = PhotoWorld()) + extension())
            val steps = listOf<() -> Unit>({ patch.applyCommentMenu(patch.findCommentMenu()) },
                { patch.applyCommentPhoto(patch.findCommentPhoto()) })
            (if (copyFirst) steps else steps.reversed()).forEach { it() }
            val plan = patch.findCommentPhoto()
            assertPhotoWiring(patch, plan)
            assertEquals(plan.surface.rowConstructor.definingClass, patch.mutableClassDefBy(COPY_ROW).superclass)
            val copyRows = patch.mutableClassDefBy(COMMENT_NATIVE).methods.single { it.name == "callback" }
            assertTrue("Copy reads only its own rows", copyRows.code().any { (it.reference() as? TypeReference)?.type == COPY_ROW })
            assertTrue(copyRows.code().none { (it.reference() as? TypeReference)?.type == PHOTO_ROW })
        }
    }

    /**
     * A selected comment keeping no raw comment of its own (455's) gets it from the patch: the
     * conversion's answer carries the raw comment it was handed, each copy's carries its source's, and
     * the photo's raw read takes it from there. A second pass finds it in place and adds nothing.
     */
    @Test fun aSelectedCommentKeepingNoRawCommentGetsItFromTheConversionAndItsCopies() {
        for (copyFirst in listOf(true, false)) {
            val native = CommentWorld.nativeClasses("Flat", photo = PhotoWorld(), keepsRaw = false)
            val patch = PatchContexts.of(native + extension())
            if (copyFirst) patch.applyCommentMenu(patch.findCommentMenu())
            val plan = patch.findCommentPhoto()
            val keeping = plan.surface.keeping ?: error("the patch doesn't keep the raw comment")
            assertEquals("Ltest/FlatConverter;->convert(Ltest/FlatRaw;)Ltest/FlatView;" to 0, keeping.conversion.toString() to keeping.rawAt)
            assertEquals(listOf("Ltest/FlatView;->copy(Ltest/FlatView;Ljava/lang/String;)Ltest/FlatView;" to 0),
                keeping.copies.map { (copy, from) -> copy.toString() to from })
            assertEquals(ImmutableFieldReference("Ltest/FlatView;", KEPT_RAW, "Ltest/FlatRaw;").toString(), plan.surface.rawField.toString())
            patch.applyCommentPhoto(plan)
            if (!copyFirst) patch.applyCommentMenu(patch.findCommentMenu())
            patch.keepRawComment(plan.surface)
            assertPhotoWiring(patch, plan)
            CommentWorld.assertKeptRaw(patch, plan.surface, native, "copy first $copyFirst")
        }
    }

    @Test fun aSelectedCommentThatCantKeepTheRawCommentRefusesBeforeAnyMutation() {
        val view = "Ltest/RefusedView;"
        val outside = CommentWorld.clazz("Ltest/RefusedOutside;", methods = listOf(CommentWorld.method("Ltest/RefusedOutside;", "again",
            listOf(view), view, 3, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, """
                new-instance v0, $view
                const/4 v1, 0x0
                invoke-direct { v0, v1, v1, v1 }, $view-><init>(Ltest/RefusedRaw;$STRING$STRING)V
                return-object v0
            """)))
        val cases = mapOf(
            "an instance copy" to CommentWorld.nativeClasses("Refused", photo = PhotoWorld(), keepsRaw = false,
                copyFlags = AccessFlags.PUBLIC.value),
            "a copy outside it" to CommentWorld.nativeClasses("Refused", photo = PhotoWorld(), keepsRaw = false) + outside,
        )
        for ((case, native) in cases) {
            val classes = native + extension()
            val patch = PatchContexts.of(classes)
            val before = CommentWorld.snapshot(patch, classes.map { it.type })
            val failure = runCatching { patch.applyCommentPhoto(patch.findCommentPhoto()) }.exceptionOrNull()
            assertTrue("$case: $failure", failure?.message?.startsWith("Save comment photo: ") == true)
            assertEquals(case, before, CommentWorld.snapshot(patch, classes.map { it.type }))
            assertTrue(case, patch.mutableClassDefBy(view).fields.none { it.name == KEPT_RAW })
        }
    }

    @Test fun eitherFamilyRefusingLeavesTheOtherWorking() {
        val copyRefuses = PatchContexts.of(CommentWorld.nativeClasses("NoCopy", textKey = "text_translation",
            photo = PhotoWorld()) + extension())
        val untouched = CommentWorld.snapshot(copyRefuses, listOf(COMMENT_NATIVE, COPY_ROW))
        val copy = runCatching { copyRefuses.applyCommentMenu(copyRefuses.findCommentMenu()) }.exceptionOrNull()
        assertTrue("$copy", copy?.message?.startsWith("Copy comment: ") == true)
        val plan = copyRefuses.findCommentPhoto()
        copyRefuses.applyCommentPhoto(plan)
        assertPhotoWiring(copyRefuses, plan)
        assertEquals(untouched, CommentWorld.snapshot(copyRefuses, listOf(COMMENT_NATIVE, COPY_ROW)))

        val photoRefuses = PatchContexts.of(CommentWorld.nativeClasses("NoPhoto",
            photo = PhotoWorld(commentKey = "media_info")) + extension())
        val photoStubs = CommentWorld.snapshot(photoRefuses, listOf(PHOTO_NATIVE, PHOTO_ROW, INSTAGRAM_MEDIA))
        val photo = runCatching { photoRefuses.applyCommentPhoto(photoRefuses.findCommentPhoto()) }.exceptionOrNull()
        assertTrue("$photo", photo?.message?.startsWith("Save comment photo: ") == true)
        val menu = photoRefuses.findCommentMenu()
        photoRefuses.applyCommentMenu(menu)
        assertEquals(1, renderer(photoRefuses, menu.surface).code().count { it.call()?.toString() == COMMENT_HOOK })
        assertEquals(photoStubs, CommentWorld.snapshot(photoRefuses, listOf(PHOTO_NATIVE, PHOTO_ROW, INSTAGRAM_MEDIA)))
    }

    @Test fun missingAmbiguousPrivateOrChangedPhotoBoundariesRefuseBeforeAnyMutation() {
        val cases = mapOf(
            "parent media_info only" to PhotoWorld(commentKey = "media_info"),
            "tree reads another field" to PhotoWorld(treeKey = "media_info"),
            "nested parser lost its media key" to PhotoWorld(mediaKey = "thumbnail"),
            "tree media read from another field" to PhotoWorld(treeMediaKey = "image_versions2"),
            "tree media written from outside" to PhotoWorld(foreignMediaStore = true),
            "GIF getter reads another field" to PhotoWorld(gifKey = "giphy_sticker_info"),
            "media GIF getter missing" to PhotoWorld(mediaGifKey = "sticker_info"),
            "video versions getter missing" to PhotoWorld(videoKey = "video_url"),
            "video duration getter missing" to PhotoWorld(durationKey = "video_length"),
            "private raw comment field" to PhotoWorld(rawFieldFlags = private),
            "private media kind getter" to PhotoWorld(kindFlags = private),
            "raw comment not kept" to PhotoWorld(converterRaw = "null"),
            "key guard bypassed" to PhotoWorld(commentRead = "bypass"),
            "another parser's singleton" to PhotoWorld(commentRead = "other-parser"),
            "second read after the key" to PhotoWorld(commentRead = "extra-read"),
            "PHOTO built on a branch" to PhotoWorld(kindFlow = "branch"),
            "PHOTO value computed" to PhotoWorld(kindFlow = "computed"),
            "no Save action" to PhotoWorld(saveName = "SaveDraft"),
            "two Save actions" to PhotoWorld(saves = 2),
            "pooled name of another action" to PhotoWorld(pooledSave = true, saveName = "SaveDraft"),
        ).mapValues { (_, photo) -> CommentWorld.nativeClasses("Changed", photo = photo) + extension() } + mapOf(
            "missing popup guards" to CommentWorld.nativeClasses("Changed", guards = false, photo = PhotoWorld()) + extension(),
            "missing photo bridge" to CommentWorld.nativeClasses("Changed", photo = PhotoWorld()) +
                extension().filter { it.type != PHOTO_NATIVE },
            "missing one photo read" to CommentWorld.nativeClasses("Changed", photo = PhotoWorld()) +
                extension().map { type -> if (type.type != PHOTO_NATIVE) type else ImmutableClassDef(type.type,
                    type.accessFlags, type.superclass, type.interfaces, type.sourceFile, type.annotations, type.fields,
                    type.methods.filter { it.name != "kind" }) },
            "missing image bridge" to CommentWorld.nativeClasses("Changed", photo = PhotoWorld()) +
                extension().filter { it.type != INSTAGRAM_MEDIA },
        )
        for ((case, classes) in cases) {
            val patch = PatchContexts.of(classes)
            val before = CommentWorld.snapshot(patch, classes.map { it.type })
            val failure = runCatching { patch.applyCommentPhoto(patch.findCommentPhoto()) }.exceptionOrNull()
            assertTrue("$case: $failure", failure?.message?.startsWith("Save comment photo: ") == true)
            assertEquals(case, before, CommentWorld.snapshot(patch, classes.map { it.type }))
        }
    }

    /**
     * A comment GIF's model that can't be read safely leaves Save comment photo going in for photos,
     * with the GIF bridges as the extension wrote them, so they answer null and a GIF gets no row.
     */
    @Test fun aGifModelThatCantBeReadLeavesThePhotoWiredAndTheGifBridgesAnsweringNull() {
        val cases = mapOf(
            "no GIF model" to null,
            "tree reads another key" to GifWorld(treeKeys = mapOf("url" to "still_url")),
            "is_sticker read from another key" to GifWorld(treeKeys = mapOf("is_sticker" to "is_hidden")),
            "two keys share a parsed field" to GifWorld(sharedField = "webp"),
            "a second tree class" to GifWorld(trees = 2),
            "rendition is no longer an interface" to GifWorld(renditionInterface = false),
        )
        for ((case, gif) in cases) {
            val native = CommentWorld.nativeClasses("NoGif", photo = PhotoWorld(gif = gif))
            val patch = PatchContexts.of(native + extension())
            val stubs = gifBridges(patch)
            val plan = patch.findCommentPhoto()
            assertNull(case, plan.gifModel)
            val failure = runCatching { discovering(PHOTO_PATCH) { commentGif(native.associateBy { it.type }) } }.exceptionOrNull()
            assertTrue("$case: $failure", failure?.message?.startsWith("Save comment photo: ") == true)
            patch.applyCommentPhoto(plan)
            assertPhotoWiring(patch, plan)
            assertEquals(case, stubs, gifBridges(patch))
        }
    }

    private fun gifBridges(patch: BytecodePatchContext) = patch.mutableClassDefBy(PHOTO_NATIVE).methods
        .filter { it.name in GIF_READS }.associate { method -> method.name to method.code().map { it.opcode } }

    /**
     * Every 450 build has the comment GIF model the bridges read: three public interfaces with one
     * tree-backed and one parsed class each, every getter proved by the key its tree reads and the
     * field its parsed class returns, whatever the build renamed it to.
     */
    @Test fun everyBuildHasTheCommentGifModelTheGifBridgesRead() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("every 452 build", Fixtures.BUILDS, bundles.size)
        val checked = mutableListOf<String>()
        for (bundle in bundles) {
            val label = if (bundle.extension == "apk") bundle.parentFile.name else bundle.name
            val classes = gifFixture(bundle)
            val plan = discovering(PHOTO_PATCH) { commentGif(classes) }
            val keys = GIF_KEYS.zip(plan.reads.map { it.second })
            assertEquals(label, listOf(GIPHY, GIPHY, GIPHY, GIF_IMAGES, GIF_RENDITION, GIF_RENDITION, GIF_RENDITION,
                GIF_RENDITION, GIF_RENDITION), keys.map { it.second.definingClass })
            assertEquals(label, listOf("Ljava/lang/Boolean;", GIF_IMAGES, GIF_IMAGES, GIF_RENDITION, STRING, STRING, STRING,
                INTEGER, INTEGER), keys.map { it.second.returnType })
            for ((key, getter) in keys) {
                val tree = classes.values.single { getter.definingClass in it.interfaces && treeBacked(it, classes) }
                assertTrue("$label: $key", readsKey(tree.methods.single { it.matches(getter) }, classes, key.hashCode()))
            }
            checked += label
        }
        assertEquals(Fixtures.BUILDS, checked.distinct().size)
    }

    /**
     * #402: every build has the gallery pick Send saved GIFs as GIFs hooks, Unit return included, even
     * where Redex renamed kotlin.Unit (454's armeabi-v7a and x86 builds did). Only the comment screen and
     * the comment_image_ lambda are read from each build.
     */
    @Test fun everyBuildHasTheGalleryPickTheGifHookProves() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("every 455 build", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val label = if (bundle.extension == "apk") bundle.parentFile.name else bundle.name
            val native = (FixtureDex.classesHolding(bundle, COMMENT_SELECT) + FixtureDex.classesLoading(bundle, "comment_image_"))
                .associateBy { it.type }.values
            val select = native.flatMap { it.methods }.single { COMMENT_SELECT in it.strings() &&
                it.parameters() == listOf(STRING, STRING, "F", "Z") && it.returnType == "V" }
            val patch = PatchContexts.of(native + extension())
            var found: GifPickPlan? = null
            val warnings = PatchLogCapture.warnings {
                found = discovering(PHOTO_PATCH) { patch.gifPickOrNull(pickReply(select), patch.classPool()) }
            }
            assertEquals(label, emptyList<String>(), warnings)
            val pick = found ?: error("$label: the comment box's gallery pick wasn't found")
            assertEquals(label, select.definingClass, pick.pick.definingClass)
            discovering(PHOTO_PATCH) { patch.applyGifPick(pick) }
            assertGifPickWiring(patch, pick)
        }
    }

    /** A GIF reply on [select]'s screen. The gallery pick reads only that screen from it. */
    private fun pickReply(select: MethodReference): GifReplyPlan {
        val screen = select.definingClass
        fun call(name: String) = ImmutableMethodReference(screen, name, emptyList(), "V")
        return GifReplyPlan(ImmutableMethodReference.of(select), 0, emptyList(), emptyList(), call("reply"),
            ImmutableFieldReference(screen, "composer", OBJECT), call("target"), call("toHelper"), call("toInfo"), false,
            call("send"), 0, 0)
    }

    /**
     * The comment GIF model's classes in [bundle]: its three interfaces, every class implementing
     * one, and the tree classes' superclasses up to Pando's tree, in two passes over the dex files.
     */
    private fun gifFixture(bundle: File): Map<String, ClassDef> {
        val models = setOf(GIPHY, GIF_IMAGES, GIF_RENDITION)
        val pool = linkedMapOf<String, ClassDef>()
        val parents = mutableMapOf<String, String>()
        FixtureDex.forEach(bundle) { dex ->
            for (type in dex.classes) {
                type.superclass?.let { parents[type.type] = it }
                if (type.type in models || type.interfaces.any(models::contains)) pool[type.type] = ImmutableClassDef.of(type)
            }
        }
        val chain = mutableSetOf<String>()
        for (type in pool.values) {
            var parent = type.superclass
            while (parent != null && chain.add(parent)) parent = parents[parent]
        }
        // And the static helpers Redex outlined a getter's read into.
        val helpers = pool.values.flatMap { it.methods }.map { it.code() }.filter { it.size == 3 }
            .mapNotNull { code -> code[0].takeIf { it.opcode == Opcode.INVOKE_STATIC }?.call()?.definingClass }.toSet()
        pool.putAll(FixtureDex.classes(bundle, chain + helpers - pool.keys))
        return pool
    }

    /** Whether [method], or the static helper its whole body hands itself to, holds [literal]. */
    private fun readsKey(method: Method, classes: Map<String, ClassDef>, literal: Int): Boolean {
        fun holds(body: Method) = body.code().any { it is NarrowLiteralInstruction && it.narrowLiteral == literal }
        if (holds(method)) return true
        val code = method.code()
        val helper = code.singleOrNull { it.opcode == Opcode.INVOKE_STATIC }?.call()?.takeIf { code.size == 3 } ?: return false
        return classes[helper.definingClass]?.methods?.singleOrNull { it.matches(helper) }?.let(::holds) == true
    }

    @Test fun everyDeclaredFixtureSuppliesTheCommentsOwnPhotoAndInstagramsSaveAction() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        // The declared build, then the version's other builds: 459's 32-bit comment parsers read
        // media_comment_info in a helper (LX/0014;->A09 on 386513438). Their GIF button isn't pinned.
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }.map { it to version } } +
            Fixtures.otherBuilds().map { it to null }
        assertEquals("every build", Fixtures.BUILDS, bundles.size)
        for ((bundle, version) in bundles) {
            val MEDIA = FixtureDex.models(bundle).media
            val USER = FixtureDex.models(bundle).user
            val classes = fixtureClasses(bundle)
            val legacy = classes.filter { type -> type.methods.any { COMMENT_LEGACY in it.strings() } }.map { it.type }
            assertTrue("fixture lost the separate legacy surface", legacy.isNotEmpty())
            for (families in listOf("photo", "copy+photo", "photo+copy")) {
                val patch = PatchContexts.of(classes + extension())
                val stockRenderer = renderer(patch, patch.findCommentPhoto().surface)
                val original = NeutralNativePath(stockRenderer)
                val unchanged = CommentWorld.snapshot(patch, legacy)
                if (families == "copy+photo") patch.applyCommentMenu(patch.findCommentMenu())
                val plan = patch.findCommentPhoto()
                assertEquals("media_type 1 is a photo", 1, plan.photo)
                assertEquals(MEDIA, plan.kind.definingClass)
                // A video is told apart by these when media_type is missing: each getter names its own field.
                // 458 keeps both in Media's holder, so the patch writes a getter named for each.
                val media = patch.mutableClassDefBy(MEDIA)
                for ((getter, field) in listOf(plan.videoVersions to "video_versions", plan.videoDuration to "video_duration")) {
                    val body = media.methods.single { it.name == getter.name && it.parameterTypes.isEmpty() && it.returnType == getter.returnType }
                    assertTrue("${bundle.name}: $field getter", (field in body.strings() || body.name == HELD_GETTER_PREFIX + field) &&
                        body.code().any { it is NarrowLiteralInstruction && it.narrowLiteral == field.hashCode() })
                }
                assertEquals(listOf("Ljava/util/List;", "Ljava/lang/Double;"), listOf(plan.videoVersions, plan.videoDuration).map { it.returnType })
                assertEquals(MEDIA, plan.media.returnType)
                assertEquals(plan.surface.raw, plan.info.definingClass)
                assertEquals(plan.surface.raw, plan.gif.definingClass)
                assertNotNull("${bundle.name}: the comment GIF's model wasn't read", plan.gifModel)
                assertNotEquals(plan.icon, plan.label)
                // #502: a comment GIF's name, the one String getter that answers the tree's "title" read.
                val gifName = plan.gifName ?: error("${bundle.name}: the comment GIF's title wasn't found")
                assertEquals(listOf(GIPHY, "Ljava/lang/String;"), listOf(gifName.definingClass, gifName.returnType))
                assertTrue("${bundle.name}: a GIF's title getter is a plain getter", gifName.parameterTypes.isEmpty())
                // #402: Reply with a comment's GIF, labelled with the quick reply bar's own GIF button.
                val gifReply = plan.gifReply ?: error("${bundle.name}: the comment screen's Reply or GIF send wasn't found")
                version?.let { GIF_BUTTONS[it] }?.let { assertEquals("${bundle.name}: GIF button's icon and label", it, gifReply.icon to gifReply.label) }
                // #402: the comment box's gallery pick, on the same screen the GIF reply sends from.
                val gifPick = plan.gifPick ?: error("${bundle.name}: the comment box's gallery pick wasn't found")
                assertEquals(gifReply.select.definingClass, gifPick.pick.definingClass)
                // Who wrote the comment and when, for the save's name: read through the raw comment's
                // interface, each proved on its tree-backed class by the key it reads.
                val author = plan.author ?: error("${bundle.name}: the comment's author and time weren't found")
                assertEquals(listOf(plan.surface.raw, plan.surface.raw), listOf(author.user, author.createdAt).map { it.definingClass })
                assertEquals(listOf(USER, "Ljava/lang/Long;"), listOf(author.user, author.createdAt).map { it.returnType })
                val tree = classes.single { it.type == plan.surface.pando }
                assertTrue("${bundle.name}: created_at getter", tree.methods.single { it.matches(author.createdAt) }.code()
                    .any { it is NarrowLiteralInstruction && it.narrowLiteral == "created_at".hashCode() })
                val userField = tree.methods.single { it.matches(author.user) }.code()[0].field()!!
                assertTrue("${bundle.name}: the user getter answers the tree's \"user\" read", tree.methods.any { method ->
                    val code = method.code()
                    val read = code.indexOfFirst { it is NarrowLiteralInstruction && it.narrowLiteral == "user".hashCode() }
                    read >= 0 && code.drop(read).firstOrNull { it.opcode == Opcode.IPUT_OBJECT && it.field()?.type == USER }
                        ?.field().toString() == userField.toString()
                })
                // 455's selected comment keeps no raw comment of its own, so the patch keeps it there.
                val model = classes.single { it.type == plan.surface.selectedType }
                assertEquals("${bundle.name}: the patch keeps the raw comment", model.fields.none { it.type == plan.surface.raw },
                    plan.surface.keeping != null)
                patch.applyCommentPhoto(plan)
                if (families == "photo+copy") patch.applyCommentMenu(patch.findCommentMenu())
                assertPhotoWiring(patch, plan, MEDIA)
                CommentWorld.assertKeptRaw(patch, plan.surface, classes, "${bundle.name} $families")
                val hook = stockRenderer.code().indexOfFirst { it.call()?.toString() == COMMENT_HOOK }
                original.assertPreserved("${bundle.name} $families", stockRenderer, (hook - 3..hook + 1).toSet())
                assertEquals("legacy surface must not be reported as patched", unchanged, CommentWorld.snapshot(patch, legacy))
            }
            version?.let { checked += it }
        }
        assertEquals("declared build has no fixture", versions, checked)
    }

    /** [media] is the build's Media, renamed on 458. */
    private fun assertPhotoWiring(patch: BytecodePatchContext, plan: CommentPhotoPlan, media: String = MEDIA) {
        val surface = plan.surface
        val renderer = renderer(patch, surface).code()
        assertEquals(1, renderer.count { it.call()?.toString() == COMMENT_HOOK })
        val callAt = renderer.indexOfFirst { it.call()?.toString() == COMMENT_HOOK }
        assertTrue("hook must follow the popup guards", renderer.take(callAt).count { it.opcode == Opcode.IF_NEZ } >= 2)
        assertEquals(Opcode.MOVE_RESULT_OBJECT, renderer[callAt + 1].opcode)
        assertEquals(surface.rowConstructor.definingClass, patch.mutableClassDefBy(PHOTO_ROW).superclass)
        val native = patch.mutableClassDefBy(PHOTO_NATIVE).methods
        fun read(name: String) = native.single { it.name == name }.code()
        // Each read is one native step; the extension decides between them and counts where one stops.
        val selected = read("selected")
        assertEquals(listOf(Opcode.INSTANCE_OF, Opcode.RETURN), selected.map { it.opcode })
        assertEquals(surface.selectedType, (selected[0].reference() as TypeReference).type)
        val raw = read("raw")
        assertEquals(listOf(Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.RETURN_OBJECT), raw.map { it.opcode })
        assertEquals(surface.selectedType, (raw[0].reference() as TypeReference).type)
        assertEquals(surface.rawField.toString(), raw[1].field().toString())
        for ((name, getter) in listOf("gif" to plan.gif, "info" to plan.info, "media" to plan.media,
                "kind" to plan.kind, "mediaGif" to plan.mediaGif, "videoVersions" to plan.videoVersions,
                "videoDuration" to plan.videoDuration)) {
            val code = read(name)
            val invoke = if (getter.definingClass == media) Opcode.INVOKE_VIRTUAL else Opcode.INVOKE_INTERFACE
            assertEquals(name, listOf(Opcode.CHECK_CAST, invoke, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT), code.map { it.opcode })
            assertEquals(name, getter.definingClass, (code[0].reference() as TypeReference).type)
            assertEquals(name, getter.toString(), code[1].call().toString())
        }
        assertEquals(listOf(surface.raw, surface.raw, plan.media.definingClass, media, media, media, media),
            listOf(plan.gif, plan.info, plan.media, plan.kind, plan.mediaGif, plan.videoVersions, plan.videoDuration)
                .map { it.definingClass })
        // The author and time read only once they were found; otherwise the stubs answer null.
        for ((name, getter) in listOf("author" to plan.author?.user, "createdAt" to plan.author?.createdAt)) {
            val code = read(name)
            if (getter == null) {
                assertNotEquals(name, Opcode.CHECK_CAST, code.first().opcode)
                continue
            }
            assertEquals(name, listOf(Opcode.CHECK_CAST, Opcode.INVOKE_INTERFACE, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT),
                code.map { it.opcode })
            assertEquals(name, surface.raw, (code[0].reference() as TypeReference).type)
            assertEquals(name, getter.toString(), code[1].call().toString())
        }
        val username = patch.mutableClassDefBy(INSTAGRAM_MEDIA).methods.single { it.name == "username" }.code().first().opcode
        assertEquals("the username bridge is filled exactly when the author is read", plan.author != null, username == Opcode.CHECK_CAST)
        val kind = read("photoKind")
        assertEquals(listOf(Opcode.CONST, Opcode.RETURN), kind.map { it.opcode })
        assertEquals(plan.photo, (kind[0] as NarrowLiteralInstruction).narrowLiteral)
        for (call in listOf(plan.gif, plan.info, plan.media, plan.kind, plan.mediaGif, plan.videoVersions, plan.videoDuration)) {
            assertEquals("$call is read once", 1, native.sumOf { method -> method.code().count { it.call()?.toString() == call.toString() } })
        }
        // A GIF's reads go in only once its whole model was proved; otherwise each stub answers null.
        val gif = plan.gifModel
        for ((index, name) in GIF_READS.withIndex()) {
            val code = read(name)
            if (gif == null) {
                assertNotEquals(name, Opcode.CHECK_CAST, code.first().opcode)
                assertTrue(name, code.none { it.call() != null })
                continue
            }
            val getter = gif.reads[index].second
            assertEquals(name, listOf(Opcode.CHECK_CAST, Opcode.INVOKE_INTERFACE, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT),
                code.map { it.opcode })
            assertEquals(name, getter.definingClass, (code[0].reference() as TypeReference).type)
            assertEquals(name, getter.toString(), code[1].call().toString())
            assertEquals("$getter is read once", 1, native.sumOf { method -> method.code().count { it.call()?.toString() == getter.toString() } })
        }
        // A GIF's name goes in on its own getter, whatever the rest of the model did; otherwise it answers null.
        val titleBridge = read(GIF_NAME_READ)
        val title = plan.gifName
        if (title == null) {
            assertTrue(GIF_NAME_READ, titleBridge.none { it.call() != null })
        } else {
            assertEquals(GIF_NAME_READ, listOf(Opcode.CHECK_CAST, Opcode.INVOKE_INTERFACE, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT),
                titleBridge.map { it.opcode })
            assertEquals(GIF_NAME_READ, title.definingClass, (titleBridge[0].reference() as TypeReference).type)
            assertEquals(GIF_NAME_READ, title.toString(), titleBridge[1].call().toString())
        }
        assertTrue("the old all-in-one bridge is gone", native.none { it.name == "photoMedia" })
        val factory = native.single { it.name == "newRow" }.code()
        assertTrue(factory.any { it.field()?.toString() == surface.style.toString() })
        assertTrue(factory.any { (it.reference() as? TypeReference)?.type == PHOTO_ROW })
        assertEquals(listOf(plan.icon, plan.label), factory.filter { it.opcode == Opcode.CONST }.map { (it as NarrowLiteralInstruction).narrowLiteral })
        val callback = native.single { it.name == "callback" }.code()
        assertTrue(callback.any { it.opcode == Opcode.INSTANCE_OF && (it.reference() as? TypeReference)?.type == PHOTO_ROW })
        // Only an owned Save row gives up its callback; a stock or Copy row reads as null.
        assertEquals(listOf(Opcode.INSTANCE_OF, Opcode.IF_EQZ, Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.RETURN_OBJECT,
            Opcode.CONST_4, Opcode.RETURN_OBJECT), callback.map { it.opcode })
        assertEquals(surface.callback.toString(), callback[3].field().toString())
        val callbackAddresses = callback.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        assertEquals(callbackAddresses[5], callbackAddresses[1] + (callback[1] as OffsetInstruction).codeOffset)
        val images = patch.mutableClassDefBy(INSTAGRAM_MEDIA).methods
        for (name in listOf("imageVersions", "imageCandidates", "candidateUrl", "candidateWidth", "candidateHeight")) {
            assertEquals(name, Opcode.CHECK_CAST, images.single { it.name == name }.code().first().opcode)
        }
        assertGifReplyWiring(patch, plan)
        assertGifPickWiring(patch, plan.gifPick)
    }

    /**
     * #402: the gallery pick hands over the picked path and the screen right after reading the path,
     * leaves through its Unit return on a 1, and clearPick attaches nothing to that screen.
     */
    private fun assertGifPickWiring(patch: BytecodePatchContext, pick: GifPickPlan?) {
        val clear = patch.mutableClassDefBy(GIF_REPLY_NATIVE).methods.single { it.name == "clearPick" }.code()
        if (pick == null) {
            assertTrue("clearPick stays a stub without the pick", clear.none { it.call() != null })
            return
        }
        val code = patch.mutableClassDefBy(pick.method.definingClass).methods.single { it.matches(pick.method) }.code()
        val hook = code.indices.single { code[it].call()?.toString() == GIF_PICKED }
        assertEquals(pick.hookAt + 2, hook)
        assertEquals(Opcode.IGET_OBJECT, code[pick.hookAt - 1].opcode)
        assertEquals(STRING, code[pick.hookAt - 1].field()?.type)
        val copies = code.subList(pick.hookAt, hook)
        assertEquals(List(2) { Opcode.MOVE_OBJECT_FROM16 }, copies.map { it.opcode })
        assertEquals(listOf(pick.path, pick.screen), copies.map { (it as TwoRegisterInstruction).registerB })
        assertEquals(pick.spares, copies.map { (it as TwoRegisterInstruction).registerA })
        assertEquals(pick.spares, code[hook].arguments())
        assertEquals(listOf(Opcode.MOVE_RESULT, Opcode.IF_NEZ), code.subList(hook + 1, hook + 3).map { it.opcode })
        val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        val exit = addresses.indexOf(addresses[hook + 2] + (code[hook + 2] as OffsetInstruction).codeOffset)
        // kotlin.Unit, or what Redex renamed it to on this build: a static holding its own class.
        assertEquals(Opcode.SGET_OBJECT, code[exit].opcode)
        val unit = code[exit].field() ?: error("a sent GIF leaves through the Unit return")
        assertEquals("a sent GIF leaves through the Unit return", unit.definingClass, unit.type)
        assertEquals(Opcode.RETURN_OBJECT, code[exit + 1].opcode)
        assertEquals(listOf("Lcom/instagram/common/gallery/Medium;"), pick.pick.parameters())
        assertEquals(listOf(Opcode.CHECK_CAST, Opcode.CONST_4, Opcode.INVOKE_VIRTUAL, Opcode.RETURN_VOID), clear.map { it.opcode })
        assertEquals(pick.pick.definingClass, (clear[0].reference() as TypeReference).type)
        assertEquals(pick.pick.toString(), clear[2].call().toString())
    }

    private fun renderer(patch: BytecodePatchContext, surface: CommentSurface) =
        patch.mutableClassDefBy(surface.renderer.definingClass).methods.single { it.matches(surface.renderer) }

    private fun stubs(patch: BytecodePatchContext, type: String) = CommentWorld.snapshot(patch, listOf(type))

    /**
     * The GIF reply goes in whole or not at all: the selection hands over the screen, the comment it
     * resolved and both IDs right after resolving it, and every bridge calls what discovery proved.
     */
    private fun assertGifReplyWiring(patch: BytecodePatchContext, plan: CommentPhotoPlan) {
        val bridges = patch.mutableClassDefBy(GIF_REPLY_NATIVE).methods
        fun read(name: String) = bridges.single { it.name == name }.code()
        val reply = plan.gifReply
        if (reply == null) {
            val select = patch.commentSelect()
            val code = patch.mutableClassDefBy(select.definingClass).methods.single { it.matches(select) }.code()
            assertTrue("no selection hook without the GIF reply", code.none { it.call()?.toString() == GIF_REPLY_SELECTING })
            assertEquals("the GIF reply's bridges stay stubs", stubs(PatchContexts.of(extension()), GIF_REPLY_NATIVE),
                stubs(patch, GIF_REPLY_NATIVE))
            return
        }
        val select = patch.mutableClassDefBy(reply.select.definingClass).methods.single { it.matches(reply.select) }.code()
        val hook = select.indices.single { select[it].call()?.toString() == GIF_REPLY_SELECTING }
        assertEquals("the hook follows the comment the selection resolved", reply.hookAt + 4, hook)
        assertEquals(Opcode.MOVE_RESULT_OBJECT, select[reply.hookAt - 1].opcode)
        val copies = select.subList(reply.hookAt, hook)
        assertEquals(List(4) { Opcode.MOVE_OBJECT_FROM16 }, copies.map { it.opcode })
        assertEquals(reply.registers, copies.map { (it as TwoRegisterInstruction).registerB })
        assertEquals(reply.spares, copies.map { (it as TwoRegisterInstruction).registerA })
        assertEquals(reply.spares, select[hook].arguments())
        val screen = reply.select.definingClass
        assertEquals(listOf(screen, screen), listOf(reply.reply, reply.send).map { it.definingClass })
        val replies = read("reply")
        assertEquals(listOf(Opcode.CONST_4, Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.RETURN_VOID), replies.map { it.opcode })
        assertEquals(reply.reply.toString(), replies[2].call().toString())
        val target = read("target")
        assertEquals(listOf(Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.IF_EQZ, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT,
            Opcode.RETURN_OBJECT), target.map { it.opcode })
        assertEquals(reply.composer.toString(), target[1].field().toString())
        assertEquals(reply.target.toString(), target[3].call().toString())
        assertEquals(reply.composer.type, reply.target.definingClass)
        // Only a comment's GIF is converted; anything else answers null before a call is made.
        val info = read("info")
        assertEquals(listOf(Opcode.INSTANCE_OF, Opcode.IF_EQZ, Opcode.CHECK_CAST), info.take(3).map { it.opcode })
        assertEquals(GIPHY, (info[0].reference() as TypeReference).type)
        val toInfo = reply.toInfo
        if (toInfo == null) {
            // 457's send takes the GIF's interface itself: the bridge hands it over as it is.
            assertEquals(null, reply.toHelper)
            assertEquals(emptyList<String>(), info.mapNotNull { it.call()?.toString() })
            assertEquals(GIPHY, reply.send.parameters()[1])
        } else {
            assertEquals(listOf(reply.toHelper, toInfo).map { it.toString() }, info.mapNotNull { it.call()?.toString() })
            assertEquals(reply.send.parameters()[1], toInfo.returnType)
        }
        val send = read("send")
        assertEquals(listOf(Opcode.CHECK_CAST, Opcode.CHECK_CAST, Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.RETURN_VOID),
            send.map { it.opcode })
        assertEquals(reply.send.toString(), send[3].call().toString())
        assertEquals(plan.surface.rowConstructor.definingClass, patch.mutableClassDefBy(GIF_REPLY_ROW).superclass)
        assertEquals(listOf(reply.icon, reply.label),
            read("newRow").filter { it.opcode == Opcode.CONST }.map { (it as NarrowLiteralInstruction).narrowLiteral })
        assertTrue(read("callback").any { it.opcode == Opcode.INSTANCE_OF && (it.reference() as? TypeReference)?.type == GIF_REPLY_ROW })
        assertNotEquals("its own label, not Save's", plan.label, reply.label)
        assertNotEquals("its own icon, not Save's", plan.icon, reply.icon)
    }

    private fun extension() = listOf(COMMENT_NATIVE, COPY_ROW, COMMENT_COPY, COMMENT_ACTIONS,
        PHOTO_NATIVE, PHOTO_ROW, COMMENT_PHOTO, INSTAGRAM_MEDIA, GIF_REPLY_NATIVE, GIF_REPLY_ROW, COMMENT_GIF_REPLY,
        COMMENT_GIF_PICK, GIF_INSTAGRAM_NATIVE)
        .map(ExtensionDex::classDef)

    /**
     * The fixture classes both families read, without holding a whole APK: the classes holding each
     * anchor and the models around them, then what those reference, as the copy fixture test does,
     * and the nested comment media, its parser, the media kind and the native actions beside Copy.
     */
    private fun fixtureClasses(bundle: File): List<ClassDef> {
        val MEDIA = FixtureDex.models(bundle).media
        val pool = linkedMapOf<String, ClassDef>()
        fun add(types: Collection<ClassDef>) = types.forEach { pool.putIfAbsent(it.type, it) }
        fun load(types: Collection<String>) = add(FixtureDex.classes(bundle, types.toSet() - pool.keys).values)
        fun references(types: Collection<ClassDef>): Set<String> {
            val found = mutableSetOf<String>()
            for (type in types) {
                type.superclass?.let(found::add)
                found += type.interfaces
                for (method in type.methods) for (instruction in method.code()) when (val reference = instruction.reference()) {
                    is MethodReference -> { found += reference.definingClass; found += reference.returnType; found += reference.parameters() }
                    is FieldReference -> { found += reference.definingClass; found += reference.type }
                    is TypeReference -> found += reference.type
                }
            }
            return found.filter { it.startsWith("L") }.toSet()
        }
        fun scan(wanted: (ClassDef) -> Boolean) {
            val found = mutableListOf<ClassDef>()
            FixtureDex.forEach(bundle) { dex -> dex.classes.forEach { if (it.type !in pool && wanted(it)) found += ImmutableClassDef.of(it) } }
            add(found)
        }
        for (anchor in listOf(COMMENT_SELECT, JSON_ROOT_FIELD, "CopyText", COMMENT_LEGACY, COMMENT_MEDIA_KEY)) {
            add(FixtureDex.classesHolding(bundle, anchor))
        }
        val select = pool.values.flatMap { it.methods }.single { COMMENT_SELECT in it.strings() &&
            it.parameters() == listOf(STRING, STRING, "F", "Z") && it.returnType == "V" }
        val selected = selectionType(select)
        load(listOf(selected))
        load(pool.getValue(selected).fields.map { it.type })
        // The raw comment is a field of the selected comment, or on 455 only what its conversion is handed.
        val makers = FixtureDex.classesCreating(bundle, setOf(selected))
        add(makers)
        val handed = makers.flatMap { it.methods }.filter { it.returnType == selected }.flatMap { it.parameters() }.toSet()
        load(handed.filter { it.startsWith("L") })
        val raw = pool.values.single { type -> AccessFlags.INTERFACE.isSet(type.accessFlags) &&
            type.type in pool.getValue(selected).fields.map { it.type } + handed && type.methods.any { it.returnType == GIPHY } }.type
        scan { type -> raw in type.interfaces || type.methods.any { method -> method.returnType == selected ||
            method.parameters().let { it.size == 5 && it[1] == selected && it[3] == LIST && it[4] == "F" } } }
        val parsed = pool.values.filter { raw in it.interfaces }.map { it.type }.toSet()
        scan { type -> type.methods.any { method -> method.name == "unsafeParseFromJson" &&
            method.code().any { it.call()?.let { call -> call.name == "<init>" && call.definingClass in parsed } == true } } }
        load(references(pool.values.toList()))
        load(CommentWorld.rowConversionTypes(pool.values))
        // The comment's own media: its interface, both of its classes and the parser of the parsed one.
        val info = pool.values.filter { raw in it.interfaces }.flatMap { it.methods }
            .filter { method -> method.parameterTypes.isEmpty() && method.returnType.startsWith("L") &&
                method.code().any { it is NarrowLiteralInstruction && it.narrowLiteral == COMMENT_MEDIA_KEY.hashCode() } }
            .map { it.returnType }.distinct().single()
        scan { info in it.interfaces }
        val infoModels = pool.values.filter { info in it.interfaces }.map { it.type }.toSet()
        // 458 inlines the parsed model's constructor into its parser, which keeps only the allocation.
        scan { type -> type.methods.any { method -> method.name == "unsafeParseFromJson" && method.code().any {
            it.opcode == Opcode.NEW_INSTANCE && (it.reference() as? TypeReference)?.type in infoModels } } }
        // Instagram's native actions beside Copy, and the pool their names come from.
        val family = pool.values.single { type -> type.methods.any { it.name == "toString" && "CopyText" in it.strings() } }.superclass!!
        scan { it.superclass == family }
        load(listOf(MEDIA, IMAGE_INFO, PANDO_IMAGE_INFO, IMAGE_URL))
        val focus = pool.values.filter { it.superclass == family || it.type in infoModels ||
            it.methods.any { method -> method.name == "unsafeParseFromJson" &&
                method.code().any { instruction -> instruction.call()?.definingClass in infoModels } } }
        load(references(focus))
        // The media itself references most of the app, so only the kinds its media_type reads map through,
        // by a static (Integer) call or, on 454, by a get on a static Map the kind keeps.
        val kindReads = pool.getValue(MEDIA).methods.filter { method ->
            method.code().any { it is NarrowLiteralInstruction && it.narrowLiteral == "media_type".hashCode() }
        }
        load(kindReads.flatMap { method -> method.code().mapNotNull { it.call() }.filter { it.parameters() == listOf(INTEGER) } }
            .map { it.returnType } +
            kindReads.flatMap { method -> method.code().mapNotNull { it.field() }.filter { it.type == "Ljava/util/Map;" } }
                .map { it.definingClass })
        // 457 maps it in the media's helpers (MediaExtKt;->A0a(Integer, boolean) on 386314341, LX/09bt;->A0F on 386614099).
        val extensions = FixtureDex.models(bundle).mediaHelpers
        load(listOf(extensions))
        load(pool[extensions]?.methods?.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.parameters().firstOrNull() == INTEGER
        }?.map { it.returnType }.orEmpty())
        // A comment GIF's model: its interfaces, the classes implementing them, and the trees' superclasses.
        gifFixture(bundle).forEach { (type, classDef) -> pool.putIfAbsent(type, classDef) }
        // The GIF reply: the quick reply bar its label and icon come from, the comment screen's Reply
        // target and GIF send, and what a comment's GIF is converted through before it's sent.
        scan { type -> type.methods.any { method -> startsReplyBarTrace(method) || method.strings().any { it.startsWith(REPLY_BAR) } } }
        val screen = pool.getValue(select.definingClass)
        load((screen.methods.flatMap { it.parameters() } + screen.fields.map { it.type }).filter { it.startsWith("L") })
        load(pool.getValue(GIPHY).methods.map { it.returnType }.filter { it.startsWith("L") })
        load(references(listOf(screen)))
        // #402: the comment box's gallery pick, the lambda that makes its comment_image_ still.
        add(FixtureDex.classesLoading(bundle, "comment_image_"))
        // The JSON input's subclasses: 459's base parser tells the current-token accessors apart (LX/08Yi; on 386513489).
        val inputs = pool.values.flatMap { it.methods }.filter { it.name == "unsafeParseFromJson" }
            .mapNotNull { it.parameters().singleOrNull() }.toSet()
        scan { it.superclass in inputs }
        return pool.values.toList()
    }

    private companion object {
        /**
         * Instagram's GIF icon and its GIF label on the quick reply bar, read from the declared build's resources:
         * instagram_gif_outline_24 (0x7f082660 in 456.1, 0x7f0810e1 in 459, 0x7f08113f in 460) and the label
         * loaded beside it in the bar (LX/0qjw;->A00 on 386314341; 0x7f1371a9 in 456.1, 0x7f137575 in 458,
         * 0x7f1376a5 in 459, 0x7f13776d in 460, where LX/0VIy;->A00 on 386614099 draws it).
         */
        val GIF_BUTTONS = mapOf("460.0.0.45.74" to (0x7f08113f to 0x7f13776d))
    }
}
