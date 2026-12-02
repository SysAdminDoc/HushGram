/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.comments

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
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
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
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

    /** With nothing making a heart there is nothing to hook: the find stops, and the warning route answers null. */
    @Test
    fun withoutAMakerTheFindStops() {
        val bundle = firstBundle()
        val classes = rowClasses(bundle)
        val makers = PatchContexts.of(classes).findCommentRowLikes().map { it.type }.toSet()
        val without = classes.filter { it.type !in makers }
        val failure = runCatching { PatchContexts.of(without).findCommentRowLikes() }.exceptionOrNull()
        assertTrue("the find went on: $failure", failure is PatchException)
        assertTrue(failure!!.message!!, failure.message!!.startsWith("Hide comments: ") && failure.message!!.contains("found 0") &&
            failure.message!!.contains(COMMENT_LIKE_TAG))
        assertNull(PatchContexts.of(without).findCommentRowLikesOrWarn())
    }

    /** Without the heart components there is nothing to look for: the find stops before any row is read. */
    @Test
    fun withoutTheHeartTheFindStops() {
        val bundle = firstBundle()
        val classes = rowClasses(bundle)
        val components = PatchContexts.of(classes).findCommentRowLikes().map { it.component }.toSet()
        val without = classes.filter { it.type !in components }
        val failure = runCatching { PatchContexts.of(without).findCommentRowLikes() }.exceptionOrNull()
        assertTrue("the find went on: $failure", failure is PatchException)
        assertTrue(failure!!.message!!, failure.message!!.contains(COMMENT_LIKE_TAG) && failure.message!!.contains("found 0"))
        assertNull(PatchContexts.of(without).findCommentRowLikesOrWarn())
    }

    /**
     * Every method making a heart gets a plan, and in front of each heart add goes the no-argument
     * hook, its answer in a register the add doesn't read, and an if-nez on it landing right after
     * the add. Nothing jumps onto an add, and nothing else changes.
     */
    private fun takesTheHeartOff(bundle: File, label: String) {
        val classes = rowClasses(bundle)
        val context = PatchContexts.of(classes)
        val plans = context.findCommentRowLikes()
        val components = plans.map { it.component }.toSet()
        val makers = classes.flatMap { classDef -> classDef.methods.filter { method -> method.code().any { it.madeBy(components) } }.map { classDef.type to it.name } }
        assertEquals("$label: every method making a heart has a plan", makers.toSet(), plans.map { it.type to it.name }.toSet())
        val rows = plans.groupBy { Triple(it.type, it.name, it.parameters) }.map { (key, planned) ->
            val row = context.mutableClassDefBy(key.first).methods.single {
                it.name == key.second && it.parameterTypes.map(CharSequence::toString) == key.third
            }
            Triple(row, row.code(), planned.sortedBy { it.addAt })
        }
        for ((_, stock, planned) in rows) for (plan in planned) {
            assertEquals("$label: the add", plan.add, stock[plan.addAt].referenceText())
            val add = stock[plan.addAt].reference() as MethodReference
            assertEquals("$label: a collection add of one object", "add(Ljava/lang/Object;)Z",
                "${add.name}(${add.parameterTypes.joinToString("")})${add.returnType}")
            val made = stock.indices.single { stock[it].madeBy(setOf(plan.component)) }
            val component = (stock[made] as OneRegisterInstruction).registerA
            assertEquals("$label: the add takes the new heart column", component, stock[plan.addAt].arguments()[1])
            assertTrue("$label: the add's answer is dropped", stock[plan.addAt + 1].opcode != Opcode.MOVE_RESULT)
            assertEquals("$label: nothing jumps onto the add", 0, stock.jumpsInto(plan.addAt))
        }

        context.hideCommentRowLikes(plans)

        for ((row, stock, planned) in rows) {
            val code = row.code()
            val hooks = code.indices.filter { code[it].referenceText() == COMMENT_LIKES_HIDDEN }
            assertEquals("$label: one hook right before each add in ${row.name}", planned.mapIndexed { n, plan -> plan.addAt + 3 * n }, hooks)
            for ((n, at) in hooks.withIndex()) {
                assertEquals("$label: the hook", Opcode.INVOKE_STATIC to 0, code[at].opcode to (code[at] as FiveRegisterInstruction).registerCount)
                assertEquals("$label: its answer", Opcode.MOVE_RESULT, code[at + 1].opcode)
                val answer = (code[at + 1] as OneRegisterInstruction).registerA
                assertEquals("$label: the branch reads the answer", Opcode.IF_NEZ to answer, code[at + 2].opcode to (code[at + 2] as OneRegisterInstruction).registerA)
                assertEquals("$label: a yes goes on past the add", at + 4, (code[at + 2] as BuilderOffsetInstruction).target.location.index)
                assertEquals("$label: the add follows", planned[n].add, code[at + 3].referenceText())
                assertTrue("$label: the add doesn't read v$answer", answer !in code[at + 3].arguments())
                assertEquals("$label: nothing jumps onto the hook", 0, code.jumpsInto(at))
            }
            val inserted = hooks.flatMap { it..it + 2 }.toSet()
            val kept = code.filterIndexed { index, _ -> index !in inserted }
            assertEquals("$label: the row's own code is kept", stock.shape(), kept.shape())
        }
    }

    /**
     * #850: on every 457 build the Compose row's right column, the one method loading the dislike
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
            val holders = classes.flatMap { classDef -> classDef.methods.filter { m -> m.code().any { it.stringText() == COMMENT_DISLIKE_TAG } } }
            assertEquals("$label: one method loads \"$COMMENT_DISLIKE_TAG\"", 1, holders.size)
            val holder = holders.single()
            assertTrue("$label: it loads the count's tag too", holder.code().any { it.stringText() == COMMENT_LIKE_COUNT_TAG })

            val context = PatchContexts.of(classes)
            val plan = context.findComposedRowLikes()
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

            context.hideComposedRowLikes(plan)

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
     * #850: on every 457 build the Compose comment's action row, the one composable loading both the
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
            val plan = context.findComposedActionRowLikes()
            val row = context.mutableClassDefBy(plan.type).methods.single { it.name == plan.name && it.parameterTypes.map(CharSequence::toString) == plan.parameters }
            val stock = row.code()
            assertTrue("$label: a static composable", AccessFlags.STATIC.isSet(row.accessFlags) && row.returnType == "V")
            val tags = { tag: String -> stock.indices.filter { context.stringLoadedAt(stock, it) == tag } }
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

            context.hideComposedActionRowLikes(plan)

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
        val bundle = Fixtures.otherBuilds().first()
        val classes = FixtureDex.classesLoading(bundle, COMMENT_MESSAGE_TAG)
        val plan = PatchContexts.of((classes + FixtureDex.classesLoading(bundle, COMMENT_LIKE_TAG)).distinctBy { it.type }).findComposedActionRowLikes()
        val without = classes.filter { it.type != plan.type }
        val failure = runCatching { PatchContexts.of(without).findComposedActionRowLikes() }.exceptionOrNull()
        assertTrue("the find went on: $failure", failure is PatchException)
        assertTrue(failure!!.message!!, failure.message!!.startsWith("Hide comments: ") && failure.message!!.contains(COMMENT_MESSAGE_TAG))
        assertNull(PatchContexts.of(without).findComposedActionRowLikesOrWarn())
    }

    private fun Instruction.stringText() = (reference() as? StringReference)?.string

    private fun firstBundle(): File {
        val version = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.first()
        return Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }.first()
    }

    /** The classes loading a heart tag, the pools they ask included, and every class making a heart. */
    private fun rowClasses(bundle: File): List<ClassDef> {
        val likes = FixtureDex.classesLoading(bundle, COMMENT_LIKE_TAG)
        val counts = FixtureDex.classesLoading(bundle, COMMENT_LIKE_COUNT_TAG)
        val hearts = likes.map { it.type }.toSet().intersect(counts.map { it.type }.toSet())
        return (likes + counts + FixtureDex.classesCreating(bundle, hearts)).distinctBy { it.type }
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
}
