/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.glass

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.NeutralNativePath
import app.morphe.patches.instagram.feed.ViewIdFixture
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.instagram.reels.fullscreen.CAMERA_STATUS_BAR_HEIGHT_HOOK
import app.morphe.patches.instagram.reels.fullscreen.FULL_SCREEN_BARS
import app.morphe.patches.instagram.reels.fullscreen.STATUS_BAR_CHANGED
import app.morphe.patches.instagram.reels.fullscreen.barHeightStores
import app.morphe.patches.instagram.reels.fullscreen.findBarHeights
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
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Glass tab bar writes no hook of its own: it switches its status method on, and the extension finds
 * the tab bar, the screens under it, the Reels viewer and the sheets by the ids Instagram's layout
 * gives them. So each build has to declare every one of those ids, or the pill quietly never shows.
 */
class GlassTabBarHookTest {
    private val glass = "$EXTENSION_PACKAGE/misc/GlassTabBar;"
    private val screens = "$EXTENSION_PACKAGE/misc/GlassScreens;"
    private val pillRoom = "$EXTENSION_PACKAGE/misc/PillRoom;"
    private val ids = listOf(
        "TAB_BAR", "TAB_BAR_SHADOW", "CONTENT", "SWIPE_PAGER", "REELS_ROOT", "TOUCH_STRIP", "SCRUBBER", "REEL_INFO",
        "REEL_MEDIA", "REEL_FOOTERS", "SEARCH_TAB", "REELS_TAB", "SHEET_HOLDER", "SHEET_DIMMER", "STORY_ROOT",
    ).map { ExtensionDex.stringConstant(glass, it) } +
        // Frosted edges on Activity (#966) find Activity's list and its bars, the large screens' own and the shared one.
        listOf("ACTIVITY_PAGE", "ACTIVITY_BAR", "ACTION_BAR").map { ExtensionDex.stringConstant(screens, it) } +
        // Glass top bars run the Messages inbox's chats on under its bar, in the frame and refresh layout after it (#1285).
        listOf("INBOX_BAR", "INBOX_FRAME", "INBOX_HOLDER").map { ExtensionDex.stringConstant(screens, it) } +
        // The stack of Instants and Messages' round button stop above the pill (#1274).
        listOf("INSTANTS_STACK", "MESSAGES_BUTTON").map { ExtensionDex.stringConstant(pillRoom, it) }

    /** The patch switches its status method on and leaves the others as they were. */
    @Test
    fun theStatusMethodIsSwitchedOn() {
        val bundle = declaredBundles().first()
        val context = PatchContexts.of(
            (FixtureDex.classes(bundle, cameraTypes(bundle)).values + solidBarClasses(bundle) + ExtensionDex.classDef(SETTINGS_STATUS)).distinctBy { it.type },
        )
        glassTabBarPatch.execute(context)
        assertEquals(1, context.status("glassTabBar"))
        assertEquals("another patch's status is still off", 0, context.status("savedOnProfile"))
    }

