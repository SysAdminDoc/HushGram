/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.captions

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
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
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hide hashtags in captions (#771) on every build in the fixture folder. Instagram 457 reads a post's
 * caption out of the post's comment, its "text" field or the translation shown after "See
 * translation", in the caption builder and in the open caption's builder, and only then wraps it and
 * makes its tags tappable. The phone kept every tag with the switch on while the hook sat on a String
 * of the props that the feeds and Reels leave empty, so this reads the patched builders themselves:
 * each of those reads must go to CaptionHashtags right after it.
 */
class CaptionHashtagsReadTest {
    @Test
    fun everyBuildHandsEachCaptionReadToTheExtension() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                readsAreHooked(bundle, bundle.name)
                checked++
            }
        }
        for (base in Fixtures.otherBuilds()) {
            readsAreHooked(base, base.parentFile.name)
            checked++
        }
        assertEquals("every build in the fixture folder", Fixtures.BUILDS, checked)
    }

    private fun readsAreHooked(bundle: File, label: String) {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)) + slice(bundle, label))
        val trim = PatchContexts.on(context) { findCaptionTrim() }
        val props = trim.parameters[1]
        // The builders: the methods of the caption builder's class handing a SpannableStringBuilder
        // and the props to one of the class's own, the way 457's LX/02oM->A03 and A0F call A01.
        val builders = context.classDefBy(trim.type).methods.filter { method ->
            method.code().any { it.method()?.let { call -> call.definingClass == trim.type && call.putsCaption(props) } == true }
        }.map { it.key() }.toSet()
        val trimKey = "${trim.name}(${trim.parameters.joinToString("")})${trim.returnType}"
        assertEquals("$label: the caption builder and the open caption's builder", 2, builders.size)
        assertTrue("$label: the caption builder is one of them: $builders", trimKey in builders)

        expandCaptionsPatch.execute(context)

        for (method in context.mutableClassDefBy(trim.type).methods.filter { it.key() in builders }) {
            val where = "$label ${trim.type}->${method.name}"
            val code = method.code()
            val texts = code.indices.filter { code[it].isTextFieldRead(code, it) }
            assertEquals("$where: one read of the comment's text field", 1, texts.size)
            // Both look the translation up twice, once to test it and once to show it (A0G on 386314341).
            val translations = code.indices.filter { code[it].isTranslationRead(trim.type, code, it) }
            assertEquals("$where: one read of the translation it shows", 1, translations.size)
            for (taken in texts.map { it + 2 } + translations.map { it + 1 }) {
                assertHookFollows(where, code, taken, trim.surface)
            }
            assertEquals("$where: a hook for each read and no other", texts.size + translations.size,
                code.count { it.method()?.toString() == CAPTION_WITHOUT_HASHTAGS })
        }
    }

    /** Right after the move-result at [taken]: the surface out of the props, the call with it and the caption, the answer over the caption. */
    private fun assertHookFollows(where: String, code: List<Instruction>, taken: Int, surfaceField: String) {
        assertEquals("$where: the read's answer at $taken", Opcode.MOVE_RESULT_OBJECT, code[taken].opcode)
        val text = (code[taken] as OneRegisterInstruction).registerA
        val surface = code.getOrNull(taken + 1)
        assertEquals("$where: the surface right after the read at $taken", surfaceField, (surface as? ReferenceInstruction)?.reference?.toString())
        val holder = (surface as TwoRegisterInstruction).registerA
        val call = code[taken + 2]
        assertEquals("$where: then the hook", CAPTION_WITHOUT_HASHTAGS, call.method()?.toString())
        assertEquals("$where: with the surface and the caption", listOf(holder, text),
            listOf((call as FiveRegisterInstruction).registerC, call.registerD))
        assertEquals("$where: its answer", Opcode.MOVE_RESULT_OBJECT, code[taken + 3].opcode)
        assertEquals("$where: over the caption", text, (code[taken + 3] as OneRegisterInstruction).registerA)
    }

    /**
     * The fixture sliced the way ExpandCaptionsPatchTest slices it: the caption view, every class
     * calling the helper its onMeasure cuts with, the props those callers take, the enums the props
     * hold and the Reels tab's caption, with their string pools.
     */
    private fun slice(bundle: File, label: String): List<ClassDef> {
        val view = FixtureDex.classes(bundle, setOf(EXPANDING_TEXT_VIEW)).values.singleOrNull()
            ?: throw AssertionError("$label: no $EXPANDING_TEXT_VIEW")
        val measure = view.methods.single { it.name == "onMeasure" && it.parameterTypes.map(CharSequence::toString) == listOf("I", "I") }
        val helper = measure.code().mapNotNull { it.method() }.filter { it.returnType == CHAR_SEQUENCE && it.parameterTypes.size == 6 }
            .map { it.toString() }.distinct().singleOrNull()
            ?: throw AssertionError("$label: onMeasure calls no single trim helper")
        val callers = LinkedHashMap<String, ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            if (dex.methodSection.none { it.toString() == helper }) return@forEach
            for (classDef in dex.classes) {
                if (classDef.type in callers) continue
                if (classDef.methods.any { method -> method.code().any { it.method()?.toString() == helper } }) {
                    callers[classDef.type] = ImmutableClassDef.of(classDef)
                }
            }
        }
        val props = callers.values.flatMap { it.methods }
            .filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == SPANNABLE && it.parameterTypes.size >= 2 }
            .mapTo(HashSet()) { it.parameterTypes[1].toString() }
        val propsClasses = FixtureDex.classes(bundle, props).values
        val fieldTypes = propsClasses.flatMap { it.fields }.map { it.type }.filter { it.startsWith("L") }.toSet()
        val enums = FixtureDex.classes(bundle, fieldTypes).values.filter { it.superclass == ENUM }
        val reelHolders = FixtureDex.classesLoading(bundle, REEL_CAPTION_EXPANDED)
        val sliced = (callers.values + propsClasses + enums + reelHolders).distinctBy { it.type }
        return FixtureDex.withStringPools(bundle, sliced)
    }

    /** A const loading the number "text" is looked up by, then the call answering the String under it, then its answer. */
    private fun Instruction.isTextFieldRead(code: List<Instruction>, at: Int): Boolean {
        if ((this as? NarrowLiteralInstruction)?.narrowLiteral != "text".hashCode() || !opcode.setsRegister()) return false
        val call = code.getOrNull(at + 1) ?: return false
        val method = call.method() ?: return false
        return method.returnType == STRING && method.parameterTypes.map(CharSequence::toString) == listOf("I") &&
            (call as FiveRegisterInstruction).registerD == (this as OneRegisterInstruction).registerA &&
            code.getOrNull(at + 2)?.opcode == Opcode.MOVE_RESULT_OBJECT
    }

    /**
     * A call of the builder's class taking and answering a String, the translation's look-up, whose
     * answer is used rather than only tested for being there: the builder looks it up once to test it
     * and once more to show it.
     */
    private fun Instruction.isTranslationRead(owner: String, code: List<Instruction>, at: Int): Boolean {
        val method = method() ?: return false
        if (opcode != Opcode.INVOKE_VIRTUAL || method.definingClass != owner || method.returnType != STRING ||
            method.parameterTypes.map(CharSequence::toString) != listOf(STRING)
        ) {
            return false
        }
        val taken = code.getOrNull(at + 1) ?: return false
        if (taken.opcode != Opcode.MOVE_RESULT_OBJECT) return false
        val register = (taken as OneRegisterInstruction).registerA
        val test = code.getOrNull(at + 2)
        val length = code.getOrNull(at + 3)
        val onlyTested = test?.opcode == Opcode.IF_EQZ && (test as OneRegisterInstruction).registerA == register &&
            length?.method()?.toString() == "$STRING->length()I"
        return !onlyTested
    }

    /** A call putting the caption in front of what follows it: (Context, SpannableStringBuilder, ..., props, ...) SpannableStringBuilder. */
    private fun MethodReference.putsCaption(props: String): Boolean {
        val parameters = parameterTypes.map(CharSequence::toString)
        return returnType == SPANNABLE && parameters.size >= 3 && parameters[0] == CONTEXT && parameters[1] == SPANNABLE && props in parameters
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    private fun Method.key(): String = "$name(${parameterTypes.joinToString("")})$returnType"

    private fun Instruction.method(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private companion object {
        const val ENUM = "Ljava/lang/Enum;"
        const val CONTEXT = "Landroid/content/Context;"
        const val STRING = "Ljava/lang/String;"
        const val CHAR_SEQUENCE = "Ljava/lang/CharSequence;"
        const val SPANNABLE = "Landroid/text/SpannableStringBuilder;"
    }
}
