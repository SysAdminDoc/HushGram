/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.fullscreen

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.glass.APPLY_TAB_BAR_STYLE
import app.morphe.patches.instagram.misc.glass.DARK_WINDOW_THEME
import app.morphe.patches.instagram.misc.glass.SOLID_BAR_HOOK
import app.morphe.patches.instagram.misc.glass.askBeforeTheSolidBar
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
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #1173: Light bars on Reels asks first in Instagram's dark look for the window and in its blend toward it. */
class ReelsLightBarsHookTest {
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(REELS_LIGHT_BARS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$KEEP_LIGHT_HOOK is not in the extension: $declared", KEEP_LIGHT_HOOK.substringAfter("->") in declared)
        assertTrue("$KEEP_DARK_HOOK is not in the extension: $declared", KEEP_DARK_HOOK.substringAfter("->") in declared)
    }

    /**
     * In each build the dark look and the blend each ask the extension first, with the activity, the fragment
     * and whether that fragment is the Reels tab, the class whose onResume asks setDarkTheme, and return on a
     * yes. Nothing else changes, and Glass tab bar's ask in the same dark look still goes in after it.
     */
    @Test
    fun eachBuildAsksFirstInTheDarkLookAndTheBlend() {
        for (bundle in declaredBundles() + Fixtures.otherBuilds()) {
            val label = if (bundle.extension == "apks") bundle.name else bundle.parentFile.name
            val classes = lightClasses(bundle)
            val context = PatchContexts.of(classes)
            val stock = classes.flatMap { it.methods }.associate { it.key() to it.code().size }

            val found = findReelsDarkLook()
            assertTrue("$label: the tab is one of the classes read", classes.any { it.type == found.tab })
            assertTrue("$label: the tab isn't the helper", found.tab != found.look.definingClass)
            keepReelsLight(found)
            askBeforeTheSolidBar()

            val changed = classes.flatMap { context.mutableClassDefBy(it.type).methods }.filter { it.code().size != stock[it.key()] }
            assertEquals("$label: the dark look and the blend, both in the helper", 2, changed.size)
            assertEquals("$label: one helper", 1, changed.map { it.definingClass }.distinct().size)
            val look = changed.single { it.parameterTypes.map(Any::toString) == DARK_LOOK }
            val blend = changed.single { it !== look }
            assertTrue("$label: the dark look is static", AccessFlags.STATIC.isSet(look.accessFlags))
            assertEquals("$label: the blend takes a float after the leads", DARK_LOOK_LEADS + "F", blend.parameterTypes.take(4).map(Any::toString))
            assertEquals("$label: Glass tab bar's ask stays in the dark look", 1, look.code().count { it.reference()?.toString() == SOLID_BAR_HOOK })
            assertEquals("$label: five more in the dark look, two of them Glass tab bar's", stock.getValue(look.key()) + 7, look.code().size)
            assertEquals("$label: five more in the blend", stock.getValue(blend.key()) + 5, blend.code().size)

            for (method in listOf(look, blend)) {
                val what = "$label: ${method.definingClass}->${method.name}"
                val code = method.code()
                // Every parameter here takes one register, so the activity sits as many registers from the end as there are.
                val activity = method.implementation!!.registerCount - method.parameterTypes.size
                val fragment = activity + 1
                assertEquals("$what: is the fragment the tab", Opcode.INSTANCE_OF, code[0].opcode)
                assertEquals(what, 0, (code[0] as TwoRegisterInstruction).registerA)
                assertEquals("$what: the fragment", fragment, (code[0] as TwoRegisterInstruction).registerB)
                assertEquals("$what: the tab", found.tab, ((code[0] as ReferenceInstruction).reference as TypeReference).type)
                assertEquals("$what: the ask", KEEP_LIGHT_HOOK, code[1].reference().toString())
                assertEquals("$what: the activity, the fragment and the answer", listOf(activity, fragment, 0), (code[1] as FiveRegisterInstruction).let {
                    listOf(it.registerC, it.registerD, it.registerE).take(it.registerCount)
                })
                assertEquals(what, listOf(Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.RETURN_VOID), code.subList(2, 5).map { it.opcode })
                assertEquals(what, 0, (code[3] as OneRegisterInstruction).registerA)
                assertEquals("$what: asked once", 1, code.count { it.reference()?.toString() == KEEP_LIGHT_HOOK })
            }
        }
    }

