/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.comments

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hide likes on comments (#762): in every declared build the comment row a comments sheet builds
 * as components asks CommentLikes.hidden right before it adds the heart-and-count component to
 * its column, skips the add on a yes, and keeps the rest of its code.
 */
class HideCommentLikesTest {
    @Test
    fun theHookIsInTheExtension() {
        val type = COMMENT_LIKES_HIDDEN.substringBefore("->")
        val declared = ExtensionDex.classDef(type).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$type->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$COMMENT_LIKES_HIDDEN is not in the extension: $declared", COMMENT_LIKES_HIDDEN in declared)
    }

    @Test
    fun eachDeclaredBuildTakesTheHeartOffTheRow() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                takesTheHeartOff(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    /** The same on the other builds of each declared version, which Redex compiled on their own. */
    @Test
    fun eachOtherBuildTakesTheHeartOffTheRowToo() {
        val builds = Fixtures.otherBuilds()
        for (apk in builds) takesTheHeartOff(apk, apk.parentFile.name)
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, builds.size)
    }

    /** With nothing making a heart there is nothing to hook: the find stops, and the warning route answers null. */
    @Test
    fun withoutAMakerTheFindStops() {
        val bundle = firstBundle()
        val classes = rowClasses(bundle)
        val makers = PatchContexts.of(classes).let { _ -> findCommentRowLikes() }.map { it.type }.toSet()
        val without = classes.filter { it.type !in makers }
        val failure = runCatching { PatchContexts.of(without).let { _ -> findCommentRowLikes() } }.exceptionOrNull()
        assertTrue("the find went on: $failure", failure is PatchException)
        assertTrue(failure!!.message!!, failure.message!!.startsWith("Hide comments: ") && failure.message!!.contains("found 0") &&
            failure.message!!.contains(COMMENT_LIKE_TAG))
        assertNull(PatchContexts.of(without).let { _ -> findCommentRowLikesOrWarn() })
    }

    /** Without the heart components there is nothing to look for: the find stops before any row is read. */
    @Test
    fun withoutTheHeartTheFindStops() {
        val bundle = firstBundle()
        val classes = rowClasses(bundle)
        val components = PatchContexts.of(classes).let { _ -> findCommentRowLikes() }.map { it.component }.toSet()
        val without = classes.filter { it.type !in components }
        val failure = runCatching { PatchContexts.of(without).let { _ -> findCommentRowLikes() } }.exceptionOrNull()
        assertTrue("the find went on: $failure", failure is PatchException)
        assertTrue(failure!!.message!!, failure.message!!.contains(COMMENT_LIKE_TAG) && failure.message!!.contains("found 0"))
        assertNull(PatchContexts.of(without).let { _ -> findCommentRowLikesOrWarn() })
    }

    /**
     * 460's Redex ends the heart's code and other code in one add (`LX/0YHU;->A0p` on 386614099 makes
     * the heart at 540 and adds it at 554, where a branch from elsewhere lands). The check goes in front
     * of the store fence on the heart's own path, a yes lands past the add, and the other code's jump
     * still reaches the add.
     */
    @Test
    fun aSharedAddIsCheckedOnTheHeartsOwnPath() {
        for (store in listOf("sput v0, $FENCE", "iput-object p0, v1, $HEART->list:Ljava/util/List;")) {
            val context = PatchContexts.of(sharedAddClasses(store))
            val plan = findCommentRowLikes().single()
            assertEquals(store, 5 to 6, plan.hookAt to plan.addAt)
            assertEquals(store, HEART, plan.component)
            hideCommentRowLikes(plan)
            val code = context.mutableClassDefBy(ROW).methods.single { it.name == "build" }.code()
            assertEquals(store, COMMENT_LIKES_HIDDEN, code[5].referenceText())
            val answer = (code[6] as OneRegisterInstruction).registerA
            assertEquals(store, Opcode.IF_NEZ to answer, code[7].opcode to (code[7] as OneRegisterInstruction).registerA)
            assertEquals("$store: a yes goes past the add", 10, (code[7] as BuilderOffsetInstruction).target.location.index)
            assertTrue(store, code[8].reference() is FieldReference)
            assertEquals(store, "add", (code[9].reference() as MethodReference).name)
            assertEquals("$store: the other component still lands on the add", 1, code.jumpsInto(9))
            assertTrue("$store: v$answer is no argument of the add", answer !in code[9].arguments())
        }
    }

    /** A shared add behind a store the check can't skip (another class's static, another object's field) is refused. */
    @Test
    fun aSharedAddBehindAnotherStoreIsRefused() {
        for (store in listOf("sput v0, Lfixture/Counter;->count:I", "iput-object p0, v2, $HEART->list:Ljava/util/List;")) {
            val failure = runCatching { PatchContexts.of(sharedAddClasses(store)).let { _ -> findCommentRowLikes() } }.exceptionOrNull()
            assertTrue("$store: the find went on: $failure", failure is PatchException)
            assertTrue(failure!!.message!!, failure.message!!.contains("without one plain add to its column"))
            assertNull(PatchContexts.of(sharedAddClasses(store)).let { _ -> findCommentRowLikesOrWarn() })
        }
    }

    /** A heart component, another component, and a row making either and adding it in one place after [store]. */
    private fun sharedAddClasses(store: String): List<ClassDef> {
        val tags = assembled(
            HEART, "tags", emptyList(), "Ljava/lang/Object;", AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, 1,
            """
                const-string v0, "$COMMENT_LIKE_TAG"
                const-string v0, "$COMMENT_LIKE_COUNT_TAG"
                const/4 v0, 0x0
                return-object v0
            """,
        )
        val build = assembled(
            ROW, "build", listOf("Ljava/util/List;", "Z"), "V", AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, 5,
            """
                const/4 v0, 0x0
                if-eqz p1, :other
                new-instance v1, $HEART
                invoke-direct {v1}, Ljava/lang/Object;-><init>()V
                iput-object p0, v1, $HEART->list:Ljava/util/List;
                $store
                :add
                invoke-interface {p0, v1}, Ljava/util/List;->add(Ljava/lang/Object;)Z
                return-void
                :other
                new-instance v1, Lfixture/Other;
                invoke-direct {v1}, Ljava/lang/Object;-><init>()V
                sput v0, $FENCE
                goto :add
            """,
        )
        fun classOf(type: String, methods: List<ImmutableMethod>) =
            ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, emptyList(), methods)
        return listOf(classOf(HEART, listOf(tags)), classOf("Lfixture/Other;", emptyList()), classOf(ROW, listOf(build)))
    }

    /**
     * Every method making a heart gets a plan, and in front of each heart add goes the no-argument
     * hook, its answer in a register the add doesn't read, and an if-nez on it landing right after
     * the add. Nothing jumps onto an add, and nothing else changes.
     */
    private fun takesTheHeartOff(bundle: File, label: String) {
        val classes = rowClasses(bundle)
        val context = PatchContexts.of(classes)
        val plans = findCommentRowLikes()
        val components = plans.map { it.component }.toSet()
        val makers = classes.flatMap { classDef -> classDef.methods.filter { method -> method.code().any { it.madeBy(components) } }.map { classDef.type to it.name } }
        // 460 also makes a heart in a merged lambda's body (LX/0QF1;->A0B on 386614099, the arm of
        // LX/0RES;->invoke on 386614098): that body gets no plan, the column handing the lambda to
        // the helper that adds its answer, or adding the answer itself, does.
        val lambdaBodies = makers.filter { (type, _) ->
            classes.single { it.type == type }.methods.any { it.name == "invoke" && !AccessFlags.STATIC.isSet(it.accessFlags) }
        }.toSet()
        val (direct, helped) = plans.partition { it.add.isAdd() && !it.readsLambda(classes) }
        assertEquals("$label: every method making a heart has a plan", makers.toSet() - lambdaBodies, direct.map { it.type to it.name }.toSet())
        assertEquals("$label: a lambda making a heart is added through a planned helper", lambdaBodies.isNotEmpty(), helped.isNotEmpty())
        val rows = plans.groupBy { Triple(it.type, it.name, it.parameters) }.map { (key, planned) ->
            val row = context.mutableClassDefBy(key.first).methods.single {
                it.name == key.second && it.parameterTypes.map(CharSequence::toString) == key.third
            }
            Triple(row, row.code(), planned.sortedBy { it.addAt })
        }
        for ((_, stock, planned) in rows) for (plan in planned) {
            assertEquals("$label: the add", plan.add, stock[plan.addAt].referenceText())
            if (!plan.add.isAdd()) {
                // The column reads the lambda from a Function1 field and hands it to a static helper.
                val read = stock[plan.addAt - 1]
                assertEquals("$label: the helper is static", Opcode.INVOKE_STATIC, stock[plan.addAt].opcode)
                assertEquals("$label: the lambda is read right before", Opcode.IGET_OBJECT, read.opcode)
                assertEquals("$label: from a Function1 field", "Lkotlin/jvm/functions/Function1;", (read.reference() as FieldReference).type)
                assertTrue("$label: and handed to the helper", (read as TwoRegisterInstruction).registerA in stock[plan.addAt].arguments())
                assertEquals("$label: the check goes on the call", plan.addAt, plan.hookAt)
                assertEquals("$label: nothing jumps onto the call", 0, stock.jumpsInto(plan.addAt))
                continue
            }
            if (plan.readsLambda(classes)) {
                // The column invokes the lambda and adds its answer itself (LX/0dst;->A0o on 386513438):
                // the check goes on the field read and a yes goes past the add.
                assertEquals("$label: the read, the invoke, its answer and the null check before the add",
                    listOf(Opcode.IGET_OBJECT, Opcode.INVOKE_INTERFACE, Opcode.MOVE_RESULT_OBJECT, Opcode.IF_EQZ),
                    (plan.hookAt until plan.addAt).map { stock[it].opcode })
                assertEquals("$label: the lambda is invoked", "$FUNCTION1->invoke(Ljava/lang/Object;)Ljava/lang/Object;", stock[plan.hookAt + 1].referenceText())
                assertEquals("$label: on what was read", (stock[plan.hookAt] as TwoRegisterInstruction).registerA, stock[plan.hookAt + 1].arguments()[0])
                assertEquals("$label: its answer is added", (stock[plan.hookAt + 2] as OneRegisterInstruction).registerA, stock[plan.addAt].arguments()[1])
                assertEquals("$label: a null answer skips the add", plan.addAt + 1, (stock[plan.hookAt + 3] as BuilderOffsetInstruction).target.location.index)
                assertEquals("$label: nothing jumps onto the read", 0, stock.jumpsInto(plan.hookAt))
                continue
            }
            val add = stock[plan.addAt].reference() as MethodReference
            assertEquals("$label: a collection add of one object", "add(Ljava/lang/Object;)Z",
                "${add.name}(${add.parameterTypes.joinToString("")})${add.returnType}")
            val made = stock.indices.single { stock[it].madeBy(setOf(plan.component)) }
            val component = (stock[made] as OneRegisterInstruction).registerA
            assertEquals("$label: the add takes the new heart column", component, stock[plan.addAt].arguments()[1])
            assertTrue("$label: the add's answer is dropped", stock[plan.addAt + 1].opcode != Opcode.MOVE_RESULT)
            if (plan.hookAt == plan.addAt) {
                assertEquals("$label: nothing jumps onto the add", 0, stock.jumpsInto(plan.addAt))
            } else {
                // 460 shares the add with other code: the check goes on the heart's own path.
                assertEquals("$label: the check goes right before the shared add", plan.addAt - 1, plan.hookAt)
                assertEquals("$label: nothing jumps onto the store before it", 0, stock.jumpsInto(plan.hookAt))
                assertTrue("$label: a field store", stock[plan.hookAt].reference() is FieldReference)
            }
        }

        hideCommentRowLikes(plans)

        for ((row, stock, planned) in rows) {
            val code = row.code()
            val hooks = code.indices.filter { code[it].referenceText() == COMMENT_LIKES_HIDDEN }
            assertEquals("$label: one hook right before each add in ${row.name}", planned.mapIndexed { n, plan -> plan.hookAt + 3 * n }, hooks)
            for ((n, at) in hooks.withIndex()) {
                val add = at + 3 + planned[n].addAt - planned[n].hookAt
                assertEquals("$label: the hook", Opcode.INVOKE_STATIC to 0, code[at].opcode to (code[at] as FiveRegisterInstruction).registerCount)
                assertEquals("$label: its answer", Opcode.MOVE_RESULT, code[at + 1].opcode)
                val answer = (code[at + 1] as OneRegisterInstruction).registerA
                assertEquals("$label: the branch reads the answer", Opcode.IF_NEZ to answer, code[at + 2].opcode to (code[at + 2] as OneRegisterInstruction).registerA)
                assertEquals("$label: a yes goes on past the add", add + 1, (code[at + 2] as BuilderOffsetInstruction).target.location.index)
                assertEquals("$label: the add follows", planned[n].add, code[add].referenceText())
                assertTrue("$label: the add doesn't read v$answer", answer !in code[add].arguments())
                assertEquals("$label: nothing jumps onto the hook", 0, code.jumpsInto(at))
            }
            val inserted = hooks.flatMap { it..it + 2 }.toSet()
            val kept = code.filterIndexed { index, _ -> index !in inserted }
            assertEquals("$label: the row's own code is kept", stock.shape(), kept.shape())
        }
    }

    /**
     * #850: on every 460 build the Compose row's right column, the one method loading the dislike
     * button's tag, asks CommentLikes.hidden first thing and returns on a yes, before it opens its
     * group, and its own code follows whole.
     */
    @Test
    fun eachBuildLeavesOutTheComposedColumn() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every ${Fixtures.VERSION} build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val label = bundle.name
            val classes = (FixtureDex.classesLoading(bundle, COMMENT_DISLIKE_TAG) + FixtureDex.classesLoading(bundle, COMMENT_LIKE_COUNT_TAG)).distinctBy { it.type }
            val context = PatchContexts.of(classes)
            // 460 loads the dislike tag in a lambda's invoke too (LX/0obd;->invoke on 386614099), so the
            // column is the static void one loading the count's tag as well (LX/0BkU;->A07), from a pool
            // on every 460 build.
            val holders = classes.flatMap { classDef ->
                classDef.methods.filter { m ->
                    AccessFlags.STATIC.isSet(m.accessFlags) && m.returnType == "V" &&
                        loadsString(m, COMMENT_DISLIKE_TAG) && loadsString(m, COMMENT_LIKE_COUNT_TAG)
                }
            }
            assertEquals("$label: one composable loads \"$COMMENT_DISLIKE_TAG\" and \"$COMMENT_LIKE_COUNT_TAG\"", 1, holders.size)
            val holder = holders.single()

            val plan = findComposedRowLikes()
            assertEquals("$label: the plan is that method", "${holder.definingClass}->${holder.name}${holder.parameterTypes}",
                "${plan.type}->${plan.name}${plan.parameters}")
            val column = context.mutableClassDefBy(plan.type).methods.single { it.name == plan.name && it.parameterTypes.map(CharSequence::toString) == plan.parameters }
            val stock = column.code()
            assertTrue("$label: a static composable", AccessFlags.STATIC.isSet(column.accessFlags) && column.returnType == "V")
            val key = (stock[0] as OneRegisterInstruction).registerA
            val opens = stock.first { it.reference() is MethodReference }
            val call = opens.reference() as MethodReference
            assertEquals("$label: the composer opens the group with the key loaded first", listOf(column.parameterTypes.first().toString(), "(I)V", key.toString()),
                listOf(call.definingClass, "(${call.parameterTypes.joinToString("")})${call.returnType}", opens.arguments()[1].toString()))
            assertEquals("$label: nothing jumps onto the start", 0, stock.jumpsInto(0))

            hideComposedRowLikes(plan)

            val code = column.code()
            assertEquals("$label: one hook", listOf(0), code.indices.filter { code[it].referenceText() == COMMENT_LIKES_HIDDEN })
            assertEquals("$label: its answer goes in the key's register", Opcode.MOVE_RESULT to key, code[1].opcode to (code[1] as OneRegisterInstruction).registerA)
            assertEquals("$label: a no goes on", Opcode.IF_EQZ to key, code[2].opcode to (code[2] as OneRegisterInstruction).registerA)
            assertEquals("$label: to the stock start", 4, (code[2] as BuilderOffsetInstruction).target.location.index)
            assertEquals("$label: a yes returns", Opcode.RETURN_VOID, code[3].opcode)
            assertEquals("$label: the column's own code follows", stock.shape(), code.drop(4).shape())
        }
    }

    /**
     * #850: on every 460 build the Compose comment's action row, the one composable loading both the
     * message button's and the heart's tags, asks CommentLikes.hidden right before it branches on its
     * flag for the heart, and a yes goes where a false flag goes, past the heart.
     */
    @Test
    fun eachBuildLeavesTheHeartOffTheActionRow() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every ${Fixtures.VERSION} build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val label = bundle.name
            val classes = (FixtureDex.classesLoading(bundle, COMMENT_MESSAGE_TAG) + FixtureDex.classesLoading(bundle, COMMENT_LIKE_TAG)).distinctBy { it.type }
            val context = PatchContexts.of(classes)
            val plan = findComposedActionRowLikes()
            val row = context.mutableClassDefBy(plan.type).methods.single { it.name == plan.name && it.parameterTypes.map(CharSequence::toString) == plan.parameters }
            val stock = row.code()
            assertTrue("$label: a static composable", AccessFlags.STATIC.isSet(row.accessFlags) && row.returnType == "V")
            val tags = { tag: String -> stock.indices.filter { stringLoadedAt(stock, it) == tag } }
            val branch = stock[plan.branchAt]
            assertEquals("$label: the branch", Opcode.IF_EQZ, branch.opcode)
            val flag = (branch as OneRegisterInstruction).registerA
            assertEquals("$label: where a false flag goes", plan.skipTo, (branch as BuilderOffsetInstruction).target.location.index)
            assertTrue("$label: the message button comes first", tags(COMMENT_MESSAGE_TAG).any { it < plan.branchAt })
            assertTrue("$label: a false flag skips the heart", tags(COMMENT_LIKE_TAG).any { it in plan.branchAt + 1 until plan.skipTo })
            val firstParameter = row.implementation!!.registerCount - row.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 as Int }
            val booleans = row.parameterTypes.runningFold(firstParameter) { register, type -> register + if (type.toString() == "J" || type.toString() == "D") 2 else 1 }
                .zip(row.parameterTypes).filter { it.second.toString() == "Z" }.map { it.first }
            assertTrue("$label: the flag is a copy of a boolean handed in", stock.take(plan.branchAt).any {
                it.opcode in setOf(Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16) &&
                    (it as TwoRegisterInstruction).registerA == flag && it.registerB in booleans
            })
            assertEquals("$label: nothing jumps onto the branch", 0, stock.jumpsInto(plan.branchAt))

            hideComposedActionRowLikes(plan)

            val code = row.code()
            val at = plan.branchAt
            assertEquals("$label: one hook, right before the branch", listOf(at), code.indices.filter { code[it].referenceText() == COMMENT_LIKES_HIDDEN })
            assertEquals("$label: the hook", Opcode.INVOKE_STATIC to 0, code[at].opcode to (code[at] as FiveRegisterInstruction).registerCount)
            val answer = (code[at + 1] as OneRegisterInstruction).registerA
            assertEquals("$label: its answer", Opcode.MOVE_RESULT to plan.free, code[at + 1].opcode to answer)
            assertTrue("$label: in a local, not the flag's", answer != flag && answer < firstParameter)
            assertEquals("$label: a yes", Opcode.IF_NEZ to answer, code[at + 2].opcode to (code[at + 2] as OneRegisterInstruction).registerA)
            assertEquals("$label: goes where a false flag goes", plan.skipTo + 3, (code[at + 2] as BuilderOffsetInstruction).target.location.index)
            assertEquals("$label: the stock branch follows", Opcode.IF_EQZ to flag, code[at + 3].opcode to (code[at + 3] as OneRegisterInstruction).registerA)
            assertEquals("$label: and still lands there", plan.skipTo + 3, (code[at + 3] as BuilderOffsetInstruction).target.location.index)
            assertEquals("$label: nothing jumps onto the hook", 0, code.jumpsInto(at))
            assertEquals("$label: the row's own code is kept", stock.shape(), code.filterIndexed { index, _ -> index !in at..at + 2 }.shape())
        }
    }

    /** Without the heart's tag in the row there's nothing to skip: the find stops, and the warning route answers null. */
    @Test
    fun withoutTheActionRowTheFindStops() {
        val bundle = Fixtures.oneBuild()
        val classes = FixtureDex.classesLoading(bundle, COMMENT_MESSAGE_TAG)
        val plan = PatchContexts.of((classes + FixtureDex.classesLoading(bundle, COMMENT_LIKE_TAG)).distinctBy { it.type }).let { _ -> findComposedActionRowLikes() }
        val without = classes.filter { it.type != plan.type }
        val failure = runCatching { PatchContexts.of(without).let { _ -> findComposedActionRowLikes() } }.exceptionOrNull()
        assertTrue("the find went on: $failure", failure is PatchException)
        assertTrue(failure!!.message!!, failure.message!!.startsWith("Hide comments: ") && failure.message!!.contains(COMMENT_MESSAGE_TAG))
        assertNull(PatchContexts.of(without).let { _ -> findComposedActionRowLikesOrWarn() })
    }

    private fun Instruction.stringText() = (reference() as? StringReference)?.string

    private fun firstBundle(): File {
        val version = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.first()
        return Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }.first()
    }

    /**
     * The classes loading a heart tag, the pools they ask included, every class making a heart, and
     * for the lambda route every class making those makers (the merged lambdas' other cases among
     * them) and the static helpers a column hands a Function1 field's lambda to.
     */
    private fun rowClasses(bundle: File): List<ClassDef> {
        val likes = FixtureDex.classesLoading(bundle, COMMENT_LIKE_TAG)
        val counts = FixtureDex.classesLoading(bundle, COMMENT_LIKE_COUNT_TAG)
        val hearts = likes.map { it.type }.toSet().intersect(counts.map { it.type }.toSet())
        val makers = FixtureDex.classesCreating(bundle, hearts)
        val lambdas = makers.filter { maker -> maker.methods.any { it.name == "invoke" && !AccessFlags.STATIC.isSet(it.accessFlags) } }
        val base = (likes + counts + makers + FixtureDex.classesCreating(bundle, lambdas.map { it.type }.toSet())).distinctBy { it.type }
        val helpers = base.flatMap { it.methods }.flatMap { method ->
            val code = method.code()
            code.indices.filter { at ->
                code[at].opcode == Opcode.IGET_OBJECT && (code[at].reference() as FieldReference).type == "Lkotlin/jvm/functions/Function1;"
            }.mapNotNull { at -> code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.INVOKE_STATIC }?.let { (it.reference() as MethodReference).definingClass } }
        }.toSet()
        return (base + FixtureDex.classes(bundle, helpers).values).distinctBy { it.type }
    }

    /** Whether a plan's add text is a collection add rather than the lambda route's helper call. */
    private fun String.isAdd() = substringAfter("->").startsWith("add(")

    /** Whether the check of a plan goes on a read of a Function1 field: the lambda route with the add written out. */
    private fun CommentRowLikesPlan.readsLambda(classes: List<ClassDef>): Boolean {
        val method = classes.single { it.type == type }.methods.single {
            it.name == name && it.returnType == returnType && it.parameterTypes.map(CharSequence::toString) == parameters
        }
        val read = method.code()[hookAt]
        return read.opcode == Opcode.IGET_OBJECT && (read.reference() as FieldReference).type == FUNCTION1
    }

    private fun Instruction.madeBy(types: Collection<String>) =
        opcode == Opcode.NEW_INSTANCE && (reference() as TypeReference).type in types

    private fun List<Instruction>.jumpsInto(at: Int) = count { (it as? BuilderOffsetInstruction)?.target?.location?.index == at }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference

    private fun Instruction.referenceText(): String? = reference()?.toString()

    private fun Instruction.arguments(): List<Int> = when (this) {
        is RegisterRangeInstruction -> List(registerCount) { startRegister + it }
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        else -> emptyList()
    }

    /** Opcodes and references without padding, with a widened goto read as a goto. */
    private fun List<Instruction>.shape() = filter { it.opcode != Opcode.NOP && !it.opcode.format.isPayloadFormat }
        .map { kind(it.opcode) to it.referenceText() }

    private fun kind(opcode: Opcode) = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode

    private companion object {
        const val HEART = "Lfixture/Heart;"
        const val ROW = "Lfixture/Row;"
        const val FENCE = "Lredex/\$StoreFenceHelper;->DUMMY_VOLATILE:I"
        const val FUNCTION1 = "Lkotlin/jvm/functions/Function1;"

        /** A method whose body is [smali], assembled the way the patches assemble what they add. */
        fun assembled(owner: String, name: String, parameters: List<String>, returns: String, flags: Int, registers: Int, smali: String): ImmutableMethod =
            ImmutableMethod.of(
                ImmutableMethod(
                    owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                    ImmutableMethodImplementation(registers, emptyList(), null, null),
                ).toMutable().apply { addInstructions(0, smali) },
            )
    }
}
