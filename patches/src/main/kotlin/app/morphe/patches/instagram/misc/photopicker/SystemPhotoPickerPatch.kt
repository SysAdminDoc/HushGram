/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 *
 * The approach follows Dreaming-Codes/morphe-patches pull request 6 (GPL-3.0), which pointed
 * Instagram's hidden Google Photos entry at Android's photo picker on 447. Nothing was copied:
 * https://github.com/Dreaming-Codes/morphe-patches/pull/6
 */
package app.morphe.patches.instagram.misc.photopicker

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Use the system photo picker"

internal const val SYSTEM_PHOTO_PICKER = "$EXTENSION_PACKAGE/misc/SystemPhotoPicker;"
internal const val SHOW_ENTRY = "$SYSTEM_PHOTO_PICKER->showEntry(I)Z"
internal const val POST_MENU = "$SYSTEM_PHOTO_PICKER->postMenu(Ljava/lang/Object;)V"
internal const val GET_PICKER_INTENT = "$SYSTEM_PHOTO_PICKER->getPickerIntent()Landroid/content/Intent;"
internal const val PICKER_ICON = "$SYSTEM_PHOTO_PICKER->pickerIcon()Landroid/graphics/drawable/Drawable;"
internal const val PICKER_LABEL = "$SYSTEM_PHOTO_PICKER->pickerLabel()Ljava/lang/String;"
internal const val ENTRY_ICON =
    "$SYSTEM_PHOTO_PICKER->entryIcon(Landroid/graphics/drawable/Drawable;)Landroid/graphics/drawable/Drawable;"
internal const val LAUNCH = "$SYSTEM_PHOTO_PICKER->launch(Landroid/content/Intent;Ljava/lang/Object;I)Z"
internal const val RESULT_TYPE = "$SYSTEM_PHOTO_PICKER->resultType(Landroid/content/Intent;Ljava/lang/String;)Ljava/lang/String;"
internal const val ARM_SHEET = "$SYSTEM_PHOTO_PICKER->armSheet(Ljava/lang/Object;I)V"
internal const val SHEET_CONFIG = "$SYSTEM_PHOTO_PICKER->sheetConfig(Landroid/os/Bundle;)V"
internal const val SHEET_ENTRY = "$SYSTEM_PHOTO_PICKER->sheetEntry(Landroid/os/Bundle;ILjava/lang/Object;)Z"
internal const val SHEET_EMPTY = "$SYSTEM_PHOTO_PICKER->sheetEmpty(ILjava/lang/Object;)Z"
internal const val SHEET_HAS_ENTRY = "$SYSTEM_PHOTO_PICKER->sheetHasEntry(ILjava/lang/Object;)Z"
internal const val SHEET_LABEL = "$SYSTEM_PHOTO_PICKER->sheetLabel(Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/String;"
internal const val SHEET_ICON = "$SYSTEM_PHOTO_PICKER->sheetIcon(Ljava/lang/Integer;Ljava/lang/Object;)Ljava/lang/Integer;"
internal const val SHEET_PICK = "$SYSTEM_PHOTO_PICKER->sheetPick(II)Z"
internal const val CAMERA_SHEET = "$SYSTEM_PHOTO_PICKER->cameraSheet(Ljava/lang/Object;)V"
internal const val ARM_CAMERA_SHEET = "$SYSTEM_PHOTO_PICKER->armCameraSheet(Ljava/lang/Object;I)V"
internal const val POST_TAB_SHEET = "$SYSTEM_PHOTO_PICKER->postTabSheet(Ljava/lang/Object;I)V"
internal const val POST_TAB_RESULT = "$SYSTEM_PHOTO_PICKER->postTabResult(Ljava/lang/Object;IILandroid/content/Intent;)V"

/**
 * The request code the camera's POST tab starts the picker with, so the pick comes back to the tab
 * itself. Instagram's handlers on the tab and its base fragment take only codes of their own
 * (9, 0x2573 and 0x2712 on 386614099), so this one passes through them untouched.
 */
internal const val POST_TAB_REQUEST = 0x4847
internal const val SYSTEM_PHOTO_PICKER_STATUS = "systemPhotoPicker"

/** The package Instagram's outside gallery entry looks for, loaded by the factory that builds the entry. */
internal const val PHOTOS_COMPONENT = "com.google.android.apps.photos"

/** What the new post gallery throws under when its drafts tab is missing, loaded by the method opening its album menu. */
internal const val DRAFTS_TAB_VIEW = "draftsTabView"

/** What the new post gallery's fragment throws under when its staging proxy is missing, loaded by its result handler. */
internal const val STAGED_PROXY = "stagedProxy"

/** The album sheet's argument for its Google Photos row, put by its config writer and read by its view model. */
internal const val GOOGLE_PHOTOS_ARGUMENT = "args_can_show_google_photos_entry_point"

internal const val FRAGMENT = "Landroidx/fragment/app/Fragment;"
internal const val PACKAGE_MANAGER = "Landroid/content/pm/PackageManager;"
internal const val INTENT = "Landroid/content/Intent;"

private const val VIEW = "Landroid/view/View;"
private const val FUNCTION1 = "Lkotlin/jvm/functions/Function1;"
private const val DRAWABLE = "Landroid/graphics/drawable/Drawable;"
private const val CONTEXT = "Landroid/content/Context;"
private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"
private const val BUNDLE = "Landroid/os/Bundle;"
private const val BASE_BUNDLE = "Landroid/os/BaseBundle;"
private const val INTEGER = "Ljava/lang/Integer;"

/** How far past the factory call the album menu loads the entry's icon. 5 on 460. */
private const val ICON_REACH = 12

/** How far a case of the menu action's switch runs before its call to the launcher. 6 on 460. */
private const val CASE_REACH = 40