    @Test
    fun theCameraHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(GLASS_TAB_BAR).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$CAMERA_NAV_BAR_HEIGHT_HOOK is not in the extension: $declared", CAMERA_NAV_BAR_HEIGHT_HOOK.substringAfter("->") in declared)
        assertTrue("$SOLID_BAR_HOOK is not in the extension: $declared", SOLID_BAR_HOOK.substringAfter("->") in declared)
    }

    /**
     * #1187: in each build, the helper that turns the window dark for Reels asks the extension about its
     * last argument right before it checks it, and that check still guards nothing but the solid style's
     * switch. The rest of the helper is as it was.
     */
    @Test
    fun eachBuildAsksBeforeReelsMakesTheBarSolid() {
        for (bundle in declaredBundles() + Fixtures.otherBuilds()) {
            val label = if (bundle.extension == "apks") bundle.name else bundle.parentFile.name
            val classes = solidBarClasses(bundle)
            val context = PatchContexts.of(classes)
            val stock = classes.flatMap { it.methods }.associate { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})" to it.code().size }

            askBeforeTheSolidBar()

            val changed = classes.flatMap { context.mutableClassDefBy(it.type).methods }
                .filter { it.code().size != stock["${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})"] }
            val method = changed.single()
            val what = "$label: ${method.definingClass}->${method.name}"
            assertEquals("$what: the helper's own arguments", listOf("Landroid/app/Activity;", "Landroidx/fragment/app/Fragment;", "Lcom/instagram/common/session/UserSession;", "I", "Z", "Z", "Z", "Z"),
                method.parameterTypes.map(Any::toString))
            val code = method.code()
            val at = code.indexOfFirst { it.reference()?.toString() == SOLID_BAR_HOOK }
            val last = method.implementation!!.registerCount - 1
            assertEquals("$what: asked once", 1, code.count { it.reference()?.toString() == SOLID_BAR_HOOK })
            assertEquals("$what: about its last argument", listOf(last), code[at].arguments())
            assertEquals("$what: the answer takes its place", Opcode.MOVE_RESULT to last, code[at + 1].opcode to (code[at + 1] as OneRegisterInstruction).registerA)
            assertEquals("$what: then the check", Opcode.IF_EQZ to last, code[at + 2].opcode to (code[at + 2] as OneRegisterInstruction).registerA)
            val style = (code[at + 3].reference() as FieldReference).type
            assertEquals("$what: and the switch", listOf("Landroid/app/Activity;", "Lcom/instagram/common/session/UserSession;", style),
                (code[at + 4].reference() as MethodReference).parameterTypes.map(Any::toString))
            assertEquals("$what: nothing else added", stock.getValue("${method.definingClass}->${method.name}(${method.parameterTypes.joinToString("")})") + 2, code.size)
        }
    }

    /** A helper that jumps to its check for the solid bar, or a style with no floating bar, refuses rather than guess. */
    @Test
    fun aHelperThatMovedRefusesTheSolidBar() {
        val classes = solidBarClasses(declaredBundles().first())
        val jumped = PatchContexts.of(classes)
        val helper = jumped.mutableClassDefBy(classes.single { it.names(DARK_WINDOW_THEME) }.type)
        val method = helper.methods.single { it.parameterTypes.size == 8 && it.returnType == "V" }
        val at = method.code().indices.single { index ->
            val step = method.code()[index]
            step.opcode == Opcode.IF_EQZ && (step as OneRegisterInstruction).registerA == method.implementation!!.registerCount - 1
        }
        method.addInstructions(at, "goto :check", ExternalLabel("check", method.getInstruction(at)))
        refusesSolid("jumps", jumped)
        refusesSolid("names no F", PatchContexts.of(classes.map { classDef ->
            if (classDef.superclass != "Ljava/lang/Enum;") classDef else ImmutableClassDef(
                classDef.type, classDef.accessFlags, classDef.superclass, classDef.interfaces, classDef.sourceFile, classDef.annotations,
                classDef.fields, classDef.methods.filter { it.name != "<clinit>" },
            )
        }))
        refusesSolid("expected one method loading", PatchContexts.of(classes.filter { !it.names(APPLY_TAB_BAR_STYLE) }))
        refusesSolid("expected one class loading", PatchContexts.of(classes.filter { !it.names(DARK_WINDOW_THEME) }))
    }

    private fun refusesSolid(why: String, context: BytecodePatchContext) {
        val failure = assertThrows(PatchException::class.java) { PatchContexts.on(context) { askBeforeTheSolidBar() } }
        assertTrue(failure.message, failure.message!!.startsWith("Glass tab bar: ") && why in failure.message!!)
    }

    private fun ClassDef.names(string: String) = methods.any { method -> method.code().any { it.reference()?.toString() == string } }

    /** The helper turning the window dark, the switch between the bar's styles and the styles themselves. */
    private fun solidBarClasses(bundle: File): List<ClassDef> {
        val loading = (FixtureDex.classesLoading(bundle, DARK_WINDOW_THEME) + FixtureDex.classesLoading(bundle, APPLY_TAB_BAR_STYLE)).distinctBy { it.type }
        val styles = loading.flatMap { it.methods }.filter { method ->
            method.code().any { it.reference()?.toString() == APPLY_TAB_BAR_STYLE }
        }.map { it.parameterTypes.last().toString() }.toSet()
        return loading + FixtureDex.classes(bundle, styles).values
    }

    /**
     * #646: in each build, the camera's 9:16 layout built from a Context asks the extension about the
     * navigation bar's height it read from where Instagram keeps it, right before it builds itself from
     * that height, and is otherwise as it was.
     */
    @Test
    fun eachBuildGivesTheCameraTheNavBar() {
        for (bundle in declaredBundles() + Fixtures.otherBuilds()) {
            val context = PatchContexts.of(FixtureDex.classes(bundle, cameraTypes(bundle)).values)
            assertTheCameraAsks(bundle, context, 1, CAMERA_NAV_BAR_HEIGHT_HOOK) { giveTheCameraTheNavBar(it) }
        }
    }

    /**
     * #1087: in each build the same constructor asks the extension about the status bar's height it
     * read, right before it builds itself, and with Glass tab bar on both asks go in, each on its own
     * height.
     */
    @Test
    fun eachBuildGivesTheCameraTheStatusBar() {
        for (bundle in declaredBundles() + Fixtures.otherBuilds()) {
            val context = PatchContexts.of(FixtureDex.classes(bundle, cameraTypes(bundle)).values)
            assertTheCameraAsks(bundle, context, 0, CAMERA_STATUS_BAR_HEIGHT_HOOK) { giveTheCameraTheStatusBar(it) }
            assertTheCameraAsks(bundle, context, 1, CAMERA_NAV_BAR_HEIGHT_HOOK) { giveTheCameraTheNavBar(it) }
            val asks = cameraLayout(context).code().mapNotNull { it.reference()?.toString() }.filter { it.startsWith(EXTENSION_PACKAGE) }
            assertEquals("both asks, once each", listOf(CAMERA_STATUS_BAR_HEIGHT_HOOK, CAMERA_NAV_BAR_HEIGHT_HOOK).sorted(), asks.sorted())
        }
    }

    @Test
    fun theStatusBarHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(FULL_SCREEN_BARS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$CAMERA_STATUS_BAR_HEIGHT_HOOK is not in the extension", CAMERA_STATUS_BAR_HEIGHT_HOOK.substringAfter("->") in declared)
    }

    private fun cameraLayout(context: BytecodePatchContext): Method = context.mutableClassDefBy(CAMERA_LAYOUT).methods.single {
        it.name == "<init>" && it.parameterTypes.map(Any::toString) == listOf("Landroid/content/Context;", "Z", "Z")
    }

    private fun Instruction.buildsTheLayout() =
        (reference() as? MethodReference)?.let { call -> call.definingClass == CAMERA_LAYOUT && call.name == "<init>" } == true

    /**
     * Has [give] ask [hook] about the height of the bar the listener stores [store]th (0 the status bar,
     * 1 the navigation bar), and checks the camera's layout asks right before it builds itself, on the
     * height it read, and is otherwise as it was.
     */
    private fun assertTheCameraAsks(
        bundle: File,
        context: BytecodePatchContext,
        store: Int,
        hook: String,
        give: (FieldReference) -> Unit,
    ) {
        val label = if (bundle.extension == "apks") bundle.name else bundle.parentFile.name
        val kept = PatchContexts.on(context) { findBarHeights() }.barHeightStores()[store].field
        val method = cameraLayout(context)
        val before = method.code()
        val read = before.indexOfFirst {
            val call = it.reference() as? MethodReference
            it.opcode == Opcode.INVOKE_STATIC && call != null && call.parameterTypes.isEmpty() && call.returnType == "I" &&
                context.classDefByOrNull(call.definingClass)?.methods?.singleOrNull { m -> m.name == call.name && m.parameterTypes.isEmpty() }
                    ?.code()?.any { held -> held.opcode == Opcode.SGET && held.reference().toString() == kept.toString() } == true
        }
        assertTrue("$label: the camera's layout reads the height of the bar stored $store", read >= 0)
        val height = (before[read + 1] as OneRegisterInstruction).registerA
        val build = before.indexOfFirst { it.buildsTheLayout() }
        val native = NeutralNativePath(method)

        PatchContexts.on(context) { give(kept) }

        val code = method.code()
        val what = "$label: the camera's layout"
        assertEquals("$what: two instructions added", before.size + 2, code.size)
        assertEquals("$what asks right before it builds itself", hook, code[build].reference().toString())
        assertEquals("$what: an invoke-static", Opcode.INVOKE_STATIC, code[build].opcode)
        assertEquals("$what: on the height it read", listOf(height), code[build].arguments())
        assertEquals("$what: the answer", Opcode.MOVE_RESULT, code[build + 1].opcode)
        assertEquals("$what: in the height's register", height, (code[build + 1] as OneRegisterInstruction).registerA)
        val built = code.indexOfFirst { it.buildsTheLayout() }
        assertTrue("$what: handed on", height in code[built].arguments())
        assertTrue("$what: (the answer) right before it", built >= build + 2)
        native.assertPreserved(what, method, setOf(build, build + 1))
    }

    /** A layout whose constructor jumps to where it builds itself refuses rather than put the ask where the jump skips it. */
    @Test
    fun aJumpToTheBuildRefuses() {
        val bundle = declaredBundles().first()
        val context = PatchContexts.of(FixtureDex.classes(bundle, cameraTypes(bundle)).values)
        val nav = findBarHeights().barHeightStores()[1].field
        val method = context.mutableClassDefBy(CAMERA_LAYOUT).methods.single {
            it.name == "<init>" && it.parameterTypes.map(Any::toString) == listOf("Landroid/content/Context;", "Z", "Z")
        }
        val build = method.code().indexOfFirst { (it.reference() as? MethodReference)?.let { call -> call.definingClass == CAMERA_LAYOUT && call.name == "<init>" } == true }
        method.addInstructions(build, "goto :build", ExternalLabel("build", method.getInstruction(build)))
        val failure = assertThrows(PatchException::class.java) { giveTheCameraTheNavBar(nav) }
        assertTrue(failure.message, failure.message!!.contains("jumps"))
    }

    private fun declaredBundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
        assertEquals("a declared build has no fixture", versions, versions.filter { v -> bundles.any { it.name.contains("-$v-") } }.toSet())
        return bundles
    }

    /**
     * The insets listener's classes, the class keeping the heights, the classes its static fields hold
     * (every 460 build reads the heights through its companion) and the camera's 9:16 layout.
     */
    private fun cameraTypes(bundle: File): Set<String> {
        val types = FixtureDex.classesHolding(bundle, STATUS_BAR_CHANGED).map { it.type }.toSet()
        val holder = PatchContexts.of(FixtureDex.classes(bundle, types).values).let { _ -> findBarHeights() }.barHeightStores()[1].field.definingClass
        val kept = FixtureDex.classes(bundle, setOf(holder)).values.single().fields
            .filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.type.startsWith("L") && it.type != holder }.map { it.type }
        return types + holder + kept + CAMERA_LAYOUT
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference

    private fun Instruction.arguments(): List<Int> = when (this) {
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        else -> emptyList()
    }

    /** An extension without the status method fails at patch time, naming it, instead of going in and doing nothing. */
    @Test
    fun anExtensionWithoutTheStatusMethodRefuses() {
        val status = ExtensionDex.classDef(SETTINGS_STATUS)
        val without = ImmutableClassDef(
            status.type, status.accessFlags, status.superclass, status.interfaces, status.sourceFile, status.annotations,
            status.fields, status.methods.filterNot { it.name == "glassTabBar" },
        )
        val failure = assertThrows(PatchException::class.java) { glassTabBarPatch.execute(PatchContexts.of(listOf(without))) }
        assertTrue(failure.message, failure.message!!.contains("glassTabBar()"))
    }

    @Test
    fun eachDeclaredBuildDeclaresTheIds() {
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
    fun eachOtherBuildDeclaresTheIdsToo() {
        for (base in Fixtures.otherBuilds()) declares(base, base.parentFile.name)
    }

    /** The search tells a real id from one the build doesn't declare. */
    @Test
    fun anIdTheBuildDoesntDeclareIsMissing() {
        val wrong = ids.first() + "_hushgram"
        val table = ViewIdFixture.resourceTable(Fixtures.oneBuild())
        assertEquals(listOf(wrong), ViewIdFixture.missing(table, listOf(ids.first(), wrong)))
    }

    /** Only a whole id counts: the start of tab_bar_shadow is no id, though every byte of it is in the table. */
    @Test
    fun aPieceOfALongerIdIsMissing() {
        val shadow = ExtensionDex.stringConstant(glass, "TAB_BAR_SHADOW")
        val piece = shadow.dropLast(1)
        val table = ViewIdFixture.resourceTable(Fixtures.oneBuild())
        assertEquals(listOf(piece), ViewIdFixture.missing(table, listOf(shadow, piece)))
    }

    private fun declares(bundle: File, label: String) {
        assertEquals("$label: ids the build doesn't declare", emptyList<String>(), ViewIdFixture.missing(ViewIdFixture.resourceTable(bundle), ids))
    }

    private fun BytecodePatchContext.status(name: String): Int =
        (classDefBy(SETTINGS_STATUS).methods.first { it.name == name }.implementation!!.instructions.first() as NarrowLiteralInstruction).narrowLiteral
}
