/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.profilesaved

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureCache
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.direct.lock.signature
import app.morphe.patches.instagram.direct.seen.visualCode
import app.morphe.patches.instagram.direct.seen.visualReference
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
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
 * Likes in the profile menu (#1030) on each build's own dex: the patch reads the launch Instagram's
 * link handler makes for a Bloks link and writes it into the extension's stub. The test proves the
 * launch makes the screen's data through the same maker Your activity's hub hands the Likes screen's
 * id with an empty map, so the row's link, which carries only that id, asks for what the hub asks for.
 */
class LikesOpenerHookTest {
    @Test fun declaredBuildsOpenLikesTheWayYourActivityDoes() = fixtures { check(it) }

    @Test fun otherBuildsOpenLikesTheWayYourActivityDoesToo() = otherBuilds { check(it) }

    private fun check(bundle: File) {
        val name = bundle.parentFile.name
        val context = PatchContexts.of(openerClasses(bundle).values)
        val found = try {
            findLikesOpener()
        } catch (failure: PatchException) {
            throw AssertionError("$name: ${failure.message}", failure)
        }
        assertEquals("$name: the launch takes a context, the link, a session and a number",
            listOf(CONTEXT, URI, USER_SESSION, "I"), found.launch.parameterTypes.map(Any::toString))
        assertEquals("V", found.launch.returnType)

        val hubMakers = hubMakers(bundle)
        assertTrue("$name: Your activity's hub hands the Likes id to a (String, Map) maker with an empty map", hubMakers.isNotEmpty())
        val launch = launchMethod(bundle, found.launch)
        val launchMakers = launch.visualCode().mapNotNull { it.makerCall() }.map { it.signature() }.toSet()
        assertTrue("$name: the launch makes the screen's data through the hub's maker ($hubMakers, launch calls $launchMakers)",
            hubMakers.any { it in launchMakers })
        val pools = FixtureDex.withStringPools(bundle, listOf(launchClass(bundle, found.launch))).associateBy { it.type }
        assertTrue("$name: the launch reads the link's app_id", FixtureDex.loads(launch, "app_id", pools))

        val before = context.stub().visualCode()
        assertEquals("$name: unpatched, the stub answers false", listOf(Opcode.CONST_4, Opcode.RETURN), before.map { it.opcode })
        writeLikesOpener(found)

        val stub = context.stub()
        val code = stub.visualCode()
        assertEquals("$name: one local and the three parameters", 4, stub.implementation!!.registerCount)
        // p0 is v1, p1 v2 and p2 v3: the context, the link and the session.
        listOf(CONTEXT, URI, USER_SESSION).forEachIndexed { at, type ->
            assertEquals(Opcode.CHECK_CAST, code[at].opcode)
            assertEquals(type, (code[at].visualReference() as TypeReference).type)
            assertEquals(at + 1, (code[at] as OneRegisterInstruction).registerA)
        }
        assertEquals("$name: the handler's own number", found.flag, (code[3] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals(0, (code[3] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.INVOKE_STATIC, code[4].opcode)
        assertEquals(found.launch.signature(), (code[4].visualReference() as MethodReference).signature())
        assertEquals(listOf(1, 2, 3, 0), registers(code[4]))
        assertEquals(Opcode.CONST_4, code[5].opcode)
        assertEquals("$name: true once Likes was asked for", 1, (code[5] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals(Opcode.RETURN, code[6].opcode)
        assertEquals(7, code.size)
    }

    /** A build whose link handler has moved refuses naming the patch, and the patch goes on without Likes. */
    @Test fun anEmptyBuildRefusesNamingThePatchAndTheRestGoesOn() {
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(emptyList<ClassDef>()).let { _ -> findLikesOpener() } }
        assertTrue(failure.message, failure.message!!.startsWith("$SAVED_PATCH: "))
        assertNull(PatchContexts.of(emptyList<ClassDef>()).let { _ -> findLikesOpenerOrSkip() })

        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS), ExtensionDex.classDef(LIKES_SHORTCUT)))
        savedOnProfilePatch.execute(context)
        assertEquals("the bookmark still goes in", 1, context.status("savedOnProfile"))
        assertEquals("Likes was offered with no launch written", 0, context.status("likesShortcut"))
        assertEquals("the stub was written anyway", listOf(Opcode.CONST_4, Opcode.RETURN), context.stub().visualCode().map { it.opcode })
    }

    /** Where the patch wrote the launch it offers the switch, through the whole patch's own run. */
    @Test fun thePatchOffersLikesWhereItWroteTheLaunch() = fixtures { bundle ->
        val context = PatchContexts.of(openerClasses(bundle).values + ExtensionDex.classDef(SETTINGS_STATUS))
        savedOnProfilePatch.execute(context)
        assertEquals(bundle.parentFile.name, 1, context.status("likesShortcut"))
        assertEquals(Opcode.INVOKE_STATIC, context.stub().visualCode()[4].opcode)
    }

    private fun BytecodePatchContext.status(name: String): Int =
        (classDefBy(SETTINGS_STATUS).methods.first { it.name == name }.implementation!!.instructions.first() as NarrowLiteralInstruction).narrowLiteral

    /** The stub the patch writes is one the extension's row can call, and answers false until written. */
    @Test fun theExtensionsStubIsPublicStaticAndAnswersFalse() {
        val stub = ExtensionDex.classDef(LIKES_SHORTCUT).methods.single {
            it.name == LIKES_OPEN_NAME && it.parameterTypes.map(Any::toString) == LIKES_OPEN_PARAMETERS
        }
        assertEquals("Z", stub.returnType)
        assertTrue(AccessFlags.PUBLIC.isSet(stub.accessFlags) && AccessFlags.STATIC.isSet(stub.accessFlags))
        assertEquals(listOf(Opcode.CONST_4, Opcode.RETURN), stub.visualCode().map { it.opcode })
        assertEquals(0, (stub.visualCode()[0] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("instagram://bloks?app_id=$appId", ExtensionDex.stringConstant(LIKES_SHORTCUT, "LINK"))
    }

    private fun BytecodePatchContext.stub(): Method = mutableClassDefBy(LIKES_SHORTCUT).methods.single {
        it.name == LIKES_OPEN_NAME && it.parameterTypes.map(Any::toString) == LIKES_OPEN_PARAMETERS
    }

    companion object {
        private const val CONTEXT = "Landroid/content/Context;"
        private const val URI = "Landroid/net/Uri;"
        private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
        private const val STRING = "Ljava/lang/String;"
        private val appId by lazy { ExtensionDex.stringConstant(LIKES_SHORTCUT, "APP_ID") }
        private val cached = FixtureCache<Map<String, ClassDef>>()
        private val hubs = FixtureCache<Set<String>>()

        /**
         * Each fixture of a declared build. Kept here rather than borrowed from another area's test class:
         * the area test tasks stage only this area's test classes, so another area's would be missing.
         */
        private fun fixtures(check: (File) -> Unit) {
            val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
            val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
            assertTrue("no fixture of a declared build", bundles.isNotEmpty())
            bundles.forEach(check)
        }

        /** [fixtures] for the other builds of the declared version, each failure naming its build. */
        private fun otherBuilds(check: (File) -> Unit) {
            for (base in Fixtures.otherBuilds()) {
                try {
                    check(base)
                } catch (failure: Throwable) {
                    throw AssertionError("${base.parentFile.name}: ${failure.message}", failure)
                }
            }
        }

        /** A static (String, Map) call, the shape of the maker that turns a Bloks app id and its data into a screen. */
        private fun Instruction.makerCall(): MethodReference? = (visualReference() as? MethodReference)?.takeIf { call ->
            (opcode == Opcode.INVOKE_STATIC || opcode == Opcode.INVOKE_STATIC_RANGE) &&
                call.parameterTypes.size == 2 && call.parameterTypes[0].toString() == STRING &&
                call.parameterTypes[1].toString().let { it.startsWith("Ljava/util/") && it.endsWith("Map;") }
        }

        /**
         * The makers Your activity's hub hands the Likes screen's id: in each method that loads the id
         * (itself or from a Redex pool), the (String, Map) calls whose map was made empty right before,
         * by a no-argument call returning a map or a new map.
         */
        private fun hubMakers(bundle: File): Set<String> = hubs.get(bundle) {
            val classes = FixtureDex.classesLoading(bundle, appId)
            val byType = classes.associateBy { it.type }
            val hubs = classes.flatMap { it.methods }.filter { FixtureDex.loads(it, appId, byType) }
            val direct = hubs.flatMap { method ->
                val code = method.visualCode()
                code.indices.mapNotNull { at ->
                    val call = code[at].makerCall() ?: return@mapNotNull null
                    call.signature().takeIf { freshMap(code, at, registers(code[at])[1]) }
                }
            }
            direct.toSet() + outlinedMakers(bundle, hubs.flatMap { it.visualCode() }.mapNotNull { it.idHelperCall() })
        }

        /** A static call taking one String and answering an object, the shape of a helper Redex pulled a maker call out into. */
        private fun Instruction.idHelperCall(): MethodReference? = (visualReference() as? MethodReference)?.takeIf { call ->
            (opcode == Opcode.INVOKE_STATIC || opcode == Opcode.INVOKE_STATIC_RANGE) &&
                call.parameterTypes.map(Any::toString) == listOf(STRING) && call.returnType.startsWith("L")
        }

        /**
         * The makers [calls] reach through a helper taking only the id, which hands the id on with a map
         * it made empty itself. 459's armeabi-v7a hub asks LX/0592;->A0P(String), which makes a HashMap
         * and calls the (String, Map) maker, where the other builds call the maker in the hub.
         */
        private fun outlinedMakers(bundle: File, calls: Collection<MethodReference>): Set<String> {
            if (calls.isEmpty()) return emptySet()
            val classes = FixtureDex.classes(bundle, calls.map { it.definingClass }.toSet())
            return calls.mapNotNull { call ->
                val helper = classes[call.definingClass]?.methods?.singleOrNull {
                    it.name == call.name && it.parameterTypes.map(Any::toString) == listOf(STRING) && it.returnType == call.returnType
                } ?: return@mapNotNull null
                val code = helper.visualCode()
                // A static method of one String parameter holds it in its last register.
                val id = helper.implementation!!.registerCount - 1
                code.indices.firstNotNullOfOrNull { at ->
                    val handed = registers(code[at])
                    code[at].makerCall()?.takeIf { handed[0] == id && freshMap(code, at, handed[1]) }?.signature()
                }
            }.toSet()
        }

        /** The registers an invoke hands over, in order. */
        private fun registers(instruction: Instruction): List<Int> = when (instruction) {
            is FiveRegisterInstruction -> listOf(instruction.registerC, instruction.registerD, instruction.registerE,
                instruction.registerF, instruction.registerG).take(instruction.registerCount)
            is RegisterRangeInstruction -> (instruction.startRegister until instruction.startRegister + instruction.registerCount).toList()
            else -> emptyList()
        }

        /** Whether the last write of [register] before [at] is a new map or the result of a call taking nothing that returns one. */
        private fun freshMap(code: List<Instruction>, at: Int, register: Int): Boolean {
            for (back in at - 1 downTo 0) {
                val write = code[back]
                if (!write.opcode.setsRegister() || (write as? OneRegisterInstruction)?.registerA != register) continue
                return when (write.opcode) {
                    Opcode.NEW_INSTANCE -> (write.visualReference() as TypeReference).type.endsWith("Map;")
                    Opcode.MOVE_RESULT_OBJECT -> (code.getOrNull(back - 1)?.visualReference() as? MethodReference)
                        ?.let { it.parameterTypes.isEmpty() && it.returnType.endsWith("Map;") } == true
                    else -> false
                }
            }
            return false
        }

        private fun launchClass(bundle: File, launch: MethodReference): ClassDef =
            openerClasses(bundle)[launch.definingClass] ?: throw AssertionError("${launch.definingClass} isn't in the slice")

        private fun launchMethod(bundle: File, launch: MethodReference): Method = launchClass(bundle, launch).methods.single {
            it.name == launch.name && it.parameterTypes.map(Any::toString) == launch.parameterTypes.map(Any::toString) &&
                it.returnType == launch.returnType
        }

        /**
         * The link handler (the class loading "bloks_screen_query") with the string pools it asks, the
         * classes of the (Context, Uri, UserSession, int) calls it makes, and the extension's Likes row.
         */
        internal fun openerClasses(bundle: File): Map<String, ClassDef> = cached.get(bundle) {
            val classes = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, BLOKS_QUERY_HOST))
                .associateBy { it.type }.toMutableMap()
            val launches = classes.values.flatMap { it.methods }.flatMap { it.visualCode() }.mapNotNull { instruction ->
                (instruction.visualReference() as? MethodReference)?.takeIf { call ->
                    (instruction.opcode == Opcode.INVOKE_STATIC || instruction.opcode == Opcode.INVOKE_STATIC_RANGE) &&
                        call.parameterTypes.map(Any::toString) == listOf(CONTEXT, URI, USER_SESSION, "I")
                }?.definingClass
            }.toSet()
            FixtureDex.classes(bundle, launches - classes.keys).values.forEach { classes.putIfAbsent(it.type, it) }
            classes[LIKES_SHORTCUT] = ImmutableClassDef.of(ExtensionDex.classDef(LIKES_SHORTCUT))
            classes
        }
    }
}