/**
 * Use the system photo picker. Instagram's new post gallery has an album menu (tap the album name at
 * the top) that can list an outside gallery: a factory builds the entry, a small object holding the
 * intent it fires, its icon and its label, when Google Photos is on the phone, and the menu lists it
 * only when the gallery hands it an action, which a server flag decides. Picking the entry runs that
 * action, which starts the intent through Instagram's checked launcher with request code 0x1339, and
 * the gallery fragment's result handler imports what comes back as a picked item.
 *
 * Six hooks, all found and checked before any is written. The gallery's read of the server flag goes
 * through the extension, which says yes while the picker is on; right before the menu call the action
 * is handed over, which arms the factory on this thread; the factory, first thing, builds the entry
 * from the picker's intent when armed; the menu's own icon for the entry is swapped for the picker's;
 * the launcher starts the picker's intent (it carries the extension's marker) straight from the
 * fragment; and the result handler's read of the item's MIME type, which the picker leaves out, is
 * filled in. Stories, chats and the older album picker keep Google Photos as Instagram has it.
 *
 * That menu only opens for the story and reels tabs. On the post tab the album name opens Instagram's
 * album sheet ("Select album") instead, whatever the photo permission, and the sheet has its own
 * Google Photos row its config can switch on. Eight more hooks put the picker there: first thing on
 * the album name's tap, the post gallery hands over its fragment and the request code the menu's
 * action starts with (the sheet is built inside that tap, so later would be too late), the sheet's
 * config writer claims that handover for the arguments it fills in, the sheet's view model asks
 * whether its arguments are the post gallery's before reading the Google
 * Photos argument, its section builder keeps going for such a sheet when it has no albums and lists
 * the row with the picker's label and icon, and the controller's album pick, handed that row, starts
 * the picker from the gallery's fragment under that request code (so the same result handler imports
 * the pick) and closes the sheet without switching albums.
 *
 * The camera (+ on Home) has a gallery tray of its own, which opens the same sheet from a case of a
 * lambda. Right before that sheet call the camera's gallery is handed to a stub the patch fills in,
 * which arms the sheet with the fragment and request code the camera's own outside gallery launch
 * starts from (its result handler imports such a pick too), so the sheet lists the picker there as well.
 *
 * The camera's POST tab under the shutter is another fragment, a child of the camera's, and a tap on
 * its album name opens the sheet from that fragment's own tap handler (the same handler as in the old
 * MediaCaptureActivity). Its own import of an outside pick needs a file it made first and an activity
 * the camera isn't, and the camera's handler takes a pick into the story gallery, which the POST tab
 * never shows. So first thing in that tap handler the tab is handed to the extension with a request
 * code of the patch's own, and the sheet is armed with the tab itself under it. First thing in the
 * tab's result handler the result goes to the extension too, which hands a pick under that code to
 * Instagram's post flow. Without a parent fragment, the sheet keeps Instagram's rows.
 */
@Suppress("unused")
val systemPhotoPickerPatch = patch(
    name = "Use the system photo picker",
    description = "Adds Photo picker to the album menu at the top of the new post gallery. It opens Android's own " +
        "photo picker, so Instagram gets only the photo or video you choose. Needs Android 13 or newer. Starts off. " +
        "Turn it on in HushGram settings > Ads and privacy.",
) {
    category("Interface")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(SYSTEM_PHOTO_PICKER_STATUS)
        val sites = findPickerSites()
        val sheet = findSheetSites(sites)
        val camera = findCameraSheetSites(sites)
        val postTab = findPostTabSheetSites(sites, camera)
        hookPickerSites(sites)
        hookSheetSites(sheet)
        hookCameraSheetSites(camera)
        hookPostTabSheetSites(postTab)
        enableStatus(SYSTEM_PHOTO_PICKER_STATUS)
    }
}

/**
 * Where the hooks go. The [factory] builds a [pojo] with [init] and fills [intentField], [iconField]
 * and [labelField]. The [menu] loads the entry's icon into [iconRegister], and its hook goes at
 * [iconAt]. The [opener] reads the server flag into [flagRegister] before [flagAt], and calls the
 * menu at [menuCallAt] with the action in [actionRegister]. The [launcher] starts the action's
 * intent. The [result] handler reads the item's type from [intentRegister] into [typeRegister], and
 * its hook goes at [typeAt]. The action's case starts the intent from the gallery's [fragmentField]
 * with the request code [request]. The opener's other branch opens the album sheet at [sheetCallAt]
 * and returns; the opener gets the gallery in [galleryRegister], and the sheet's hook goes at its start.
 */
internal class PickerSites(
    val factory: Method,
    val pojo: String,
    val init: MethodReference,
    val intentField: FieldReference,
    val iconField: FieldReference,
    val labelField: FieldReference,
    val menu: Method,
    val iconAt: Int,
    val iconRegister: Int,
    val opener: Method,
    val flagAt: Int,
    val flagRegister: Int,
    val menuCallAt: Int,
    val actionRegister: Int,
    val launcher: Method,
    val result: Method,
    val typeAt: Int,
    val intentRegister: Int,
    val typeRegister: Int,
    val fragmentField: FieldReference,
    val request: Int,
    val sheetCallAt: Int,
    val galleryRegister: Int,
)

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