    /** A dark look something jumps to the start of, or a build with no Reels tab trace, refuses rather than guess. */
    @Test
    fun aMovedDarkLookRefuses() {
        val classes = lightClasses(declaredBundles().first())
        val jumped = PatchContexts.of(classes)
        val found = findReelsDarkLook()
        val look = jumped.mutableClassDefBy(found.look.definingClass).methods.single { it.key() == found.look.key() }
        look.addInstructions(1, "goto :start", ExternalLabel("start", look.getInstruction(0)))
        refuses("jumps to its first instruction") { keepReelsLight(findReelsDarkLook()) }
        val noTab = PatchContexts.of(classes.filter { it.type != found.tab })
        refuses("loading \"$REELS_TAB_RESUME\"") { findReelsDarkLook() }
        val noHelper = PatchContexts.of(classes.filter { it.type != found.look.definingClass })
        refuses("loading \"$DARK_WINDOW_THEME\"") { findReelsDarkLook() }
        assertFalse("a build that refuses goes in without the hooks", PatchContexts.of(classes.filter { it.type != found.tab }).let { _ -> addReelsLightBars() })
    }

    /**
     * In each build of the declared version the main activity's resume and the static copy of it each ask the extension
     * with the activity right before the call whose answer their theme branch tests, and on a yes go on
     * right after the navigation bar's call, past the status bar's color and icons. Nothing else changes,
     * and the contract rules pick both copies.
     */
    @Test
    fun eachBuildKeepsReelsDarkThroughTheResume() {
        val contracts = File("../scripts/injected-mutation-contracts.txt").takeIf { it.isFile } ?: File("scripts/injected-mutation-contracts.txt")
        for (rule in DARK_RULES) assertTrue("no rule: $rule", contracts.readLines().any { it.trim() == rule })
        val builds = declaredBundles() + Fixtures.otherBuilds()
        assertEquals("every build of the declared version", Fixtures.BUILDS, builds.size)
        for (bundle in builds) {
            val label = if (bundle.extension == "apks") bundle.name else bundle.parentFile.name
            val classes = resumeClasses(bundle)
            val context = PatchContexts.of(classes)
            val stock = classes.flatMap { it.methods }.associate { it.key() to it.code() }

            val found = findResumeBars()
            assertEquals("$label: the resume and its static copy", 2, found.size)
            assertEquals("$label: one of them static", 1, found.count { AccessFlags.STATIC.isSet(it.method.accessFlags) })
            assertTrue("$label: the asks go in", keepReelsDarkOnResume())

            val changed = classes.flatMap { context.mutableClassDefBy(it.type).methods }.filter { it.code().size != stock.getValue(it.key()).size }
            assertEquals("$label: both copies and nothing else", found.map { it.method.key() }.toSet(), changed.map { it.key() }.toSet())
            for (bars in found) {
                val method = changed.single { it.key() == bars.method.key() }
                val what = "$label: ${method.key()}"
                val code = method.code()
                val before = stock.getValue(method.key())
                assertEquals("$what: three more", before.size + 3, code.size)
                assertEquals("$what: the rest as it was", before.map { it.opcode }, (code.take(bars.ask) + code.drop(bars.ask + 3)).map { it.opcode })
                assertEquals("$what: the ask", KEEP_DARK_HOOK, code[bars.ask].reference().toString())
                val ask = code[bars.ask] as RegisterRangeInstruction
                assertEquals("$what: with the activity alone", listOf(bars.activity, 1), listOf(ask.startRegister, ask.registerCount))
                assertEquals(what, listOf(Opcode.MOVE_RESULT, Opcode.IF_NEZ), code.subList(bars.ask + 1, bars.ask + 3).map { it.opcode })
                val answer = (code[bars.ask + 1] as OneRegisterInstruction).registerA
                assertEquals("$what: the answer tested", answer, (code[bars.ask + 2] as OneRegisterInstruction).registerA)
                assertTrue("$what: the answer in a local", answer < method.implementation!!.registerCount - method.parameterTypes.size - (if (AccessFlags.STATIC.isSet(method.accessFlags)) 0 else 1))
                val after = (code[bars.ask + 2] as BuilderOffsetInstruction).target.location.index
                assertEquals("$what: a yes goes on right after the navigation bar's call", bars.after + 3, after)
                val nav = code[after - 1].reference() as MethodReference
                val icons = code[after - 2].reference() as MethodReference
                val color = code[after - 3].reference() as MethodReference
                assertEquals("$what: the navigation bar takes the activity", listOf("Landroid/app/Activity;"), nav.parameterTypes.map(Any::toString))
                assertEquals("$what: the icons", listOf("Landroid/app/Activity;", "Z"), icons.parameterTypes.map(Any::toString))
                assertEquals("$what: the color", listOf("Landroid/app/Activity;", "I"), color.parameterTypes.map(Any::toString))
                assertEquals("$what: one status bar helper", color.definingClass, icons.definingClass)
                assertEquals("$what: the stock call is next", before[bars.ask].reference().toString(), code[bars.ask + 3].reference().toString())
                assertEquals("$what: asked once", 1, code.count { it.reference()?.toString() == KEEP_DARK_HOOK })
            }
            // What the contract rules pick: the instance (LX/*;)V and the static (LX/*;InstagramMainActivity)V holding the trace.
            val holders = FixtureDex.classesHolding(bundle, MAIN_RESUME).flatMap { it.methods }.filter { method ->
                method.returnType == "V" && method.code().any { (it.reference() as? StringReference)?.string == MAIN_RESUME }
            }
            val picked = holders.filter { method ->
                val types = method.parameterTypes.map(Any::toString)
                if (AccessFlags.STATIC.isSet(method.accessFlags)) types.size == 2 && types[0].startsWith("LX/") && types[1] == MAIN_ACTIVITY
                else types.size == 1 && types[0].startsWith("LX/")
            }.map { it.key() }
            assertEquals("$label: the rules pick the two copies alone", found.map { it.method.key() }.sorted(), picked.sorted())
        }
    }

