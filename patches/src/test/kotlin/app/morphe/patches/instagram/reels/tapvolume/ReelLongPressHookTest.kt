/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tapvolume

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.download.video.REEL_TOUCH_STRING
import app.morphe.patches.instagram.reels.cleanup.SIMPLE_GESTURE_LISTENER
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #992: the question a reel's long press asks first, in the reel touch listener and the subclasses that declare their own. */
class ReelLongPressHookTest {
    private val motionEvent = "Landroid/view/MotionEvent;"
    private val view = "Landroid/view/View;"
    private val listener = "Lfixture/ReelTouch;"
    private val sheetTouch = "Lfixture/ReelSheetTouch;"
    private val quiet = "Lfixture/QuietTouch;"
    private val noLocal = "Lfixture/NoLocalTouch;"
    private val deep = "Lfixture/DeepTouch;"
    private val maker = "Lfixture/MakesATouch;"

    /** The hook the patch writes is in the ReelLongPress the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(REEL_LONG_PRESS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { it.name + it.parameterTypes.joinToString("", "(", ")") + it.returnType }
        assertTrue("$REEL_LONG_PRESS_STALE is not in the extension: $declared", REEL_LONG_PRESS_STALE.substringAfter("->") in declared)
    }

    /**
     * The listener's own long press comes first, then each subclass's that does something, a
     * grandchild's included, and each asks first with this and the event, a no going on to the stock
     * code. A subclass whose long press only returns, or has no local to borrow, and a class that only
     * makes a listener are left alone.
     */
    @Test
    fun theListenerAndItsSubclassesAskFirst() {
        val classes = classes()
        val patch = PatchContexts.of(classes)
        val presses = patch.findReelLongPress()
        assertNotNull("the stand-in listener", presses)
        assertEquals(listOf(listener, sheetTouch, deep), presses!!.map { it.definingClass })

        val stock = classes.associate { it.type to it.methods.associate { method -> method.key() to method.code() } }
        patch.applyReelLongPress(presses)
        for (owner in listOf(listener, sheetTouch, deep)) patch.press(owner).assertAsksFirst(owner, stock.getValue(owner).getValue(PRESS_KEY))
        for (owner in classes) {
            for (method in patch.mutableClassDefBy(owner.type).methods) {
                if (owner.type in setOf(listener, sheetTouch, deep) && method.key() == PRESS_KEY) continue
                assertStockKept("${owner.type}->${method.name}", stock.getValue(owner.type).getValue(method.key()), method.code())
            }
        }
    }

    /** Each way a build can differ leaves every long press alone, with nothing changed. */
    @Test
    fun aListenerThePatchCantReadIsLeftAloneUnchanged() {
        val cases = mapOf(
            "nothing loads the string" to classes(touches = 0),
            "two touches load it" to classes(touches = 2),
            "not a gesture listener" to classes(superclass = "Ljava/lang/Object;"),
            "no long press of its own" to classes(ownPress = false),
            "a jump to its start" to classes(jumpToStart = true),
            "no local to borrow" to classes(baseLocals = false),
        )
        for ((what, classes) in cases) {
            val patch = PatchContexts.of(classes)
            assertNull("$what: left out", patch.findReelLongPress())
            for (owner in classes) {
                val now = patch.classDefByOrNull(owner.type)!!.methods.associateBy { it.key() }
                for (method in owner.methods) assertStockKept("$what: ${owner.type}->${method.name}", method.code(), now.getValue(method.key()).code())
            }
        }
    }

    /**
     * In each of the version's builds the reel touch listener is found, with the Reels tab's subclass
     * among the long presses, the one that opens the sheet through its handlers before it calls the
     * listener's, and every one of them asks first with the stock code kept after it.
     */
    @Test
    fun eachDeclaredBuildChecksItsReelLongPresses() {
        for (bundle in bundles()) {
            val name = bundle.label()
            val slice = slice(bundle)
            val patch = PatchContexts.of(slice.classes)
            val presses = patch.findReelLongPress()
            assertNotNull("$name: the reel long presses", presses)
            presses!!
            assertEquals("$name: the listener's own comes first", slice.listener, presses.first().definingClass)
            assertTrue("$name: every one is the listener's or a subclass's", presses.all { it.definingClass == slice.listener || it.definingClass in slice.family })
            assertTrue("$name: the Reels tab's subclass, opening the sheet through its handlers, is among them: ${presses.map { it.definingClass }}", presses.any { press ->
                val calls = press.calls().map { it.second }
                ITERATOR_NEXT in calls && "${slice.listener}->${PRESS_KEY}V" in calls
            })
            val stock = presses.associate { it.definingClass to it.code() }
            patch.applyReelLongPress(presses)
            for (press in presses) patch.press(press.definingClass).assertAsksFirst("$name: ${press.definingClass}", stock.getValue(press.definingClass))
        }
    }

