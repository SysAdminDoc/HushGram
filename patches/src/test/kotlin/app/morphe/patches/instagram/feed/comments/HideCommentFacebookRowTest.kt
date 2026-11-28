/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.comments

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Hide comments from Facebook (#869): each of the comment list's adds of the row opening a post's
 * comments from Facebook ("18 comments from Facebook") goes to CommentFacebookRow.add in its place.
 * A build whose list adds it some other way refuses before anything changes, and Hide comments goes
 * in without that part.
 */
class HideCommentFacebookRowTest {
    private val row = "Lfixture/CcpRow;"
    private val final = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value

    @Test
    fun theHookIsInTheExtension() {
        val type = COMMENT_FACEBOOK_ROW_ADD.substringBefore("->")
        val declared = ExtensionDex.classDef(type).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$type->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$COMMENT_FACEBOOK_ROW_ADD is not in the extension: $declared", COMMENT_FACEBOOK_ROW_ADD in declared)
    }

    /** Both adds of the row go to the extension, in their places, and the branch past the first still lands after it. */
    @Test
    fun everyAddOfTheRowGoesToTheExtension() {
        val context = context()
        val plan = context.findCommentFacebookRow()
        assertEquals("build", plan.name)
        assertEquals(row, plan.row)
        assertEquals(listOf(listOf(0, 1), listOf(0, 2)), plan.adds.map { listOf(it.list, it.row) })
        val stock = context.modelCode(plan)
        context.hideCommentFacebookRow(plan)
        val code = context.modelCode(plan)
        assertAddsThroughTheExtension("fixture", code, stock, plan)
        assertEquals("the branch past the first row still lands right after its hook", plan.adds[0].addAt + 1,
            code.firstNotNullOf { (it as? BuilderOffsetInstruction)?.target?.location?.index })
    }

    @Test
    fun aListItCantFollowRefusesAndTheRestGoesIn() {
        refuses("row class whose constructor loads \"$CCP_INFORMATION_ROW\", found 0", context(rowKey = false))
        refuses("row class whose constructor loads \"$CCP_INFORMATION_ROW\", found 2", context(rowClasses = 2))
        refuses("$COMMENT_LIST_VIEW_MODEL is missing", context(viewModel = false))
        refuses("$COMMENT_LIST_VIEW_MODEL method making $row, found 0", context(builders = 0))
        refuses("$COMMENT_LIST_VIEW_MODEL method making $row, found 2", context(builders = 2))
        refuses("no add of the $row", context(added = false))
        refuses("no add of the $row", context(addsSomethingElse = true))
        refuses("doesn't go straight", context(branchBetween = true))
        refuses("doesn't go straight", context(rowWrittenBetween = true))
        refuses("something jumps onto the add", context(jumpOntoTheAdd = true))
        refuses("reads what the add of the $row", context(resultRead = true))
        val empty = PatchContexts.of(emptyList<ClassDef>())
        assertThrows(PatchException::class.java) { empty.findCommentFacebookRow() }
        assertNull(empty.findCommentFacebookRowOrWarn())
    }

    /** A view model changed between the find and the hook refuses rather than replacing another call, and changes nothing. */
    @Test
    fun aListThatMovedRefusesTheHook() {
        val plan = context().findCommentFacebookRow()
        val second = plan.adds[1]
        val moved = CommentFacebookRowPlan(plan.name, plan.parameters, plan.returnType, plan.row,
            listOf(plan.adds[0], CommentFacebookRowAdd(second.addAt - 1, second.add, second.list, second.row)))
        val context = context()
        val stock = context.modelCode(plan)
        val failure = assertThrows(PatchException::class.java) { context.hideCommentFacebookRow(moved) }
        assertTrue(failure.message, failure.message!!.startsWith("Hide comments: ") && "changed before its" in failure.message!!)
        assertEquals("nothing changed", stock.shape(), context.modelCode(plan).shape())
    }

    @Test
    fun declaredBuildsAddTheRowThroughTheExtension() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var count = 0
        for (version in versions) for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
            builds(bundle, expectedAdds = 3)
            count++
        }
        assertTrue("no fixture of a declared build", count > 0)
    }

    @Test
    fun otherBuildsAddTheRowThroughTheExtensionToo() {
        for (bundle in Fixtures.otherBuilds()) builds(bundle, expectedAdds = null)
    }

    /** The row's class, the classes loading its key, and the view model: every add hooked in place. */
    private fun builds(bundle: File, expectedAdds: Int?) {
        val name = bundle.parentFile.name + "/" + bundle.name
        val loading = FixtureDex.classesLoading(bundle, CCP_INFORMATION_ROW)
        val model = FixtureDex.classes(bundle, setOf(COMMENT_LIST_VIEW_MODEL)).values
        val context = PatchContexts.of((loading + model).distinctBy { it.type })
        val plan = try {
            context.findCommentFacebookRow()
        } catch (failure: PatchException) {
            throw AssertionError("$name: ${failure.message}", failure)
        }
        if (expectedAdds != null) assertEquals("$name: the list's adds of the row", expectedAdds, plan.adds.size)
        val stock = context.modelCode(plan)
        context.hideCommentFacebookRow(plan)
        assertAddsThroughTheExtension(name, context.modelCode(plan), stock, plan)
    }

    /**
     * In each add's place: one static call of the hook with the list and the row, in that order, and
     * nothing reading an answer after it. Every other instruction is the view model's own.
     */
    private fun assertAddsThroughTheExtension(what: String, code: List<Instruction>, stock: List<Instruction>, plan: CommentFacebookRowPlan) {
        assertTrue("$what: at least one add", plan.adds.isNotEmpty())
        val places = plan.adds.map { it.addAt }
        for (site in plan.adds) {
            assertEquals("$what: the add", site.add, text(stock[site.addAt]))
            assertEquals("$what: it read the list and the row", listOf(site.list, site.row), arguments(stock[site.addAt]))
            val opcode = if (stock[site.addAt] is RegisterRangeInstruction) Opcode.INVOKE_STATIC_RANGE else Opcode.INVOKE_STATIC
            assertEquals("$what: a static call", opcode, code[site.addAt].opcode)
            assertEquals("$what: of the list and the row", listOf(site.list, site.row), arguments(code[site.addAt]))
            assertTrue("$what: nothing reads an answer", code[site.addAt + 1].opcode !in RESULTS)
        }
        assertEquals("$what: one hook in each add's place", places, code.indices.filter { text(code[it]) == COMMENT_FACEBOOK_ROW_ADD })
        assertEquals("$what: as long as before", stock.size, code.size)
        assertEquals("$what: the rest is the view model's own",
            stock.filterIndexed { at, _ -> at !in places }.shape(), code.filterIndexed { at, _ -> at !in places }.shape())
    }

    private fun refuses(reason: String, context: BytecodePatchContext) {
        val failure = assertThrows(PatchException::class.java) { context.findCommentFacebookRow() }
        assertTrue(failure.message, failure.message!!.startsWith("Hide comments: "))
        assertTrue(failure.message, reason in failure.message!!)
        assertNull(context.findCommentFacebookRowOrWarn())
    }

    private fun BytecodePatchContext.modelCode(plan: CommentFacebookRowPlan): List<Instruction> =
        mutableClassDefBy(COMMENT_LIST_VIEW_MODEL).methods.single {
            it.name == plan.name && it.parameterTypes.map(Any::toString) == plan.parameters
        }.instructions()

    /**
     * Shaped like 457's CommentListViewModel.A07 around the row: a branch past the first row, the row
     * made, a move into the register its constructor reads, the constructor, then the list's add of the
     * row with its answer left alone; a second row the same way, and an add of something else. The
     * row's constructor builds its id from [CCP_INFORMATION_ROW].
     */
    private fun context(
        rowKey: Boolean = true,
        rowClasses: Int = 1,
        viewModel: Boolean = true,
        builders: Int = 1,
        added: Boolean = true,
        addsSomethingElse: Boolean = false,
        branchBetween: Boolean = false,
        rowWrittenBetween: Boolean = false,
        jumpOntoTheAdd: Boolean = false,
        resultRead: Boolean = false,
    ): BytecodePatchContext {
        val classes = mutableListOf<ClassDef>()
        repeat(rowClasses) { index ->
            val type = if (index == 0) row else "Lfixture/CcpRow$index;"
            val key = if (rowKey) CCP_INFORMATION_ROW else "sort_order_and_filter_selector_row"
            classes += classDef(type, listOf(method(type, "<init>", listOf("Ljava/lang/Object;"), "V", 1,
                AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value,
                "const-string v0, \"$key\"\ninvoke-direct {p0}, Ljava/lang/Object;-><init>()V\nreturn-void")))
        }
        if (viewModel) {
            val methods = List(builders) { index ->
                val body = buildString {
                    appendLine("if-eqz p1, :after")
                    if (jumpOntoTheAdd) appendLine("if-nez p1, :add")
                    appendLine("new-instance v1, $row")
                    appendLine("move-object v2, p1")
                    appendLine("invoke-direct {v1, v2}, $row-><init>(Ljava/lang/Object;)V")
                    if (branchBetween) appendLine("if-eqz p1, :done")
                    if (rowWrittenBetween) appendLine("move-object v1, p1")
                    if (jumpOntoTheAdd) appendLine(":add")
                    appendLine(when {
                        !added -> "invoke-virtual {v0}, Ljava/util/AbstractCollection;->clear()V"
                        addsSomethingElse -> "invoke-virtual {v0, p1}, Ljava/util/AbstractCollection;->add(Ljava/lang/Object;)Z"
                        else -> "invoke-virtual {v0, v1}, Ljava/util/AbstractCollection;->add(Ljava/lang/Object;)Z"
                    })
                    if (resultRead) appendLine("move-result v2")
                    appendLine(":after")
                    appendLine("new-instance v2, $row")
                    appendLine("invoke-direct {v2, p1}, $row-><init>(Ljava/lang/Object;)V")
                    appendLine("invoke-virtual {v0, v2}, Ljava/util/AbstractCollection;->add(Ljava/lang/Object;)Z")
                    appendLine("invoke-virtual {v0, p1}, Ljava/util/AbstractCollection;->add(Ljava/lang/Object;)Z")
                    if (branchBetween) appendLine(":done")
                    appendLine("return-object v0")
                }
                method(COMMENT_LIST_VIEW_MODEL, if (index == 0) "build" else "build$index",
                    listOf("Ljava/util/ArrayList;", "Ljava/lang/String;"), "Ljava/util/ArrayList;", 3,
                    AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value,
                    "move-object v0, p0\n$body")
            }
            val helper = method(COMMENT_LIST_VIEW_MODEL, "A0h", listOf("Ljava/lang/Object;"), "Z", 1,
                AccessFlags.PRIVATE.value or AccessFlags.FINAL.value, "const/4 v0, 0x1\nreturn v0")
            classes += classDef(COMMENT_LIST_VIEW_MODEL, methods + helper)
        }
        return PatchContexts.of(classes)
    }

    private fun arguments(instruction: Instruction): List<Int> = when (instruction) {
        is RegisterRangeInstruction -> List(instruction.registerCount) { instruction.startRegister + it }
        is FiveRegisterInstruction -> listOf(instruction.registerC, instruction.registerD, instruction.registerE,
            instruction.registerF, instruction.registerG).take(instruction.registerCount)
        else -> emptyList()
    }

    private fun method(owner: String, name: String, parameters: List<String>, returns: String, registers: Int, flags: Int, body: String): Method {
        val words = parameters.size + parameters.count { it == "J" || it == "D" }
        val total = registers + (if (AccessFlags.STATIC.isSet(flags)) 0 else 1) + words
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(total, emptyList(), null, null),
            ),
        )
        mutable.addInstructionsWithLabels(0, body.lines().filter { it.isNotBlank() }.joinToString("\n") { it.trim() })
        return ImmutableMethod.of(mutable)
    }

    private fun classDef(type: String, methods: List<Method>): ClassDef =
        ImmutableClassDef(type, final, "Ljava/lang/Object;", emptyList(), null, null, emptyList(), methods)

    private fun Method.instructions(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun text(instruction: Instruction): String =
        (instruction as? ReferenceInstruction)?.reference?.toString() ?: "${instruction.opcode}"

    /** Opcodes and references without padding, with a widened goto read as a goto. */
    private fun List<Instruction>.shape() = filter { it.opcode != Opcode.NOP && !it.opcode.format.isPayloadFormat }
        .map { (if (it.opcode == Opcode.GOTO_16 || it.opcode == Opcode.GOTO_32) Opcode.GOTO else it.opcode) to text(it) }

    private companion object {
        val RESULTS = setOf(Opcode.MOVE_RESULT, Opcode.MOVE_RESULT_OBJECT, Opcode.MOVE_RESULT_WIDE)
    }
}
