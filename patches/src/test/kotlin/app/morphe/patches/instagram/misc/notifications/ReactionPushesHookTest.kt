/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.notifications

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Mute reaction notifications (#1248): on every build, the method checking a push before it shows
 * hands the answer that the push shows, with the check, to ReactionPushes.result right after it
 * takes that answer, and keeps what comes back. The extension reads the push's category through the
 * check and makes Instagram's own answer for a channel turned off. The rule in
 * scripts/injected-mutation-contracts.txt picks that method alone.
 */
class ReactionPushesHookTest {
    @Test
    fun eachDeclaredBuildCanMuteReactionPushes() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                mutes(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    @Test
    fun eachOtherBuildCanMuteReactionPushes() {
        var checked = 0
        for (apk in Fixtures.otherBuilds()) {
            mutes(apk, apk.parentFile.name)
            checked++
        }
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, checked)
    }

    private fun mutes(bundle: File, label: String) {
        val context = PatchContexts.of(pushClasses(bundle))
        val sites = context.findReactionPushes()
        assertEquals("$label: the category is a String", "Ljava/lang/String;", sites.category.type)
        assertEquals("$label: the check holds the push", sites.category.definingClass, sites.push.type)
        assertEquals("$label: the answer that a push shows takes nothing", 0, sites.shown.parameterTypes.size)
        assertEquals("$label: the answer that it stays out takes a reason and a number",
            listOf("Ljava/lang/String;", "I"), sites.suppressed.parameterTypes.map(CharSequence::toString))
        assertEquals("$label: both answers are the check's", listOf(sites.answer, sites.answer), listOf(sites.shown.returnType, sites.suppressed.returnType))

        val dispatch = context.mutableClassDefBy(sites.dispatch.definingClass).methods.single { it.same(sites.dispatch) }
        val stock = dispatch.code()
        assertEquals("$label: rule shape", DISPATCH_SHAPE, shape(dispatch))
        assertTrue("$label: the dispatch is static", AccessFlags.STATIC.isSet(dispatch.accessFlags))
        assertTrue("$label: the dispatch holds $PUSH_CHECKED itself", dispatch.holds(PUSH_CHECKED))
        val asked = stock.indices.single { stock[it].opcode == Opcode.INVOKE_VIRTUAL && stock[it].calls()?.returnType == sites.answer }
        val check = (stock[asked] as FiveRegisterInstruction).registerD

        context.applyReactionPushes(sites)

        val code = dispatch.code()
        val hooks = code.indices.filter { code[it].referenceText() == REACTION_PUSHES_RESULT }
        val at = hooks.singleOrNull() ?: error("$label: expected one hook, found ${hooks.size}")
        assertEquals("$label: right after the answer that a push shows", sites.shown.toString(), code[at - 2].referenceText())
        val kept = (code[at - 1] as OneRegisterInstruction).registerA
        val call = code[at] as FiveRegisterInstruction
        assertEquals("$label: handed that answer and the check", kept to check, call.registerC to call.registerD)
        assertEquals("$label: what comes back takes its place", Opcode.MOVE_RESULT_OBJECT to kept, code[at + 1].opcode to (code[at + 1] as OneRegisterInstruction).registerA)
        assertEquals("$label: as the answer's class", Opcode.CHECK_CAST to sites.answer, code[at + 2].opcode to code[at + 2].referenceText())
        assertEquals("$label: the rest stays", stock.map { it.opcode }, code.filterIndexed { index, _ -> index !in at..at + 2 }.map { it.opcode })

        val native = context.mutableClassDefBy(REACTION_PUSHES_NATIVE)
        val category = native.methods.single { it.name == "category" }.code()
        assertTrue("$label: category reads the check's push", category.any { it.referenceText() == sites.push.toString() })
        assertTrue("$label: then the push's category", category.any { it.referenceText() == sites.category.toString() })
        val suppressed = native.methods.single { it.name == "suppressed" }.code()
        assertTrue("$label: suppressed makes Instagram's answer", suppressed.any { it.referenceText() == sites.suppressed.toString() })
        assertTrue("$label: with Instagram's reason for a channel turned off", suppressed.any { (it as? ReferenceInstruction)?.reference is StringReference && it.referenceText() == CHANNEL_OFF })

        val picked = FixtureDex.methodsWhere(bundle, { dex -> dex.stringSection.any { it == PUSH_CHECKED } }) { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && shape(method) == DISPATCH_SHAPE && method.holds(PUSH_CHECKED)
        }
        assertEquals("$label: the rule picks the dispatch alone",
            listOf(sites.dispatch.definingClass + "->" + sites.dispatch.name), picked.map { it.definingClass + "->" + it.name })
    }

    /** The classes loading the three strings the find reads, the check and its answer, with the extension's two classes. */
    private fun pushClasses(bundle: File): List<ClassDef> {
        val holders = listOf(PUSH_CATEGORY_LABEL, PUSH_CHECKED, CHANNEL_OFF).flatMap { FixtureDex.classesLoading(bundle, it) }
        val wanted = mutableSetOf<String>()
        for (method in holders.flatMap { it.methods }) {
            val code = method.code()
            if (!method.holds(PUSH_CHECKED)) continue
            for (instruction in code) {
                val call = instruction.takeIf { it.opcode == Opcode.INVOKE_VIRTUAL }?.calls() ?: continue
                val check = call.parameterTypes.singleOrNull()?.toString() ?: continue
                if (code.any { it.opcode == Opcode.NEW_INSTANCE && it.referenceText() == check }) wanted += setOf(check, call.returnType)
            }
        }
        val classes = holders.associateByTo(LinkedHashMap()) { it.type }
        FixtureDex.classes(bundle, wanted - classes.keys).values.forEach { classes[it.type] = it }
        return FixtureDex.withStringPools(bundle, classes.values) +
            listOf(ExtensionDex.classDef(REACTION_PUSHES), ExtensionDex.classDef(REACTION_PUSHES_NATIVE))
    }

    private fun Method.same(reference: MethodReference) =
        name == reference.name && returnType == reference.returnType &&
            parameterTypes.map(CharSequence::toString) == reference.parameterTypes.map(CharSequence::toString)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Method.holds(string: String) = code().any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == string }

    private fun Instruction.calls(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.referenceText(): String? = when (val reference = (this as? ReferenceInstruction)?.reference) {
        is StringReference -> reference.string
        null -> null
        else -> reference.toString()
    }

    /** A method's shape as a rule writes it, with each Redex class name starred. */
    private fun shape(method: Method): String =
        ("(" + method.parameterTypes.joinToString("") + ")" + method.returnType).replace(Regex("LX/[^;]+;"), "LX/*;")

    private companion object {
        const val DISPATCH_SHAPE = "(LX/*;LX/*;LX/*;LX/*;Ljava/lang/Runnable;Ljava/lang/String;)V"
    }
}