    /** A build whose status bar helper can't be told refuses the resume's asks and leaves the rest. */
    @Test
    fun aResumeWithoutTheStatusBarHelperGoesInWithoutTheAsks() {
        val bundle = declaredBundles().first()
        val all = resumeClasses(bundle)
        val helpers = all.filter { it.type != MAIN_ACTIVITY && it.methods.any { method ->
            method.code().any { (it as? NarrowLiteralInstruction)?.narrowLiteral == WINDOW_LIGHT_STATUS_BAR }
        } }.map { it.type }.toSet()
        assertTrue("the status bar helper is read", helpers.isNotEmpty())
        val classes = all.filter { it.type !in helpers }
        val context = PatchContexts.of(classes)
        val stock = classes.flatMap { it.methods }.associate { it.key() to it.code().size }
        val failure = assertThrows(PatchException::class.java) { findResumeBars() }
        assertTrue(failure.message, failure.message!!.startsWith("Dark bars on Reels: ") && "setting the status bar" in failure.message!!)
        assertFalse("no asks", keepReelsDarkOnResume())
        assertTrue("nothing changes", classes.flatMap { context.mutableClassDefBy(it.type).methods }.all { it.code().size == stock[it.key()] })
    }

    /** The main activity, the string pools it asks and the classes its resume calls statically with the activity and a color. */
    private fun resumeClasses(bundle: File): List<ClassDef> {
        val main = FixtureDex.classesLoading(bundle, MAIN_RESUME)
        assertTrue("the main activity loads $MAIN_RESUME", main.any { it.type == MAIN_ACTIVITY })
        val helpers = main.flatMap { it.methods }.flatMap { it.code() }.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
            .filter { it.parameterTypes.map(Any::toString) == listOf("Landroid/app/Activity;", "I") }.map { it.definingClass }.toSet()
        return FixtureDex.withStringPools(bundle, (main + FixtureDex.classes(bundle, helpers - main.map { it.type }.toSet()).values).distinctBy { it.type })
    }

    private fun refuses(why: String, run: () -> Unit) {
        val failure = assertThrows(PatchException::class.java) { run() }
        assertTrue(failure.message, failure.message!!.startsWith("Light bars on Reels: ") && why in failure.message!!)
    }

    /** The helper turning the window dark, the Reels tab, and what Glass tab bar's ask in the same method reads. */
    private fun lightClasses(bundle: File): List<ClassDef> {
        val loading = (FixtureDex.classesLoading(bundle, DARK_WINDOW_THEME) + FixtureDex.classesLoading(bundle, REELS_TAB_RESUME) +
            FixtureDex.classesLoading(bundle, APPLY_TAB_BAR_STYLE)).distinctBy { it.type }
        val styles = loading.flatMap { it.methods }.filter { method ->
            method.code().any { it.reference()?.toString() == APPLY_TAB_BAR_STYLE }
        }.map { it.parameterTypes.last().toString() }.toSet()
        return loading + FixtureDex.classes(bundle, styles).values
    }

    private fun declaredBundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
        assertEquals("a declared build has no fixture", versions, versions.filter { v -> bundles.any { it.name.contains("-$v-") } }.toSet())
        return bundles
    }

    private companion object {
        val DARK_RULES = listOf(
            "once-call $KEEP_DARK_HOOK in instance (LX/*;)V holding $MAIN_RESUME",
            "once-call $KEEP_DARK_HOOK in static (LX/*;$MAIN_ACTIVITY)V holding $MAIN_RESUME",
        )
    }

    private fun Method.key() = "$definingClass->$name(${parameterTypes.joinToString("")})"

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference
}
