/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.hold

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.download.video.RESTING_SPEED
import app.morphe.patches.instagram.feed.seekbar.COVER_REPORT
import app.morphe.patches.instagram.feed.seekbar.FEED_PROGRESS
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Speed button on feed videos (#976): what Hold for 2x on feed videos finds and writes for it. */
class HoldFeedVideoSpeedButtonHookTest {
    /** The hook, the stubs and the status the patch writes are in the extension the bundle ships. */
    @Test
    fun theHookTheStubsAndTheStatusAreInTheExtension() {
        val button = ExtensionDex.classDef(FEED_SPEED_BUTTON).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$SPEED_PROGRESS is not in the extension: $button", SPEED_PROGRESS.substringAfter("->") in button)
        val stubs = ExtensionDex.classDef(FEED_SPEED_READER).methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { it.name to "(${it.parameterTypes.joinToString("")})${it.returnType}" }
        FEED_SPEED_STUBS.forEach { assertTrue("$it is not a stub: $stubs", it in stubs) }
        assertTrue(ExtensionDex.classDef(SETTINGS_STATUS).methods.any { it.name == FEED_SPEED_STATUS && it.returnType == "Z" })
    }

    /**
     * In each declared build the speed reset's setter and the player's progress callback are found, every stub is
     * filled, and the callback hands the player on once. On 460.0.0.45.74's arm64 build 386614099 the reset reads
     * 03kF.A00 and 05Wb.A0G and calls 05Xc.A0Z(1.0f), and the post is 02S9.A03.
     */
    @Test
    fun eachDeclaredBuildFindsTheSetterAndHooksThePlayer() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    /**
     * Whichever of Seek bar on feed videos and this patch goes in first, the seek bar's call comes first in the
     * callback and the button's right after it, on the same register, as the contract's next-call rule says.
     */
    @Test
    fun theButtonsCallComesRightAfterTheSeekBarsEitherWay() {
        val bundle = declaredBundles().first()
        for (seekFirst in listOf(true, false)) {
            val what = if (seekFirst) "the seek bar first" else "the button first"
            val context = PatchContexts.of(classes(bundle))
            val sites = context.findFeedSpeedButton(lockOf(context))
            if (seekFirst) seekBar(context, sites)
            context.hookFeedSpeedButton(sites)
            if (!seekFirst) seekBar(context, sites)
            val callback = callback(context, sites)
            val code = callback.code()
            val p0 = callback.implementation!!.registerCount - 4
            assertEquals("$what: the seek bar's call first", FEED_PROGRESS, code[0].method()?.toString())
            assertEquals("$what: the button's right after it", SPEED_PROGRESS, code[1].method()?.toString())
            assertEquals("$what: on the player", p0, (code[1] as RegisterRangeInstruction).startRegister)
            assertEquals("$what: one register", 1, (code[1] as RegisterRangeInstruction).registerCount)
            assertEquals("$what: once", 1, code.count { it.method()?.toString() == SPEED_PROGRESS })
        }
    }

    /**
     * Download any video, which the patcher runs first, asks what speed to go back to between the reset's 1.0f and
     * its call of the setter, as its Playback speed row writes it. The button finds the same sites past that question
     * instead of going in without the button.
     */
    @Test
    fun theButtonFindsTheSetterPastDownloadAnyVideosQuestion() {
        val context = PatchContexts.of(classes(declaredBundles().first()))
        val lock = lockOf(context)
        val stock = context.findFeedSpeedButton(lock)
        val reset = context.mutableClassDefBy(lock.reset.substringBefore("->")).methods.single {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == lock.reset
        }
        val at = reset.code().indexOfFirst { it.method()?.toString() == stock.setter.toString() }
        val speed = (reset.code()[at] as FiveRegisterInstruction).registerD
        reset.addInstructions(
            at,
            """
                invoke-static { p0, v$speed }, $RESTING_SPEED
                move-result v$speed
            """,
        )
        val asked = context.findFeedSpeedButton(lock)
        assertEquals(
            "the player, its callback, the controller, the core and the setter",
            listOf(stock.player, stock.progress, stock.controller.toString(), stock.core.toString(), stock.setter.toString()),
            listOf(asked.player, asked.progress, asked.controller.toString(), asked.core.toString(), asked.setter.toString()),
        )
    }

    /** A second run finds its own call and refuses instead of handing the callback over twice. */
    @Test
    fun aSecondRunRefuses() {
        val context = PatchContexts.of(classes(declaredBundles().first()))
        context.hookFeedSpeedButton(context.findFeedSpeedButton(lockOf(context)))
        val failure = assertThrows(PatchException::class.java) { context.findFeedSpeedButton(lockOf(context)) }
        assertTrue(failure.message, failure.message!!.contains("already calls $FEED_SPEED_BUTTON"))
    }

    /**
     * Without the reader's stubs the patch goes in without the button: nothing is written to the player and the
     * status stays off, so the switch isn't offered. With them the status answers yes.
     */
    @Test
    fun aBuildWithoutWhatTheButtonNeedsGoesInWithoutIt() {
        val bundle = declaredBundles().first()
        val bare = PatchContexts.of(classes(bundle).filter { it.type != FEED_SPEED_READER })
        val stock = callbackOf(bare).code()
        bare.addFeedSpeedButtonWhereItFits(lockOf(bare))
        assertEquals("the callback stays as it was", stock.size, callbackOf(bare).code().size)
        assertEquals("the status stays off", 0, statusAnswer(bare))

        val whole = PatchContexts.of(classes(bundle))
        whole.addFeedSpeedButtonWhereItFits(lockOf(whole))
        assertEquals("the status is on", 1, statusAnswer(whole))
        assertEquals("the callback hands on once", 1, callbackOf(whole).code().count { it.method()?.toString() == SPEED_PROGRESS })
    }

    private fun builds(bundle: File, label: String) {
        val classes = classes(bundle)
        val context = PatchContexts.of(classes)
        val sites = context.findFeedSpeedButton(lockOf(context))
        if (label.contains("386614099")) {
            assertEquals(
                "$label: the player, its callback, the controller, the core, the setter and the post",
                listOf(
                    "LX/03kF;", "G8V", "LX/03kF;->A00:LX/05Wb;", "LX/05Wb;->A0G:LX/05Xc;", "LX/05Xc;->A0Z(F)V",
                    "LX/02S9;->A03:Ljava/lang/Object;", "LX/0Ha2;->CG5()Landroid/view/View;",
                ),
                listOf(
                    sites.player, sites.progress, sites.controller.toString(), sites.core.toString(), sites.setter.toString(),
                    sites.media.toString(), sites.view.toString(),
                ),
            )
        }
        val stock = classes.single { it.type == sites.player }.methods.single { it.name == sites.progress && it.isCallback() }.code()
        context.hookFeedSpeedButton(sites)
        val hooked = callback(context, sites).code()
        assertEquals("$label: the callback grows by the one call", stock.size + 1, hooked.size)
        assertEquals("$label: the callback hands on first thing", Opcode.INVOKE_STATIC_RANGE, hooked.first().opcode)
        assertEquals("$label: the callback hands on to the button", SPEED_PROGRESS, hooked.first().method()?.toString())

        val reader = context.mutableClassDefBy(FEED_SPEED_READER)
        fun stub(name: String) = reader.methods.single { it.name == name }.code()
        for (name in listOf("view", "media", "setSpeed", "adDetailsOf")) {
            assertEquals("$label: $name is filled", Opcode.CHECK_CAST, stub(name).first().opcode)
        }
        assertEquals("$label: the view stub asks the holder", listOf(sites.view.toString()), stub("view").mapNotNull { it.method()?.toString() })
        assertEquals("$label: the speed stub calls the setter", listOf(sites.setter.toString()), stub("setSpeed").mapNotNull { it.method()?.toString() })
        assertEquals(
            "$label: the speed stub reads the controller, then the core",
            listOf(sites.controller.toString(), sites.core.toString()),
            stub("setSpeed").mapNotNull { it.field()?.toString() },
        )
        assertEquals(
            "$label: the media stub reads the item, then its post",
            listOf(sites.item.toString(), sites.media.toString()),
            stub("media").mapNotNull { it.field()?.toString() },
        )
        assertEquals("$label: the ad stub asks the post", listOf(sites.adDetails), stub("adDetailsOf").mapNotNull { it.method()?.toString() })
    }

    /** What the lock finds of the reset: the one static (object, boolean) boolean method loading the reset's tag. */
    private fun lockOf(context: BytecodePatchContext): FeedLock {
        val resets = mutableListOf<Method>()
        context.classDefForEach { classDef ->
            classDef.methods.filterTo(resets) {
                AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "Z" && it.parameterTypes.size == 2 &&
                    it.parameterTypes[1].toString() == "Z" && it.implementation != null && context.loadsString(it, SPEED_RESET_TAG)
            }
        }
        val reset = resets.single()
        val text = "${reset.definingClass}->${reset.name}(${reset.parameterTypes.joinToString("")})${reset.returnType}"
        return FeedLock(reset, reset, text, "", null)
    }

    /** The seek bar's own hand-off, first thing in the callback, as its patch writes it. */
    private fun seekBar(context: BytecodePatchContext, sites: FeedSpeedSites) {
        callback(context, sites).addInstructions(0, "invoke-static/range { p0 .. p2 }, $FEED_PROGRESS")
    }

    private fun callback(context: BytecodePatchContext, sites: FeedSpeedSites) =
        context.mutableClassDefBy(sites.player).methods.single { it.name == sites.progress && it.isCallback(holding = false) }

    private fun callbackOf(context: BytecodePatchContext): Method {
        val found = mutableListOf<Method>()
        context.classDefForEach { classDef -> classDef.methods.filterTo(found) { it.isCallback() } }
        val method = found.single()
        return context.mutableClassDefBy(method.definingClass).methods.single { it.name == method.name && it.isCallback(holding = false) }
    }

    /** What SettingsStatus.feedSpeedButton() answers: 1 once the patch turned it on, else 0. */
    private fun statusAnswer(context: BytecodePatchContext): Int {
        val code = context.mutableClassDefBy(SETTINGS_STATUS).methods.single { it.name == FEED_SPEED_STATUS }.code()
        return (code.first { it is NarrowLiteralInstruction } as NarrowLiteralInstruction).narrowLiteral
    }

    private fun declaredBundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        return versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
            .also { assertTrue("no declared build has a fixture", it.isNotEmpty()) }
    }

    /**
     * The classes loading the reset's tag, every class the reset and the player's callback name, Media, their string
     * pools, and the extension's reader, button and SettingsStatus.
     */
    private fun classes(bundle: File): List<ClassDef> {
        val media = FixtureDex.models(bundle).media
        val tagged = FixtureDex.classesLoading(bundle, SPEED_RESET_TAG)
        assertTrue("${bundle.name}: no class loads \"$SPEED_RESET_TAG\"", tagged.isNotEmpty())
        val named = tagged.flatMap { it.methods }.flatMap { it.code() }.flatMap { it.typesNamed() }.toMutableSet()
        val first = FixtureDex.classes(bundle, named)
        val callbacks = first.values.flatMap { it.methods }.filter { it.isCallback() }
        named += callbacks.flatMap { it.code() }.flatMap { it.typesNamed() }
        named += media
        val have = tagged.map { it.type }.toSet()
        val found = tagged + FixtureDex.classes(bundle, named - have).values
        return FixtureDex.withStringPools(bundle, found.distinctBy { it.type }) +
            ExtensionDex.classDef(FEED_SPEED_READER) + ExtensionDex.classDef(FEED_SPEED_BUTTON) + ExtensionDex.classDef(SETTINGS_STATUS)
    }

    private fun Instruction.typesNamed(): List<String> = when (val reference = (this as? ReferenceInstruction)?.reference) {
        is FieldReference -> listOf(reference.definingClass, reference.type)
        is MethodReference -> listOf(reference.definingClass)
        is TypeReference -> listOf(reference.type)
        else -> emptyList()
    }.filter { it.startsWith("L") }

    private fun Method.isCallback(holding: Boolean = true): Boolean =
        !AccessFlags.STATIC.isSet(accessFlags) && returnType == "V" && parameterTypes.joinToString("") == "IIZ" &&
            (!holding || code().any { (it as? ReferenceInstruction)?.reference.let { r -> r is StringReference && r.string == COVER_REPORT } })

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.method(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.field(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference
}
