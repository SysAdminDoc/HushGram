/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.resignedtrust

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #941: the filter of Meta's external app launcher hands its same-key answer to the extension right
 * after reading it, with the app's ApplicationInfo, on every declared build, and nothing else in
 * it changes.
 */
class ExternalLaunchKeyHookTest {
    private val extensionClass = "Lapp/hushgram/extension/instagram/misc/InstagramSignature;"
    private val sameKeyShape = listOf("Landroid/content/Context;", "I", "I")

    @Test
    fun theAnswerIsInTheExtension() {
        val declared = ExtensionDex.classDef(extensionClass).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$EXTERNAL_LAUNCH_SAME_KEY is not in the extension: $declared", EXTERNAL_LAUNCH_SAME_KEY in declared)
    }

    @Test
    fun eachDeclaredBundleAsksTheExtension() {
        var checked = 0
        for (version in AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                hooks(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    @Test
    fun eachOtherBuildAsksTheExtension() {
        for (base in Fixtures.otherBuilds()) hooks(base, base.parentFile.name)
    }

    private fun Method.code(): List<Instruction> = implementation!!.instructions.toList()

    private fun Opcode.kind(): Opcode = if (this == Opcode.GOTO_16 || this == Opcode.GOTO_32) Opcode.GOTO else this

    /** The static calls [methods] make that [wanted] takes. */
    private fun staticCalls(methods: Iterable<Method>, wanted: (MethodReference) -> Boolean): Set<MethodReference> =
        methods.flatMap { it.implementation?.instructions?.toList().orEmpty() }
            .filter { it.opcode == Opcode.INVOKE_STATIC }
            .map { (it as ReferenceInstruction).reference as MethodReference }
            .filter(wanted).distinctBy { it.toString() }.toSet()

    private fun Collection<ClassDef>.methodsAnswering(references: Set<MethodReference>): List<Method> {
        val wanted = references.mapTo(HashSet()) { it.toString() }
        return flatMap { it.methods }.filter { method ->
            "${method.definingClass}->${method.name}(${method.parameterTypes.joinToString("")})${method.returnType}" in wanted
        }
    }

    private fun hooks(bundle: File, label: String) {
        val loading = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, EXTERNAL_INTENT_SCOPE))
        // The same-key checks those classes call and the steps those make, which the patch reads to
        // tell that a check compares signers.
        val checkCalls = staticCalls(loading.flatMap { it.methods }) {
            it.returnType == "Z" && it.parameterTypes.map(CharSequence::toString) == sameKeyShape
        }
        val checks = FixtureDex.classes(bundle, checkCalls.mapTo(HashSet()) { it.definingClass }).values
        val stepCalls = staticCalls(checks.methodsAnswering(checkCalls)) { true }
        val steps = FixtureDex.classes(bundle, stepCalls.mapTo(HashSet()) { it.definingClass }).values
        val context = PatchContexts.of((loading + checks + steps).map { ImmutableClassDef.of(it) }.distinctBy { it.type })

        val found = context.externalLaunchFilter()
        val filter = context.mutableClassDefBy(found.definingClass).methods.single { it.toString() == found.toString() }
        val what = "$label ${filter.definingClass}->${filter.name}"
        val stock = filter.code()
        val landings = filter.jumpTargets()
        val answer = filter.sameKeyAnswer { context.comparesSigners(it) }
        val at = answer.call

        // The check it found compares signers through PackageManager, and the filter itself doesn't.
        val check = stock[at] as FiveRegisterInstruction
        assertTrue("$what: the check compares signers", context.comparesSigners((check as ReferenceInstruction).reference as MethodReference))
        assertFalse("$what: the filter isn't a check", context.comparesSigners(found))
        assertEquals("$what: the Context is the check's", check.registerC, answer.context)
        assertEquals("$what: the answer is read right after", Opcode.MOVE_RESULT, stock[at + 1].opcode)
        assertEquals("$what: the answer's register", (stock[at + 1] as OneRegisterInstruction).registerA, answer.result)
        // Instagram turns the answer into whether the app is outside, right after reading it.
        assertEquals("$what: Instagram's next step", Opcode.XOR_INT_LIT8, stock[at + 2].opcode)

        // The app asked about is the one whose ComponentInfo gave the ApplicationInfo, read for its uid.
        val infoRead = stock.indices.single { index ->
            stock[index].opcode == Opcode.IGET_OBJECT &&
                (stock[index] as ReferenceInstruction).reference.toString() == COMPONENT_APPLICATION &&
                (stock[index] as OneRegisterInstruction).registerA == answer.target
        }
        assertTrue("$what: the app's info is read before the check", infoRead < at)
        val uidRead = stock.indices.single { index ->
            index in infoRead + 1 until at && stock[index].opcode == Opcode.IGET &&
                (stock[index] as TwoRegisterInstruction).registerB == answer.target
        }
        val uid = (stock[uidRead] as OneRegisterInstruction).registerA
        assertTrue("$what: the check gets the app's uid", uid == check.registerD || uid == check.registerE)

        filter.askExtensionForSameKey(answer)
        val patched = filter.code()
        assertEquals("$what: two instructions added", stock.size + 2, patched.size)
        val hook = patched[at + 2]
        assertEquals("$what: the hook", Opcode.INVOKE_STATIC, hook.opcode)
        assertEquals("$what: the extension", EXTERNAL_LAUNCH_SAME_KEY, (hook as ReferenceInstruction).reference.toString())
        val passed = (hook as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD, it.registerE).take(it.registerCount) }
        assertEquals("$what: the Context, the app and the answer", listOf(check.registerC, answer.target, answer.result), passed)
        assertEquals("$what: the answer read back", Opcode.MOVE_RESULT, patched[at + 3].opcode)
        assertEquals("$what: into its register", answer.result, (patched[at + 3] as OneRegisterInstruction).registerA)
        assertEquals("$what: Instagram's check stays", check.reference(), patched[at].reference())

        // Instagram's own code is kept around the hook, and every jump lands where it did.
        val kept = patched.filterIndexed { index, _ -> index != at + 2 && index != at + 3 }
        assertEquals("$what: Instagram's own code", stock.map { it.opcode.kind() }, kept.map { it.opcode.kind() })
        assertEquals("$what: jumps", landings.map { if (it >= at + 2) it + 2 else it }.toSet(), filter.jumpTargets())
    }

