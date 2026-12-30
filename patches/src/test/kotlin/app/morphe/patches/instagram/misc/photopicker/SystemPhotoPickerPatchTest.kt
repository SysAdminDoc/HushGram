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
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Use the system photo picker: on each declared build the post gallery's flag and menu call, the
 * entry factory, the menu's icon, the launcher and the result handler's type read are all found and
 * hooked where the patch says, and so are the post tab's album sheet (the gallery's handover, the
 * config writer, the view model's argument read, the section builder and the controller's pick).
 * Every branch the hooks add lands on Instagram's own instruction.
 */
class SystemPhotoPickerPatchTest {
    @Test
    fun eachDeclaredBuildGetsEveryHook() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        for (bundle in bundles) {
            val name = bundle.parentFile.name + "/" + bundle.name
            val anchors = setOf(PHOTOS_COMPONENT, DRAFTS_TAB_VIEW, STAGED_PROXY, GOOGLE_PHOTOS_ARGUMENT)
            val loading = FixtureDex.classesLoadingAny(bundle, anchors) { sliceKeeps(it) }
            // The capture screens' album name taps open the sheet with nothing the slice is cut by,
            // so every class calling the sheet the post gallery opens goes in too.
            PatchContexts.of(FixtureDex.withStringPools(bundle, loading) + ExtensionDex.classDef(SYSTEM_PHOTO_PICKER))
            val sheetCall = try {
                findPickerSites().let { it.opener.implementation!!.instructions.toList()[it.sheetCallAt].referenceText()!! }
            } catch (e: PatchException) {
                throw AssertionError("$name: ${e.message}", e)
            }
            val sliced = loading.mapTo(HashSet()) { it.type }
            val openers = FixtureDex.methodsWhere(bundle, { dex -> dex.methodSection.any { it.toString() == sheetCall } }) { method ->
                method.definingClass !in sliced && method.implementation?.instructions?.any { it.referenceText() == sheetCall } == true
            }.mapTo(HashSet()) { it.definingClass }
            val context = PatchContexts.of(
                FixtureDex.withStringPools(bundle, loading + FixtureDex.classes(bundle, openers).values) +
                    ExtensionDex.classDef(SYSTEM_PHOTO_PICKER),
            )
            val (sites, sheet) = try {
                findPickerSites().let { it to findSheetSites(it) }
            } catch (e: PatchException) {
                throw AssertionError("$name: ${e.message}", e)
            }
            val camera = try { findCameraSheetSites(sites) } catch (e: PatchException) { throw AssertionError("$name: ${e.message}", e) }
            val postTab = try { findPostTabSheetSites(sites, camera) } catch (e: PatchException) { throw AssertionError("$name: ${e.message}", e) }
            val stock = context.code(sites.opener)
            val stockPick = context.code(sheet.pick)
            val stockCamera = context.code(camera.method)
            val stockTaps = postTab.methods.map { context.code(it) }
            val stockResults = postTab.results.map { context.code(it) }
            hookPickerSites(sites)
            hookSheetSites(sheet)
            hookCameraSheetSites(camera)
            hookPostTabSheetSites(postTab)

            // Pass 7: the album name on the camera's POST tab opens the sheet from the tab's own tap
            // handler, the same handler as the older capture screen's. First thing in each, the
            // handler goes to the extension with the patch's request code, before the sheet is built.
            assertEquals("$name: the camera's POST tab and the older capture screen", 2, postTab.methods.size)
            assertTrue("$name: the older capture screen's is MediaCaptureFragment's",
                postTab.methods.any { it.definingClass.endsWith("/MediaCaptureFragment;") })
            assertEquals("$name: armed with the patch's request code", POST_TAB_REQUEST, postTab.request)
            for ((method, stockTap) in postTab.methods.zip(stockTaps)) {
                val tap = context.code(method)
                val where = "$name: ${method.definingClass}"
                assertEquals("$where: the request code first", POST_TAB_REQUEST, (tap[0] as NarrowLiteralInstruction).narrowLiteral)
                assertEquals("$where: into a local", 0, (tap[0] as OneRegisterInstruction).registerA)
                assertEquals("$where: then the handover", POST_TAB_SHEET, tap[1].referenceText())
                assertEquals("$where: handed the tap handler and the code",
                    listOf(method.implementation!!.registerCount - 1 - method.parameterTypes.size, 0), tap[1].registers())
                assertEquals("$where: then the tap goes on as it was", stockTap[0].opcode, tap[2].opcode)
                assertEquals("$where: with what it held", stockTap[0].referenceText(), tap[2].referenceText())
                assertEquals("$where: two instructions added", stockTap.count { it.opcode != Opcode.NOP } + 2,
                    tap.count { it.opcode != Opcode.NOP })
                assertEquals("$where: once", 1, tap.count { it.referenceText() == POST_TAB_SHEET })
                assertTrue("$where: and it still opens the sheet", tap.drop(2).any { it.referenceText() == sheetCall })
            }

            // Pass 8: the pick comes back to the tab itself under that code. First thing in each
            // tab's result handler, the tab and the whole result go to the extension.
            assertEquals("$name: a result handler per tab", postTab.methods.map { it.definingClass }, postTab.results.map { it.definingClass })
            for ((handler, stockResult) in postTab.results.zip(stockResults)) {
                val result = context.code(handler)
                val where = "$name: ${handler.definingClass} result"
                assertEquals("$where: the handover first", POST_TAB_RESULT, result[0].referenceText())
                val first = handler.implementation!!.registerCount - 4
                assertEquals("$where: handed the tab and the result", (first until first + 4).toList(), result[0].registers())
                assertEquals("$where: then the handler goes on as it was", stockResult[0].opcode, result[1].opcode)
                assertEquals("$where: with what it held", stockResult[0].referenceText(), result[1].referenceText())
                assertEquals("$where: one instruction added", stockResult.count { it.opcode != Opcode.NOP } + 1,
                    result.count { it.opcode != Opcode.NOP })
                assertEquals("$where: once", 1, result.count { it.referenceText() == POST_TAB_RESULT })
            }

            // The camera's gallery tray opens the same sheet from a case of a lambda: its gallery goes
            // to the extension right before that call, and the filled stub arms the sheet with the
            // fragment and request code the camera's own outside gallery launch uses.
            val cameraCode = context.code(camera.method)
            val handed = cameraCode.indexOfFirst { it.referenceText() == CAMERA_SHEET }
            assertEquals("$name: the camera's gallery goes over right before its sheet call", camera.sheetCallAt, handed)
            assertEquals("$name: handed the gallery", listOf(camera.galleryRegister), cameraCode[handed].registers())
            assertEquals("$name: then the sheet opens as before", stockCamera[camera.sheetCallAt].referenceText(), cameraCode[handed + 1].referenceText())
            assertEquals("$name: once", 1, cameraCode.count { it.referenceText() == CAMERA_SHEET })
            assertEquals("$name: one instruction added to the camera's lambda",
                stockCamera.count { it.opcode != Opcode.NOP } + 1, cameraCode.count { it.opcode != Opcode.NOP })
            assertEquals("$name: the sheet's controller is read off the camera's gallery", camera.gallery,
                cameraCode.take(handed).last { (it as? TwoRegisterInstruction)?.registerB == camera.galleryRegister && it.opcode == Opcode.IGET_OBJECT }
                    .referenceText()!!.substringBefore("->"))
            assertEquals("$name: Instagram's outside gallery request code", 0x1339, camera.request)
            val stub = context.mutableClassDefBy(SYSTEM_PHOTO_PICKER).methods.single { it.name == "cameraSheet" }
                .implementation!!.instructions.toList()
            assertEquals("$name: the stub checks it's the camera's gallery", camera.gallery, stub[0].referenceText())
            assertEquals("$name: reads its fragment", camera.fragmentField.toString(), stub[3].referenceText())
            assertEquals("$name: with the request code", 0x1339, (stub[4] as NarrowLiteralInstruction).narrowLiteral)
            assertEquals("$name: and arms the sheet", ARM_CAMERA_SHEET, stub[5].referenceText())
            assertEquals("$name: anything else returns", stub.size - 1, stub.target(1))

            val factory = context.code(sites.factory)
            assertEquals("$name: the factory asks first", GET_PICKER_INTENT, factory[0].referenceText())
            assertEquals("$name: no picker goes on to Instagram's own entry", 13, factory.target(2))
            assertEquals("$name: the built entry is returned", Opcode.RETURN_OBJECT, factory[12].opcode)
            assertEquals("$name: label and icon come from the extension", listOf(PICKER_ICON, PICKER_LABEL),
                factory.subList(0, 13).mapNotNull { it.referenceText() }.filter { it == PICKER_ICON || it == PICKER_LABEL })

            val opener = context.code(sites.opener)
            val flag = opener.indexOfFirst { it.referenceText() == SHOW_ENTRY }
            assertEquals("$name: the flag hook sits where the patch found it, past the arm", sites.flagAt + 3, flag)
            assertEquals("$name: it is handed the flag", listOf(sites.flagRegister), opener[flag].registers())
            assertEquals("$name: its answer is the flag", sites.flagRegister, (opener[flag + 1] as OneRegisterInstruction).registerA)
            assertEquals("$name: the gallery branches on it as before", Opcode.IF_NEZ, opener[flag + 2].opcode)
            assertEquals("$name: on a stock MobileConfig read", Opcode.MOVE_RESULT, opener[flag - 1].opcode)
            val menuCall = opener.indexOfFirst { it.referenceText() == POST_MENU }
            assertEquals("$name: the action goes over right before the menu call", sites.menuCallAt + 5, menuCall)
            assertEquals("$name: the action's register", listOf(sites.actionRegister), opener[menuCall].registers())
            assertTrue("$name: then the menu opens", opener[menuCall + 1].referenceText()!!.startsWith(sites.menu.definingClass + "->"))
            assertEquals("$name: six instructions added to the gallery", stock.size + 6, opener.size)

            // The post tab's album sheet is built inside the call that opens it, its view model
            // reading the config before the call returns, so the gallery hands over its fragment and
            // request code first thing, before anything else in the opener runs.
            val handover = opener.indexOfFirst { it.referenceText() == ARM_SHEET }
            assertEquals("$name: the arm is the opener's first call", 2, handover)
            assertEquals("$name: the fragment is read off the gallery", Opcode.IGET_OBJECT, opener[0].opcode)
            assertEquals("$name: into a local", 0, (opener[0] as TwoRegisterInstruction).registerA)
            assertEquals("$name: off the gallery parameter", sites.galleryRegister, (opener[0] as TwoRegisterInstruction).registerB)
            assertEquals("$name: the opener's second parameter", sites.opener.implementation!!.registerCount - 1, sites.galleryRegister)
            assertEquals("$name: the field the menu action starts from", sites.fragmentField.toString(), opener[0].referenceText())
            assertEquals("$name: Instagram's outside gallery request code", 0x1339, (opener[1] as NarrowLiteralInstruction).narrowLiteral)
            assertEquals("$name: handed both", listOf(0, 1), opener[handover].registers())
            assertEquals("$name: then the opener goes on as it was", stock[0].opcode, opener[3].opcode)
            assertTrue("$name: and still opens the album sheet and returns",
                opener[sites.sheetCallAt + 6].referenceText()!!.startsWith(sites.menu.definingClass + "->") &&
                    opener[sites.sheetCallAt + 7].opcode == Opcode.RETURN_VOID)

            val config = context.code(sheet.config)
            assertEquals("$name: the config writer notes its arguments first", SHEET_CONFIG, config[0].referenceText())
            assertEquals("$name: its Bundle", listOf(sheet.config.implementation!!.registerCount - 1), config[0].registers())

            val reader = context.code(sheet.reader)
            val entry = reader.indexOfFirst { it.referenceText() == SHEET_ENTRY }
            assertTrue("$name: right after the argument is read", reader[entry - 2].referenceText()!!.startsWith("Landroid/os/BaseBundle;->getBoolean("))
            assertEquals("$name: handed the arguments, the argument and the view model",
                listOf(sheet.bundleRegister, sheet.readRegister, sheet.readerModel), reader[entry].registers())
            assertEquals("$name: and answers the argument", sheet.readRegister, (reader[entry + 1] as OneRegisterInstruction).registerA)

            val builder = context.code(sheet.builder)
            for ((hook, before) in listOf(SHEET_EMPTY to Opcode.MOVE_RESULT, SHEET_HAS_ENTRY to Opcode.IGET_BOOLEAN,
                    SHEET_LABEL to Opcode.MOVE_RESULT_OBJECT, SHEET_ICON to Opcode.MOVE_RESULT_OBJECT)) {
                val at = builder.indexOfFirst { it.referenceText() == hook }
                assertEquals("$name: $hook once", 1, builder.count { it.referenceText() == hook })
                assertEquals("$name: $hook comes right after the value it's handed", before, builder[at - 1].opcode)
                assertEquals("$name: $hook is handed the view model", sheet.builderModel, builder[at].registers().last())
            }
            val empty = builder.indexOfFirst { it.referenceText() == SHEET_EMPTY }
            assertTrue("$name: the sections are what's tested", builder[empty - 2].referenceText()!!.endsWith("->isEmpty()Z"))
            assertEquals("$name: the early return still branches on the answer", Opcode.IF_EQZ, builder[empty + 2].opcode)
            val installed = builder.indexOfFirst { it.referenceText() == SHEET_HAS_ENTRY }
            assertEquals("$name: the Google Photos check still skips the row where the flag does",
                builder.target(installed - 2), builder.target(installed + 2))
            val rowIcon = builder.indexOfFirst { it.referenceText() == SHEET_ICON }
            assertTrue("$name: past the row", builder.target(installed + 2) > rowIcon)

            val pick = context.code(sheet.pick)
            assertEquals("$name: the pick reads the item first", sheet.itemField.toString(), pick[0].referenceText())
            assertEquals("$name: asks its id", sheet.getId.toString(), pick[1].referenceText())
            assertEquals("$name: against Instagram's Google Photos row", -11, (pick[3] as NarrowLiteralInstruction).narrowLiteral)
            assertEquals("$name: through the extension", SHEET_PICK, pick[4].referenceText())
            assertEquals("$name: the picker's row closes the sheet", sheet.dismissAt + 7, pick.target(6))
            assertEquals("$name: from Instagram's own close", stockPick[sheet.dismissAt].referenceText(), pick[sheet.dismissAt + 7].referenceText())
            assertEquals("$name: seven instructions added to the pick", stockPick.size + 7, pick.size)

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
                    menu to ENTRY_ICON, launcher to LAUNCH, result to RESULT_TYPE, opener to ARM_SHEET, config to SHEET_CONFIG,
                    reader to SHEET_ENTRY, pick to SHEET_PICK)) {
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
        for (hook in listOf(SHOW_ENTRY, POST_MENU, GET_PICKER_INTENT, PICKER_ICON, PICKER_LABEL, ENTRY_ICON, LAUNCH, RESULT_TYPE,
                ARM_SHEET, SHEET_CONFIG, SHEET_ENTRY, SHEET_EMPTY, SHEET_HAS_ENTRY, SHEET_LABEL, SHEET_ICON, SHEET_PICK,
                CAMERA_SHEET, ARM_CAMERA_SHEET, POST_TAB_SHEET, POST_TAB_RESULT)) {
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