internal fun findPickerSites(): PickerSites {
    // The factory: static, handed a PackageManager, answering the entry, and loading Google Photos'
    // package. Instagram's inline twin of it is an instance method answering nothing.
    val factories = classesLoadingString(PHOTOS_COMPONENT).flatMap { it.methods }.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(Any::toString) == listOf(PACKAGE_MANAGER) &&
            it.returnType.startsWith("L") && loadsString(it, PHOTOS_COMPONENT)
    }
    val factory = factories.singleOrNull()
        ?: refuse("expected one outside gallery entry factory loading \"$PHOTOS_COMPONENT\", found ${factories.size}")
    if (factory.localRegisterCount() < 2) refuse("${factory.text()} has fewer than two locals to build the entry with")
    val pojo = factory.returnType
    val made = factory.code()
    val fields = made.filter { it.opcode == Opcode.IPUT_OBJECT }.mapNotNull { it.fieldRef() }
        .filter { it.definingClass == pojo }.distinctBy { "${it.name}:${it.type}" }
    fun field(type: String): FieldReference = fields.filter { it.type == type }.singleOrNull()
        ?: refuse("expected the factory to fill one $type field of $pojo, found ${fields.count { it.type == type }}")
    val built = made.indexOfFirst { it.opcode == Opcode.NEW_INSTANCE && it.typeRef() == pojo }
    if (built < 0) refuse("${factory.text()} never makes a $pojo")
    val builtRegister = (made[built] as OneRegisterInstruction).registerA
    val init = made.drop(built + 1).firstNotNullOfOrNull { instruction ->
        instruction.methodRef()?.takeIf {
            instruction.opcode == Opcode.INVOKE_DIRECT && it.name == "<init>" && it.parameterTypes.isEmpty() &&
                instruction.argumentRegisters() == listOf(builtRegister)
        }
    } ?: refuse("${factory.text()} never sets up the $pojo it makes")

    // The album menu: handed a View, two more objects, the entry's action and a flag, and calling the
    // factory once, then loading the entry's icon with Context.getDrawable right after.
    val menus = classesCalling(factory.definingClass, factory.name, listOf(PACKAGE_MANAGER), pojo)
        .flatMap { it.methods }.filter { method ->
            val types = method.parameterTypes.map(Any::toString)
            method.returnType == "V" && types.size == 5 && types[0] == VIEW && types[3] == FUNCTION1 && types[4] == "Z" &&
                method.code().any { it.calls(factory) }
        }
    val menu = menus.singleOrNull() ?: refuse("expected one album menu calling ${factory.text()}, found ${menus.size}")
    val menuCode = menu.code()
    val factoryCalls = menuCode.indices.filter { menuCode[it].calls(factory) }
    val factoryCall = factoryCalls.singleOrNull()
        ?: refuse("expected ${menu.text()} to call the factory once, found ${factoryCalls.size}")
    val icon = (factoryCall + 1 until minOf(menuCode.size - 1, factoryCall + ICON_REACH)).firstOrNull { at ->
        val loaded = menuCode[at].methodRef()
        loaded != null && loaded.definingClass == CONTEXT && loaded.name == "getDrawable" &&
            loaded.parameterTypes.map(Any::toString) == listOf("I") && loaded.returnType == DRAWABLE &&
            menuCode[at + 1].opcode == Opcode.MOVE_RESULT_OBJECT
    } ?: refuse("${menu.text()} loads no icon with Context.getDrawable within $ICON_REACH of the factory call")
    val iconAt = icon + 2
    if (iconAt in menu.jumpTargets()) refuse("something in ${menu.text()} jumps to where the icon hook goes")

    // The new post gallery's own opener of that menu: static, handed a View and its own class, loading
    // "draftsTabView" and calling the menu once. The stories gallery opens it from a lambda instead.
    val openers = classesLoadingString(DRAFTS_TAB_VIEW).flatMap { it.methods }.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
            method.parameterTypes.map(Any::toString) == listOf(VIEW, method.definingClass) &&
            loadsString(method, DRAFTS_TAB_VIEW) && method.code().any { it.calls(menu) }
    }
    val opener = openers.singleOrNull() ?: refuse("expected one new post gallery opening ${menu.text()}, found ${openers.size}")
    val code = opener.code()
    val menuCalls = code.indices.filter { code[it].calls(menu) }
    val menuCallAt = menuCalls.singleOrNull() ?: refuse("expected ${opener.text()} to open the menu once, found ${menuCalls.size}")
    val self = if (AccessFlags.STATIC.isSet(menu.accessFlags)) 0 else 1
    val actionRegister = code[menuCallAt].argumentRegisters().getOrNull(self + 3)
        ?: refuse("${opener.text()} calls the menu with too few registers")
    if (menuCallAt in opener.jumpTargets()) refuse("something in ${opener.text()} jumps to the menu call")

    // The action is made once, right after the run of constants something branches to when the gallery
    // hands the menu one. Of those branches, the server flag is the one on a boolean the instruction
    // before it moved from a call handed a long (a MobileConfig read).
    val creations = code.indices.filter { code[it].opcode == Opcode.NEW_INSTANCE && (code[it] as OneRegisterInstruction).registerA == actionRegister }
    val creation = creations.singleOrNull() ?: refuse("expected ${opener.text()} to make the menu's action once, found ${creations.size}")
    var blockStart = creation
    while (blockStart > 0 && code[blockStart - 1].opcode in CONSTANTS) blockStart--
    val gates = branchTargets(code).filter { (branch, target) ->
        target in blockStart..creation && code[branch].opcode == Opcode.IF_NEZ && branch >= 2 &&
            code[branch - 1].opcode == Opcode.MOVE_RESULT &&
            (code[branch - 1] as OneRegisterInstruction).registerA == (code[branch] as OneRegisterInstruction).registerA &&
            code[branch - 2].methodRef()?.let { it.returnType == "Z" && "J" in it.parameterTypes.map(Any::toString) } == true
    }.keys
    val flagAt = gates.singleOrNull() ?: refuse("expected one server flag before the menu's action in ${opener.text()}, found ${gates.size}")
    if (flagAt in opener.jumpTargets()) refuse("something in ${opener.text()} jumps to the server flag's branch")
    val flagRegister = (code[flagAt] as OneRegisterInstruction).registerA

    // The launcher the action's case calls: the action's constructor gets its case as an int constant,
    // and that case of its invoke(Object) switch hands the entry's intent to a static
    // (Intent, Fragment, int) launcher.
    val actionType = code[creation].typeRef()!!
    val actionInit = code.getOrNull(creation + 1)?.takeIf {
        it.opcode == Opcode.INVOKE_DIRECT && it.methodRef()?.let { called -> called.definingClass == actionType && called.name == "<init>" } == true
    } ?: refuse("${opener.text()} doesn't set up its menu action right after making it")
    val initTypes = actionInit.methodRef()!!.parameterTypes.map(Any::toString)
    if (initTypes.count { it == "I" } != 1 || initTypes.any { it == "J" || it == "D" }) {
        refuse("the menu action's constructor $actionType$initTypes doesn't take one int case")
    }
    val keyRegister = actionInit.argumentRegisters().getOrNull(1 + initTypes.indexOf("I"))
        ?: refuse("the menu action's constructor is called with too few registers")
    val key = (creation - 1 downTo blockStart).firstNotNullOfOrNull { at ->
        val literal = code[at] as? NarrowLiteralInstruction
        literal?.takeIf { (code[at] as OneRegisterInstruction).registerA == keyRegister }?.narrowLiteral
    } ?: refuse("${opener.text()} hands its menu action no constant case")
    val action = classDefByOrNull(actionType) ?: refuse("this build has no $actionType")
    val invoke = action.methods.singleOrNull {
        it.name == "invoke" && it.parameterTypes.map(Any::toString) == listOf(OBJECT) && it.returnType == OBJECT
    } ?: refuse("$actionType has no invoke(Object) of its own")
    val invokeCode = invoke.code()
    val case = caseOf(invokeCode, key) ?: refuse("$actionType's switch has no case $key")
    val run = caseRun(invokeCode, case)
    val launchers = run.mapNotNull { it.methodRef() }.filter { it.isLauncher() }.distinctBy { it.toString() }
    val launcherCall = launchers.singleOrNull()
        ?: refuse("expected case $key of $actionType to call one launcher, found ${launchers.size}")

    // What that case hands the launcher: the gallery's fragment, read off the gallery the action holds,
    // and a constant request code.
    val launch = run.indexOfFirst { it.methodRef()?.isLauncher() == true }
    val (fragmentRegister, requestRegister) = run[launch].argumentRegisters().let { it.getOrNull(1) to it.getOrNull(2) }
    fun lastWrite(register: Int?) = (launch - 1 downTo 0).firstOrNull { at ->
        val written = run[at] as? OneRegisterInstruction
        written != null && run[at].opcode.setsRegister() && written.registerA == register
    }?.let { run[it] }
    val fragmentField = lastWrite(fragmentRegister)?.takeIf { it.opcode == Opcode.IGET_OBJECT }?.fieldRef()
        ?.takeIf { it.definingClass == opener.definingClass }
        ?: refuse("case $key of $actionType doesn't hand the launcher a fragment read off ${opener.definingClass}")
    val request = (lastWrite(requestRegister) as? NarrowLiteralInstruction)?.narrowLiteral
        ?: refuse("case $key of $actionType doesn't hand the launcher a constant request code")
    val launcher = classDefByOrNull(launcherCall.definingClass)?.methods?.singleOrNull {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.name == launcherCall.name && it.isLauncher()
    } ?: refuse("this build has no static $launcherCall")
    if (launcher.localRegisterCount() < 1) refuse("${launcher.text()} has no local to answer with")
    val fragment = classDefByOrNull(FRAGMENT) ?: refuse("this build has no $FRAGMENT")
    if (fragment.methods.none {
            AccessFlags.PUBLIC.isSet(it.accessFlags) && it.name == "startActivityForResult" &&
                it.parameterTypes.map(Any::toString) == listOf(INTENT, "I") && it.returnType == "V"
        }
    ) refuse("$FRAGMENT has no public startActivityForResult(Intent, int) for the extension to call")

    // The gallery fragment's result handler: onActivityResult loading "stagedProxy", naming the
    // gallery's class, reading the item's address and then, once, its MIME type. 460's 386614048 to
    // 386614051 load the name in a static ()V the handler calls to throw (0AtB.A1F on 386614049).
    fun throwsStagedProxy(call: MethodReference) = call.parameterTypes.isEmpty() && call.returnType == "V" &&
        classDefByOrNull(call.definingClass)?.methods?.firstOrNull { it.name == call.name && it.parameterTypes.isEmpty() }
            ?.let { AccessFlags.STATIC.isSet(it.accessFlags) && loadsString(it, STAGED_PROXY) } == true
    val results = classesLoadingString(STAGED_PROXY).flatMap { it.methods }.filter { method ->
        method.name == "onActivityResult" && method.returnType == "V" &&
            method.parameterTypes.map(Any::toString) == listOf("I", "I", INTENT) &&
            (loadsString(method, STAGED_PROXY) || method.code().any { line ->
                line.opcode == Opcode.INVOKE_STATIC && line.methodRef()?.let(::throwsStagedProxy) == true
            }) &&
            method.code().any { it.mentions(opener.definingClass) }
    }
    val result = results.singleOrNull() ?: refuse("expected one new post gallery result handler, found ${results.size}")
    val resultCode = result.code()
    val typeReads = resultCode.indices.filter { resultCode[it].reads("getType", STRING) }
    val typeRead = typeReads.singleOrNull() ?: refuse("expected ${result.text()} to read one MIME type, found ${typeReads.size}")
    if (resultCode.getOrNull(typeRead + 1)?.opcode != Opcode.MOVE_RESULT_OBJECT) refuse("${result.text()} drops the MIME type it reads")
    val intentRegister = resultCode[typeRead].argumentRegisters().single()
    val typeRegister = (resultCode[typeRead + 1] as OneRegisterInstruction).registerA
    if ((0 until typeRead).none { resultCode[it].reads("getData", "Landroid/net/Uri;") && resultCode[it].argumentRegisters() == listOf(intentRegister) }) {
        refuse("${result.text()} doesn't read the item's address before its type")
    }
    if (intentRegister > 15 || typeRegister > 15) refuse("${result.text()} keeps the result in registers past v15")
    val typeAt = typeRead + 2
    if (typeAt in result.jumpTargets()) refuse("something in ${result.text()} jumps to where the type hook goes")

    // The other branch opens the album sheet through the menu's own class, with no arguments, and
    // returns. The sheet's fragment transaction runs inside that call, so its view model reads the
    // config before the call returns: the gallery's fragment, read off the opener's gallery
    // parameter, and the request code are handed over first thing in the opener, where no local is
    // live yet and the parameter is still the gallery.
    val sheetCalls = code.indices.filter { at ->
        val called = code[at].methodRef()
        called != null && called.definingClass == menu.definingClass && called.parameterTypes.isEmpty() &&
            called.returnType == "V" && code.getOrNull(at + 1)?.opcode == Opcode.RETURN_VOID
    }
    val sheetCallAt = sheetCalls.singleOrNull() ?: refuse("expected ${opener.text()} to open the album sheet once, found ${sheetCalls.size}")
    if (0 in opener.jumpTargets()) refuse("something in ${opener.text()} jumps to its start")
    val galleryRegister = opener.firstParameterRegister() + 1
    if (galleryRegister > 15) refuse("${opener.text()} keeps its gallery parameter past v15")
    if (opener.localRegisterCount() < 2) refuse("${opener.text()} has fewer than two locals for the album sheet hook")

    return PickerSites(
        factory, pojo, init, field(INTENT), field(DRAWABLE), field(STRING),
        menu, iconAt, (menuCode[icon + 1] as OneRegisterInstruction).registerA,
        opener, flagAt, flagRegister, menuCallAt, actionRegister,
        launcher, result, typeAt, intentRegister, typeRegister,
        fragmentField, request, sheetCallAt, galleryRegister,
    )
}

