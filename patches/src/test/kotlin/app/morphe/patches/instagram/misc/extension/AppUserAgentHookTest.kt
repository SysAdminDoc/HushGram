/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.extension

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The extension's AppUserAgent.fromApp answers Instagram's own User-Agent on every declared build:
 * its body calls the getter Instagram keeps the built string in, the one whose answer the app hands
 * its network stack, and a build where none can be found keeps the stub's null with a warning.
 */
class AppUserAgentHookTest {
    @Test
    fun theStubIsInTheExtension() {
        val stub = ExtensionDex.classDef(APP_USER_AGENT).methods.single { it.name == APP_USER_AGENT_READ }
        assertTrue("not public static", AccessFlags.PUBLIC.isSet(stub.accessFlags) && AccessFlags.STATIC.isSet(stub.accessFlags))
        assertEquals("()Ljava/lang/String;", "(${stub.parameterTypes.joinToString("")})${stub.returnType}")
        assertTrue("the stub isn't a null as built", stub.code().none { it.opcode == Opcode.INVOKE_STATIC })
    }

    @Test
    fun aBuildWithoutTheBuilderKeepsTheStub() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(APP_USER_AGENT)))
        val warnings = PatchLogCapture.warnings { context.handTheExtensionInstagramsUserAgent() }
        val stub = context.mutableClassDefBy(APP_USER_AGENT).methods.single { it.name == APP_USER_AGENT_READ }
        assertTrue("the stub was written", stub.code().none { it.opcode == Opcode.INVOKE_STATIC })
        assertTrue("no warning: $warnings", warnings.any { "without Instagram's User-Agent" in it })
    }

    @Test
    fun eachDeclaredBuildReadsInstagramsUserAgent() {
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

    @Test
    fun eachOtherBuildReadsInstagramsUserAgentToo() {
        val bases = Fixtures.otherBuilds()
        assertEquals(Fixtures.OTHER_BUILDS, bases.size)
        for (base in bases) builds(base, base.parentFile.name)
    }

    /**
     * The stub calls the getter taking nothing that keeps the builder's string in its class, and
     * returns its answer; and that getter's answer is what Instagram hands the native network stack's
     * holder as it builds it, the string every request of the app's goes out with.
     */
    private fun builds(bundle: File, label: String) {
        val holders = FixtureDex.classesLoading(bundle, USER_AGENT_FORMAT)
        val builder = PatchContexts.of(FixtureDex.withStringPools(bundle, holders)).userAgentBuilder()
            ?: throw AssertionError("$label: no User-Agent builder")
        val callers = FixtureDex.methodsWhere(bundle, { dex -> dex.methodSection.any { it.definingClass == builder.definingClass && it.name == builder.name } }) {
            it.invokes(builder.definingClass, builder.name)
        }.map { it.definingClass }.toSet()
        val classes = holders + FixtureDex.classes(bundle, callers - holders.map { it.type }.toSet()).values
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, classes) + ExtensionDex.classDef(APP_USER_AGENT))

        context.handTheExtensionInstagramsUserAgent()

        val code = context.mutableClassDefBy(APP_USER_AGENT).methods.single { it.name == APP_USER_AGENT_READ }.code()
        assertEquals("$label: the body", listOf(Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT),
            code.take(3).map { it.opcode })
        val getter = (code[0] as ReferenceInstruction).reference as MethodReference
        assertEquals("$label: the getter takes nothing", 0, getter.parameterTypes.size)
        val kept = classes.single { it.type == getter.definingClass }.methods.single { it.name == getter.name && it.parameterTypes.isEmpty() }
        assertTrue("$label: ${getter.definingClass}->${getter.name} doesn't call the builder", kept.invokes(builder.definingClass, builder.name))
        assertTrue("$label: ${getter.definingClass}->${getter.name} keeps nothing",
            kept.code().any { ((it as? ReferenceInstruction)?.reference as? FieldReference)?.definingClass == getter.definingClass })

        // The holder of Instagram's network stack is made with the getter's answer.
        val stack = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it == TIGON_HOLDER } }) { method ->
            val body = method.code()
            body.indices.any { at ->
                body[at].calls(getter.definingClass, getter.name) &&
                    body.drop(at + 1).take(60).any { it.calls(TIGON_HOLDER, "<init>") }
            }
        }
        assertTrue("$label: no method hands the getter's answer on to $TIGON_HOLDER", stack.isNotEmpty())
    }

    private fun Method.code() = implementation?.instructions?.filter { it.opcode != Opcode.NOP }.orEmpty()

    private fun Method.invokes(type: String, name: String) = code().any { it.calls(type, name) }

    private fun com.android.tools.smali.dexlib2.iface.instruction.Instruction.calls(type: String, name: String): Boolean {
        val reference = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
        return reference.definingClass == type && reference.name == name
    }

    private companion object {
        const val TIGON_HOLDER = "Lcom/facebook/tigon/tigonmns/TigonMNSServiceHolder;"
    }
}
