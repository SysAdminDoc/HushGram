/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.profilesaved.EXPLORE_ACTION_BAR
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Map button on Search (#953): the bar's bind hands the bar over first thing, and the map stub asks
 * Instagram's registry for the map launcher with the key its own callers use and calls it the way
 * they do, in every build of the declared version.
 */
class SearchMapButtonHookTest {
    /** The bind hook and the stub are in the SearchMapButton the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(SEARCH_MAP_BUTTON).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$SEARCH_MAP_BIND is not in the extension: $declared", SEARCH_MAP_BIND.substringAfter("->") in declared)
        assertTrue("the map stub is not in the extension: $declared", "$SEARCH_MAP_STUB(Ljava/lang/Object;Ljava/lang/Object;)I" in declared)
    }

    @Test
    fun eachDeclaredBuildOpensTheMapFromSearch() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                opensTheMap(slice(bundle), bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /** The same in the other builds of each declared version, which Redex compiled on their own. */
    @Test
    fun eachOtherBuildOpensTheMapFromSearch() {
        val builds = Fixtures.otherBuilds()
        for (apk in builds) opensTheMap(slice(apk), apk.parentFile.name)
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, builds.size)
    }

    @Test
    fun noTopBarFailsThePatch() {
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(emptyList()).let { _ -> findSearchMap() } }
        assertTrue(failure.message!!, failure.message!!.contains("this build has no $EXPLORE_ACTION_BAR"))
    }

    /** With the bar but no map launcher nothing is written: the bind keeps its code and the stub opens nothing. */
    @Test
    fun noMapLauncherFailsThePatchBeforeAnythingChanges() {
        val classes = declared().filter { holder -> holder.methods.none { it.isLauncherShaped() } }
        val context = PatchContexts.of(classes)
        val failure = assertThrows(PatchException::class.java) { findSearchMap() }
        assertTrue(failure.message!!, failure.message!!.contains("expected one map launcher loading $MAP_SESSION_KEY and $MAP_SCREEN, found 0"))
        val stub = context.mutableClassDefBy(SEARCH_MAP_BUTTON).methods.single { it.name == SEARCH_MAP_STUB }
        assertEquals(listOf(Opcode.CONST_4, Opcode.RETURN), stub.implementation!!.instructions.map { it.opcode })
        val bar = context.mutableClassDefBy(EXPLORE_ACTION_BAR).methods.flatMap { it.code() }
        assertTrue("the bar is left alone", bar.none { it.referenceText() == SEARCH_MAP_BIND })
    }

    /** A launcher whose map screen nothing makes through the registry isn't trusted. */
    @Test
    fun noMapFactoryFailsThePatch() {
        val classes = declared()
        val makers = classes.filter { holder -> holder.methods.any { method -> method.code().any { it.newInstanceOf() == MAP_FRAGMENT } } }
            .map { it.type }.toSet()
        assertTrue("the slice holds the map's factory", makers.isNotEmpty())
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(classes.filter { it.type !in makers }).let { _ -> findSearchMap() } }
        assertTrue(failure.message!!, failure.message!!.contains("expected one factory making $MAP_FRAGMENT, found 0"))
    }

    /** Finds and patches one build, then reads back the bind's hook and the stub's body. */
    private fun opensTheMap(classes: List<ClassDef>, label: String) {
        val context = PatchContexts.of(classes)
        val hooks = findSearchMap()
        val stockBind = classes.single { it.type == EXPLORE_ACTION_BAR }.methods
            .single { it.name == hooks.bindName && it.parameterTypes.map(Any::toString) == hooks.bindParameters }
        assertFactoryAsks(label, classes, hooks)
        addSearchMap(hooks)

        val bind = context.mutableClassDefBy(EXPLORE_ACTION_BAR).methods
            .single { it.name == hooks.bindName && it.parameterTypes.map(Any::toString) == hooks.bindParameters }
        assertBindHooked("$label $EXPLORE_ACTION_BAR->${hooks.bindName}", stockBind, bind)
        val stub = context.mutableClassDefBy(SEARCH_MAP_BUTTON).methods.single { it.name == SEARCH_MAP_STUB }
        assertStubOpensTheMap("$label $SEARCH_MAP_STUB", stub, hooks)
    }

    /**
     * First thing, the bar and its first three parameters (the fragment, the activity and the
     * session) go to the extension as one range, and Instagram's own code follows untouched.
     */
    private fun assertBindHooked(what: String, stock: Method, bind: Method) {
        val implementation = stock.implementation!!
        val widths = stock.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }
        val self = implementation.registerCount - widths - 1
        val code = bind.implementation!!.instructions.toList()
        assertEquals("$what: a range call first", Opcode.INVOKE_STATIC_RANGE, code.first().opcode)
        assertEquals("$what: to the extension", SEARCH_MAP_BIND, code.first().referenceText())
        val range = code.first() as RegisterRangeInstruction
        assertEquals("$what: from this", self, range.startRegister)
        assertEquals("$what: the bar, the fragment, the activity and the session", 4, range.registerCount)
        assertEquals("$what: one hook", 1, code.count { it.referenceText() == SEARCH_MAP_BIND })
        assertEquals("$what: the same registers", implementation.registerCount, bind.implementation!!.registerCount)
        fun kinds(list: List<Instruction>) = list.map { it.opcode.kind() }.filter { it != Opcode.NOP }
        assertEquals("$what: Instagram's own code is kept", kinds(implementation.instructions.toList()), kinds(code.drop(1)))
    }

    /**
     * The stub checks what it was handed, asks the registry for the launcher with the key, casts it
     * only when it is one, and calls it with the EXPLORE_BUTTON entry point and the default query's
     * type, id and name, a fresh session id and no pins or place. Every check lands on the 0 answer.
     */
    private fun assertStubOpensTheMap(what: String, stub: Method, hooks: SearchMapHooks) {
        val code = stub.implementation!!.instructions.toList()
        assertEquals("$what: twelve registers", 12, stub.implementation!!.registerCount)
        assertEquals("$what: the body", STUB_BODY, code.map { it.opcode })
        val launcherClass = hooks.launcher.substringBefore("->")
        assertEquals("$what: the default query", hooks.query, code[4].referenceText())
        assertEquals("$what: the launcher's key", hooks.key, (code[6] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("$what: the registry", hooks.registry, code[7].referenceText())
        assertEquals("$what: checks it's the launcher", launcherClass, code[9].referenceText())
        assertEquals("$what: then casts it", launcherClass, code[11].referenceText())
        assertEquals("$what: the entry point", MAP_ENTRY, ((code[16] as ReferenceInstruction).reference as StringReference).string)
        assertEquals("$what: by name", "$MAP_ENTRY_POINT->valueOf(Ljava/lang/String;)$MAP_ENTRY_POINT", code[17].referenceText())
        assertEquals("$what: the query's fields", listOf(hooks.queryType, hooks.queryName, hooks.queryId), (19..21).map { code[it].referenceText() })
        val call = code[28] as RegisterRangeInstruction
        assertEquals("$what: the launcher", hooks.launcher, code[28].referenceText())
        assertEquals("$what: on v0", 0, call.startRegister)
        assertEquals("$what: with its nine arguments", 10, call.registerCount)

        val addresses = code.runningFold(0) { at, instruction -> at + instruction.codeUnits }
        fun target(at: Int) = addresses.indexOf(addresses[at] + (code[at] as OffsetInstruction).codeOffset)
        val checks = code.indices.filter { code[it].opcode == Opcode.IF_EQZ }
        assertEquals("$what: the checks", listOf(1, 3, 5, 10), checks)
        for (at in checks) assertEquals("$what: the check at $at answers 0", 31, target(at))
    }

    /** The map screen's factory asks the registry for the launcher's key before it makes the screen. */
    private fun assertFactoryAsks(label: String, classes: List<ClassDef>, hooks: SearchMapHooks) {
        val owner = classes.single { it.type == hooks.factory.substringBefore("->") }
        val factory = owner.methods.single { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == hooks.factory }
        val code = factory.code()
        val made = code.indexOfFirst { it.newInstanceOf() == MAP_FRAGMENT }
        assertTrue("$label: the factory makes $MAP_FRAGMENT", made >= 0)
        val asks = (1 until made).filter { at ->
            code[at].opcode == Opcode.INVOKE_STATIC && code[at].referenceText()!!.endsWith("(I)Ljava/lang/Object;") &&
                (code[at - 1] as? NarrowLiteralInstruction)?.narrowLiteral == hooks.key
        }.map { code[it].referenceText()!! }
        assertEquals("$label: ${hooks.factory} asks for ${hooks.key} once first", 1, asks.size)
        // 460 has two copies of the registry's static: the same calls in the same order.
        fun calls(reference: String) = classes.single { it.type == reference.substringBefore("->") }.methods
            .single { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == reference }
            .code().map { it.opcode to it.referenceText() }
        assertEquals("$label: ${hooks.factory} asks the launcher's registry", calls(hooks.registry), calls(asks.single()))
    }

    /** A factory asking some other `(I)Object` static for the key doesn't tie the launcher to the map. */
    @Test
    fun aFactoryAskingAnotherStaticFailsThePatch() {
        val classes = declared()
        val hooks = PatchContexts.of(classes).let { _ -> findSearchMap() }
        val other = "Lfixture/Registry;"
        val owner = classes.single { it.type == hooks.factory.substringBefore("->") }
        val moved = owner.methods.map { method ->
            if ("${method.definingClass}->${method.name}(${method.parameterTypes.joinToString("")})${method.returnType}" != hooks.factory) return@map method
            val code = method.code().map { call ->
                if (call.opcode != Opcode.INVOKE_STATIC || call.referenceText()?.endsWith("(I)Ljava/lang/Object;") != true) return@map call
                val five = call as FiveRegisterInstruction
                ImmutableInstruction35c(call.opcode, five.registerCount, five.registerC, five.registerD, five.registerE, five.registerF, five.registerG,
                    ImmutableMethodReference(other, "A00", listOf("I"), "Ljava/lang/Object;"))
            }
            ImmutableMethod(method.definingClass, method.name, method.parameters, method.returnType, method.accessFlags, null, null,
                ImmutableMethodImplementation(method.implementation!!.registerCount, code, null, null))
        }
        val changed = ImmutableClassDef(owner.type, owner.accessFlags, owner.superclass, owner.interfaces.toList(), null, null, owner.fields, moved)
        // It answers the key with nothing, where the registry answers with what it keeps.
        val registry = ImmutableMethod(other, "A00", listOf(ImmutableMethodParameter("I", null, null)), "Ljava/lang/Object;",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null,
            ImmutableMethodImplementation(2, listOf(ImmutableInstruction11n(Opcode.CONST_4, 0, 0), ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0)), null, null))
        val stand = ImmutableClassDef(other, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, listOf(registry))
        val context = PatchContexts.of(classes.filter { it.type != owner.type } + changed + stand)
        val failure = assertThrows(PatchException::class.java) { findSearchMap() }
        assertTrue(failure.message!!, failure.message!!.contains("for ${hooks.key}, the launcher's key"))
    }

    /**
     * The bar, the map's entry point and query, the classes loading the map launcher's keys and the
     * bind's trace name, every caller of the launcher, the registry they ask, the query type, the
     * classes making the map screen, their string pools and the extension's SearchMapButton.
     */
    private fun slice(bundle: File): List<ClassDef> {
        val found = FixtureDex.classesLoadingAny(bundle, setOf(BAR_BIND_TAG, MAP_SESSION_KEY, MAP_SCREEN)) {
            it.type == EXPLORE_ACTION_BAR || it.type == MAP_ENTRY_POINT || it.type == MAP_QUERY
        }
        val launchers = found.flatMap { it.methods }.filter { it.isLauncherShaped() }
        assertTrue("${bundle.name}: a map launcher", launchers.isNotEmpty())
        val owners = launchers.map { it.definingClass }.toSet()
        val names = launchers.map { it.name }.toSet()
        val callers = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it in owners } }) { method ->
            method.implementation?.instructions?.any { call ->
                ((call as? ReferenceInstruction)?.reference as? MethodReference)?.let { it.definingClass in owners && it.name in names } == true
            } == true
        }
        val makers = FixtureDex.classesCreating(bundle, setOf(MAP_FRAGMENT))
        val factories = makers.flatMap { it.methods }.filter { method -> method.code().any { it.newInstanceOf() == MAP_FRAGMENT } }
        val registries = (callers + factories).flatMap { it.code() }
            .mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
            // The registry's static, or the lookup it hands the registry to where a caller has its body written in.
            .filter { it.returnType == "Ljava/lang/Object;" && it.parameterTypes.size in 1..2 && it.parameterTypes.last().toString() == "I" }
            .map { it.definingClass }
        val queryTypes = launchers.map { it.parameterTypes[3].toString() }
        val have = (found + makers).map { it.type }.toSet()
        val more = FixtureDex.classes(bundle, (callers.map { it.definingClass } + registries + queryTypes).toSet() - have).values
        val classes = (found + makers + more).distinctBy { it.type }
        return FixtureDex.withStringPools(bundle, classes).distinctBy { it.type } + ExtensionDex.classDef(SEARCH_MAP_BUTTON)
    }

    private fun declared(): List<ClassDef> = DECLARED

    private fun Method.isLauncherShaped(): Boolean {
        val parameters = parameterTypes.map(Any::toString)
        return !AccessFlags.STATIC.isSet(accessFlags) && returnType == "V" && parameters.size == 9 &&
            parameters.take(3) == listOf("Landroidx/fragment/app/FragmentActivity;", "Lcom/instagram/common/session/UserSession;", MAP_ENTRY_POINT) &&
            implementation != null
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()
    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()
    private fun Instruction.newInstanceOf(): String? =
        if (opcode == Opcode.NEW_INSTANCE) ((this as ReferenceInstruction).reference as TypeReference).type else null
    private fun Opcode.kind(): Opcode = if (this == Opcode.GOTO_16 || this == Opcode.GOTO_32) Opcode.GOTO else this

    private companion object {
        val STUB_BODY = listOf(
            Opcode.INSTANCE_OF, Opcode.IF_EQZ, Opcode.INSTANCE_OF, Opcode.IF_EQZ,
            Opcode.SGET_OBJECT, Opcode.IF_EQZ,
            Opcode.CONST, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT,
            Opcode.INSTANCE_OF, Opcode.IF_EQZ, Opcode.CHECK_CAST,
            Opcode.CHECK_CAST, Opcode.MOVE_OBJECT, Opcode.CHECK_CAST, Opcode.MOVE_OBJECT,
            Opcode.CONST_STRING, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT,
            Opcode.IGET_OBJECT, Opcode.IGET_OBJECT, Opcode.IGET_OBJECT,
            Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT,
            Opcode.CONST_4, Opcode.CONST_4,
            Opcode.INVOKE_VIRTUAL_RANGE,
            Opcode.CONST_4, Opcode.RETURN,
            Opcode.CONST_4, Opcode.RETURN,
        )

        /** The declared bundle's slice, read once for the tests that only need one build. */
        val DECLARED: List<ClassDef> by lazy {
            val bundle = Fixtures.files { it.extension == "apks" && it.name.contains("-${Fixtures.VERSION}-") }.first()
            SearchMapButtonHookTest().slice(bundle)
        }
    }
}
