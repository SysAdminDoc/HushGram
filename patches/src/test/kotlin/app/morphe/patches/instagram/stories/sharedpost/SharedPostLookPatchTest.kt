/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.sharedpost

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * iOS look for shared posts (#968): in each 457 build the story composer hands the extension the
 * feed post card's 0.8 width as it loads it, and the shared post's sticker drawable hands it the
 * corner radius as it keeps it, the name's paint right after making it fake bold, and the canvas,
 * card and picture paint right before each flat card is drawn. Everything of Instagram's stays as it
 * was around those calls, and the sticker's other methods (the style a tap cycles to among them)
 * aren't touched.
 */
class SharedPostLookPatchTest {
    private val hooks = setOf(CARD_WIDTH, CORNER_RADIUS, CARD_SHADOW, NAME_PAINT, NAME_SIZE, NAME_BUILT)
    private val stickerParameters = listOf(
        "Lcom/instagram/common/typedurl/ImageUrl;",
        "Lcom/instagram/model/mediatype/MediaType;",
        "Lcom/instagram/model/mediatype/ProductType;",
    )
    private val drawPath = "Landroid/graphics/Canvas;->drawPath(Landroid/graphics/Path;Landroid/graphics/Paint;)V"
    private val setFakeBold = "Landroid/graphics/Paint;->setFakeBoldText(Z)V"
    private val shaderAsk = "Landroid/graphics/Paint;->getShader()Landroid/graphics/Shader;"
    private val profilePicture = "profilePicBitmap"

    /** A build without the composer stops the patch, naming it, with its status left off. */
    @Test
    fun aBuildItCantReadStopsThePatchWithItsStatusOff() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)))
        val refusal = assertThrows(PatchException::class.java) { sharedPostLookPatch.execute(context) }
        assertTrue(refusal.message, refusal.message!!.startsWith("iOS look for shared posts: "))
        val status = context.classDefBy(SETTINGS_STATUS).methods.first { it.name == SHARED_POST_LOOK_STATUS }.code()
        assertEquals("still off", 0, (status.first() as NarrowLiteralInstruction).narrowLiteral)
    }

    /** The four hooks the patch writes are in the SharedPostLook the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(SHARED_POST_LOOK).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in hooks) assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
    }

    /**
     * Every 457 build: one width, one radius, one name and four card shadows, each read from the
     * instruction the patch wrote, with the registers Instagram's own instructions use. On 386314341
     * that's LX/0TYA;->A01 loading 0.8 into v2, and LX/0H7a's constructor and draw.
     */
    @Test
    fun eachBuildHandsTheExtensionTheCardAsInstagramBuildsAndDrawsIt() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every 457 build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) check(bundle)
    }

    private fun check(bundle: File) {
        val label = bundle.name
        val composers = FixtureDex.classesLoading(bundle, MEDIA_WIDTH_ERROR)
        val stickerTypes = composers.flatMap { c -> c.methods.flatMap { it.code() } }.mapNotNull { it.call() }
            .filter { it.name == "<init>" && it.parameterTypes.map(Any::toString).containsAll(stickerParameters) }
            .map { it.definingClass }.toSet()
        val stickers = withSupers(bundle, stickerTypes)
        // The text drawables the sticker keeps in its fields, where the patch finds the name's own size setter.
        val held = stickers.filter { it.type in stickerTypes }.flatMap { it.fields }.map { it.type }
            .filter { it.startsWith("L") && !it.startsWith("Landroid/") && !it.startsWith("Ljava/") }.toSet()
        val classes = (composers + stickers + FixtureDex.classes(bundle, held).values).distinctBy { it.type }
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, classes))

        val sites = context.findSharedPostSites()

        // What scripts/injected-mutation-contracts.txt picks the width's method by (static, the
        // composer's first four parameters, the error string and the 0.8) is that one method's alone,
        // among every class that loads the string.
        val sizerShape = listOf(
            "Landroid/content/Context;", "Landroid/graphics/drawable/Drawable;",
            "Lcom/instagram/common/session/UserSession;", FixtureDex.models(bundle).media,
        )
        val picked = composers.flatMap { c ->
            c.methods.filter { m ->
                AccessFlags.STATIC.isSet(m.accessFlags) && m.returnType.startsWith("L") &&
                    m.parameterTypes.map(Any::toString).take(4) == sizerShape &&
                    m.code().any { it.literal() == STOCK_WIDTH_BITS } &&
                    context.loadsString(m, MEDIA_WIDTH_ERROR)
            }.map { "${it.definingClass}->${it.name}" }
        }
        assertEquals("$label: the width rule's method", listOf("${sites.composer}->${sites.sizer.name}"), picked)
        // And the shadow rule's (an instance (Canvas) void method holding profilePicBitmap that asks a
        // paint for its shader) is the sticker's draw alone, among every class that loads the string.
        val holders = FixtureDex.classesLoading(bundle, profilePicture)
        val holding = PatchContexts.of(FixtureDex.withStringPools(bundle, holders))
        val drawn = holders.flatMap { c ->
            c.methods.filter { m ->
                !AccessFlags.STATIC.isSet(m.accessFlags) && m.returnType == "V" &&
                    m.parameterTypes.map(Any::toString) == listOf("Landroid/graphics/Canvas;") &&
                    m.code().any { it.method() == shaderAsk } && holding.loadsString(m, profilePicture)
            }.map { "${it.definingClass}->${it.name}" }
        }
        assertEquals("$label: the shadow rule's method", listOf("${sites.sticker}->draw"), drawn)

        val composer = classes.single { it.type == sites.composer }
        val sticker = classes.single { it.type == sites.sticker }
        val stockSizer = composer.methods.single { it.named(sites.sizer) }.code()
        val stockMethods = sticker.methods.associate { it.key() to it.code() }
        val constructorKey = "<init>" + sites.constructor.parameterTypes.joinToString("", "(", ")") + "V"
        val drawKey = "draw(Landroid/graphics/Canvas;)V"
        val stockBuild = stockMethods.getValue(constructorKey)
        val stockDraw = stockMethods.getValue(drawKey)

        // The width: Instagram's 0.8 for a feed post, in the register it's used from.
        val width = stockSizer[sites.widthAt]
        assertEquals("$label: the width loads as a const", Opcode.CONST, width.opcode)
        assertEquals("$label: 0.8", STOCK_WIDTH_BITS, width.literal())
        assertEquals("$label: into its register", sites.widthRegister, (width as OneRegisterInstruction).registerA)

        // The radius: a (Context)F call, its result kept in a float of the sticker's own.
        assertEquals("$label: the radius comes from a call", Opcode.INVOKE_STATIC, stockBuild[sites.radiusAt - 2].opcode)
        assertEquals("$label: a (Context)F call", "(Landroid/content/Context;)F", stockBuild[sites.radiusAt - 2].call()!!.shape())
        assertEquals("$label: its result", sites.radiusRegister, (stockBuild[sites.radiusAt - 1] as OneRegisterInstruction).registerA)
        val kept = stockBuild[sites.radiusAt]
        assertEquals("$label: kept", Opcode.IPUT, kept.opcode)
        assertEquals("$label: from the result", sites.radiusRegister, (kept as TwoRegisterInstruction).registerA)
        assertEquals("$label: in a float of the sticker's", "${sites.sticker} F", kept.field()!!.let { "${it.definingClass} ${it.type}" })

        // The name: the TextPaint of a text drawable the sticker keeps, made fake bold.
        assertEquals("$label: the name's paint", setFakeBold, stockBuild[sites.nameAt].call().toString())
        assertEquals("$label: the paint's register", sites.nameRegister, (stockBuild[sites.nameAt] as FiveRegisterInstruction).registerC)
        val paintRead = (sites.nameAt - 1 downTo sites.nameAt - 3).first {
            stockBuild[it].opcode == Opcode.IGET_OBJECT && (stockBuild[it] as TwoRegisterInstruction).registerA == sites.nameRegister
        }
        assertEquals("$label: a TextPaint", "Landroid/text/TextPaint;", stockBuild[paintRead].field()!!.type)
        assertTrue("$label: the radius is kept before the name", sites.radiusAt < sites.nameAt)

        assertEquals("$label: four flat cards", CARD_DRAWS, sites.cardDraws.size)
        val stockDrawPaths = stockDraw.count { it.call()?.toString() == drawPath }

        context.hookSharedPostLook(sites)

        // The width hook goes right after the 0.8 loads and writes the answer back where Instagram reads it.
        val sizer = context.mutableClassDefBy(sites.composer).methods.single { it.named(sites.sizer) }.code()
        assertEquals("$label: one width hook", 1, sizer.count { it.method() == CARD_WIDTH })
        assertEquals("$label: the 0.8 still loads first", STOCK_WIDTH_BITS, sizer[sites.widthAt].literal())
        assertRangeCall(label, sizer[sites.widthAt + 1], CARD_WIDTH, sites.widthRegister)
        assertEquals(Opcode.MOVE_RESULT, sizer[sites.widthAt + 2].opcode)
        assertEquals("$label: the answer goes back in the width", sites.widthRegister, (sizer[sites.widthAt + 2] as OneRegisterInstruction).registerA)
        assertEquals("$label: then Instagram's own code, as it was", stockSizer.unpadded(), sizer.withoutHooks().unpadded())

        val patched = context.mutableClassDefBy(sites.sticker)
        val build = patched.methods.single { it.key() == constructorKey }.code()
        assertEquals("$label: one radius hook", 1, build.count { it.method() == CORNER_RADIUS })
        assertEquals("$label: one name hook", 1, build.count { it.method() == NAME_PAINT })
        assertRangeCall(label, build[sites.radiusAt], CORNER_RADIUS, sites.radiusRegister)
        assertEquals(Opcode.MOVE_RESULT, build[sites.radiusAt + 1].opcode)
        assertEquals("$label: the answer goes back in the radius", sites.radiusRegister, (build[sites.radiusAt + 1] as OneRegisterInstruction).registerA)
        assertEquals("$label: right before the sticker keeps it", Opcode.IPUT, build[sites.radiusAt + 2].opcode)
        assertEquals("$label: the name is still made fake bold", setFakeBold, build[sites.nameAt + 2].call().toString())
        assertRangeCall(label, build[sites.nameAt + 3], NAME_PAINT, sites.nameRegister)
        val finish = sites.nameFinish ?: throw AssertionError("$label: no place to finish the name")
        val returns = stockBuild.indices.filter { stockBuild[it].opcode == Opcode.RETURN_VOID }
        assertEquals("$label: the name is finished at each return", returns, finish.returns)
        assertEquals("$label: one size and one shadow per return", returns.size, build.count { it.method() == NAME_SIZE })
        assertEquals("$label: one shadow per return", returns.size, build.count { it.method() == NAME_BUILT })
        // Instagram calls the setter itself as it builds the sticker; the finish adds one per return.
        val stockSizings = stockBuild.count { it.method() == finish.sizeSetter }
        assertEquals("$label: through the name's own setter", stockSizings + returns.size, build.count { it.method() == finish.sizeSetter })
        assertEquals("$label: the constructor otherwise as it was", stockBuild.unpadded(), build.withoutNameFinish(finish).withoutHooks().unpadded())

        val draw = patched.methods.single { it.key() == drawKey }.code()
        val shadows = draw.indices.filter { draw[it].method() == CARD_SHADOW }
        assertEquals("$label: a shadow before each flat card", CARD_DRAWS, shadows.size)
        val cardFields = mutableSetOf<String>()
        for (at in shadows) {
            val call = draw[at] as FiveRegisterInstruction
            assertEquals("$label: shadow at $at", Opcode.INVOKE_STATIC, call.opcode)
            assertEquals("$label: shadow at $at takes three", 3, call.registerCount)
            val card = draw[at + 1] as FiveRegisterInstruction
            assertEquals("$label: right before the card is drawn", drawPath, draw[at + 1].call().toString())
            assertEquals("$label: on its canvas", card.registerC, call.registerC)
            assertEquals("$label: its card", card.registerD, call.registerD)
            assertEquals("$label: with its picture", card.registerE, call.registerE)
            for ((read, register) in listOf(at - 2 to card.registerD, at - 1 to card.registerE)) {
                assertEquals("$label: shadow at $at reads the sticker's own", Opcode.IGET_OBJECT, draw[read].opcode)
                assertEquals("$label: shadow at $at", register, (draw[read] as TwoRegisterInstruction).registerA)
                cardFields += draw[read].field()!!.toString()
            }
        }
        assertEquals("$label: one card Path and one picture Paint: $cardFields", 2, cardFields.size)
        assertTrue("$label: the style with Instagram's own shadow keeps its card unhooked",
            stockDrawPaths > CARD_DRAWS)
        assertEquals("$label: draw otherwise as it was", stockDraw.unpadded(), draw.withoutHooks().unpadded())

        // Nothing else of the sticker's changes, the style a tap cycles to included.
        for (method in patched.methods) {
            val key = method.key()
            if (key == constructorKey || key == drawKey) continue
            assertEquals("$label: $key as it was", stockMethods.getValue(key).unpadded(), method.code().unpadded())
        }
    }

    private fun assertRangeCall(label: String, instruction: Instruction, hook: String, register: Int) {
        assertEquals("$label: $hook", hook, instruction.method())
        assertEquals("$label: $hook as a range call", Opcode.INVOKE_STATIC_RANGE, instruction.opcode)
        val range = instruction as RegisterRangeInstruction
        assertEquals("$label: $hook takes one register", 1, range.registerCount)
        assertEquals("$label: $hook takes Instagram's", register, range.startRegister)
    }

    /** [types] and the superclasses the bundle carries for them, so the patch can see they're Drawables. */
    private fun withSupers(bundle: File, types: Set<String>): List<ClassDef> {
        val found = LinkedHashMap<String, ClassDef>()
        var next = types
        repeat(4) {
            val wanted = next - found.keys
            if (wanted.isEmpty()) return found.values.toList()
            val classes = FixtureDex.classes(bundle, wanted)
            found.putAll(classes)
            next = classes.values.mapNotNull { it.superclass }.filter { !it.startsWith("Landroid/") && !it.startsWith("Ljava/") }.toSet()
        }
        return found.values.toList()
    }

    private fun Method.key(): String = "$name(${parameterTypes.joinToString("")})$returnType"

    private fun Method.named(reference: MethodReference) = name == reference.name && returnType == reference.returnType &&
        parameterTypes.map(Any::toString) == reference.parameterTypes.map(Any::toString)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun MethodReference.shape(): String = "(${parameterTypes.joinToString("")})$returnType"

    private fun Instruction.call(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.field(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

    private fun Instruction.method(): String? = call()?.toString()

    private fun Instruction.literal(): Int? = if (opcode == Opcode.CONST) (this as NarrowLiteralInstruction).narrowLiteral else null

    /**
     * The code without the blocks that finish the name before each return: from the copy of `this`
     * to the nop the skip lands on, each checked for the shape the patch writes.
     */
    private fun List<Instruction>.withoutNameFinish(finish: NameFinish): List<Instruction> {
        val kept = toMutableList()
        while (true) {
            val built = kept.indexOfFirst { it.method() == NAME_BUILT }
            if (built < 0) return kept
            val start = built - 8
            val block = kept.subList(start, built + 2)
            assertEquals(
                listOf(
                    Opcode.MOVE_OBJECT_FROM16, Opcode.IGET_OBJECT, Opcode.IF_EQZ, Opcode.IGET_OBJECT, Opcode.IF_EQZ,
                    Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_STATIC, Opcode.NOP,
                ),
                block.map { it.opcode },
            )
            assertEquals(finish.nameField, block[1].field().toString())
            assertEquals(finish.paintField, block[3].field().toString())
            assertEquals(NAME_SIZE, block[5].method())
            assertEquals(finish.sizeSetter, block[7].method())
            assertEquals("the return right after", Opcode.RETURN_VOID, kept[built + 2].opcode)
            block.clear()
        }
    }

    /** The code without the patch's calls and the move-result each answer goes through. */
    private fun List<Instruction>.withoutHooks(): List<Instruction> {
        val kept = mutableListOf<Instruction>()
        var answer = false
        for (instruction in this) {
            if (answer) {
                answer = false
                if (instruction.opcode == Opcode.MOVE_RESULT) continue
            }
            if (instruction.method() in hooks) {
                answer = instruction.call()!!.returnType != "V"
                continue
            }
            kept += instruction
        }
        return kept
    }

    /** The instruction as text, a goto the hooks pushed out of a plain goto's reach read as the goto it was. */
    private fun Instruction.text(): String {
        val kind = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode
        return "$kind ${(this as? ReferenceInstruction)?.reference}"
    }

    /** The code as text without alignment nops, which a payload's move can add or drop. */
    private fun List<Instruction>.unpadded(): List<String> = filter { it.opcode != Opcode.NOP }.map { it.text() }
}
