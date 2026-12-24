/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.media.background

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.feed.headerline.branchesOnto
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * After picture in picture (#909): the extension declares the forget stub, and in every build the
 * patch finds the one map Instagram keeps the window's width in and fills the stub to empty it.
 */
class PipWindowWidthsTest {
    @Test
    fun theStubIsInTheExtension() {
        val stub = ExtensionDex.classDef(PIP_WINDOW_WIDTHS).methods.filter { it.name == "forget" }
        assertEquals("one forget", 1, stub.size)
        assertTrue("public static", AccessFlags.PUBLIC.isSet(stub[0].accessFlags) && AccessFlags.STATIC.isSet(stub[0].accessFlags))
        assertEquals("()V", "(${stub[0].parameterTypes.joinToString("")})${stub[0].returnType}")
    }

    @Test
    fun eachBuildEmptiesTheWindowWidths() {
        var checked = 0
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val declared = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
        for (bundle in declared + Fixtures.otherBuilds()) {
            val label = bundle.name
            val readers = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it == "Landroid/view/WindowMetrics;" } }) { method ->
                method.implementation?.instructions?.any { instruction ->
                    val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                    call?.name == "getCurrentWindowMetrics" && call.definingClass == "Landroid/view/WindowManager;"
                } == true
            }
            assertTrue("$label: something reads the window's metrics", readers.isNotEmpty())
            val classes = FixtureDex.classes(bundle, readers.mapTo(HashSet()) { it.definingClass }).values
            val context = PatchContexts.of(classes.toList() + ExtensionDex.classDef(PIP_WINDOW_WIDTHS))

            val map = context.findWindowWidths("test")
            assertEquals("$label: a WeakHashMap", "Ljava/util/WeakHashMap;", map.type)
            val owner = classes.single { it.type == map.definingClass }
            assertTrue("$label: a static field of its class", owner.staticFields.any { it.name == map.name && it.type == map.type })

            context.forgetWindowWidths(map)
            val stub = context.mutableClassDefBy(PIP_WINDOW_WIDTHS).methods.single { it.name == "forget" }
            val code = stub.implementation!!.instructions.filter { it.opcode != Opcode.NOP }
            assertEquals("$label: reads the map", Opcode.SGET_OBJECT, code[0].opcode)
            assertEquals("$label: Instagram's", "$map", "${(code[0] as ReferenceInstruction).reference}")
            assertEquals("$label: skips a missing one", Opcode.IF_EQZ, code[1].opcode)
            assertEquals("$label: and empties it", "Ljava/util/WeakHashMap;->clear()V", "${(code[2] as ReferenceInstruction).reference}")
            assertEquals("$label: then returns", Opcode.RETURN_VOID, code[3].opcode)
            assertEquals("$label: nothing else", 4, code.size)
            checked++
        }
        assertEquals("every build is read", Fixtures.BUILDS, checked)
    }

    /** The hook Instagram calls and the stub the patch fills for the caption builders, public and static. */
    @Test
    fun theCaptionHookAndStubAreInTheExtension() {
        val methods = ExtensionDex.classDef(PIP_WINDOW_WIDTHS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue(methods.toString(), "captionsMade(Ljava/lang/Object;)V" in methods)
        assertTrue(methods.toString(), "remakeCaptions(Ljava/lang/Object;Landroid/content/Context;)V" in methods)
        assertEquals("one of each", 2, methods.count { it.startsWith("captionsMade(") || it.startsWith("remakeCaptions(") })
    }

    /**
     * The S22 still broke captions a few letters in after the map was emptied (#909): the feed's
     * caption builders were made at the window's width. In every build the patch finds them and their
     * holder, has the holder's constructor hand itself over right after it stores them, and fills the
     * stub to empty the holder's laid-out text and make them again at a Context's width: the calls
     * the main screen makes as it's created, not the holder's own way, which can keep the old width.
     */
    @Test
    fun eachBuildKeepsAndRemakesTheCaptionBuilders() {
        var checked = 0
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val declared = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
        for (bundle in declared + Fixtures.otherBuilds()) {
            val label = bundle.name
            val makers = FixtureDex.classesLoading(bundle, CAPTION_KIND)
            val pools = FixtureDex.withStringPools(bundle, makers).associateBy { it.type }
            val refill = makers.flatMap { it.methods }.single { method ->
                AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                    method.parameterTypes.map(Any::toString) == listOf("Landroid/content/Context;", method.definingClass, "I") &&
                    FixtureDex.loads(method, CAPTION_KIND, pools)
            }
            val builders = refill.definingClass
            val callers = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it == builders } }) { method ->
                method.implementation?.instructions?.any { it.text() == "$builders->${refill.name}(Landroid/content/Context;${builders}I)V" } == true
            }
            assertTrue("$label: a constructor makes them", callers.any { it.name == "<init>" })
            val holders = FixtureDex.classes(bundle, callers.mapTo(HashSet()) { it.definingClass }).values
            val context = PatchContexts.of(FixtureDex.withStringPools(bundle, makers + holders) + ExtensionDex.classDef(PIP_WINDOW_WIDTHS))

            val captions = context.findCaptionBuilders("test")
            assertEquals("$label: the builders", builders, captions.builders)
            assertEquals("$label: their holder makes them", captions.holder, callers.single { it.name == "<init>" }.definingClass)
            val remakeCalls = listOf(captions.empties, captions.width, captions.refill).map { "$it" }
            val opener = holders.filter { it.type == "Lcom/instagram/mainactivity/InstagramMainActivity;" }.flatMap { it.methods }.filter { method ->
                val calls = method.implementation?.instructions?.map { it.text() }?.filter { it in remakeCalls }?.toList()
                calls == remakeCalls
            }
            assertTrue("$label: the main screen makes these calls in this order as it's created: $remakeCalls", opener.isNotEmpty())
            val emptied = context.classDefBy(captions.holder).methods.single { it.name == captions.empties.name && it.parameterTypes.size == 1 }
            assertTrue("$label: empties the laid-out text", emptied.implementation!!.instructions.any { it.text() == "Landroid/util/LruCache;->evictAll()V" })

            val stock = context.classDefBy(captions.holder).methods.single { it.name == "<init>" }.implementation!!.instructions.filter { it.opcode != Opcode.NOP }.size
            context.keepCaptionBuilders(captions)
            val made = context.mutableClassDefBy(captions.holder).methods.single { it.name == "<init>" }
            val code = made.implementation!!.instructions.filter { it.opcode != Opcode.NOP }
            assertEquals("$label: one instruction more", stock + 1, code.size)
            val hooks = code.indices.filter { code[it].text() == CAPTIONS_MADE }
            assertEquals("$label: one hook", 1, hooks.size)
            val hook = hooks.single()
            val store = code[hook - 1]
            assertEquals("$label: right after the builders are stored", Opcode.IPUT_OBJECT, store.opcode)
            assertEquals("$label: their field", "${captions.field}", store.text())
            val call = code[hook] as Instruction3rc
            assertEquals("$label: a static call", Opcode.INVOKE_STATIC_RANGE, call.opcode)
            assertEquals("$label: of the holder itself", (store as TwoRegisterInstruction).registerB, call.startRegister)
            assertEquals("$label: and nothing else", 1, call.registerCount)
            val all = made.implementation!!.instructions.toList()
            assertTrue("$label: no branch skips it", branchesOnto(all, all.indexOf(code[hook])).isEmpty())
            val superCall = all.indexOfFirst { it.opcode == Opcode.INVOKE_DIRECT && it.text() == "Ljava/lang/Object;-><init>()V" }
            assertTrue("$label: after the holder is made", superCall in 0 until all.indexOf(code[hook]))
            val picked = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it == "Ljava/util/WeakHashMap;" } }) { it.pickedByCaptionsRule() }
            assertEquals("$label: the contract rule picks that constructor alone", listOf("${captions.holder}-><init>"), picked.map { "${it.definingClass}->${it.name}" })

            val stub = context.mutableClassDefBy(PIP_WINDOW_WIDTHS).methods.single { it.name == "remakeCaptions" }
            val body = stub.implementation!!.instructions.filter { it.opcode != Opcode.NOP }
            assertEquals("$label: two registers past the holder and the Context", 4, stub.implementation!!.registerCount)
            assertEquals(
                "$label: the stub",
                listOf(
                    Opcode.CHECK_CAST to captions.holder,
                    Opcode.INVOKE_STATIC to "${captions.empties}",
                    Opcode.IGET_OBJECT to "${captions.field}",
                    Opcode.INVOKE_STATIC to "${captions.width}",
                    Opcode.MOVE_RESULT to "",
                    Opcode.INVOKE_STATIC to "${captions.refill}",
                    Opcode.RETURN_VOID to "",
                ),
                body.map { it.opcode to it.text() },
            )
            assertEquals("$label: the holder emptied", 2, (body[1] as Instruction35c).registerC)
            assertEquals("$label: the width of the screen", 3, (body[3] as Instruction35c).registerC)
            assertEquals("$label: the screen, the builders and the width", listOf(3, 0, 1),
                (body[5] as Instruction35c).let { listOf(it.registerC, it.registerD, it.registerE) })
            checked++
        }
        assertEquals("every build is read", Fixtures.BUILDS, checked)
    }

    /**
     * What scripts/injected-mutation-contracts.txt picks captionsMade's method by: an instance
     * (Context, UserSession, then three Redex classes) void method calling LruCache(int),
     * WeakHashMap() and a Redex class's method taking (Context, a Redex class, int).
     */
    private fun Method.pickedByCaptionsRule(): Boolean {
        if (AccessFlags.STATIC.isSet(accessFlags) || returnType != "V") return false
        val types = parameterTypes.map(Any::toString)
        if (types.size != 5 || types[0] != "Landroid/content/Context;" || types[1] != "Lcom/instagram/common/session/UserSession;") return false
        if (types.drop(2).any { !it.startsWith("LX/") }) return false
        val calls = implementation?.instructions?.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference } ?: emptyList()
        return calls.any { "$it" == "Landroid/util/LruCache;-><init>(I)V" } && calls.any { "$it" == "Ljava/util/WeakHashMap;-><init>()V" } &&
            calls.any { call ->
                val taking = call.parameterTypes.map(Any::toString)
                call.definingClass.startsWith("LX/") && call.returnType == "V" && taking.size == 3 &&
                    taking[0] == "Landroid/content/Context;" && taking[1].startsWith("LX/") && taking[2] == "I"
            }
    }

    private fun Instruction.text(): String = when (val reference = (this as? ReferenceInstruction)?.reference) {
        is StringReference -> reference.string
        null -> ""
        else -> "$reference"
    }
}