/**
 * Where the album sheet's hooks go. The [config] writer (Bundle)V puts [flagField] under the Google
 * Photos argument. The view model's [reader] reads that argument from [bundleRegister] into
 * [readRegister], and its hook goes at [readAt] with the model in [readerModel]. The model's
 * [builder] tests its sections' [emptyRegister] at [emptyAt], reads whether Google Photos is there
 * into [installedRegister] at [installedAt], loads the row's label into [labelRegister] before
 * [labelAt] and its icon into [iconRegister] before [iconAt], with the model in [builderModel], and
 * gives the row the id [rowId]. The controller's album [pick] reads the picked item from
 * [itemField], whose id [getId] answers, and closes the sheet from [dismissAt].
 */
internal class SheetSites(
    val config: Method,
    val flagField: FieldReference,
    val reader: Method,
    val readAt: Int,
    val bundleRegister: Int,
    val readRegister: Int,
    val readerModel: Int,
    val builder: Method,
    val emptyAt: Int,
    val emptyRegister: Int,
    val installedAt: Int,
    val installedRegister: Int,
    val labelAt: Int,
    val labelRegister: Int,
    val iconAt: Int,
    val iconRegister: Int,
    val builderModel: Int,
    val rowId: Int,
    val pick: Method,
    val itemField: FieldReference,
    val getId: MethodReference,
    val dismissAt: Int,
)

