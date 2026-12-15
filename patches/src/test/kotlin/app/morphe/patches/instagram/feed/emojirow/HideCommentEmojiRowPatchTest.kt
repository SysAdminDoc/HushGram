/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.emojirow

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.feed.ViewIdFixture
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hide the comment emoji row: the hook answers 451's comment sheet's emoji check, the status method
 * goes on, and the extension finds the older picker's views by the ids Instagram's layout gives them.
 */
class HideCommentEmojiRowPatchTest {
    private val views = listOf("comment_emoji_picker_v1_parent", "comment_emoji_picker_v1_emoji_container")

    /** The extension the bundle ships has the install the application hook calls. */
    @Test
    fun theExtensionHasTheInstall() {
        val install = ExtensionDex.classDef("$EXTENSION_PACKAGE/feed/CommentEmojiRow;").methods.single { it.name == "install" }
        assertTrue(AccessFlags.PUBLIC.isSet(install.accessFlags) && AccessFlags.STATIC.isSet(install.accessFlags))
    }

    /** The patch switches its status method on and leaves the others as they were. */
    @Test
    fun theStatusMethodIsSwitchedOn() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)))
        hideCommentEmojiRowPatch.execute(context)
        val status = context.method(SETTINGS_STATUS, COMMENT_EMOJI_ROW_STATUS).code()
        assertEquals(1, (status.first() as NarrowLiteralInstruction).narrowLiteral)
        val other = context.method(SETTINGS_STATUS, "hideComments").code()
        assertEquals("another patch's status is still off", 0, (other.first() as NarrowLiteralInstruction).narrowLiteral)
    }

    /** On each declared build the patch applies, and the build declares the ids the extension looks for. */
    @Test
    fun eachDeclaredBuildHasTheRow() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                declares(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildHasTheRowToo() {
        for (base in Fixtures.otherBuilds()) declares(base, base.parentFile.name)
    }

    /** The hook the patch writes is in the CommentEmojiRow the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(HIDES_EMOJI_ROW.substringBefore("->")).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$HIDES_EMOJI_ROW is not in the extension: $declared", HIDES_EMOJI_ROW.substringAfter("->") in declared)
    }

    /**
     * In each declared build the comment sheet's above-the-box component is the one method loading both
     * keys, and the hook goes right before the branch its emoji check takes past the strip: the
     * check's answer in, the answer back in its register, and nothing jumping into the call. The ids
     * the extension hides aren't on this sheet, which is why the row stayed with only those. On 451's
     * 385713073 that's LX/0Fas.A0o, building LX/0Exx.
     */
    @Test
    fun eachBuildSkipsTheStripWhenAsked() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every ${Fixtures.VERSION} build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val holders = mutableListOf<ClassDef>()
            FixtureDex.forEach(bundle) { dex ->
                for (classDef in dex.classes) {
                    if (classDef.methods.any { m -> m.code().any { it.string() == REPLYING_TO_BAR } }) holders += ImmutableClassDef.of(classDef)
                }
            }
            val context = PatchContexts.of(holders)

            val site = context.findEmojiStrip()
            context.hideEmojiStrip(site)

            val patched = context.mutableClassDefBy(site.type).methods.single {
                it.name == site.name && it.returnType == site.returnType && it.parameterTypes.map(CharSequence::toString) == site.parameters
            }
            val code = patched.code()
            assertEquals("${bundle.name}: hooks", 1, code.count { it.referenceText() == HIDES_EMOJI_ROW })
            val call = code.indexOfFirst { it.referenceText() == HIDES_EMOJI_ROW }
            assertEquals("${bundle.name}: the emoji check", "Ljava/util/List;->isEmpty()Z", code[call - 2].referenceText())
            assertEquals("${bundle.name}: its answer", Opcode.MOVE_RESULT, code[call - 1].opcode)
            assertEquals("${bundle.name}: the call", Opcode.INVOKE_STATIC_RANGE, code[call].opcode)
            assertEquals("${bundle.name}: what it's handed", site.answer, (code[call] as RegisterRangeInstruction).startRegister)
            assertEquals("${bundle.name}: one register", 1, (code[call] as RegisterRangeInstruction).registerCount)
            assertEquals("${bundle.name}: the answer", Opcode.MOVE_RESULT, code[call + 1].opcode)
            assertEquals("${bundle.name}: the answer's register", site.answer, (code[call + 1] as OneRegisterInstruction).registerA)
            assertEquals("${bundle.name}: the way past the strip", Opcode.IF_NEZ, code[call + 2].opcode)
            assertEquals("${bundle.name}: what it tests", site.answer, (code[call + 2] as OneRegisterInstruction).registerA)
            val targets = patched.jumpTargets()
            assertFalse("${bundle.name}: a jump lands in or skips the call", call in targets || call + 1 in targets || call + 2 in targets)
        }
    }

    /**
     * 457 can draw the area above the box with Compose, from the same emoji list (#850): in each build
     * the patch also hooks the one composable check of that list, outside the component, in a static
     * method reading the component's list field or one such a method calls. The hook goes right
     * before the if-nez that takes the composable's way past the strip, and the list it checks is
     * then handed to the strip's static call. Before, only the component's check was answered, so a
     * Compose sheet kept its strip with the switch on. 459's composable sets a "draw the strip" flag
     * from the check instead and hands that on, so the hook goes before its if-eqz.
     */
    @Test
    fun eachBuildSkipsTheComposedStripToo() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every ${Fixtures.VERSION} build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val label = bundle.name
            val holders = mutableListOf<ClassDef>()
            FixtureDex.forEach(bundle) { dex ->
                for (classDef in dex.classes) {
                    if (classDef.methods.any { m -> m.code().any { it.string() == REPLYING_TO_BAR } }) holders += ImmutableClassDef.of(classDef)
                }
            }
            val component = PatchContexts.of(holders).findEmojiStrip()
            val componentCode = holders.single { it.type == component.type }.methods.single {
                it.name == component.name && it.parameterTypes.map(CharSequence::toString) == component.parameters
            }.code()
            // The component's list comes straight from a field, read right before its check.
            val read = componentCode[component.branch - 3]
            assertEquals("$label: the component's list is a field's", Opcode.IGET_OBJECT, read.opcode)
            val field = (read as ReferenceInstruction).reference as FieldReference
            assertEquals("$label: the check reads it", (read as OneRegisterInstruction).registerA,
                (componentCode[component.branch - 2] as FiveRegisterInstruction).registerC)
            val readers = FixtureDex.methodsWhere(bundle, { dex -> dex.fieldSection.any { it.definingClass == field.definingClass && it.name == field.name } }) { method ->
                method.definingClass != component.type && method.code().any { it.opcode == Opcode.IGET_OBJECT && it.field() == field.text() }
            }
            val callees = readers.flatMap { method ->
                method.code().filter { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE }
                    .map { ((it as ReferenceInstruction).reference as MethodReference).definingClass }
            }
            val looked = FixtureDex.classes(bundle, readers.map { it.definingClass }.toSet() + callees).values
            val context = PatchContexts.of(
                (holders + looked.map { ImmutableClassDef.of(it) }).distinctBy { it.type } + ExtensionDex.classDef(SETTINGS_STATUS),
            )

            hideCommentEmojiRowPatch.execute(context)

            val hooked = (looked.map { it.type } + component.type).distinct().flatMap { type ->
                context.mutableClassDefBy(type).methods.filter { method -> method.code().any { it.referenceText() == HIDES_EMOJI_ROW } }
            }
            assertEquals("$label: the component's check and one composable check: ${hooked.map { "${it.definingClass}->${it.name}" }}", 2, hooked.size)
            val composed = hooked.single { it.definingClass != component.type }
            assertTrue("$label: a static composable", AccessFlags.STATIC.isSet(composed.accessFlags))
            assertTrue("$label: a reader of ${field.text()} or a method one calls",
                readers.any { it.definingClass == composed.definingClass && it.name == composed.name } || composed.definingClass in callees)
            val code = composed.code()
            assertEquals("$label: one hook", 1, code.count { it.referenceText() == HIDES_EMOJI_ROW })
            val call = code.indexOfFirst { it.referenceText() == HIDES_EMOJI_ROW }
            // 459's composable (0DfA.A01 on 386513489) turns the answer into a "draw the strip" flag:
            // isEmpty, its answer, const F 1, the hook, if-eqz over const F 0. 458's branches on it.
            val flagged = code[call - 1].opcode != Opcode.MOVE_RESULT
            val check = if (flagged) call - 3 else call - 2
            val answer = (code[check + 1] as OneRegisterInstruction).registerA
            assertEquals("$label: the emoji check", "Ljava/util/List;->isEmpty()Z", code[check].referenceText())
            assertEquals("$label: its answer", Opcode.MOVE_RESULT, code[check + 1].opcode)
            assertEquals("$label: the call", Opcode.INVOKE_STATIC_RANGE, code[call].opcode)
            assertEquals("$label: what it's handed", answer, (code[call] as RegisterRangeInstruction).startRegister)
            assertEquals("$label: one register", 1, (code[call] as RegisterRangeInstruction).registerCount)
            assertEquals("$label: the answer", Opcode.MOVE_RESULT, code[call + 1].opcode)
            assertEquals("$label: the answer's register", answer, (code[call + 1] as OneRegisterInstruction).registerA)
            assertEquals("$label: the way past the strip", if (flagged) Opcode.IF_EQZ else Opcode.IF_NEZ, code[call + 2].opcode)
            assertEquals("$label: what it tests", answer, (code[call + 2] as OneRegisterInstruction).registerA)
            // 458's composable checks the list with an invoke-interface/range from a high register, then
            // moves it to a low one for the strip's call (0Dj9.A00 on 386421780: v39, then v1). 459's
            // hands the flag on instead, its "no strip" value set right after the branch.
            val handed = if (flagged) {
                val flag = (code[call - 1] as OneRegisterInstruction).registerA
                assertEquals("$label: the flag says draw", 1, (code[call - 1] as NarrowLiteralInstruction).narrowLiteral)
                assertEquals("$label: no strip without emoji", listOf(flag, 0),
                    listOf((code[call + 3] as OneRegisterInstruction).registerA, (code[call + 3] as NarrowLiteralInstruction).narrowLiteral))
                assertEquals("$label: the if-eqz lands past the no-strip value", call + 4, code.indexOfTarget(call + 2))
                flag
            } else {
                code[check].handed().first()
            }
            val values = mutableSetOf(handed)
            var strip: Int? = null
            for (at in call + 3 until minOf(code.size, call + 32)) {
                val step = code[at]
                if ((step.opcode == Opcode.INVOKE_STATIC || step.opcode == Opcode.INVOKE_STATIC_RANGE) && step.handed().any { it in values }) {
                    strip = at
                    break
                }
                if (step.opcode in MOVES) {
                    val move = step as TwoRegisterInstruction
                    if (move.registerB in values) values += move.registerA else values -= move.registerA
                }
            }
            assertTrue("$label: what it checks goes to the strip's call", strip != null)
            val targets = composed.jumpTargets()
            assertFalse("$label: a jump lands in or skips the call", call in targets || call + 1 in targets || call + 2 in targets)
        }
    }

    private fun Instruction.handed(): List<Int> = when (this) {
        is FiveRegisterInstruction ->
            listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        else -> emptyList()
    }

    private fun FieldReference.text() = "$definingClass->$name:$type"

    private fun Instruction.field(): String? = ((this as? ReferenceInstruction)?.reference as? FieldReference)?.text()

    private fun declares(bundle: File, label: String) {
        assertEquals("$label: ids the build doesn't declare", emptyList<String>(),
            ViewIdFixture.missing(ViewIdFixture.resourceTable(bundle), views))
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)))
        hideCommentEmojiRowPatch.execute(context)
        val status = context.method(SETTINGS_STATUS, COMMENT_EMOJI_ROW_STATUS).code()
        assertEquals("$label: status", 1, (status.first() as NarrowLiteralInstruction).narrowLiteral)
    }

    private fun BytecodePatchContext.method(type: String, name: String): Method = classDefBy(type).methods.first { it.name == name }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun MutableMethod.jumpTargets(): Set<Int> =
        implementation!!.instructions.filterIsInstance<BuilderOffsetInstruction>().map { it.target.location.index }.toSet()

    /** Where the patched branch at [at] lands, read off the builder's label. */
    private fun List<Instruction>.indexOfTarget(at: Int): Int = (this[at] as BuilderOffsetInstruction).target.location.index

    private val MOVES = setOf(
        Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16,
        Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16,
    )

    private fun Instruction.referenceText(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.toString()

    private fun Instruction.string(): String? = ((this as? ReferenceInstruction)?.reference as? StringReference)?.string
}
