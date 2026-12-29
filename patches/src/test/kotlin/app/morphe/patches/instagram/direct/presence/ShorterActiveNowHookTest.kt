/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.presence

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Shorter Active now (#683): on every declared build, each place the Active now limit of 390 seconds
 * comes from goes through the extension, and nothing else changes. Every 460 build loads it in each
 * check, which hands its copy over right after loading it. A build the patch can't read fails it
 * before an instruction changes.
 */
class ShorterActiveNowHookTest {
    @Test
    fun simpleModePicksThePatchSinceItsSwitchStartsOff() {
        assertTrue(shorterActiveNowPatch.default)
    }

    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(ACTIVE_NOW).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$ACTIVE_NOW->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$ACTIVE_NOW_WINDOW is not in the extension: $declared", ACTIVE_NOW_WINDOW in declared)
    }

    @Test
    fun everyBuildShortensTheLimit() {
        val checked = mutableListOf<String>()
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) checked += shortens(bundle, bundle.name)
        }
        for (base in Fixtures.otherBuilds()) checked += shortens(base, base.parentFile.name)
        assertTrue("no fixture was checked", checked.isNotEmpty())
    }

    @Test
    fun anExtensionWithoutTheHookFailsThePatch() {
        refuses(ACTIVE_NOW) { PatchContexts.of(emptyList()).let { _ -> findActiveNow() } }
    }

    @Test
    fun noPresenceTextMethodFailsThePatch() {
        refuses("found 0") { PatchContexts.of(listOf(ExtensionDex.classDef(ACTIVE_NOW))).let { _ -> findActiveNow() } }
    }

    /** A check that does something else between loading the limit and comparing it isn't the one the hook was written for. */
    @Test
    fun aCheckThatDoesNotCompareRightAwayFailsThePatch() {
        val (kept, targets) = firstOtherBuild("loads the limit in its checks") { it.checks.isNotEmpty() }
        val check = targets.checks.first()
        val context = PatchContexts.of(kept + ExtensionDex.classDef(ACTIVE_NOW))
        context.mutable(check.method).addInstructions(check.index + 1, "nop")
        refuses("as soon as it loads it") { findActiveNow() }
    }

    private val keptCache = mutableMapOf<File, List<ClassDef>>()

    /** The one build's classes that load the week limit or the Active now limit, plus nothing else. */
    private fun keptFrom(bundle: File): List<ClassDef> = keptCache.getOrPut(bundle) {
        val kept = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                if (classDef.methods.any { m -> m.code().any { (it as? WideLiteralInstruction)?.wideLiteral in listOf(WEEK_IN_MINUTES, LIMIT) } }) {
                    kept += ImmutableClassDef.of(classDef)
                }
            }
        }
        kept
    }

    private fun firstOtherBuild(what: String, form: (ActiveNowTargets) -> Boolean): Pair<List<ClassDef>, ActiveNowTargets> =
        (Fixtures.otherBuilds().ifEmpty { listOf(Fixtures.oneBuild()) }).asSequence()
            .map { keptFrom(it) }
            .map { kept -> kept to PatchContexts.of(kept + ExtensionDex.classDef(ACTIVE_NOW)).let { _ -> findActiveNow() } }
            .firstOrNull { form(it.second) } ?: throw AssertionError("no other build $what")

    private fun shortens(bundle: File, label: String): String {
        val kept = keptFrom(bundle)
        val context = PatchContexts.of(kept + ExtensionDex.classDef(ACTIVE_NOW))
        val targets = runCatching { findActiveNow() }.getOrElse { throw AssertionError("$label: ${it.message}", it) }

        // Read off the stock code apart from the finder. The presence text method loads the limit
        // itself. Every load of the limit as a long that a long compare takes right away, in a method
        // reading a long off an object, is a check.
        val text = kept.flatMap { it.methods }.single { it.isPresenceText() }
        assertTrue("$label: the text method reads no static long", text.code().none { it.opcode == Opcode.SGET_WIDE })
        val expected = kept.flatMap { it.methods }.flatMap { method -> method.limitCompares().map { method.key() to it } }
        assertEquals("$label: every check", expected.toSet(), targets.checks.map { it.method.key() to it.index }.toSet())
        assertTrue("$label: the text method is a check", expected.any { it.first == text.key() })

        val checked = targets.checks.map { it.method }.distinctBy { it.key() }
        val before = checked.associate { it.key() to context.mutable(it).code() }

        shortenActiveNow(targets)

        for (method in checked) {
            val where = "$label: ${method.key()}"
            val stock = before.getValue(method.key())
            val loads = stock.indices.filter { at -> expected.contains(method.key() to at) }
            val code = context.mutable(method).code()
            assertEquals("$where: two instructions per load", stock.size + 2 * loads.size, code.size)
            loads.forEachIndexed { n, load ->
                val at = load + 2 * n
                val pair = (stock[load] as OneRegisterInstruction).registerA
                assertEquals("$where: the load stays", stock[load].opcode, code[at].opcode)
                val call = code[at + 1] as RegisterRangeInstruction
                assertEquals("$where: the call", Opcode.INVOKE_STATIC_RANGE, call.opcode)
                assertEquals("$where: the hook", ACTIVE_NOW_WINDOW, call.reference())
                assertEquals("$where: on the limit's pair", pair to 2, call.startRegister to call.registerCount)
                assertEquals("$where: the answer", Opcode.MOVE_RESULT_WIDE, code[at + 2].opcode)
                assertEquals("$where: into the same pair", pair, (code[at + 2] as OneRegisterInstruction).registerA)
                assertEquals("$where: right before the compare", Opcode.CMP_LONG, code[at + 3].opcode)
            }
            val hooks = code.indices.filter { code[it].reference() == ACTIVE_NOW_WINDOW }
            val unhooked = code.filterIndexed { at, _ -> at !in hooks && at - 1 !in hooks }
            assertEquals("$where: the rest is Instagram's", stock.map { it.shape() }, unhooked.map { it.shape() })
        }
        val hooks = kept.flatMap { context.mutableClassDefBy(it.type).methods }.sumOf { method -> method.code().count { it.reference() == ACTIVE_NOW_WINDOW } }
        assertEquals("$label: a hook for each place the limit comes from", expected.size, hooks)
        return label
    }

    /** The patch refuses, for the reason given. */
    private fun refuses(reason: String, search: () -> Unit) {
        val refusal = assertThrows(PatchException::class.java) { search() }
        assertTrue("refused for another reason: ${refusal.message}", refusal.message.orEmpty().contains(reason))
    }

    private fun Method.isPresenceText(): Boolean {
        val wides = code().mapNotNull { (it as? WideLiteralInstruction)?.wideLiteral }
        return !AccessFlags.STATIC.isSet(accessFlags) && returnType == "Ljava/lang/String;" &&
            parameterTypes.map(Any::toString) == listOf("Landroid/content/res/Resources;", "Ljava/util/List;") &&
            WEEK_IN_MINUTES in wides && EIGHT_HOURS_IN_MINUTES in wides
    }

    /** Where this loads the limit as a long that a long compare takes right away, when it reads a long off an object. */
    private fun Method.limitCompares(): List<Int> {
        val code = code()
        if (code.none { it.opcode == Opcode.IGET_WIDE }) return emptyList()
        return code.indices.filter { at ->
            val load = code[at]
            val compare = code.getOrNull(at + 1) as? ThreeRegisterInstruction
            load.opcode in setOf(Opcode.CONST_WIDE_16, Opcode.CONST_WIDE_32, Opcode.CONST_WIDE) &&
                (load as WideLiteralInstruction).wideLiteral == LIMIT && compare?.opcode == Opcode.CMP_LONG &&
                (load as OneRegisterInstruction).registerA in listOf(compare.registerB, compare.registerC)
        }
    }

    private fun BytecodePatchContext.mutable(method: Method): MutableMethod =
        mutableClassDefBy(method.definingClass).methods.single { it.key() == method.key() }

    private fun Method.key() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"
    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()
    private fun Instruction.reference(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    /** What an instruction does, with a widened goto read as the goto it was. */
    private fun Instruction.shape(): Pair<Opcode, String?> = when (opcode) {
        Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
        else -> opcode
    } to reference()

    private companion object {
        /** Instagram's Active now limit in milliseconds, TimeUnit.SECONDS.toMillis(390). */
        val LIMIT = TimeUnit.SECONDS.toMillis(390)
    }
}