internal fun findSheetSites(sites: PickerSites): SheetSites {
    val holders = classesLoadingString(GOOGLE_PHOTOS_ARGUMENT).flatMap { it.methods }.filter { loadsString(it, GOOGLE_PHOTOS_ARGUMENT) }

    // The config writer: the config's own (Bundle)V putting the argument, the boolean read between
    // the key and the put.
    val writers = holders.filter { method ->
        method.returnType == "V" && method.parameterTypes.map(Any::toString) == listOf(BUNDLE) && !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.code().any { it.methodRef()?.let { put -> put.definingClass == BASE_BUNDLE && put.name == "putBoolean" } == true }
    }
    val config = writers.singleOrNull() ?: refuse("expected one album sheet config writer putting \"$GOOGLE_PHOTOS_ARGUMENT\", found ${writers.size}")
    if (0 in config.jumpTargets()) refuse("something in ${config.text()} jumps to its start")
    val configCode = config.code()
    val keyAt = configCode.indexOfFirst { it.loadsText(GOOGLE_PHOTOS_ARGUMENT) }
    if (keyAt < 0) refuse("${config.text()} doesn't load the Google Photos argument's key itself")
    val putAt = (keyAt + 1 until configCode.size).firstOrNull { configCode[it].methodRef()?.name == "putBoolean" }
        ?: refuse("${config.text()} never puts the Google Photos argument")
    val flagField = (keyAt + 1 until putAt).mapNotNull { at -> configCode[at].takeIf { it.opcode == Opcode.IGET_BOOLEAN }?.fieldRef() }.singleOrNull()
        ?: refuse("${config.text()} doesn't put one boolean field under the Google Photos argument")

    // The view model's reader: (Bundle, boolean)V getting the argument off the bundle into a register.
    val readers = holders.filter { method ->
        method.returnType == "V" && method.parameterTypes.map(Any::toString) == listOf(BUNDLE, "Z") && !AccessFlags.STATIC.isSet(method.accessFlags)
    }
    val reader = readers.singleOrNull() ?: refuse("expected one album sheet view model reading \"$GOOGLE_PHOTOS_ARGUMENT\", found ${readers.size}")
    val readerCode = reader.code()
    val readKey = readerCode.indexOfFirst { it.loadsText(GOOGLE_PHOTOS_ARGUMENT) }
    if (readKey < 0) refuse("${reader.text()} doesn't load the Google Photos argument's key itself")
    val get = readerCode.getOrNull(readKey + 1)
    if (get?.methodRef()?.let { it.definingClass == BASE_BUNDLE && it.name == "getBoolean" && it.parameterTypes.size == 1 } != true ||
        readerCode.getOrNull(readKey + 2)?.opcode != Opcode.MOVE_RESULT
    ) refuse("${reader.text()} doesn't read the Google Photos argument with getBoolean right after its key")
    val bundleRegister = get.argumentRegisters().first()
    val readRegister = (readerCode[readKey + 2] as OneRegisterInstruction).registerA
    val readAt = readKey + 3
    val readerModel = reader.firstParameterRegister()
    if (readAt in reader.jumpTargets()) refuse("something in ${reader.text()} jumps to where the argument hook goes")
    if (reader.writes(readerModel)) refuse("${reader.text()} writes over its own view model's register")
    if (maxOf(bundleRegister, readRegister, readerModel) > 15) refuse("${reader.text()} keeps the argument in registers past v15")

    // The section builder: the view model's one method reading the config's field. There the flag's
    // if-eqz and the Google Photos one (a boolean of the model's own) skip past the row; in between
    // come the row's label (Context.getString), its icon (Integer.valueOf) and the row, whose int
    // field takes a constant id.
    val model = reader.definingClass
    val builders = (classDefByOrNull(model) ?: refuse("this build has no $model")).methods.filter { method ->
        method.code().any { it.opcode == Opcode.IGET_BOOLEAN && it.fieldRef()?.text() == flagField.text() }
    }
    val builder = builders.singleOrNull() ?: refuse("expected one album sheet section builder reading ${flagField.text()}, found ${builders.size}")
    val built = builder.code()
    val targets = branchTargets(built)
    val flagRead = built.indexOfFirst { it.opcode == Opcode.IGET_BOOLEAN && it.fieldRef()?.text() == flagField.text() }
    val skip = targets[flagRead + 1]?.takeIf { built[flagRead + 1].opcode == Opcode.IF_EQZ }
        ?: refuse("${builder.text()} doesn't branch on the Google Photos flag right after reading it")
    val installed = built.getOrNull(flagRead + 2)?.takeIf {
        it.opcode == Opcode.IGET_BOOLEAN && it.fieldRef()?.definingClass == model && built[flagRead + 3].opcode == Opcode.IF_EQZ &&
            targets[flagRead + 3] == skip
    } as? TwoRegisterInstruction ?: refuse("${builder.text()} doesn't check its own Google Photos boolean after the flag")
    val installedAt = flagRead + 3
    val builderModel = installed.registerB
    val row = (installedAt + 1 until skip)
    val label = row.firstOrNull { built[it].invokes(CONTEXT, "getString", listOf("I"), STRING) && built[it + 1].opcode == Opcode.MOVE_RESULT_OBJECT }
        ?: refuse("${builder.text()} loads no label for the Google Photos row")
    val icon = row.firstOrNull { it > label && built[it].invokes(INTEGER, "valueOf", listOf("I"), INTEGER) && built[it + 1].opcode == Opcode.MOVE_RESULT_OBJECT }
        ?: refuse("${builder.text()} loads no icon for the Google Photos row")
    val labelRegister = (built[label + 1] as OneRegisterInstruction).registerA
    val iconRegister = (built[icon + 1] as OneRegisterInstruction).registerA
    val made = row.firstOrNull { it > icon && built[it].opcode == Opcode.NEW_INSTANCE } ?: refuse("${builder.text()} makes no Google Photos row")
    val rowRegister = (built[made] as OneRegisterInstruction).registerA
    val stores = row.filter { it > made && built[it] is TwoRegisterInstruction && (built[it] as TwoRegisterInstruction).registerB == rowRegister }
    fun stored(opcode: Opcode, type: String) = stores.firstOrNull { built[it].opcode == opcode && built[it].fieldRef()?.type == type }
    val idStore = stored(Opcode.IPUT, "I") ?: refuse("${builder.text()} gives the Google Photos row no id")
    if (stored(Opcode.IPUT_OBJECT, INTEGER)?.let { (built[it] as TwoRegisterInstruction).registerA } != iconRegister ||
        stored(Opcode.IPUT_OBJECT, STRING)?.let { (built[it] as TwoRegisterInstruction).registerA } != labelRegister
    ) refuse("the Google Photos row in ${builder.text()} doesn't take the label and icon loaded for it")
    val idRegister = (built[idStore] as TwoRegisterInstruction).registerA
    val rowId = (made - 1 downTo icon + 2).firstNotNullOfOrNull { at ->
        (built[at] as? NarrowLiteralInstruction)?.takeIf { (built[at] as OneRegisterInstruction).registerA == idRegister }?.narrowLiteral
    } ?: refuse("the Google Photos row in ${builder.text()} gets no constant id")

    // The early return: sections tested with isEmpty, and an if-eqz jumping over a return-void.
    val empties = built.indices.filter { at ->
        built[at].methodRef()?.let { it.name == "isEmpty" && it.parameterTypes.isEmpty() && it.returnType == "Z" } == true &&
            built.getOrNull(at + 1)?.opcode == Opcode.MOVE_RESULT && built.getOrNull(at + 2)?.opcode == Opcode.IF_EQZ &&
            targets[at + 2]?.let { end -> (at + 3 until end).any { built[it].opcode == Opcode.RETURN_VOID } } == true
    }
    val empty = empties.singleOrNull() ?: refuse("expected ${builder.text()} to give up once on no sections, found ${empties.size}")
    val emptyAt = empty + 2
    val emptyRegister = (built[empty + 1] as OneRegisterInstruction).registerA
    val jumped = builder.jumpTargets()
    for (at in listOf(emptyAt, installedAt, label + 2, icon + 2)) if (at in jumped) refuse("something in ${builder.text()} jumps to where a sheet hook goes")
    if (builder.writes(builderModel)) refuse("${builder.text()} writes over its view model's register")
    if (maxOf(emptyRegister, installed.registerA, labelRegister, iconRegister, builderModel) > 15) {
        refuse("${builder.text()} keeps the row's values in registers past v15")
    }

    // The controller's album pick: (item, int)V on the menu's class, reading the item's own field and
    // closing the sheet from a field of the controller whose value comes out of a lazy getValue().
    val controller = classDefByOrNull(sites.menu.definingClass) ?: refuse("this build has no ${sites.menu.definingClass}")
    val picks = controller.methods.filter { method ->
        val types = method.parameterTypes.map(Any::toString)
        method.returnType == "V" && types.size == 2 && types[1] == "I" && !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.code().any { it.opcode == Opcode.IGET_OBJECT && it.fieldRef()?.definingClass == types[0] } && method.dismissAt() != null
    }
    val pick = picks.singleOrNull() ?: refuse("expected one album pick on ${controller.type}, found ${picks.size}")
    val item = pick.parameterTypes[0].toString()
    val itemField = pick.code().mapNotNull { instruction -> instruction.takeIf { it.opcode == Opcode.IGET_OBJECT }?.fieldRef() }
        .filter { it.definingClass == item }.distinctBy { it.text() }.singleOrNull()
        ?: refuse("${pick.text()} doesn't read one field of its $item")
    val dismissAt = pick.dismissAt()!!
    if (0 in pick.jumpTargets()) refuse("something in ${pick.text()} jumps to its start")
    if (pick.localRegisterCount() < 2) refuse("${pick.text()} has fewer than two locals for the pick hook")
    if (pick.firstParameterRegister() + 1 > 15) refuse("${pick.text()} keeps its item past v15")
    val getIds = (classDefByOrNull(model)?.methods ?: emptyList()).flatMap { it.code() }.mapNotNull { it.methodRef() }
        .filter { it.definingClass == itemField.type && it.name == "getId" && it.parameterTypes.isEmpty() && it.returnType == "I" }
        .distinctBy { it.toString() }
    val getId = getIds.singleOrNull() ?: refuse("the view model never asks a ${itemField.type} for its id")

    return SheetSites(
        config, flagField, reader, readAt, bundleRegister, readRegister, readerModel,
        builder, emptyAt, emptyRegister, installedAt, installed.registerA, label + 2, labelRegister, icon + 2, iconRegister,
        builderModel, rowId, pick, itemField, getId, dismissAt,
    )
}

