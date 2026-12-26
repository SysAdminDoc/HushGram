/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.glass

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.reels.linktabbar.LINK_TAB_ROOT_HOOK
import app.morphe.patches.instagram.reels.profiletabbar.FEED_TAG
import app.morphe.patches.instagram.reels.profiletabbar.findTabHosts
import app.morphe.patches.instagram.reels.profiletabbar.findTabRootCheck
import app.morphe.patches.instagram.reels.profiletabbar.keepProfileAsTabRoot
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Glass tab bar keeps the pill on a reel or video opened from a Home post (#1063, #1210): in every build both tab
 * hosts let the extension answer their root check in the method deciding on the bar, chained with Keep the tab bar
 * on reel links' answer, and the extension's stub lists a host's screens the way the check does.
 */
class HomeReelPillHookTest {
    private fun bundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        return versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
    }

    /** The root check and the tab hosts, by the Home screen's tag they load, and [extra] classes. */
    private fun context(bundle: File, extra: List<ClassDef> = emptyList()): BytecodePatchContext =
        PatchContexts.of((FixtureDex.classesLoadingAny(bundle, setOf(FEED_TAG)) + extra).distinctBy { it.type })

    @Test
    fun theHookAndTheStubAreInTheExtension() {
        val hooks = ExtensionDex.classDef(HOME_REEL_PILL_HOOK.substringBefore("->")).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$HOME_REEL_PILL_HOOK is not in the extension: $hooks", HOME_REEL_PILL_HOOK.substringAfter("->") in hooks)
        assertEquals(1, ExtensionDex.classDef(HOME_REEL_PILL_TARGETS).methods.count { it.name == "fragments" && it.returnType == "Ljava/util/List;" })
    }

    @Test
    fun eachBuildLetsBothTabHostsKeepThePillOnAHomeReel() {
        var checked = 0
        for (bundle in bundles()) {
            val first = context(bundle)
            val check = first.findTabRootCheck()
            val manager = first.findTabHosts(check.method).map { it.manager }.distinctBy { it.toString() }.single()
            val owners = FixtureDex.classes(bundle, setOfNotNull(manager.definingClass, check.fragments.definingClass, check.store?.definingClass)).values.toList()
            val context = context(bundle, owners + ExtensionDex.classDef(HOME_REEL_PILL_TARGETS))
            val hosts = context.findTabHosts(context.findTabRootCheck().method)
            assertEquals("${bundle.name}: two hosts decide on the bar", 2, hosts.size)
            // Keep the tab bar on reel links goes in first in this run; the order doesn't change what each answers.
            hosts.forEach { context.keepProfileAsTabRoot(it, LINK_TAB_ROOT_HOOK) }

            assertTrue("${bundle.name}: the pill's part goes in", context.keepThePillOnHomeReelsOrWarn())

            for (host in hosts) {
                val method = context.mutableClassDefBy(host.method.definingClass).methods.first {
                    it.name == host.method.name && it.parameterTypes.map(CharSequence::toString) == host.method.parameterTypes.map(CharSequence::toString)
                }
                val code = method.code()
                assertEquals("${bundle.name}: the root check's answer is read", Opcode.MOVE_RESULT, code[host.hookAt - 1].opcode)
                assertEquals("${bundle.name}: the pill's hook follows the read", HOME_REEL_PILL_HOOK, code[host.hookAt].reference().toString())
                assertEquals("${bundle.name}: then the link's", LINK_TAB_ROOT_HOOK, code[host.hookAt + 2].reference().toString())
                assertEquals("${bundle.name}: asked once", 1, code.count { it.reference()?.toString() == HOME_REEL_PILL_HOOK })
                for (at in listOf(host.hookAt, host.hookAt + 2)) {
                    assertEquals(
                        "${bundle.name}: each hook is handed the answer and the host",
                        listOf(host.answer, method.implementation!!.registerCount - 1),
                        (code[at] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD) },
                    )
                    assertEquals("${bundle.name}: each hook's answer replaces it", host.answer, (code[at + 1] as OneRegisterInstruction).registerA)
                    assertEquals("${bundle.name}: and is read", Opcode.MOVE_RESULT, code[at + 1].opcode)
                }
                checked++
            }

            val stub = context.mutableClassDefBy(HOME_REEL_PILL_TARGETS).methods.single { it.name == "fragments" }.code()
            assertEquals(
                "${bundle.name}: the stub gets the host's manager, then its screens",
                listOf(manager.toString(), check.fragments.toString()),
                stub.filter { it.opcode == Opcode.INVOKE_VIRTUAL }.map { it.reference().toString() },
            )
            assertEquals("${bundle.name}: the list is returned", Opcode.RETURN_OBJECT, stub.last().opcode)
        }
        assertEquals("both hosts in every build", Fixtures.BUILDS * 2, checked)
    }

    /** A build whose hosts can't be found keeps the rest of the glass: the part says no instead of refusing the patch. */
    @Test
    fun aBuildWithoutTheHostsKeepsTheRestOfTheGlass() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(HOME_REEL_PILL_TARGETS)))
        assertFalse(context.keepThePillOnHomeReelsOrWarn())
        assertEquals(
            "the stub is left as it was",
            ExtensionDex.classDef(HOME_REEL_PILL_TARGETS).methods.single { it.name == "fragments" }.code().map { it.opcode },
            context.mutableClassDefBy(HOME_REEL_PILL_TARGETS).methods.single { it.name == "fragments" }.code().map { it.opcode },
        )
    }

    private fun Method.code(): List<Instruction> =
        implementation?.instructions?.toList().orEmpty().filter { it.opcode != Opcode.NOP }

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference
}