    private fun Instruction.reference(): String = (this as ReferenceInstruction).reference.toString()

    // -- Shapes a later build could give the filter -----------------------------------------------

    private val check = "Lfixture/Keys;->same(Landroid/content/Context;II)Z"

    /** A filter taking (Context, Intent, List) in its last three registers, `this` before them. */
    private fun filter(registers: Int, body: String): MutableMethod = MutableMethod(
        ImmutableMethod(
            "Lfixture/Launcher;", "filter",
            listOf("Landroid/content/Context;", "Landroid/content/Intent;", "Ljava/util/List;").map { ImmutableMethodParameter(it, null, null) },
            "Landroid/content/Intent;", AccessFlags.PRIVATE.value or AccessFlags.FINAL.value, null, null,
            ImmutableMethodImplementation(registers, emptyList(), null, null),
        ),
    ).apply { addInstructionsWithLabels(0, body) }

    /** 457's order: this app's uid in v1, the other app's in v0, the answer over v0. */
    private fun stockShape(call: String = "invoke-static { v12, v1, v0 }, $check", between: String = "", before: String = "") = """
        $before
        invoke-virtual { v12 }, Landroid/content/Context;->getApplicationInfo()Landroid/content/pm/ApplicationInfo;
        move-result-object v1
        iget-object v5, v7, $COMPONENT_APPLICATION
        const-string v8, "ExternalIntentScope"
        if-eqz v1, :none
        if-eqz v5, :none
        iget v1, v1, $APPLICATION_UID
        iget v0, v5, $APPLICATION_UID
        $between
        $call
        move-result v0
        :answer
        xor-int/lit8 v0, v0, 0x1
        :none
        return-object v13
    """

    private fun MutableMethod.callAt(): Int = code().indexOfFirst { it.opcode == Opcode.INVOKE_STATIC }

    @Test
    fun `the hook passes the app's info and the answer`() {
        val method = filter(15, stockShape())
        val answer = method.sameKeyAnswer { it.toString() == check }
        assertEquals(method.callAt(), answer.call)
        assertEquals(listOf(12, 5, 0), listOf(answer.context, answer.target, answer.result))
        method.askExtensionForSameKey(answer)
        val hook = method.code()[answer.call + 2] as FiveRegisterInstruction
        assertEquals(EXTERNAL_LAUNCH_SAME_KEY, (hook as ReferenceInstruction).reference.toString())
        assertEquals(listOf(12, 5, 0), listOf(hook.registerC, hook.registerD, hook.registerE))
        assertEquals(Opcode.XOR_INT_LIT8, method.code()[answer.call + 4].opcode)
    }

    @Test
    fun `the app's uid is found in either place`() {
        val method = filter(15, stockShape(call = "invoke-static { v12, v0, v1 }, $check"))
        assertEquals(5, method.sameKeyAnswer { true }.target)
    }

    @Test
    fun `no check or two of them stop the patch`() {
        assertThrows(PatchException::class.java) { filter(15, stockShape()).sameKeyAnswer { false } }
        assertThrows(PatchException::class.java) {
            filter(15, stockShape(between = "invoke-static { v12, v1, v0 }, $check")).sameKeyAnswer { true }
        }
    }

    @Test
    fun `a check of two uids that aren't the app's stops the patch`() {
        val ownTwice = stockShape().replace("iget v0, v5, $APPLICATION_UID", "iget v0, v1, $APPLICATION_UID")
        assertThrows(PatchException::class.java) { filter(15, ownTwice).sameKeyAnswer { true } }
    }

    @Test
    fun `an app's info written over before the answer stops the patch`() {
        assertThrows(PatchException::class.java) {
            filter(15, stockShape(between = "const/4 v5, 0x0")).sameKeyAnswer { true }
        }
    }

    @Test
    fun `a jump to the hook's place stops the patch`() {
        assertThrows(PatchException::class.java) {
            filter(15, stockShape(before = "if-eqz v3, :answer")).sameKeyAnswer { true }
        }
    }

    @Test
    fun `an answer above v15 stops the patch`() {
        val high = stockShape().replace("move-result v0", "move-result v16")
        assertThrows(PatchException::class.java) { filter(21, high).sameKeyAnswer { true } }
    }
}