/**
 * Writes the six hooks, and the opener's handover of the gallery's fragment and request code to the
 * album sheet it may open. The opener's later indexes go in first, so the earlier ones are still
 * where they were read.
 */
internal fun hookPickerSites(sites: PickerSites) {
    mutable(sites.opener).apply {
        val action = sites.actionRegister
        val flag = sites.flagRegister
        val hooks = listOf(
            0 to """
                iget-object v0, v${sites.galleryRegister}, ${sites.fragmentField.text()}
                const v1, ${sites.request}
                invoke-static { v0, v1 }, $ARM_SHEET
            """,
            sites.menuCallAt to "invoke-static/range { v$action .. v$action }, $POST_MENU",
            sites.flagAt to """
                invoke-static/range { v$flag .. v$flag }, $SHOW_ENTRY
                move-result v$flag
            """,
        )
        for ((at, smali) in hooks.sortedByDescending { it.first }) addInstructions(at, smali)
    }
    val icon = sites.iconRegister
    mutable(sites.menu).addInstructions(
        sites.iconAt,
        """
            invoke-static/range { v$icon .. v$icon }, $ENTRY_ICON
            move-result-object v$icon
        """,
    )
    mutable(sites.result).addInstructions(
        sites.typeAt,
        """
            invoke-static { v${sites.intentRegister}, v${sites.typeRegister} }, $RESULT_TYPE
            move-result-object v${sites.typeRegister}
        """,
    )
    mutable(sites.launcher).apply {
        addInstructions(
            0,
            """
                invoke-static/range { p0 .. p2 }, $LAUNCH
                move-result v0
                if-eqz v0, :original
                return v0
            """,
            ExternalLabel("original", getInstruction(0)),
        )
    }
    mutable(sites.factory).apply {
        addInstructions(
            0,
            """
                invoke-static { }, $GET_PICKER_INTENT
                move-result-object v0
                if-eqz v0, :original
                new-instance v1, ${sites.pojo}
                invoke-direct { v1 }, ${sites.init}
                iput-object v0, v1, ${sites.intentField.text()}
                invoke-static { }, $PICKER_ICON
                move-result-object v0
                iput-object v0, v1, ${sites.iconField.text()}
                invoke-static { }, $PICKER_LABEL
                move-result-object v0
                iput-object v0, v1, ${sites.labelField.text()}
                return-object v1
            """,
            ExternalLabel("original", getInstruction(0)),
        )
    }
}

/** Writes the album sheet's hooks, later indexes of one method first. */
internal fun hookSheetSites(sites: SheetSites) {
    mutable(sites.config).addInstructions(0, "invoke-static { p1 }, $SHEET_CONFIG")
    val read = sites.readRegister
    mutable(sites.reader).addInstructions(
        sites.readAt,
        """
            invoke-static { v${sites.bundleRegister}, v$read, v${sites.readerModel} }, $SHEET_ENTRY
            move-result v$read
        """,
    )
    val model = sites.builderModel
    mutable(sites.builder).apply {
        val hooks = listOf(
            sites.emptyAt to "invoke-static { v${sites.emptyRegister}, v$model }, $SHEET_EMPTY\nmove-result v${sites.emptyRegister}",
            sites.installedAt to "invoke-static { v${sites.installedRegister}, v$model }, $SHEET_HAS_ENTRY\nmove-result v${sites.installedRegister}",
            sites.labelAt to "invoke-static { v${sites.labelRegister}, v$model }, $SHEET_LABEL\nmove-result-object v${sites.labelRegister}",
            sites.iconAt to "invoke-static { v${sites.iconRegister}, v$model }, $SHEET_ICON\nmove-result-object v${sites.iconRegister}",
        )
        for ((at, smali) in hooks.sortedByDescending { it.first }) addInstructions(at, smali)
    }
    mutable(sites.pick).apply {
        addInstructions(
            0,
            """
                iget-object v0, p1, ${sites.itemField.text()}
                invoke-interface { v0 }, ${sites.getId}
                move-result v0
                const v1, ${sites.rowId}
                invoke-static { v0, v1 }, $SHEET_PICK
                move-result v0
                if-nez v0, :dismiss
            """,
            ExternalLabel("dismiss", getInstruction(sites.dismissAt)),
        )
    }
}

/**
 * Where the camera's gallery opens the album sheet: [method], a case of a lambda loading
 * "draftsTabView", calls the sheet at [sheetCallAt] on the controller it read off the [gallery] in
 * [galleryRegister]. The gallery starts an outside gallery from its [fragmentField] with [request].
 */
internal class CameraSheetSites(
    val method: Method,
    val sheetCallAt: Int,
    val galleryRegister: Int,
    val gallery: String,
    val fragmentField: FieldReference,
    val request: Int,
)