    /**
     * What scripts/injected-mutation-contracts.txt picks for the hook is, on every declared build,
     * the long presses the patch hooks and nothing else, each rule's one method: the listener's by its
     * class's end_scene_dismissal and its call handing the reel's View on, and each subclass's among
     * every (MotionEvent)V method of the APK that calls a Redex class's onLongPress, by its handler
     * walk, its pager's scroll mode, or a plain call and no scroll mode. A build whose subclasses
     * change shows here before DexDiff reads a patched APK.
     */
    @Test
    fun theContractRulesPickEachHookedLongPressAlone() {
        for (bundle in bundles()) {
            val name = bundle.label()
            val hooked = PatchContexts.of(slice(bundle).classes).findReelLongPress()!!.map { it.id() }.toSet()
            val listener = FixtureDex.classesHolding(bundle, REEL_TOUCH_STRING).flatMap { it.methods }
                .filter { it.isPress() && it.calls().any { (static, call) -> !static && SHEET_CALL.matches(call) } }.map { it.id() }
            val walked = FixtureDex.methodsWhere(bundle, { dex -> dex.stringSection.any { it == "onLongPress" } }) { method ->
                method.isPress() && method.calls().any { LX_LONG_PRESS.matches(it.second) }
            }
            fun picked(rule: (List<String>) -> Boolean) = walked.filter { rule(it.calls().map { call -> call.second }) }.map { it.id() }
            val handlers = picked { ITERATOR_NEXT in it }
            val scroll = picked { calls -> calls.any { SCROLL_MODE.matches(it) } }
            val plain = picked { calls -> calls.none { ANY_SCROLL_MODE.matches(it) } && calls.any { LX_VOID.matches(it) } }
            for ((rule, methods) in listOf("listener" to listener, "handlers" to handlers, "scroll mode" to scroll, "plain" to plain)) {
                assertEquals("$name: the $rule rule picks one method: $methods", 1, methods.size)
            }
            assertEquals("$name: the four rules pick the hooked long presses", hooked, (listener + handlers + scroll + plain).toSet())
        }
    }

    private class Slice(val classes: List<ClassDef>, val listener: String, val family: Set<String>)

    /** The classes loading the reel touch string, the listener's subclasses at every depth, and their string pools. */
    private fun slice(bundle: File): Slice {
        val holders = FixtureDex.classesLoading(bundle, REEL_TOUCH_STRING)
        val listeners = holders.filter { it.superclass == SIMPLE_GESTURE_LISTENER }
        assertEquals("${bundle.label()}: one gesture listener loads \"$REEL_TOUCH_STRING\"", 1, listeners.size)
        val family = mutableListOf<ClassDef>()
        var level = setOf(listeners.single().type)
        while (level.isNotEmpty()) {
            val next = FixtureDex.subclasses(bundle, level).filter { child -> family.none { it.type == child.type } }
            family += next
            level = next.map { it.type }.toSet()
        }
        val known = holders.mapTo(HashSet()) { it.type }
        return Slice(
            FixtureDex.withStringPools(bundle, holders + family.filter { it.type !in known }),
            listeners.single().type,
            family.mapTo(HashSet()) { it.type },
        )
    }

