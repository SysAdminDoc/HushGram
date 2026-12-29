/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.photopicker

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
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
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Use the system photo picker: on each declared build the post gallery's flag and menu call, the
 * entry factory, the menu's icon, the launcher and the result handler's type read are all found and
 * hooked where the patch says, and every branch the hooks add lands on Instagram's own instruction.
 */
class SystemPhotoPickerPatchTest {
    @Test
    fun eachDeclaredBuildGetsEveryHook() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        for (bundle in bundles) {
            val name = bundle.parentFile.name + "/" + bundle.name
            val loading = FixtureDex.classesLoadingAny(bundle, setOf(PHOTOS_COMPONENT, DRAFTS_TAB_VIEW, STAGED_PROXY)) { sliceKeeps(it) }
            val context = PatchContexts.of(FixtureDex.withStringPools(bundle, loading))
            val sites = try { findPickerSites() } catch (e: PatchException) { throw AssertionError("$name: ${e.message}", e) }
            val stock = context.code(sites.opener)
            hookPickerSites(sites)

            val factory = context.code(sites.factory)
            assertEquals("$name: the factory asks first", GET_PICKER_INTENT, factory[0].referenceText())
            assertEquals("$name: no picker goes on to Instagram's own entry", 13, factory.target(2))
            assertEquals("$name: the built entry is returned", Opcode.RETURN_OBJECT, factory[12].opcode)
            assertEquals("$name: label and icon come from the extension", listOf(PICKER_ICON, PICKER_LABEL),
                factory.subList(0, 13).mapNotNull { it.referenceText() }.filter { it == PICKER_ICON || it == PICKER_LABEL })

            val opener = context.code(sites.opener)
            val flag = opener.indexOfFirst { it.referenceText() == SHOW_ENTRY }
            assertEquals("$name: the flag hook sits where the patch found it", sites.flagAt, flag)
            assertEquals("$name: it is handed the flag", listOf(sites.flagRegister), opener[flag].registers())
            assertEquals("$name: its answer is the flag", sites.flagRegister, (opener[flag + 1] as OneRegisterInstruction).registerA)
            assertEquals("$name: the gallery branches on it as before", Opcode.IF_NEZ, opener[flag + 2].opcode)
            assertEquals("$name: on a stock MobileConfig read", Opcode.MOVE_RESULT, opener[flag - 1].opcode)
            val menuCall = opener.indexOfFirst { it.referenceText() == POST_MENU }
            assertEquals("$name: the action goes over right before the menu call", sites.menuCallAt + 2, menuCall)
            assertEquals("$name: the action's register", listOf(sites.actionRegister), opener[menuCall].registers())
            assertTrue("$name: then the menu opens", opener[menuCall + 1].referenceText()!!.startsWith(sites.menu.definingClass + "->"))
            assertEquals("$name: three instructions added to the gallery", stock.size + 3, opener.size)

            val menu = context.code(sites.menu)
            val icon = menu.indexOfFirst { it.referenceText() == ENTRY_ICON }
            assertEquals("$name: the icon hook comes right after the icon loads", Opcode.MOVE_RESULT_OBJECT, menu[icon - 1].opcode)
            assertTrue("$name: Context.getDrawable", menu[icon - 2].referenceText()!!.startsWith("Landroid/content/Context;->getDrawable("))
            assertEquals("$name: handed the icon", listOf(sites.iconRegister), menu[icon].registers())
            assertEquals("$name: and answers it", sites.iconRegister, (menu[icon + 1] as OneRegisterInstruction).registerA)

            val launcher = context.code(sites.launcher)
            assertEquals("$name: the launcher asks first", LAUNCH, launcher[0].referenceText())
            val parameters = sites.launcher.implementation!!.registerCount - 3
            assertEquals("$name: with its intent, fragment and request code", listOf(parameters, parameters + 1, parameters + 2), launcher[0].registers())
            assertEquals("$name: anything else goes on to Instagram's launcher", 4, launcher.target(2))
            assertEquals("$name: the picker's start is answered", Opcode.RETURN, launcher[3].opcode)

            val result = context.code(sites.result)
            val type = result.indexOfFirst { it.referenceText() == RESULT_TYPE }
            assertEquals("$name: the type hook comes right after the type read", "Landroid/content/Intent;->getType()Ljava/lang/String;",
                result[type - 2].referenceText())
            assertEquals("$name: handed the result and its type", listOf(sites.intentRegister, sites.typeRegister), result[type].registers())
            assertEquals("$name: and answers the type", sites.typeRegister, (result[type + 1] as OneRegisterInstruction).registerA)

            for ((method, hook) in listOf(factory to GET_PICKER_INTENT, opener to SHOW_ENTRY, opener to POST_MENU,
                    menu to ENTRY_ICON, launcher to LAUNCH, result to RESULT_TYPE)) {
                assertEquals("$name: $hook once", 1, method.count { it.referenceText() == hook })
            }
        }
        assertEquals("every build is read", Fixtures.BUILDS, bundles.size)
    }

    /** The hooks the patch writes are in the SystemPhotoPicker the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(SYSTEM_PHOTO_PICKER).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(SHOW_ENTRY, POST_MENU, GET_PICKER_INTENT, PICKER_ICON, PICKER_LABEL, ENTRY_ICON, LAUNCH, RESULT_TYPE)) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    /**
     * Besides the classes loading the anchors: Fragment, every launcher's class, and every class
     * calling a launcher or a static (PackageManager) factory, which takes in the album menu and the
     * menu action's lambda.
     */
    private fun sliceKeeps(classDef: ClassDef): Boolean =
        classDef.type == FRAGMENT || classDef.methods.any { method ->
            method.isLauncherShaped() || method.implementation?.instructions?.any { instruction ->
                val called = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                instruction.opcode == Opcode.INVOKE_STATIC && called != null && (called.isLauncherShaped() || called.isFactoryShaped())
            } == true
        }

    private fun MethodReference.isLauncherShaped() = returnType == "Z" && parameterTypes.map(Any::toString) == listOf(INTENT, FRAGMENT, "I")

    private fun MethodReference.isFactoryShaped() = returnType.startsWith("L") && parameterTypes.map(Any::toString) == listOf(PACKAGE_MANAGER)

    private fun BytecodePatchContext.code(method: Method): List<Instruction> =
        mutableClassDefBy(method.definingClass).methods.single {
            it.name == method.name && it.returnType == method.returnType &&
                it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
        }.implementation?.instructions?.toList() ?: emptyList()

    private fun List<Instruction>.target(branch: Int): Int = (this[branch] as BuilderOffsetInstruction).target.location.index

    private fun Instruction.registers(): List<Int> = when (this) {
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        else -> emptyList()
    }

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()
}