internal fun findCameraSheetSites(sites: PickerSites): CameraSheetSites {
    val sheetCall = sites.opener.code()[sites.sheetCallAt].methodRef()
        ?: refuse("${sites.opener.text()} opens the album sheet with no call")
    fun Instruction.opensSheet() = methodRef()?.toString() == sheetCall.toString()

    // The camera's gallery (0EYD on 386614099) opens the album menu or the sheet from one case of a
    // merged lambda (0D8c), which loads "draftsTabView" for its own null check. It's the one method
    // besides the post gallery's opener that loads it and calls the sheet.
    val methods = classesLoadingString(DRAFTS_TAB_VIEW).flatMap { it.methods }.filter { method ->
        method != sites.opener && loadsString(method, DRAFTS_TAB_VIEW) && method.code().any { it.opensSheet() }
    }
    val method = methods.singleOrNull() ?: refuse("expected one camera gallery opening the album sheet, found ${methods.size}")
    val code = method.code()
    val calls = code.indices.filter { code[it].opensSheet() }
    val sheetCallAt = calls.singleOrNull() ?: refuse("expected ${method.text()} to open the album sheet once, found ${calls.size}")
    if (sheetCallAt in method.jumpTargets()) refuse("something in ${method.text()} jumps to its album sheet call")

    // The controller is read off the gallery's field, and neither register changes before the call.
    val controller = code[sheetCallAt].argumentRegisters().firstOrNull() ?: refuse("${method.text()} opens the sheet on no controller")
    val read = (sheetCallAt - 1 downTo 0).firstOrNull { code[it].writesRegister(controller) }
        ?: refuse("${method.text()} never reads the sheet's controller")
    val controllerField = code[read].takeIf { it.opcode == Opcode.IGET_OBJECT }?.fieldRef()
        ?: refuse("${method.text()} doesn't read the sheet's controller off its gallery")
    val galleryRegister = (code[read] as TwoRegisterInstruction).registerB
    if ((read + 1 until sheetCallAt).any { code[it].writesRegister(galleryRegister) || code[it].writesRegister(controller) }) {
        refuse("${method.text()} writes over its gallery or the controller before opening the sheet")
    }
    val gallery = controllerField.definingClass

    // The gallery's own launch of an outside gallery (0EYD.A05): Instagram's launcher handed a
    // fragment read off the gallery and a constant request code.
    val handed = (classDefByOrNull(gallery) ?: refuse("this build has no $gallery")).methods.flatMap { owner ->
        val body = owner.code()
        body.indices.filter { body[it].methodRef()?.isLauncher() == true }.mapNotNull { at ->
            val (fragmentRegister, requestRegister) = body[at].argumentRegisters().let { it.getOrNull(1) to it.getOrNull(2) }
            fun lastWrite(register: Int?) = (at - 1 downTo 0).firstOrNull { register != null && body[it].writesRegister(register) }?.let { body[it] }
            val field = lastWrite(fragmentRegister)?.takeIf { it.opcode == Opcode.IGET_OBJECT }?.fieldRef()?.takeIf { it.definingClass == gallery }
            val request = (lastWrite(requestRegister) as? NarrowLiteralInstruction)?.narrowLiteral
            if (field == null || request == null) null else field.text() to (field to request)
        }
    }.distinctBy { "${it.first}:${it.second.second}" }.map { it.second }
    val (fragmentField, request) = handed.singleOrNull()
        ?: refuse("expected $gallery to start one outside gallery from a fragment of its own, found ${handed.size}")
    return CameraSheetSites(method, sheetCallAt, galleryRegister, gallery, fragmentField, request)
}

/**
 * Hands the camera's gallery to the extension right before it opens the album sheet, and fills in
 * the extension's stub that arms the sheet with the gallery's fragment and request code.
 */
internal fun hookCameraSheetSites(sites: CameraSheetSites) {
    val gallery = sites.galleryRegister
    mutable(sites.method).addInstructions(sites.sheetCallAt, "invoke-static/range { v$gallery .. v$gallery }, $CAMERA_SHEET")
    fillStub(
        SYSTEM_PHOTO_PICKER, "cameraSheet", "V", 3,
        """
            instance-of v0, p0, ${sites.gallery}
            if-eqz v0, :other
            check-cast p0, ${sites.gallery}
            iget-object v0, p0, ${sites.fragmentField.text()}
            const v1, ${sites.request}
            invoke-static { v0, v1 }, $ARM_CAMERA_SHEET
            :other
            return-void
        """,
    )
}

/**
 * Where the album name's tap on a capture screen's POST tab opens the album sheet: [methods], each an
 * instance tap handler taking the tapped view, which opens the sheet itself, and [results], the
 * result handler (onActivityResult) of each one's class, in the same order. The sheet is armed with
 * the tab and [request], the patch's own code, so the pick comes back to that result handler.
 */
internal class PostTabSheetSites(
    val methods: List<Method>,
    val results: List<Method>,
    val request: Int,
)

internal fun findPostTabSheetSites(sites: PickerSites, camera: CameraSheetSites): PostTabSheetSites {
    val sheetCall = sites.opener.code()[sites.sheetCallAt].methodRef()
        ?: refuse("${sites.opener.text()} opens the album sheet with no call")

    // The album name's tap handler on the camera's POST tab (0AlG on 386614099) and on the older
    // MediaCaptureActivity's (MediaCaptureFragment): the two implementations of one tap interface,
    // each handed the tapped view and the touch, opening the album menu or the sheet itself. The
    // post gallery's opener and the camera's gallery tray have hooks of their own.
    val methods = classesCalling(
        sheetCall.definingClass, sheetCall.name, sheetCall.parameterTypes.map(Any::toString), sheetCall.returnType,
    ).flatMap { it.methods }.filter { method ->
        val parameters = method.parameterTypes.map(Any::toString)
        method != sites.opener && method != camera.method &&
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && parameters.size == 2 &&
            parameters[0] == VIEW && parameters[1].startsWith("L") &&
            method.code().any { it.methodRef()?.toString() == sheetCall.toString() }
    }
    if (methods.isEmpty()) refuse("found no album name tap on a capture screen opening the album sheet")
    for (method in methods) {
        // The hook goes in first thing: the sheet is built inside the tap, and nothing may jump over it.
        if (0 in method.jumpTargets()) refuse("something in ${method.text()} jumps to its start")
        if (method.localRegisterCount() < 1) refuse("${method.text()} has no local for the request code")
        if (method.firstParameterRegister() > 15) refuse("${method.text()} keeps its fragment past v15")
    }
    // The pick comes back to the tab's own result handler, the class's one onActivityResult; its
    // hook goes in first thing too, where nothing may jump.
    val results = methods.map { method ->
        val handler = classDefByOrNull(method.definingClass)?.methods?.singleOrNull {
            it.name == "onActivityResult" && it.returnType == "V" && !AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.parameterTypes.map(Any::toString) == listOf("I", "I", INTENT) && it.implementation != null
        } ?: refuse("${method.definingClass} has no result handler for the picker's pick")
        if (0 in handler.jumpTargets()) refuse("something in ${handler.text()} jumps to its start")
        handler
    }
    // The extension reads the tap handler's parent fragment and the tab's activity by name.
    val fragment = classDefByOrNull(FRAGMENT) ?: refuse("this build has no $FRAGMENT")
    for (getter in listOf("getParentFragment" to FRAGMENT, "getActivity" to "Landroidx/fragment/app/FragmentActivity;")) {
        if (fragment.methods.none { it.name == getter.first && it.parameterTypes.isEmpty() && it.returnType == getter.second &&
                AccessFlags.PUBLIC.isSet(it.accessFlags) }) {
            refuse("$FRAGMENT has no public ${getter.first}()")
        }
    }
    return PostTabSheetSites(methods, results, POST_TAB_REQUEST)
}