    private fun bundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("every 457 build", Fixtures.BUILDS, bundles.size)
        return bundles
    }

    private fun File.label(): String = if (extension == "apk") parentFile.name else name

    /** An instance onLongPress-shaped method with code: (MotionEvent)V. */
    private fun Method.isPress(): Boolean = !AccessFlags.STATIC.isSet(accessFlags) && returnType == "V" &&
        parameterTypes.map(Any::toString) == listOf(motionEvent) && implementation != null

    /** Each call the method makes: whether it's an invoke-static, and the method reference. */
    private fun Method.calls(): List<Pair<Boolean, String>> = implementation?.instructions?.mapNotNull { instruction ->
        val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference ?: return@mapNotNull null
        (instruction.opcode == Opcode.INVOKE_STATIC || instruction.opcode == Opcode.INVOKE_STATIC_RANGE) to call.toString()
    } ?: emptyList()

    private fun Method.id(): String = "$definingClass->$name"

    private fun BytecodePatchContext.press(owner: String): MutableMethod =
        mutableClassDefBy(owner).methods.single { it.key() == PRESS_KEY && it.returnType == "V" }

    /** The long press starts with the question, a no lands on the stock first instruction, and the rest is the stock code. */
    private fun MutableMethod.assertAsksFirst(what: String, stock: List<Instruction>) {
        val code = code()
        assertEquals(
            "$what: the hook's shape",
            listOf(Opcode.INVOKE_STATIC_RANGE, Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.RETURN_VOID),
            code.take(4).map { it.opcode },
        )
        assertEquals("$what: the question", REEL_LONG_PRESS_STALE, code[0].reference().toString())
        val registers = implementation!!.registerCount
        val range = code[0] as RegisterRangeInstruction
        assertEquals("$what: this and the event", listOf(registers - 2, registers - 1), (range.startRegister until range.startRegister + range.registerCount).toList())
        assertEquals("$what: the answer in the first local", 0, (code[1] as OneRegisterInstruction).registerA)
        assertEquals("$what: tested is the answer", 0, (code[2] as OneRegisterInstruction).registerA)
        val branch = implementation!!.instructions.elementAt(2) as BuilderOffsetInstruction
        assertEquals("$what: a no goes on to Instagram's long press", 4, branch.target.location.index)
        assertStockKept(what, stock, code.drop(4))
    }

    private fun assertStockKept(what: String, stock: List<Instruction>, kept: List<Instruction>) {
        fun kinds(code: List<Instruction>) = code.map { it.opcode.kind() to it.reference()?.toString() }.filter { it.first != Opcode.NOP }
        assertEquals("$what: Instagram's own code is kept", kinds(stock), kinds(kept))
    }

    private fun Opcode.kind(): Opcode = if (this == Opcode.GOTO_16 || this == Opcode.GOTO_32) Opcode.GOTO else this

    // ---- a stand-in shaped like Instagram 457's ------------------------------------------------

    /**
     * The reel touch listener, a SimpleOnGestureListener whose touch loads [REEL_TOUCH_STRING] and
     * whose long press opens the sheet. The Reels tab's subclass opens it its own way and calls the
     * listener's; one subclass's long press only returns, one only calls the listener's with no local
     * of its own, a grandchild calls the Reels tab's, and one class only makes a listener.
     */
    private fun classes(
        touches: Int = 1,
        superclass: String = SIMPLE_GESTURE_LISTENER,
        ownPress: Boolean = true,
        jumpToStart: Boolean = false,
        baseLocals: Boolean = true,
    ): List<ClassDef> {
        val touchMethods = (0 until touches).map { at ->
            method(listener, "A0$at", listOf(view, motionEvent), "Z", 1, """
                const-string v0, "$REEL_TOUCH_STRING"
                invoke-static { v0 }, Lfixture/Log;->mark(Ljava/lang/String;)V
                const/4 v0, 0x0
                return v0
            """)
        }
        val ownLongPress = if (baseLocals) {
            method(listener, "onLongPress", listOf(motionEvent), "V", 4, """
                ${if (jumpToStart) ":start" else ""}
                invoke-virtual { p1 }, $motionEvent->getDownTime()J
                move-result-wide v0
                const-wide/16 v2, 0x0
                cmp-long v0, v0, v2
                ${if (jumpToStart) "if-ltz v0, :start" else ""}
                if-eqz v0, :done
                invoke-virtual { p0, p1 }, $listener->sheet($motionEvent)V
                :done
                return-void
            """)
        } else {
            method(listener, "onLongPress", listOf(motionEvent), "V", 0, """
                invoke-virtual { p0, p1 }, $listener->sheet($motionEvent)V
                return-void
            """)
        }
        val base = classDef(
            listener, superclass,
            listOf(init(listener, superclass), method(listener, "sheet", listOf(motionEvent), "V", 0, "return-void")) +
                touchMethods + if (ownPress) listOf(ownLongPress) else emptyList(),
        )
        val sheet = classDef(sheetTouch, listener, listOf(
            init(sheetTouch, listener),
            method(sheetTouch, "onLongPress", listOf(motionEvent), "V", 1, """
                const/4 v0, 0x0
                invoke-virtual { p0, p1 }, $sheetTouch->sheet($motionEvent)V
                invoke-super { p0, p1 }, $listener->onLongPress($motionEvent)V
                return-void
            """),
        ))
        val quietTouch = classDef(quiet, listener, listOf(
            init(quiet, listener),
            method(quiet, "onLongPress", listOf(motionEvent), "V", 0, "return-void"),
        ))
        val noLocalTouch = classDef(noLocal, listener, listOf(
            init(noLocal, listener),
            method(noLocal, "onLongPress", listOf(motionEvent), "V", 0, """
                invoke-super { p0, p1 }, $listener->onLongPress($motionEvent)V
                return-void
            """),
        ))
        val deepTouch = classDef(deep, sheetTouch, listOf(
            init(deep, sheetTouch),
            method(deep, "onLongPress", listOf(motionEvent), "V", 1, """
                invoke-super { p0, p1 }, $sheetTouch->onLongPress($motionEvent)V
                const/4 v0, 0x1
                return-void
            """),
        ))
        val makes = classDef(maker, "Ljava/lang/Object;", listOf(
            method(maker, "make", emptyList(), "V", 1, """
                new-instance v0, $listener
                invoke-direct { v0 }, $listener-><init>()V
                return-void
            """),
            method(maker, "onLongPress", listOf(motionEvent), "V", 1, """
                const/4 v0, 0x0
                return-void
            """),
        ))
        return listOf(base, sheet, quietTouch, noLocalTouch, deepTouch, makes)
    }

    private fun init(owner: String, superclass: String): Method = method(owner, "<init>", emptyList(), "V", 0, """
        invoke-direct { p0 }, $superclass-><init>()V
        return-void
    """, constructor = true)

    private fun method(
        owner: String,
        name: String,
        parameters: List<String>,
        returns: String,
        registers: Int,
        body: String,
        constructor: Boolean = false,
    ): Method {
        val total = registers + 1 + parameters.size
        val flags = AccessFlags.PUBLIC.value or if (constructor) AccessFlags.CONSTRUCTOR.value else 0
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(total, emptyList(), null, null),
            ),
        )
        mutable.addInstructionsWithLabels(0, body.trimIndent())
        return ImmutableMethod.of(mutable)
    }

    private fun classDef(type: String, superclass: String, methods: List<Method>): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value, superclass, null, null, null, emptyList(), methods)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Method.key(): String = name + parameterTypes.joinToString(prefix = "(", postfix = ")")

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference

    private companion object {
        const val PRESS_KEY = "onLongPress(Landroid/view/MotionEvent;)"
        const val ITERATOR_NEXT = "Ljava/util/Iterator;->next()Ljava/lang/Object;"
        const val PAGER = "Lcom/instagram/common/ui/widget/reboundviewpager/ReboundViewPager;"

        // The contract rules' call tokens as DexDiff reads them: LX/*; any Redex class, ->* any name, a trailing * any run.
        val LX_LONG_PRESS = Regex("""LX/[^;]*;->onLongPress\(Landroid/view/MotionEvent;\)V""")
        val SHEET_CALL = Regex("""LX/[^;]*;->[^(]*\(Landroid/view/View;LX/[^;]*;LX/[^;]*;.*\)V""")
        val SCROLL_MODE = Regex(Regex.escape(PAGER) + """->setScrollMode\(LX/[^;]*;\)V""")
        val ANY_SCROLL_MODE = Regex(Regex.escape(PAGER) + """->setScrollMode\(.*\)V""")
        val LX_VOID = Regex("""LX/[^;]*;->[^(]*\(\)V""")
    }
}
