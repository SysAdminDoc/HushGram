/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.commentsearch

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.feed.comments.COMMENT_LIST_VIEW_MODEL
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Sort comments by likes (#994): on every build, the comment row builder hands its comment to
 * CommentSort.comment first thing, the view model hands the rows it builds to CommentSort.rows right
 * before the sheet's state keeps them, and the extension's readers call the comment's getters and
 * read the rows' key. The two rules in scripts/injected-mutation-contracts.txt pick those methods alone.
 */
class CommentSortHookTest {
    @Test
    fun eachDeclaredBuildSortsTheLoadedComments() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                sorts(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    @Test
    fun eachOtherBuildSortsTheLoadedComments() {
        var checked = 0
        for (apk in Fixtures.otherBuilds()) {
            sorts(apk, apk.parentFile.name)
            checked++
        }
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, checked)
    }

    private fun sorts(bundle: File, label: String) {
        val context = PatchContexts.of(sortClasses(bundle))
        val sites = context.findCommentSort()
        assertEquals("$label: four getters", setOf("pk", "likes", "pinned", "parent"), sites.getters.keys)
        assertEquals("$label: the rows' key", "Ljava/lang/String;", sites.key.type)
        assertEquals("$label: the sheet's rows", "Ljava/util/List;", sites.rows.type)
        assertEquals("$label: built in the view model", COMMENT_LIST_VIEW_MODEL, sites.writer.definingClass)

        val builder = context.mutableClassDefBy(sites.builder.definingClass).methods.single { it.same(sites.builder.name, sites.builder.parameterTypes, sites.builder.returnType) }
        val stockBuilder = builder.code()
        val writer = context.mutableClassDefBy(sites.writer.definingClass).methods.single { it.same(sites.writer.name, sites.writer.parameterTypes, sites.writer.returnType) }
        val writes = writer.code().count { it.writes(sites.rows) }
        assertTrue("$label: the writer keeps the rows", writes >= 1)
        assertEquals("$label: builder rule shape", BUILDER_SHAPE, shape(builder))
        assertEquals("$label: writer rule shape", WRITER_SHAPE, shape(writer))
        assertTrue("$label: the builder holds $COMMENT_ROW_MARK itself", builder.holds(COMMENT_ROW_MARK))
        assertTrue("$label: the writer holds ${WRITER_CONST.toString(16)}", writer.holdsWide(WRITER_CONST))

        context.applyCommentSort(sites)

        val code = builder.code()
        val first = code[0]
        assertEquals("$label: the builder hands the comment on first", COMMENT_SORT_SEEN, first.referenceText())
        val parameterRegisters = builder.parameterTypes.map { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }.sum()
        val p1 = builder.implementation!!.registerCount - parameterRegisters + 1
        assertEquals("$label: its comment, p1", p1, (first as RegisterRangeInstruction).startRegister)
        assertEquals("$label: the rest stays", stockBuilder.map { it.opcode }, code.drop(1).map { it.opcode })

        val written = writer.code()
        val hooks = written.indices.filter { written[it].referenceText() == COMMENT_SORT_ROWS }
        assertEquals("$label: one call per write", writes, hooks.size)
        for (at in hooks) {
            val list = (written[at] as RegisterRangeInstruction).startRegister
            assertEquals("$label: its answer", Opcode.MOVE_RESULT_OBJECT to list, written[at + 1].opcode to (written[at + 1] as OneRegisterInstruction).registerA)
            assertTrue("$label: then the write of that list", written[at + 2].writes(sites.rows) && (written[at + 2] as TwoRegisterInstruction).registerA == list)
        }

        val native = context.mutableClassDefBy(COMMENT_SORT_NATIVE)
        for ((stub, getter) in sites.getters) {
            val body = native.methods.single { it.name == stub }.code()
            assertTrue("$label: $stub reads $getter", body.any { it.referenceText()?.startsWith("${sites.comment}->$getter()") == true })
        }
        assertTrue("$label: key reads the rows' key", native.methods.single { it.name == "key" }.code().any { it.referenceText() == sites.key.toString() })

        contractPicks(bundle, label, sites.builder.definingClass + "->" + sites.builder.name, sites.writer.definingClass + "->" + sites.writer.name)
    }

    /** What the #994 rules pick on [bundle]'s build: each of the two hooked methods alone. */
    private fun contractPicks(bundle: File, label: String, builder: String, writer: String) {
        val builders = FixtureDex.methodsWhere(bundle, { dex -> dex.stringSection.any { it == COMMENT_ROW_MARK } }) { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && shape(method) == BUILDER_SHAPE && method.holds(COMMENT_ROW_MARK)
        }
        assertEquals("$label: the builder's rule picks it alone", listOf(builder), builders.map { it.definingClass + "->" + it.name })
        val writers = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it == COMMENT_LIST_VIEW_MODEL } }) { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && shape(method) == WRITER_SHAPE && method.holdsWide(WRITER_CONST)
        }
        assertEquals("$label: the writer's rule picks it alone", listOf(writer), writers.map { it.definingClass + "->" + it.name })
    }

    /** The builder's class and the classes the find reads, with the extension's two classes. */
    private fun sortClasses(bundle: File): List<ClassDef> {
        val holders = FixtureDex.classesLoading(bundle, COMMENT_ROW_MARK)
        val builder = holders.flatMap { it.methods }.single { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.firstOrNull()?.toString() == USER_SESSION &&
                method.parameterTypes.size >= 2 && method.holds(COMMENT_ROW_MARK)
        }
        val comment = builder.parameterTypes[1].toString()
        val named = FixtureDex.classes(bundle, setOf(comment, builder.returnType, COMMENT_ROW_MODELS, COMMENT_LIST_VIEW_MODEL))
        val implementers = mutableSetOf<String>()
        FixtureDex.forEach(bundle) { dex -> dex.classes.filter { comment in it.interfaces }.forEach { implementers += it.type } }
        val classes = (holders + named.values).associateByTo(LinkedHashMap()) { it.type }
        var wanted = implementers + setOfNotNull(named[builder.returnType]?.superclass)
        while (wanted.isNotEmpty()) {
            val found = FixtureDex.classes(bundle, wanted - classes.keys)
            found.values.forEach { classes[it.type] = it }
            wanted = found.values.mapNotNull { it.superclass }.filter { it !in classes && it.startsWith("L") && it != OBJECT }.toSet()
        }
        return FixtureDex.withStringPools(bundle, classes.values) +
            listOf(ExtensionDex.classDef(COMMENT_SORT), ExtensionDex.classDef(COMMENT_SORT_NATIVE))
    }

    private fun Method.same(name: String, parameters: List<CharSequence>, returns: String) =
        this.name == name && returnType == returns && parameterTypes.map(CharSequence::toString) == parameters.map(CharSequence::toString)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Method.holds(string: String) = code().any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == string }

    private fun Method.holdsWide(value: Long) = code().any { (it as? WideLiteralInstruction)?.wideLiteral == value }

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Instruction.writes(field: FieldReference) = opcode == Opcode.IPUT_OBJECT && referenceText() == field.toString()

    /** A method's shape as a rule writes it, with each Redex class name starred. */
    private fun shape(method: Method): String =
        ("(" + method.parameterTypes.joinToString("") + ")" + method.returnType).replace(Regex("LX/[^;]+;"), "LX/*;")

    private companion object {
        const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
        const val OBJECT = "Ljava/lang/Object;"
        const val BUILDER_SHAPE =
            "(Lcom/instagram/common/session/UserSession;LX/*;LX/*;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;ZZZZZ)LX/*;"
        const val WRITER_SHAPE = "(LX/*;LX/*;LX/*;LX/*;LX/*;LX/*;LX/*;LX/*;LX/*;LX/*;" +
            "Lcom/instagram/comments/mvvm/viewmodel/CommentListViewModel;LX/*;LX/*;LX/*;LX/*;ZZZ)LX/*;"
        /** A MobileConfig key the writer loads, which the writer's rule holds. */
        const val WRITER_CONST = 0x810ced004d49f9L
    }
}
