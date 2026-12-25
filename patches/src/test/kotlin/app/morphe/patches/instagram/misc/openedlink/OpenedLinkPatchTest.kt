/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.openedlink

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The filters leave in what a link opened: in every declared build the URL launcher hands itself to
 * the extension first thing in onCreate, and the clips_home link's handler hands its open_in_tab
 * answer and its link to the extension right after the read, each in the one method the contract
 * rules pick.
 */
class OpenedLinkPatchTest {
    private fun bundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        return versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
    }

    /** The launcher, the classes loading its labels or [OPEN_IN_TAB], and on a build that pools one, the pool. */
    private fun context(bundle: File): BytecodePatchContext =
        PatchContexts.of(FixtureDex.classesLoadingAny(bundle, setOf(OPEN_IN_TAB, START, END)) { it.type == URL_LAUNCHER }.distinctBy { it.type })

    @Test
    fun theHooksAreInTheExtension() {
        val hooks = ExtensionDex.classDef(OPENED_LINK).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(LINK_LAUNCHED, LINK_IN_TAB)) {
            assertTrue("$hook is not in the extension: $hooks", hook.substringAfter("->") in hooks)
        }
    }

    @Test
    fun eachBuildHandsTheLauncherToTheExtensionFirst() {
        var checked = 0
        for (bundle in bundles()) {
            val context = context(bundle)
            val create = context.findLinkLauncher()
            assertEquals("${bundle.name}: the start-call rule picks the launcher's onCreate alone", listOf(create.key()), context.labelHolders())
            context.hookLinkLauncher(create)

            val method = context.mutableClassDefBy(URL_LAUNCHER).methods.single { it.key() == create.key() }
            val code = method.code()
            val first = code[0] as RegisterRangeInstruction
            assertEquals("${bundle.name}: the hook comes first", LINK_LAUNCHED, code[0].reference())
            assertEquals("${bundle.name}: it reads this alone", listOf(method.implementation!!.registerCount - 2, 1), listOf(first.startRegister, first.registerCount))
            assertEquals("${bundle.name}: once", 1, code.count { it.reference() == LINK_LAUNCHED })
            checked++
        }
        assertEquals("every build of ${Fixtures.VERSION}", Fixtures.BUILDS, checked)
    }

    @Test
    fun eachBuildHandsTheOpenInTabAnswerToTheExtension() {
        var checked = 0
        for (bundle in bundles()) {
            val context = context(bundle)
            val read = context.findLinkTabRead()
            assertEquals("${bundle.name}: the once-call rule picks the handler alone", listOf(read.method.key()), context.handlers())
            val stock = read.method.code()
            assertEquals("${bundle.name}: the answer is kept right before the hook", Opcode.MOVE_RESULT, stock[read.hookAt - 1].opcode)
            context.hookLinkTabRead(read)

            val code = context.mutableClassDefBy(read.method.definingClass).methods.single { it.key() == read.method.key() }.code()
            val call = code[read.hookAt] as FiveRegisterInstruction
            assertEquals("${bundle.name}: the hook follows the read", LINK_IN_TAB, code[read.hookAt].reference())
            assertEquals("${bundle.name}: it is handed the answer and the link", listOf(read.answer, read.link), listOf(call.registerC, call.registerD))
            assertEquals(
                "${bundle.name}: the link is what the read asked",
                read.link,
                (code[read.hookAt - 2] as FiveRegisterInstruction).registerC,
            )
            assertEquals("${bundle.name}: its answer replaces the read's", Opcode.MOVE_RESULT, code[read.hookAt + 1].opcode)
            assertEquals("${bundle.name}: in the same register", read.answer, (code[read.hookAt + 1] as OneRegisterInstruction).registerA)
            val branch = code[read.hookAt + 2]
            assertTrue(
                "${bundle.name}: Instagram branches on the answer next, ${branch.opcode}",
                (branch.opcode == Opcode.IF_EQZ || branch.opcode == Opcode.IF_NEZ) && (branch as OneRegisterInstruction).registerA == read.answer,
            )
            assertEquals("${bundle.name}: once", 1, code.count { it.reference() == LINK_IN_TAB })
            checked++
        }
        assertEquals("every build of ${Fixtures.VERSION}", Fixtures.BUILDS, checked)
    }

    /** The instance (Bundle)V methods loading both of the launcher's labels, as the start-call rule picks them. */
    private fun BytecodePatchContext.labelHolders(): List<String> =
        (classesLoadingString(START) + classesLoadingString(END)).distinctBy { it.type }.flatMap { it.methods }.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                method.parameterTypes.map(Any::toString) == listOf("Landroid/os/Bundle;") && loadsString(method, START) && loadsString(method, END)
        }.map { it.key() }

    /** The instance (Uri, UserSession, object, object)V methods loading [OPEN_IN_TAB], as the once-call rule picks them. */
    private fun BytecodePatchContext.handlers(): List<String> =
        classesLoadingString(OPEN_IN_TAB).flatMap { it.methods }.filter { method ->
            val parameters = method.parameterTypes.map(Any::toString)
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && parameters.size == 4 &&
                parameters.take(2) == listOf("Landroid/net/Uri;", "Lcom/instagram/common/session/UserSession;") &&
                parameters.drop(2).all { it.startsWith("LX/") } && loadsString(method, OPEN_IN_TAB)
        }.map { it.key() }

    private fun Method.key() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

    private fun Method.code(): List<Instruction> = implementation!!.instructions.toList()

    private fun Instruction.reference(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private companion object {
        const val START = "URL_LAUNCHER_ACTIVITY_ONCREATE_START"
        const val END = "URL_LAUNCHER_ACTIVITY_ONCREATE_END"
    }
}
