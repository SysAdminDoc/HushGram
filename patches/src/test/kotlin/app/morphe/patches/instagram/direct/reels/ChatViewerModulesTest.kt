/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.reels

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A reel tapped in a chat that has a Blend opens in a viewer named like the Blend's (#982), so the
 * viewer's analytics module hands the extension the module name it built, with its config, right
 * before keeping it, and the reel filters leave that viewer alone.
 */
class ChatViewerModulesTest {
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(VIEWER_CHAT).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$CHAT_MODULE_BUILT is not in the extension: $declared", CHAT_MODULE_BUILT.substringAfter("->") in declared)
        assertTrue("fromChat(Ljava/lang/String;)Z is not in the extension: $declared", "fromChat(Ljava/lang/String;)Z" in declared)
    }

    @Test
    fun eachDeclaredBuildTellsTheNameItKeeps() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                tells(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildTellsItToo() {
        for (base in Fixtures.otherBuilds()) tells(base, base.parentFile.name)
    }

    private fun tells(bundle: File, label: String) {
        val loading = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, HOMECOMING_MODULE))
        val context = PatchContexts.of(loading + ImmutableClassDef.of(ExtensionDex.classDef(VIEWER_CHAT)))

        val found = context.findViewerModuleStore()
        assertEquals("$label: the module name's builder", "getModuleName", found.method.name)
        val stock = found.method.code()
        assertEquals("$label: the name is kept in a text field", Opcode.IPUT_OBJECT, stock[found.store].opcode)
        assertEquals("$label: and answered", Opcode.RETURN_OBJECT, stock[found.store + 1].opcode)
        val landings = landings(stock)
        val onStore = landings.count { it == found.store }
        assertTrue("$label: the ways to the store jump onto it", onStore > 0)

        context.keepChatViewerModules(found)
        val patched = context.mutableClassDefBy(found.method.definingClass).methods
            .single { it.name == found.method.name && it.parameterTypes.isEmpty() && it.returnType == found.method.returnType }.code()
        assertEquals("$label: only the hook was added", stock.size + 2, patched.size)
        val read = patched[found.store]
        assertEquals("$label: the config is read first", Opcode.IGET_OBJECT, read.opcode)
        assertEquals("$label: the viewer's config", found.config, read.text())
        assertEquals("$label: from the name's holder", found.holder, (read as TwoRegisterInstruction).registerB)
        val free = (read as OneRegisterInstruction).registerA
        assertTrue("$label: into a local that isn't the name or its holder", free != found.module && free != found.holder && free <= 15)
        val call = patched[found.store + 1]
        assertEquals("$label: then the hook", CHAT_MODULE_BUILT, call.text())
        assertEquals("$label: with the name and the config", listOf(found.module, free), (call as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD) })
        assertEquals("$label: one call", 1, patched.count { it.text() == CHAT_MODULE_BUILT })
        assertEquals("$label: Instagram's store follows", "${stock[found.store].text()}", patched[found.store + 2].text())
        assertEquals("$label: and its answer", Opcode.RETURN_OBJECT, patched[found.store + 3].opcode)

        val after = landings(patched)
        assertEquals("$label: every jump to the store lands on the hook", onStore, after.count { it == found.store })
        assertEquals("$label: none skips it", 0, after.count { it == found.store + 2 })
    }

    /** The instruction each branch and goto of [code] lands on, by index. */
    private fun landings(code: List<Instruction>): List<Int> {
        val address = IntArray(code.size + 1)
        code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
        return code.indices.filter { code[it] is OffsetInstruction && code[it].opcode != Opcode.FILL_ARRAY_DATA && code[it].opcode != Opcode.PACKED_SWITCH && code[it].opcode != Opcode.SPARSE_SWITCH }
            .map { at -> address.indexOf(address[at] + (code[at] as OffsetInstruction).codeOffset) }
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.text(): String? = (this as? ReferenceInstruction)?.reference?.toString()
}
