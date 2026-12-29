/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.lock

import app.morphe.ExtensionDex
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureCache
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.direct.seen.NativeVisualSeenTest.Companion.fixtures
import app.morphe.patches.instagram.direct.seen.NativeVisualSeenTest.Companion.otherBuilds
import app.morphe.patches.instagram.direct.seen.visualCode
import app.morphe.patches.instagram.direct.seen.visualReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The shortcut chat's open (#988) on each build's own dex: the patch reads Instagram's call that
 * opens a chat off its direct link screen, where a link naming a chat ends, and writes it into the
 * extension's stub. The tab's long press then opens the chat over the current screen with that
 * screen's session, and no link goes through Instagram's router, whose sign-in check sent it to the
 * login screen.
 */
class ShortcutChatOpenerHookTest {
    @Test fun declaredBuildsOpenTheChatInTheApp() = fixtures { check(it) }

    @Test fun otherBuildsOpenTheChatInTheAppToo() = otherBuilds { check(it) }

    private fun check(bundle: File) {
        val name = bundle.parentFile.name
        val context = PatchContexts.of(openerClasses(bundle).values)
        val found = try {
            findShortcutChatOpener()
        } catch (failure: PatchException) {
            throw AssertionError("$name: ${failure.message}", failure)
        }
        assertEquals("$name: the launcher is made over an activity, with the screen's module, a session and an entry point",
            listOf(ACTIVITY, found.module.type, USER_SESSION, STRING), found.launcher.parameterTypes.map(Any::toString))
        assertEquals("$name: the module is the link screen's own", DIRECT_URL_HANDLER, found.module.definingClass)
        val call = found.thread.call
        val target = found.thread.target
        val factory = found.thread.factory
        if (call != null) {
            assertEquals("$name: the chat's id goes to the launcher", listOf(found.launcher.returnType, STRING),
                call.parameterTypes.map(Any::toString))
        } else {
            assertEquals("$name: the chat's target is made from its id", listOf(STRING), (factory ?: target)!!.parameterTypes.map(Any::toString))
            assertEquals("$name: and stored on the launcher", found.launcher.returnType, found.thread.field!!.definingClass)
        }
        assertTrue("$name: the start takes nothing", found.start.parameterTypes.isEmpty())

        val before = context.stub().visualCode()
        assertEquals("$name: unpatched, the stub answers false", listOf(Opcode.CONST_4, Opcode.RETURN), before.map { it.opcode })
        writeShortcutChatOpener(found)

        val stub = context.stub()
        val code = stub.visualCode()
        assertEquals("$name: two locals and the three parameters", 5, stub.implementation!!.registerCount)
        assertEquals(Opcode.CHECK_CAST, code[0].opcode)
        assertEquals(ACTIVITY, (code[0].visualReference() as TypeReference).type)
        assertEquals(Opcode.CHECK_CAST, code[1].opcode)
        assertEquals(USER_SESSION, (code[1].visualReference() as TypeReference).type)
        assertEquals(Opcode.SGET_OBJECT, code[2].opcode)
        assertEquals(found.module.signature(), (code[2].visualReference() as FieldReference).signature())

        val calls = code.indices.filter { code[it].visualReference() is MethodReference }
        assertEquals("$name: the entry point, the launcher, the chat's id, the start",
            listOfNotNull(found.entry.decoder?.signature(), found.launcher.signature(), (call ?: factory ?: target)!!.signature(), found.start.signature()),
            calls.map { (code[it].visualReference() as MethodReference).signature() })
        val (launch, thread, start) = calls.takeLast(3)
        // p0 is v2, p1 v3 and p2 v4: activity, module, session, entry point; then the launcher and the chat's id.
        assertEquals(listOf(2, 0, 3, 1), registers(code[launch]))
        assertEquals(Opcode.MOVE_RESULT_OBJECT, code[launch + 1].opcode)
        if (call != null) {
            assertEquals(listOf(0, 4), registers(code[thread]))
            assertEquals(thread + 1, start)
        } else if (factory != null) {
            // The factory makes the target from the chat's id into v1, which the entry point no longer needs, stored on the launcher.
            assertEquals(Opcode.INVOKE_STATIC, code[thread].opcode)
            assertEquals(listOf(4), registers(code[thread]))
            assertEquals(Opcode.MOVE_RESULT_OBJECT, code[thread + 1].opcode)
            assertEquals(1, (code[thread + 1] as OneRegisterInstruction).registerA)
            assertEquals(Opcode.IPUT_OBJECT, code[thread + 2].opcode)
            assertEquals(found.thread.field!!.signature(), (code[thread + 2].visualReference() as FieldReference).signature())
            assertEquals(listOf(1, 0), (code[thread + 2] as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) })
            assertEquals(thread + 3, start)
        } else {
            // The target is made in v1, which the entry point no longer needs, handed the chat's id and stored on the launcher.
            assertEquals(Opcode.NEW_INSTANCE, code[thread - 1].opcode)
            assertEquals(target!!.definingClass, (code[thread - 1].visualReference() as TypeReference).type)
            assertEquals(1, (code[thread - 1] as OneRegisterInstruction).registerA)
            assertEquals(Opcode.INVOKE_DIRECT, code[thread].opcode)
            assertEquals(listOf(1, 4), registers(code[thread]))
            assertEquals(Opcode.IPUT_OBJECT, code[thread + 1].opcode)
            assertEquals(found.thread.field!!.signature(), (code[thread + 1].visualReference() as FieldReference).signature())
            assertEquals(listOf(1, 0), (code[thread + 1] as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) })
            assertEquals(thread + 2, start)
        }
        assertEquals(Opcode.INVOKE_VIRTUAL, code[start].opcode)
        assertEquals(listOf(0), registers(code[start]))
        assertEquals(Opcode.CONST_4, code[start + 1].opcode)
        assertEquals("$name: true once the chat was asked for", 1, (code[start + 1] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals(Opcode.RETURN, code[start + 2].opcode)
        assertEquals(start + 3, code.size)
    }

    /** A build whose link screen has moved refuses naming the lock, and the lock goes on with the stub's false. */
    @Test fun anEmptyBuildRefusesNamingTheLockAndTheRestGoesOn() {
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(emptyList<ClassDef>()).let { _ -> findShortcutChatOpener() } }
        assertTrue(failure.message, failure.message!!.startsWith("$LOCK_PATCH: "))
        assertNull(PatchContexts.of(emptyList<ClassDef>()).let { _ -> findShortcutChatOpenerOrSkip() })
    }

    private fun BytecodePatchContext.stub(): Method = mutableClassDefBy(SHORTCUT_CHAT).methods.single {
        it.name == SHORTCUT_OPEN_NAME && it.parameterTypes.map(Any::toString) == SHORTCUT_OPEN_PARAMETERS
    }

    /** The registers an invoke hands over, in order. */
    private fun registers(instruction: Instruction): List<Int> = when (instruction) {
        is FiveRegisterInstruction -> listOf(instruction.registerC, instruction.registerD, instruction.registerE,
            instruction.registerF, instruction.registerG).take(instruction.registerCount)
        is RegisterRangeInstruction -> (instruction.startRegister until instruction.startRegister + instruction.registerCount).toList()
        else -> emptyList()
    }

    companion object {
        private const val ACTIVITY = "Landroid/app/Activity;"
        private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
        private const val STRING = "Ljava/lang/String;"
        private val cached = FixtureCache<Map<String, ClassDef>>()

        /**
         * The direct link screen, the classes of the calls shaped like the ones the patch reads off it
         * (launchers, (I)String decoders, (launcher, String) setters, (String) constructors and factories, and starts
         * taking nothing) and of the fields it stores objects in, and the extension's shortcut chat.
         */
        internal fun openerClasses(bundle: File): Map<String, ClassDef> = cached.get(bundle) {
            val classes = FixtureDex.withStringPools(bundle, FixtureDex.classes(bundle, setOf(DIRECT_URL_HANDLER)).values)
                .associateBy { it.type }.toMutableMap()
            val screen = classes[DIRECT_URL_HANDLER] ?: return@get classes
            val called = screen.methods.flatMap { it.visualCode() }.mapNotNull { instruction ->
                val reference = (instruction as? ReferenceInstruction)?.reference
                if (instruction.opcode == Opcode.IPUT_OBJECT) return@mapNotNull (reference as? FieldReference)?.definingClass
                (reference as? MethodReference)?.takeIf { call ->
                    val parameters = call.parameterTypes.map(Any::toString)
                    parameters.firstOrNull() == ACTIVITY && USER_SESSION in parameters ||
                        parameters == listOf("I") && call.returnType == STRING ||
                        parameters.size == 2 && parameters[1] == STRING && call.returnType == "V" ||
                        parameters == listOf(STRING) && call.name == "<init>" ||
                        parameters == listOf(STRING) && call.returnType.startsWith("L") && !call.returnType.startsWith("Ljava/") ||
                        parameters.isEmpty() && call.returnType == "V"
                }?.definingClass
            }.filter { it.startsWith("L") && !it.startsWith("Ljava/") && !it.startsWith("Landroid/") }.toSet()
            FixtureDex.classes(bundle, called - classes.keys).values.forEach { classes.putIfAbsent(it.type, it) }
            // Where Redex moved the launcher and its hand-off into one helper taking the chat's id last
            // (386614101), the classes that helper's body calls, makes and stores in.
            val outlined = screen.methods.flatMap { it.visualCode() }.mapNotNull { it.visualReference() as? MethodReference }.filter { call ->
                val parameters = call.parameterTypes.map(Any::toString)
                parameters.size == 5 && parameters[0] == ACTIVITY && parameters[2] == USER_SESSION && parameters[4] == STRING
            }.flatMap { call ->
                classes[call.definingClass]?.methods?.filter { it.name == call.name && it.parameterTypes.map(Any::toString) == call.parameterTypes.map(Any::toString) }
                    .orEmpty().flatMap { it.visualCode() }
            }.mapNotNull { instruction ->
                when (val reference = instruction.visualReference()) {
                    is MethodReference -> reference.definingClass
                    is FieldReference -> reference.definingClass
                    is TypeReference -> reference.type
                    else -> null
                }
            }.filter { it.startsWith("L") && !it.startsWith("Ljava/") && !it.startsWith("Landroid/") }.toSet()
            FixtureDex.classes(bundle, outlined - classes.keys).values.forEach { classes.putIfAbsent(it.type, it) }
            classes[SHORTCUT_CHAT] = ImmutableClassDef.of(ExtensionDex.classDef(SHORTCUT_CHAT))
            classes
        }
    }
}
