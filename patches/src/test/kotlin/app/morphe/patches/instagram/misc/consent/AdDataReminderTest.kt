/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.consent

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.setupscreens.AlternateSetupFixture
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AdDataReminderTest {
    private val controller = "Lfixture/QpController;"
    private val callback = "Lfixture/ConsentQpCallback;"
    private val session = "Lcom/instagram/common/session/UserSession;"
    private val launch = listOf("Landroid/content/Context;", "Lfixture/Module;", session, "Lfixture/Eligible;", "Lfixture/Source;")
    private val ask = listOf(session, "Ljava/lang/String;", "Ljava/lang/String;", "Lfixture/Continuation;")
    private val screens = "Lfixture/Screens;"
    private val over = "$screens->over(Landroidx/fragment/app/FragmentActivity;Lfixture/Module;)V"
    private val show = "Lfixture/Screen;->show(Landroid/util/SparseArray;Landroidx/fragment/app/FragmentActivity;Lfixture/Module;)Lfixture/Screen;"

    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(AD_DATA_REMINDER).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$SKIP_AD_DATA_REMINDER is not in the extension: $declared", SKIP_AD_DATA_REMINDER.substringAfter("->") in declared)
    }

    /**
     * The launcher and the trigger ask first with their own names and leave on a yes the way they do
     * with nothing to show: void for the launch, null for the trigger. Up to 458 the Quick Promotion
     * callback was a class of its own: the ask goes in front of the show, after the parse log. The
     * failure path and the launcher's eligibility checks are left alone, and the original bodies
     * follow unchanged.
     */
    @Test
    fun eachRouteAsksAndLeavesWithNothingShown() {
        val classes = classes()
        val context = PatchContexts.of(classes)

        assertNull(context.skipAdDataReminder(SKIP_AD_DATA_REMINDER))

        val (at, register) = assertQuickPromotion("own class", classes.method(callback, "shown"), context.method(callback, "shown"))
        assertEquals("the ask comes after the parse log, where the show's run starts", 5, at)
        assertEquals("v0 is free there", 0, register)
        assertAsks(context.method(EVERGREEN_LAUNCHER, "launch"), ROUTE_EVERGREEN, listOf(Opcode.RETURN_VOID), Opcode.CONST_4)
        assertAsks(context.method(UCF_LAUNCHER, "ask"), ROUTE_TRIGGER, listOf(Opcode.CONST_4, Opcode.RETURN_OBJECT), Opcode.CONST_4)
        val answer = context.method(UCF_LAUNCHER, "ask").code()[4]
        assertEquals("the trigger answers null", 0L, (answer as NarrowLiteralInstruction).narrowLiteral.toLong())

        for ((owner, name) in listOf(callback to "failed", callback to "other", EVERGREEN_LAUNCHER to "check", UCF_LAUNCHER to "other", controller to "resolve")) {
            assertTrue("$owner $name", context.method(owner, name).code().none { it.referenceText() == SKIP_AD_DATA_REMINDER })
        }
        val prefixes = mapOf(
            context.method(EVERGREEN_LAUNCHER, "launch").toString() to 5,
            context.method(UCF_LAUNCHER, "ask").toString() to 6,
        )
        AlternateSetupFixture.assertBodies(classes.without(callback, "shown"), context, prefixes)
    }

    /**
     * 459: Redex merged the callback with other Bloks callbacks into one (Object)V that branches on
     * the case. The ask goes in front of the consent case's run, the branch to that case lands on the
     * ask, the other case is left as it was, and the local still read after the run isn't borrowed.
     */
    @Test
    fun aMergedCallbackAsksOnlyInTheConsentCase() {
        val classes = classes(merged = true)
        val context = PatchContexts.of(classes)

        assertNull(context.skipAdDataReminder(SKIP_AD_DATA_REMINDER))

        val before = classes.method(callback, "shown")
        val after = context.method(callback, "shown")
        val (at, register) = assertQuickPromotion("merged", before, after)
        assertEquals("the ask is where the consent case starts", 6, at)
        assertEquals("v0 holds the result the case still reads, so v1", 1, register)
        val branch = after.code().indexOfFirst { it.opcode == Opcode.IF_EQZ }
        assertEquals("the consent case's branch lands on the ask", at, after.code().targetOf(branch))
        assertEquals("the other case is as it was", before.code().take(at).map { it.opcode }, after.code().take(at).map { it.opcode })
    }

    /** 460's v7a callback shows through a static that hands the null SparseArray over itself. */
    @Test
    fun aShowThatDroppedItsNullArrayIsAskedAboutToo() {
        val classes = classes(merged = true, forwarded = true)
        val context = PatchContexts.of(classes)

        assertNull(context.skipAdDataReminder(SKIP_AD_DATA_REMINDER))

        val (at, _) = assertQuickPromotion("forwarded", classes.method(callback, "shown"), context.method(callback, "shown"))
        assertEquals("the ask is where the consent case starts", 6, at)
        assertTrue("a static that builds nothing over it isn't the show",
            PatchContexts.of(classes(merged = true, forwarded = true, builds = false)).skipAdDataReminder(SKIP_AD_DATA_REMINDER) != null)
    }

    /** A build without exactly one of any route, or with no register to spare, says so and changes nothing. */
    @Test
    fun whatItCantPlaceItLeavesAlone() {
        val cases = mapOf(
            "no controller asking for the consent Bloks" to classes().filter { it.type != controller },
            "a callback that shows nothing" to classes(shows = 0),
            "a callback that shows twice" to classes(shows = 2),
            "two callbacks" to classes() + callbackClass("Lfixture/OtherCallback;") + controllerClass("Lfixture/OtherController;", "Lfixture/OtherCallback;"),
            "no callback class" to classes().filter { it.type != callback },
            "no evergreen launcher" to classes().filter { it.type != EVERGREEN_LAUNCHER },
            "two launches" to classes(launches = 2),
            "no launch" to classes(launches = 0),
            "no trigger launcher" to classes().filter { it.type != UCF_LAUNCHER },
            "two triggers" to classes(triggers = 2),
            "no trigger" to classes(triggers = 0),
            "no register in the callback" to classes(callbackRegisters = 2),
            "no register in the launch" to classes(launchRegisters = 6),
            "no register in the trigger" to classes(triggerRegisters = 5),
        )
        for ((case, classes) in cases) {
            val context = PatchContexts.of(classes)
            val before = AlternateSetupFixture.snapshot(classes)

            val reason = context.skipAdDataReminder(SKIP_AD_DATA_REMINDER)

            assertTrue(case, reason != null)
            assertEquals(case, before, AlternateSetupFixture.snapshot(classes.map { context.classDefBy(it.type) }))
        }
    }

    @Test
    fun eachDeclaredBuildAsksInEveryRoute() {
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
    fun eachOtherBuildAsksInEveryRouteToo() {
        var checked = 0
        for (base in Fixtures.otherBuilds()) {
            builds(base, base.parentFile.name)
            checked++
        }
        assertEquals("other builds beside the declared one", Fixtures.OTHER_BUILDS, checked)
    }

    private fun builds(bundle: File, label: String) {
        val loading = FixtureDex.classesLoading(bundle, CONSENT_QP_APP)
        val callbacks = PatchContexts.of(FixtureDex.withStringPools(bundle, loading)).consentQpCallbacks()
        assertEquals("$label: one callback made after asking for the consent Bloks: $callbacks", 1, callbacks.size)
        val named = FixtureDex.classes(bundle, callbacks + setOf(EVERGREEN_LAUNCHER, UCF_LAUNCHER)).values
        // The statics the callback hands an activity first, one of which may add the null array itself.
        val handed = named.filter { it.type in callbacks }.flatMap { it.methods }.flatMap { it.code() }.filter { it.showsOverActivity() }
            .map { ((it as ReferenceInstruction).reference as MethodReference).definingClass }.toSet()
        val shown = FixtureDex.classes(bundle, handed).values
        val classes = FixtureDex.withStringPools(bundle, (loading + named + shown).distinctBy { it.type }).distinctBy { it.type }
        val context = PatchContexts.of(classes)

        assertNull(label, context.skipAdDataReminder(SKIP_AD_DATA_REMINDER))

        val hooked = classes.flatMap { before ->
            context.classDefBy(before.type).methods.filter { after -> after.code().any { it.referenceText() == SKIP_AD_DATA_REMINDER } }
        }
        assertEquals("$label: the hooked methods", 3, hooked.size)
        val byRoute = hooked.associateBy { method ->
            val code = method.code()
            code[code.indexOfFirst { it.referenceText() == SKIP_AD_DATA_REMINDER } - 1].referenceText()
        }
        assertEquals("$label: each route once", setOf(ROUTE_QUICK_PROMOTION, ROUTE_EVERGREEN, ROUTE_TRIGGER), byRoute.keys)
        val quickPromotion = byRoute.getValue(ROUTE_QUICK_PROMOTION)
        assertEquals("$label: the callback's route", callbacks.single(), quickPromotion.definingClass)
        assertEquals("$label: the launcher's route", EVERGREEN_LAUNCHER, byRoute.getValue(ROUTE_EVERGREEN).definingClass)
        assertEquals("$label: the trigger's route", UCF_LAUNCHER, byRoute.getValue(ROUTE_TRIGGER).definingClass)
        assertEquals("$label: the launch's return", "V", byRoute.getValue(ROUTE_EVERGREEN).returnType)
        assertEquals("$label: the trigger's return", "Ljava/lang/Object;", byRoute.getValue(ROUTE_TRIGGER).returnType)

        val stock = classes.single { it.type == quickPromotion.definingClass }.methods.single { it.toString() == quickPromotion.toString() }
        val (at, _) = assertQuickPromotion(label, stock, quickPromotion)
        // A branch lands where the show's run starts on every build so far: 458's after the parse log, 459's merged case.
        assertTrue(
            "$label: a branch lands on the ask",
            quickPromotion.code().indices.any { it != at + 3 && quickPromotion.code()[it] is OffsetInstruction && quickPromotion.code().targetOf(it) == at },
        )
        assertAsks(byRoute.getValue(ROUTE_EVERGREEN), ROUTE_EVERGREEN, listOf(Opcode.RETURN_VOID), null)
        assertAsks(byRoute.getValue(ROUTE_TRIGGER), ROUTE_TRIGGER, listOf(Opcode.CONST_4, Opcode.RETURN_OBJECT), null)
        val prefixes = hooked.filter { it !== quickPromotion }.associate { it.toString() to if (it.returnType == "V") 5 else 6 }
        AlternateSetupFixture.assertBodies(classes.without(quickPromotion.definingClass, quickPromotion.name), context, prefixes)
    }

    private fun assertAsks(method: Method, route: String, leaves: List<Opcode>, original: Opcode?) {
        val code = method.code()
        assertEquals("$route: its name", Opcode.CONST_STRING, code[0].opcode)
        assertEquals("$route: its name", route, code[0].referenceText())
        assertEquals("$route: the name's register", 0, (code[0] as OneRegisterInstruction).registerA)
        assertEquals("$route: the hook", SKIP_AD_DATA_REMINDER, code[1].referenceText())
        assertEquals("$route: its argument", 0, (code[1] as Instruction35c).registerC)
        assertEquals("$route: the answer", Opcode.MOVE_RESULT, code[2].opcode)
        assertEquals("$route: the branch", Opcode.IF_EQZ, code[3].opcode)
        assertEquals("$route: the branch's register", 0, (code[3] as OneRegisterInstruction).registerA)
        assertEquals("$route: how it leaves", leaves, code.subList(4, 4 + leaves.size).map { it.opcode })
        if (original != null) assertEquals("$route: the original start follows", original, code[4 + leaves.size].opcode)
    }

    /**
     * The Quick Promotion ask: four instructions in front of the run of code that builds the Bloks
     * over the activity, the name and the answer in one local up to v15, a yes jumping to a
     * return-void. Every stock instruction stays in order, and each branch that went to the run's
     * first instruction now goes to the ask. Answers the ask's index and its register.
     */
    private fun assertQuickPromotion(label: String, before: Method, after: Method): Pair<Int, Int> {
        val original = before.code()
        val patched = after.code()
        val at = patched.indexOfFirst { it.opcode == Opcode.CONST_STRING && it.referenceText() == ROUTE_QUICK_PROMOTION }
        assertTrue("$label: the route's name", at >= 0)
        val register = (patched[at] as OneRegisterInstruction).registerA
        // An instance (Object)V: this and the object are the last two registers.
        assertTrue("$label: v$register is a local up to v15", register <= 15 && register < before.implementation!!.registerCount - 2)
        assertEquals("$label: the hook", SKIP_AD_DATA_REMINDER, patched[at + 1].referenceText())
        assertEquals("$label: its argument", register, (patched[at + 1] as Instruction35c).registerC)
        assertEquals("$label: the answer", Opcode.MOVE_RESULT, patched[at + 2].opcode)
        assertEquals("$label: the answer's register", register, (patched[at + 2] as OneRegisterInstruction).registerA)
        assertEquals("$label: a yes leaves", Opcode.IF_NEZ, patched[at + 3].opcode)
        assertEquals("$label: the branch's register", register, (patched[at + 3] as OneRegisterInstruction).registerA)
        assertEquals("$label: leaving returns", Opcode.RETURN_VOID, patched[patched.targetOf(at + 3)].opcode)
        val shown = (at + 4 until patched.size).firstOrNull { patched[it].showsOverActivity() }
        assertTrue("$label: the show follows the ask", shown != null)
        assertTrue("$label: in the same run", (at + 4 until shown!!).all { patched[it] !is OffsetInstruction && patched[it].opcode.canContinue() })
        assertEquals("$label: one show", 1, patched.count { it.showsOverActivity() })

        val kept = original.indices.filter { original[it].opcode != Opcode.NOP }
        val now = patched.indices.filter { patched[it].opcode != Opcode.NOP && it !in at until at + 4 }
        assertEquals("$label: the stock instructions", kept.map { original[it].opcode to original[it].referenceText() }, now.map { patched[it].opcode to patched[it].referenceText() })
        val runStart = kept[now.indexOf(at + 4)]
        for ((position, index) in kept.withIndex()) {
            if (original[index] !is OffsetInstruction) continue
            val target = original.targetOf(index)
            val expected = if (target == runStart) at else now[kept.indexOf(target)]
            assertEquals("$label: branch $index", expected, patched.targetOf(now[position]))
        }
        return at to register
    }

    private fun Instruction.showsOverActivity(): Boolean {
        if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return false
        val types = ((this as ReferenceInstruction).reference as MethodReference).parameterTypes.map(Any::toString)
        return types.take(2) == listOf("Landroid/util/SparseArray;", "Landroidx/fragment/app/FragmentActivity;") ||
            types.firstOrNull() == "Landroidx/fragment/app/FragmentActivity;"
    }

    private fun List<Instruction>.targetOf(index: Int): Int {
        val address = take(index).sumOf { it.codeUnits } + (this[index] as OffsetInstruction).codeOffset
        var current = 0
        for (candidate in indices) {
            if (current == address) return candidate
            current += this[candidate].codeUnits
        }
        throw AssertionError("branch $index has no instruction target")
    }

    private fun BytecodePatchContext.method(owner: String, name: String): Method = classDefBy(owner).methods.single { it.name == name }

    private fun List<ClassDef>.method(owner: String, name: String): Method = single { it.type == owner }.methods.single { it.name == name }

    /** The classes with one method left out, for a body check that expects every other method unchanged. */
    private fun List<ClassDef>.without(owner: String, name: String): List<ClassDef> = map { each ->
        if (each.type != owner) each else classDef(owner, each.methods.filter { it.name != name })
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    /**
     * The three routes: the controller asking for the consent Bloks and making the callback, the
     * callback with its success and failure paths and another (Object)V, the evergreen launcher with
     * an eligibility check beside its launch, and the trigger launcher with another method of a
     * different shape.
     */
    private fun classes(
        shows: Int = 1,
        merged: Boolean = false,
        launches: Int = 1,
        triggers: Int = 1,
        callbackRegisters: Int = 5,
        launchRegisters: Int = 8,
        triggerRegisters: Int = 7,
        forwarded: Boolean = false,
        builds: Boolean = true,
    ): List<ClassDef> {
        val evergreen = mutableListOf(
            method(EVERGREEN_LAUNCHER, "check", listOf(session, "Lfixture/Continuation;"), "Ljava/lang/Object;", 4, """
                const/4 v0, 0x0
                return-object v0
            """),
        )
        repeat(launches) { index ->
            evergreen += method(EVERGREEN_LAUNCHER, if (index == 0) "launch" else "launch$index", launch, "V", launchRegisters, """
                const/4 v1, 0x7
                return-void
            """)
        }
        val trigger = mutableListOf(
            method(UCF_LAUNCHER, "other", listOf(session), "V", 3, """
                return-void
            """),
        )
        repeat(triggers) { index ->
            trigger += method(UCF_LAUNCHER, if (index == 0) "ask" else "ask$index", ask, "Ljava/lang/Object;", triggerRegisters, """
                const/4 v0, 0x1
                return-object p4
            """)
        }
        return listOf(
            classDef(screens, listOf(method(screens, "over", listOf("Landroidx/fragment/app/FragmentActivity;", "Lfixture/Module;"), "V", 3, """
                const/4 v0, 0x0
                ${if (builds) "invoke-static { v0, p0, p1 }, $show" else ""}
                return-void
            """, static = true))),
            controllerClass(controller, callback),
            callbackClass(callback, shows, merged, callbackRegisters, forwarded),
            classDef(EVERGREEN_LAUNCHER, evergreen),
            classDef(UCF_LAUNCHER, trigger),
        )
    }

    /** Asks for the consent Bloks, then makes [made] to handle the answer, the way the Quick Promotion controller does. */
    private fun controllerClass(type: String, made: String): ClassDef = classDef(type, listOf(
        method(type, "resolve", listOf(session), "V", 4, """
            const-string v0, "$CONSENT_QP_APP"
            invoke-static { p1, v0 }, Lfixture/Bloks;->request(${session}Ljava/lang/String;)Lfixture/Request;
            move-result-object v1
            new-instance v0, $made
            invoke-direct { v0 }, $made-><init>()V
            invoke-virtual { v1, v0 }, Lfixture/Request;->then(Ljava/lang/Object;)V
            return-void
        """),
    ))

    private fun callbackClass(type: String, shows: Int = 1, merged: Boolean = false, registers: Int = 5, forwarded: Boolean = false): ClassDef {
        val showing = """
            const/4 v1, 0x0
            new-instance v2, Lfixture/Module;
            invoke-direct { v2 }, Lfixture/Module;-><init>()V
            invoke-static { v1, p1, v2 }, $show
            move-result-object v2
        """.trimIndent()
        val shown = when {
            // No local at all: this and the object take both registers.
            registers == 2 -> """
                invoke-static { p1, p1, p0 }, $show
                return-void
            """
            // 459: one case of a merged callback; v0 holds what the case reads after the show.
            merged -> """
                invoke-static { p1 }, Lfixture/Result;->of(Ljava/lang/Object;)Lfixture/Result;
                move-result-object v0
                iget v1, p0, $type->kind:I
                if-eqz v1, :consent
                const-string v2, "another case"
                return-void
                :consent
                const/4 v1, 0x0
                new-instance v2, Lfixture/Module;
                invoke-direct { v2 }, Lfixture/Module;-><init>()V
                ${if (forwarded) "invoke-static { p1, v2 }, $over" else "invoke-static { v1, p1, v2 }, $show\n                move-result-object v2"}
                invoke-static { v2, v0 }, Lfixture/Screen;->render(Lfixture/Screen;Lfixture/Result;)V
                return-void
            """
            // Up to 458: a class of its own that logs the parse, then shows.
            else -> """
                check-cast p1, Lfixture/Result;
                iget-object v0, p0, $type->log:Lfixture/Log;
                if-eqz v0, :show
                const-string v1, "parsed"
                invoke-virtual { v0, v1 }, Lfixture/Log;->log(Ljava/lang/String;)V
                :show
                ${List(shows) { showing }.joinToString("\n").replace("\n", "\n                ")}
                return-void
            """
        }
        return classDef(type, listOf(
            method(type, "shown", listOf("Ljava/lang/Object;"), "V", if (merged) 6 else registers, shown),
            method(type, "failed", listOf("Lfixture/Failure;"), "V", 4, """
                const-string v0, "bloks_request_failed"
                return-void
            """),
            method(type, "other", listOf("Ljava/lang/Object;"), "V", 4, """
                return-void
            """),
        ))
    }

    private fun classDef(type: String, methods: List<Method>): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, emptyList(), methods)

    private fun method(owner: String, name: String, parameters: List<String>, returnType: String, registers: Int, body: String, static: Boolean = false): Method {
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returnType,
                AccessFlags.PUBLIC.value or if (static) AccessFlags.STATIC.value else 0, null, null,
                ImmutableMethodImplementation(registers, emptyList(), null, null),
            ),
        )
        mutable.addInstructionsWithLabels(0, body.trimIndent())
        return ImmutableMethod.of(mutable)
    }
}
