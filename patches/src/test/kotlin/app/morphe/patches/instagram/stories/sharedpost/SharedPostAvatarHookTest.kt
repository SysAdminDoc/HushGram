/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.sharedpost

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.reachingWrites
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Hide the picture on shared posts (#1064): in each build the shared post's sticker hands each of its
 * four draws of the post owner's profile picture, and the ring one style draws around it, to the
 * extension in place of the draw, from the same registers. The draw method's other drawBitmap, with a
 * paint of its own, the card outline the ring's paint also strokes and everything else stay as they were.
 */
class SharedPostAvatarHookTest {
    private val stickerParameters = listOf(
        "Lcom/instagram/common/typedurl/ImageUrl;",
        "Lcom/instagram/model/mediatype/MediaType;",
        "Lcom/instagram/model/mediatype/ProductType;",
    )
    private val canvas = "Landroid/graphics/Canvas;"
    private val drawBitmap = "Landroid/graphics/Canvas;->drawBitmap(Landroid/graphics/Bitmap;Landroid/graphics/Rect;" +
        "Landroid/graphics/RectF;Landroid/graphics/Paint;)V"
    private val drawCircle = "Landroid/graphics/Canvas;->drawCircle(FFFLandroid/graphics/Paint;)V"
    private val drawPath = "Landroid/graphics/Canvas;->drawPath(Landroid/graphics/Path;Landroid/graphics/Paint;)V"
    private val shaderAsk = "Landroid/graphics/Paint;->getShader()Landroid/graphics/Shader;"
    private val canvasScale = "Landroid/graphics/Canvas;->scale(FF)V"

    /** Both hooks are in the SharedPostLook the bundle ships, public and static, and the status is there to rewrite. */
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(SHARED_POST_LOOK).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(AVATAR, AVATAR_RING)) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
        val status = ExtensionDex.classDef(SETTINGS_STATUS).methods.single { it.name == SHARED_POST_AVATAR_STATUS }
        assertEquals("Z", status.returnType)
        assertTrue(status.parameterTypes.isEmpty())
    }

    /** Every declared build: four picture draws in two (Canvas) methods, one ring, each handed over as it was drawn. */
    @Test
    fun eachBuildHandsThePictureDrawsToTheExtension() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) check(bundle)
    }

    /** A build without the sticker gets the look without the switch: nothing found, nothing thrown. */
    @Test
    fun aBuildWithoutTheStickerLeavesOnlyThePictureSwitchOut() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)))
        assertNull(context.findSharedPostAvatar("LX/0CXh;"))
    }

    private fun check(bundle: File) {
        val label = bundle.name
        val composers = FixtureDex.classesLoading(bundle, MEDIA_WIDTH_ERROR)
        val stickerType = composers.flatMap { c -> c.methods.flatMap { it.code() } }.mapNotNull { it.call() }
            .filter { it.name == "<init>" && it.parameterTypes.map(Any::toString).containsAll(stickerParameters) }
            .map { it.definingClass }.toSet().single()
        val holders = FixtureDex.classesLoading(bundle, PROFILE_PICTURE)
        val classes = (holders + FixtureDex.classes(bundle, setOf(stickerType)).values).distinctBy { it.type }
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, classes))
        val stock: ClassDef = classes.single { it.type == stickerType }
        val stockMethods = stock.methods.associate { it.key() to it.code() }
        val stockByKey = stock.methods.associateBy { it.key() }

        val sites = context.findSharedPostAvatar(stickerType) ?: throw AssertionError("$label: no picture draws found")
        assertEquals(label, stickerType, sites.sticker)
        val pictures = sites.draws.filter { !it.ring }
        val rings = sites.draws.filter { it.ring }
        assertEquals("$label: four draws of the picture", 4, pictures.size)
        assertEquals("$label: one ring", 1, rings.size)
        val drawKey = "draw($canvas)V"
        val byMethod = pictures.groupBy { "${it.name}(${it.parameters.joinToString("")})V" }
        assertEquals("$label: two in draw and two in its private sibling: ${byMethod.keys}", setOf(2), byMethod.values.map { it.size }.toSet())
        assertTrue("$label: draw is one of them", drawKey in byMethod.keys)
        assertEquals("$label: the ring is drawn in draw", drawKey, rings.single().let { "${it.name}(${it.parameters.joinToString("")})V" })

        // Each picture draw takes one Bitmap field of the sticker's and one Paint field, the same for all four.
        val pictureFields = mutableSetOf<String>()
        val paintFields = mutableSetOf<String>()
        for (draw in pictures) {
            val method = stockByKey.getValue("${draw.name}(${draw.parameters.joinToString("")})V")
            val code = method.code()
            assertEquals("$label: ${draw.name}:${draw.index}", drawBitmap, code[draw.index].call().toString())
            assertEquals("$label: same registers", code[draw.index].arguments(), draw.registers)
            pictureFields += lastRead(method, draw.index, draw.registers[1])
            paintFields += lastRead(method, draw.index, draw.registers[4])
        }
        assertEquals("$label: one picture: $pictureFields", 1, pictureFields.size)
        assertEquals("$label: one paint: $paintFields", 1, paintFields.size)
        assertTrue("$label: a Bitmap of the sticker's", pictureFields.single().startsWith("$stickerType->") && pictureFields.single().endsWith(":Landroid/graphics/Bitmap;"))
        val stockDraw = stockMethods.getValue(drawKey)
        val stockDrawMethod = stockByKey.getValue(drawKey)
        val otherBitmaps = stockDraw.indices.filter { stockDraw[it].call()?.toString() == drawBitmap } - pictures.filter { it.name == "draw" }.map { it.index }.toSet()
        assertTrue("$label: draw keeps a drawBitmap of its own", otherBitmaps.isNotEmpty())
        for (at in otherBitmaps) {
            assertTrue("$label: with another paint", lastRead(stockDrawMethod, at, stockDraw[at].arguments()[4]) !in paintFields)
        }
        val ring = rings.single()
        assertEquals("$label: the ring", drawCircle, stockDraw[ring.index].call().toString())
        val ringPaint = lastRead(stockDrawMethod, ring.index, ring.registers[4])
        assertTrue("$label: the ring's paint strokes the card outline as well, which stays",
            stockDraw.indices.any { at ->
                stockDraw[at].call()?.toString() == drawPath &&
                    reachingWrites(stockDrawMethod, stockDraw, stockDraw[at].arguments()[2], at).any { stockDraw[it].field()?.toString() == ringPaint }
            })

        // What scripts/injected-mutation-contracts.txt picks the hooks' methods by: the (Canvas) void
        // instance methods holding profilePicBitmap are the two hooked, only draw asks a paint for its shader,
        // and only its sibling scales the canvas, so each of the two rules has one method.
        val holding = PatchContexts.of(FixtureDex.withStringPools(bundle, holders))
        val picked = holders.flatMap { c ->
            c.methods.filter { m ->
                !AccessFlags.STATIC.isSet(m.accessFlags) && m.returnType == "V" &&
                    m.parameterTypes.map(Any::toString) == listOf(canvas) && holding.loadsString(m, PROFILE_PICTURE)
            }
        }
        assertEquals("$label: the rules' methods", byMethod.keys.map { "$stickerType->$it" }.toSet(), picked.map { "${it.definingClass}->${it.key()}" }.toSet())
        assertEquals("$label: only draw asks for a shader", listOf("draw"), picked.filter { m -> m.code().any { it.call()?.toString() == shaderAsk } }.map { it.name })
        assertEquals("$label: only the sibling scales the canvas", byMethod.keys - drawKey,
            picked.filter { m -> m.code().any { it.call()?.toString() == canvasScale } }.map { it.key() }.toSet())

        context.hideSharedPostAvatar(sites)

        val patched = context.mutableClassDefBy(stickerType)
        for (method in patched.methods) {
            val key = method.key()
            val before = stockMethods.getValue(key)
            val after = method.code()
            assertEquals("$label: $key keeps its length", before.size, after.size)
            val hooked = sites.draws.filter { "${it.name}(${it.parameters.joinToString("")})V" == key }.associateBy { it.index }
            for (at in before.indices) {
                val draw = hooked[at]
                if (draw == null) {
                    assertEquals("$label: $key:$at as it was", before[at].text(), after[at].text())
                    continue
                }
                val hook = if (draw.ring) AVATAR_RING else AVATAR
                assertEquals("$label: $key:$at", hook, after[at].call().toString())
                assertEquals("$label: $key:$at static", if (draw.range) Opcode.INVOKE_STATIC_RANGE else Opcode.INVOKE_STATIC, after[at].opcode)
                assertEquals("$label: $key:$at from Instagram's registers", before[at].arguments(), after[at].arguments())
            }
        }
        val drawn = patched.methods.flatMap { it.code() }
        val stockBitmaps = stock.methods.flatMap { it.code() }.count { it.call()?.toString() == drawBitmap }
        assertEquals("$label: only the picture's drawBitmaps went", stockBitmaps - 4, drawn.count { it.call()?.toString() == drawBitmap })
        assertEquals("$label: no circle left", 0, drawn.count { it.call()?.toString() == drawCircle })
        assertEquals("$label: four picture hooks", 4, drawn.count { it.call()?.toString() == AVATAR })
        assertEquals("$label: one ring hook", 1, drawn.count { it.call()?.toString() == AVATAR_RING })
    }

    /** The one field every write of [register] reaching [at] in [method] reads, over its branches. */
    private fun lastRead(method: Method, at: Int, register: Int): String {
        val code = method.code()
        val writes = reachingWrites(method, code, register, at)
        assertTrue("v$register at $at arrives unwritten", writes.isNotEmpty())
        val fields = writes.map { write ->
            val read = code[write]
            assertEquals("v$register at $at comes from $write", Opcode.IGET_OBJECT, read.opcode)
            read.field().toString()
        }.toSet()
        assertEquals("v$register at $at: $fields", 1, fields.size)
        return fields.single()
    }

    private fun Instruction.arguments(): List<Int> = when (this) {
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        else -> emptyList()
    }

    private fun Method.key(): String = "$name(${parameterTypes.joinToString("")})$returnType"

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.call(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.field(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

    private fun Instruction.text(): String = "$opcode ${(this as? ReferenceInstruction)?.reference}"
}
