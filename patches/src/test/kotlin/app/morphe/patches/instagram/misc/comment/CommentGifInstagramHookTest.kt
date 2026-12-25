/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.comment

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.DetachedCopy
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.PatchLogCapture
import app.morphe.patches.instagram.misc.extension.originalName
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue
import java.io.File
import org.junit.Assert.*
import org.junit.Test

/**
 * #1136: Where favorite GIFs go. Every build has the save Instagram runs for a GIF in a chat, the
 * GIF file model it takes and the comment GIF's id, username and sizes, and the bridges hand the
 * comment GIF's own values to that save, each under the key it has on both sides.
 */
class CommentGifInstagramHookTest {
    private val saveFailure = "saveGif - url unexpected null pointer "
    private val mutation = "IGSaveGifMutation"
    private val gifUrlJson = "Lcom/instagram/model/mediasize/GifUrlImpl__JsonHelper;"

    @Test fun everyBuildHasInstagramsGifFavoriteSaveAndTheBridgesHandItTheCommentGifsOwnValues() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("every build", Fixtures.BUILDS, bundles.size)
        var refusedOnce = false
        for (bundle in bundles) {
            val label = if (bundle.extension == "apk") bundle.parentFile.name else bundle.name
            val classes = fixture(bundle)
            val patch = PatchContexts.of(classes.values + ExtensionDex.classDef(GIF_INSTAGRAM_NATIVE))
            var found: GifInstagramPlan? = null
            val warnings = PatchLogCapture.warnings { found = discovering(PHOTO_PATCH) { patch.gifInstagramOrNull(patch.classPool()) } }
            assertEquals(label, emptyList<String>(), warnings)
            val plan = found ?: error("$label: Instagram's GIF favorite save wasn't found")

            // The comment GIF's own id and username, and its rendition's three sizes, each read by its key.
            assertEquals(label, listOf(GIPHY, GIPHY, GIF_RENDITION, GIF_RENDITION, GIF_RENDITION),
                plan.reads.map { it.second.definingClass })
            assertEquals(label, listOf(STRING, STRING, INTEGER, INTEGER, INTEGER), plan.reads.map { it.second.returnType })
            for ((getter, key) in plan.reads.map { it.second }.zip(listOf("id", "username", "size", "webp_size", "mp4_size"))) {
                val tree = classes.values.single { getter.definingClass in it.interfaces && treeBacked(it, classes) }
                assertTrue("$label: $key", readsKey(tree.methods.single { it.matches(getter) }, classes, key.hashCode()))
            }

            // Each of the file's fields is the one Instagram's JSON writer writes under its key.
            val writer = classes.getValue(gifUrlJson).methods.single { it.parameters().getOrNull(1) == GIF_URL && it.returnType == "V" &&
                AccessFlags.STATIC.isSet(it.accessFlags) }.code()
            for ((field, key) in plan.file.zip(GIF_FILE_KEYS)) {
                assertEquals(label, GIF_URL, field.definingClass)
                assertEquals("$label: $key", key.second, field.type)
                val at = writer.indexOfFirst { (it.reference() as? StringReference)?.string == key.first }
                assertEquals("$label: $key", field.toString(), writer.subList(0, at).last { it.opcode == Opcode.IGET_OBJECT }.field().toString())
            }

            // The save of a chat's GIF, its instance, the GIF kind it compares, and what it's handed.
            val helper = classes.getValue(plan.save.definingClass)
            val save = helper.methods.single { it.matches(plan.save) }
            assertTrue(label, saveFailure in save.strings())
            assertEquals(label, helper.type, plan.instance.type)
            assertEquals(label, INTEGER, plan.kind.type)
            assertTrue("$label: the save sends through Instagram's save mutation", save.code().any { instruction ->
                instruction.opcode == Opcode.INVOKE_STATIC && instruction.call()?.let { call ->
                    classes[call.definingClass]?.methods?.singleOrNull { it.matches(call) }?.strings()?.contains(mutation)
                } == true
            })
            assertEquals(label, "ConstAnalyticsModule", classes.getValue(plan.module).originalName())
            assertTrue(label, save.parameters()[1] in classes.getValue(plan.module).interfaces)
            assertEquals(label, plan.scheduler.definingClass, plan.scheduler.returnType)
            assertTrue(label, save.parameters()[3] in classes.getValue(plan.scheduler.definingClass).interfaces)

            discovering(PHOTO_PATCH) { patch.applyGifInstagram(plan) }
            assertBridges(patch, plan, label)

            // Without the save, the bridges stay as the extension wrote them, so nothing is sent.
            if (!refusedOnce) {
                refusedOnce = true
                val without = PatchContexts.of(classes.values.filter { it.type != helper.type } + ExtensionDex.classDef(GIF_INSTAGRAM_NATIVE))
                val stubs = CommentWorld.snapshot(without, listOf(GIF_INSTAGRAM_NATIVE))
                var none: GifInstagramPlan? = null
                val refused = PatchLogCapture.warnings { none = discovering(PHOTO_PATCH) { without.gifInstagramOrNull(without.classPool()) } }
                assertNull(label, none)
                assertTrue("$label: $refused", refused.single().startsWith("Save comment photo: ") &&
                    refused.single().endsWith("favorite GIFs stay in HushGram's list only."))
                assertEquals(label, stubs, CommentWorld.snapshot(without, listOf(GIF_INSTAGRAM_NATIVE)))
            }
        }
    }

    /** Each read calls its getter on the interface it's typed as, and the save hands the helper what discovery proved. */
    private fun assertBridges(patch: BytecodePatchContext, plan: GifInstagramPlan, label: String) {
        val bridges = patch.mutableClassDefBy(GIF_INSTAGRAM_NATIVE).methods
        for ((name, getter) in plan.reads) {
            val code = bridges.single { it.name == name }.code()
            assertEquals("$label: $name", listOf(Opcode.CHECK_CAST, Opcode.INVOKE_INTERFACE, Opcode.MOVE_RESULT_OBJECT,
                Opcode.RETURN_OBJECT), code.map { it.opcode })
            assertEquals("$label: $name", getter.toString(), code[1].call().toString())
        }
        val save = bridges.single { it.name == "save" }
        assertEquals(label, listOf(OBJECT, OBJECT, STRING, STRING, "[Ljava/lang/Object;"), save.parameters())
        val code = save.code()
        assertEquals(label, GIF_URL, (code[0].reference() as TypeReference).type)
        assertEquals(label, "$GIF_URL-><init>()V", code[1].call().toString())
        // The file's values go in, each from its place in the array to the field its key names.
        val puts = code.filter { it.opcode == Opcode.IPUT_OBJECT }
        assertEquals(label, plan.file.map { it.toString() }, puts.map { it.field().toString() })
        val places = code.filter { it.opcode == Opcode.CONST_4 }.take(plan.file.size).map { (it as NarrowLiteralInstruction).narrowLiteral }
        assertEquals(label, plan.file.indices.toList(), places)
        assertTrue(label, puts.all { (it as TwoRegisterInstruction).registerB == 2 })
        val call = code.single { it.opcode == Opcode.INVOKE_VIRTUAL_RANGE }
        assertEquals(label, plan.save.toString(), call.call().toString())
        assertEquals(label, 3 to 13, (call as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
        // The instance, the context and session it was handed, the module, the app-wide scheduler, the
        // file, the GIF kind twice, the id and username it was handed, and nothing for a sticker.
        val before = code.subList(code.indexOfFirst { it.opcode == Opcode.SGET_OBJECT }, code.indexOf(call))
        assertEquals(label, listOf(plan.instance.toString(), plan.kind.toString()),
            before.filter { it.opcode == Opcode.SGET_OBJECT }.map { it.field().toString() })
        assertEquals(label, plan.module, (before.single { it.opcode == Opcode.NEW_INSTANCE }.reference() as TypeReference).type)
        assertEquals(label, listOf("comments"), before.mapNotNull { (it.reference() as? StringReference)?.string })
        assertEquals(label, plan.scheduler.toString(), before.single { it.opcode == Opcode.INVOKE_STATIC }.call().toString())
        assertEquals(label, listOf(Opcode.CONST_4, Opcode.RETURN), code.takeLast(2).map { it.opcode })
        assertEquals(label, 1, (code[code.size - 2] as NarrowLiteralInstruction).narrowLiteral)
    }

    /**
     * What the save's discovery reads from [bundle]: the comment GIF model's classes and their tree
     * superclasses, Instagram's GIF file model and its JSON writer, the classes holding the save's
     * and the mutation's strings, the constant analytics module, then the save's own types and every
     * implementation of the scheduler it takes.
     */
    private fun fixture(bundle: File): Map<String, ClassDef> {
        val models = setOf(GIPHY, GIF_IMAGES, GIF_RENDITION)
        val pool = linkedMapOf<String, ClassDef>()
        val parents = mutableMapOf<String, String>()
        val implementations = mutableMapOf<String, MutableSet<String>>()
        FixtureDex.forEach(bundle) { dex ->
            val holds = dex.stringSection.any { it == saveFailure || it == mutation }
            for (type in dex.classes) {
                type.superclass?.let { parents[type.type] = it }
                type.interfaces.forEach { implementations.getOrPut(it) { mutableSetOf() } += type.type }
                val wanted = type.type in models || type.interfaces.any(models::contains) || type.type == GIF_URL ||
                    type.type == gifUrlJson || type.staticFields.any { field ->
                        field.name == "__redex_internal_original_name" &&
                            (field.initialValue as? StringEncodedValue)?.value == "ConstAnalyticsModule"
                    } || holds && type.methods.any { method -> method.strings().any { it == saveFailure || it == mutation } }
                if (wanted) pool[type.type] = DetachedCopy.of(type)
            }
        }
        val save = pool.values.flatMap { it.methods }.single { saveFailure in it.strings() && it.parameterTypes.size == 12 }
        val chain = mutableSetOf<String>()
        for (type in pool.values) {
            var parent = type.superclass
            while (parent != null && chain.add(parent)) parent = parents[parent]
        }
        val helpers = pool.values.flatMap { it.methods }.map { it.code() }.filter { it.size == 3 }
            .mapNotNull { code -> code[0].takeIf { it.opcode == Opcode.INVOKE_STATIC }?.call()?.definingClass }.toSet()
        val kinds = save.code().filter { it.opcode == Opcode.SGET_OBJECT }.mapNotNull { it.field()?.definingClass }
        val scheduler = save.parameters()[3]
        val wanted = chain + helpers + kinds + save.parameters()[1] + scheduler + implementations[scheduler].orEmpty() +
            save.definingClass
        pool.putAll(FixtureDex.classes(bundle, wanted - pool.keys))
        return pool
    }

    /** Whether [method], or the static helper or superclass getter its whole body hands itself to, holds [literal]. */
    private fun readsKey(method: Method, classes: Map<String, ClassDef>, literal: Int): Boolean {
        fun holds(body: Method) = body.code().any { it is NarrowLiteralInstruction && it.narrowLiteral == literal }
        if (holds(method)) return true
        val code = method.code()
        val call = code.firstOrNull()?.takeIf { code.size == 3 && it.opcode in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_VIRTUAL) }
            ?.call() ?: return false
        return classes[call.definingClass]?.methods?.singleOrNull { it.matches(call) }?.let(::holds) == true
    }
}
