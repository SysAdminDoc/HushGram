/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.switcheraccounts

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hide accounts from the switcher (#1277): on each declared build the switcher's list and map of
 * accounts pass through the extension at every return, and the older picker hands over its users as
 * it stores them, with the username stub reading the User model.
 */
class SwitcherAccountsPatchTest {
    @Test
    fun eachDeclaredBuildHandsTheSwitchersAccountsOver() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        for (bundle in bundles) {
            val name = bundle.parentFile.name + "/" + bundle.name
            val loading = FixtureDex.classesLoadingAny(bundle, setOf(SHARED_SIGNED_OUT, PICKER_USERS)) { it.type == ACCOUNT_INFO }
            val slice = FixtureDex.completeSlice(FixtureDex.withStringPools(bundle, loading) + ExtensionDex.classDef(SWITCHER_ACCOUNTS))
            val context = PatchContexts.of(slice)
            val targets = try { findSwitcherAccounts() } catch (e: PatchException) { throw AssertionError("$name: ${e.message}", e) }
            val picker = targets.picker
            assertNotNull("$name: the older account picker is found", picker)
            hideSwitcherAccounts(targets)

            for ((method, hook) in listOf(targets.list to SWITCHER_LIST, targets.map to SWITCHER_MAP)) {
                val code = context.code(method)
                val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
                assertTrue("$name ${method.name}: returns", returns.isNotEmpty())
                for (at in returns) {
                    assertEquals("$name ${method.name}: the hook right before each return", hook, code[at - 2].referenceText())
                    assertEquals("$name ${method.name}: its answer is returned", Opcode.MOVE_RESULT_OBJECT, code[at - 1].opcode)
                }
                assertEquals("$name ${method.name}: one call per return", returns.size, code.count { it.referenceText() == hook })
            }

            val create = context.code(picker!!.method)
            val call = create.indexOfFirst { it.referenceText() == SWITCHER_USERS }
            assertEquals("$name: the users go over right after they're stored", Opcode.IPUT_OBJECT, create[call - 1].opcode)
            assertEquals("$name: the LinkedList itself", picker.register, (create[call] as RegisterRangeInstruction).startRegister)
            assertEquals("$name: one call", 1, create.count { it.referenceText() == SWITCHER_USERS })

            val user = FixtureDex.models(bundle).user
            val stub = context.mutableClassDefBy(SWITCHER_ACCOUNTS).methods.single { it.name == "username" }.code()
            assertTrue("$name: the username stub reads the User model",
                stub.any { it.referenceText()?.let { text -> text.startsWith("$user->") && text.endsWith("()Ljava/lang/String;") } == true })
        }
        assertEquals("every build is read", Fixtures.BUILDS, bundles.size)
    }

    /** The hooks the patch writes are in the SwitcherAccounts the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(SWITCHER_ACCOUNTS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(SWITCHER_LIST, SWITCHER_MAP, SWITCHER_USERS)) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    private fun app.morphe.patcher.patch.BytecodePatchContext.code(method: Method): List<Instruction> =
        mutableClassDefBy(method.definingClass).methods.single {
            it.name == method.name && it.returnType == method.returnType &&
                it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
        }.code()

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()
}