/**
 * Hands each POST tab's tap handler, first thing, to the extension with the patch's request code,
 * so the album sheet the tap opens is armed with the tab itself, and each tab's result handler, first
 * thing, with the result, so a pick under that code goes on to the post flow.
 */
internal fun hookPostTabSheetSites(sites: PostTabSheetSites) {
    for (method in sites.methods) {
        mutable(method).addInstructions(
            0,
            """
                const v0, ${sites.request}
                invoke-static { p0, v0 }, $POST_TAB_SHEET
            """,
        )
    }
    for (handler in sites.results) {
        mutable(handler).addInstructions(0, "invoke-static/range { p0 .. p3 }, $POST_TAB_RESULT")
    }
}

/** Whether this instruction writes [register], either half of a wide value included. */
private fun Instruction.writesRegister(register: Int): Boolean {
    val written = (this as? OneRegisterInstruction)?.registerA ?: return false
    return opcode.setsRegister() && written == register || opcode.setsWideRegister() && written + 1 == register
}

private val CONSTANTS = setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST, Opcode.CONST_HIGH16)

private val BRANCHES = setOf(
    Opcode.IF_EQ, Opcode.IF_NE, Opcode.IF_LT, Opcode.IF_GE, Opcode.IF_GT, Opcode.IF_LE,
    Opcode.IF_EQZ, Opcode.IF_NEZ, Opcode.IF_LTZ, Opcode.IF_GEZ, Opcode.IF_GTZ, Opcode.IF_LEZ,
)

private val GOTOS = setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)

private val CASE_ENDS = setOf(Opcode.RETURN, Opcode.RETURN_OBJECT, Opcode.RETURN_VOID, Opcode.RETURN_WIDE, Opcode.THROW)

/**
 * The instructions one switch case runs from [start], following its gotos, up to a return or
 * throw. Redex shares tails between cases, so on the x86 build the post gallery's case sets its
 * request code and jumps into the launcher call of the case after it.
 */
private fun caseRun(code: List<Instruction>, start: Int): List<Instruction> {
    val address = addresses(code)
    val run = mutableListOf<Instruction>()
    val seen = mutableSetOf<Int>()
    var at = start
    while (at in code.indices && run.size < CASE_REACH && seen.add(at)) {
        val instruction = code[at]
        run += instruction
        if (instruction.opcode in CASE_ENDS) break
        at = if (instruction.opcode in GOTOS) {
            address.indexOf(address[at] + (instruction as OffsetInstruction).codeOffset)
        } else {
            at + 1
        }
    }
    return run
}

/** Each conditional branch in [code] and the index it jumps to. */
private fun branchTargets(code: List<Instruction>): Map<Int, Int> {
    val address = addresses(code)
    return code.indices.filter { code[it].opcode in BRANCHES }.associateWith { at ->
        address.indexOf(address[at] + (code[at] as OffsetInstruction).codeOffset)
    }
}

/** The index the first switch in [code] sends [key] to, or null. */
private fun caseOf(code: List<Instruction>, key: Int): Int? {
    val address = addresses(code)
    val switch = code.indexOfFirst { it.opcode == Opcode.PACKED_SWITCH || it.opcode == Opcode.SPARSE_SWITCH }
    if (switch < 0) return null
    val payload = code.getOrNull(address.indexOf(address[switch] + (code[switch] as OffsetInstruction).codeOffset)) as? SwitchPayload
        ?: return null
    val case = payload.switchElements.firstOrNull { it.key == key } ?: return null
    return address.indexOf(address[switch] + case.offset).takeIf { it in code.indices }
}

private fun addresses(code: List<Instruction>): IntArray {
    val address = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
    return address
}

/** A static launcher's shape: an intent, the fragment starting it and a request code, answered with whether it started. */
private fun MethodReference.isLauncher() = returnType == "Z" && parameterTypes.map(Any::toString) == listOf(INTENT, FRAGMENT, "I")

private fun Instruction.calls(method: Method): Boolean {
    val called = methodRef() ?: return false
    return called.definingClass == method.definingClass && called.name == method.name && called.returnType == method.returnType &&
        called.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
}

/** Whether this is a call to Intent's no-argument [name] answering [returnType]. */
private fun Instruction.reads(name: String, returnType: String): Boolean {
    val called = methodRef() ?: return false
    return called.definingClass == INTENT && called.name == name && called.parameterTypes.isEmpty() && called.returnType == returnType
}

/** Whether this is a call to [owner]'s [name] taking [parameters] and answering [returnType]. */
private fun Instruction.invokes(owner: String, name: String, parameters: List<String>, returnType: String): Boolean {
    val called = methodRef() ?: return false
    return called.definingClass == owner && called.name == name && called.returnType == returnType &&
        called.parameterTypes.map(Any::toString) == parameters
}

/** Whether this loads the string [text] itself. */
private fun Instruction.loadsText(text: String): Boolean =
    (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) &&
        ((this as ReferenceInstruction).reference as? StringReference)?.string == text

/**
 * Where this controller method closes the album sheet: its one read of a field of its own class
 * into a register a lazy's getValue() is called on right after. Null unless there is exactly one.
 */
private fun Method.dismissAt(): Int? {
    val code = code()
    val self = firstParameterRegister()
    return code.indices.filter { at ->
        val read = code[at] as? TwoRegisterInstruction
        val next = code.getOrNull(at + 1)
        code[at].opcode == Opcode.IGET_OBJECT && read != null && read.registerB == self &&
            code[at].fieldRef()?.definingClass == definingClass && next?.opcode == Opcode.INVOKE_INTERFACE &&
            next.methodRef()?.let { it.name == "getValue" && it.parameterTypes.isEmpty() && it.returnType == OBJECT } == true &&
            next.argumentRegisters() == listOf(read.registerA)
    }.singleOrNull()
}

/** The register of the method's first parameter, `this` for an instance method. */
private fun Method.firstParameterRegister(): Int =
    implementation!!.registerCount - parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 } -
        (if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1)

/** Whether any instruction of the method writes [register]. */
private fun Method.writes(register: Int): Boolean = code().any { instruction ->
    val written = (instruction as? OneRegisterInstruction)?.registerA
    written != null && (instruction.opcode.setsRegister() && written == register ||
        instruction.opcode.setsWideRegister() && written + 1 == register)
}

/** Whether this instruction names [type]: a method of it or answering it, a field of it or holding it, or the type itself. */
private fun Instruction.mentions(type: String): Boolean = when (val reference = (this as? ReferenceInstruction)?.reference) {
    is MethodReference -> reference.definingClass == type || reference.returnType == type
    is FieldReference -> reference.definingClass == type || reference.type == type
    is TypeReference -> reference.type == type
    else -> false
}

private fun Instruction.methodRef(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.fieldRef(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun Instruction.typeRef(): String? = ((this as? ReferenceInstruction)?.reference as? TypeReference)?.type

private fun Instruction.argumentRegisters(): List<Int> = when (this) {
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}

private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

private fun FieldReference.text(): String = "$definingClass->$name:$type"

private fun Method.text(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun mutable(method: Method): MutableMethod = mutableClassDefBy(method.definingClass).methods.single {
    it.name == method.name && it.returnType == method.returnType &&
        it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
}
