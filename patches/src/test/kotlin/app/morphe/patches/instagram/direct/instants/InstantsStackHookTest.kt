/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.instants

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.NeutralNativePath
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two finer switches of Hide Instants (#1269) on each 460 build. The stack in your messages: where its
 * lambda casts each new state, the "add Instants" state becomes the state of a stack not loaded yet while
 * the switch is on, and nothing else in the lambda moves. The viewer: on each place it logs "viewed_all"
 * and then switches to its camera, the hook sits on the log's last call inside its branch, hands the
 * viewer's activity to the extension and, on true, makes the log's call and goes on past the switch (and
 * the quick promotion right behind it), and nothing else in those methods moves.
 */
class InstantsStackHookTest {
    @Test fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(INSTANTS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(HIDE_EMPTY_STACK, CLOSE_AT_END)) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    @Test fun eachBuildHidesTheEmptyStack() {
        val checked = mutableListOf<String>()
        for (bundle in bundles()) {
            val name = label(bundle)
            val classes = slice(bundle)
            val context = PatchContexts.of(classes)
            val site = findEmptyStack()
            assertTrue("$name: the stack's lambda: ${site.type}", site.type.startsWith(STACK_COLLECTOR_PREFIX))
            assertEquals(name, "invokeSuspend", site.name)
            if (name.contains("-$DUMPED_BUILD")) {
                // The classes read by hand on 386614099's smali for #1269.
                assertEquals(name, "${STACK_COLLECTOR_PREFIX}2;", site.type)
                assertEquals(name, "LX/077G;", site.empty)
                assertEquals(name, "LX/077H;->A00:LX/077H;", site.gone)
                assertEquals(name, "LX/0Qa7;", site.stateType)
            }
            val stock = context.method(site.type, site.name, site.parameters)
            val path = NeutralNativePath(stock)
            val before = stock.code()
            assertEquals("$name: the new state is cast right before the hook", Opcode.CHECK_CAST, before[site.at - 1].opcode)
            assertEquals(name, site.state, (before[site.at - 1] as OneRegisterInstruction).registerA)

            hideEmptyStack(site)

            val hooked = context.method(site.type, site.name, site.parameters)
            val code = hooked.code()
            val where = "$name: ${site.type}->${site.name}"
            var at = site.at
            if (site.state > 15) {
                assertEquals("$where: the state copied low for the test", Opcode.MOVE_OBJECT_FROM16, code[at++].opcode)
            }
            assertEquals("$where: the test", Opcode.INSTANCE_OF, code[at].opcode)
            assertEquals("$where: of the add Instants state", site.empty, code[at].typeText())
            assertEquals("$where: into the free register", site.scratch, (code[at] as TwoRegisterInstruction).registerA)
            val n = (if (site.state > 15) 8 else 7)
            assertEquals("$where: not that state goes on", Opcode.IF_EQZ, code[at + 1].opcode)
            assertEquals("$where: to Instagram's next instruction", site.at + n, hooked.targetOf(at + 1))
            assertEquals("$where: the switch", HIDE_EMPTY_STACK, code[at + 2].referenceText())
            assertEquals(Opcode.MOVE_RESULT, code[at + 3].opcode)
            assertEquals("$where: off goes on", site.at + n, hooked.targetOf(at + 4))
            assertEquals("$where: the state of a stack not loaded", Opcode.SGET_OBJECT, code[at + 5].opcode)
            assertEquals(site.gone, code[at + 5].referenceText())
            assertEquals("$where: in the new state's register", site.state, (code[at + 5] as OneRegisterInstruction).registerA)
            assertEquals("$where: kept the state's type", Opcode.CHECK_CAST, code[at + 6].opcode)
            assertEquals(site.stateType, code[at + 6].typeText())
            assertEquals("$where: one hook", 1, code.count { it.referenceText() == HIDE_EMPTY_STACK })
            path.assertPreserved(where, hooked, (site.at until site.at + n).toSet())

            // What scripts/injected-mutation-contracts.txt picks for the hook: the one instance (Object)Object
            // method reading the lambda's state field.
            val picks = classes.filter { it.type == STACK_COLLECTOR }.flatMap { it.methods }.filter { method ->
                !AccessFlags.STATIC.isSet(method.accessFlags) && method.shape() == "(Ljava/lang/Object;)Ljava/lang/Object;" &&
                    method.code().any { it.referenceText() == STACK_STATE_FIELD }
            }
            assertEquals("$name: the rule picks the hooked lambda alone", listOf("${site.type}->${site.name}"),
                picks.map { "${it.definingClass}->${it.name}" })
            checked += name
        }
        for (code in BUILDS) assertTrue("no fixture of build $code among $checked", checked.any { it.contains("-$code") })
    }

    @Test fun eachBuildClosesTheViewerAtTheEnd() {
        val checked = mutableListOf<String>()
        for (bundle in bundles()) {
            val name = label(bundle)
            val classes = slice(bundle)
            val context = PatchContexts.of(classes)
            val sites = findInstantsEnds()
            assertEquals("$name: two ends of the stack: ${sites.map { "${it.type}->${it.name}" }}", 2, sites.size)
            assertEquals("$name: one in the effects handler and one in the pager's lambda", SHAPES,
                sites.map { context.method(it.type, it.name, it.parameters).shape().wildcard() }.sorted())
            if (name.contains("-$DUMPED_BUILD")) assertEquals(name, setOf("LX/0kah;", "LX/0XYU;"), sites.map { it.type }.toSet())

            val stock = sites.associateWith { context.method(it.type, it.name, it.parameters) }
            val paths = stock.mapValues { NeutralNativePath(it.value) }
            val before = stock.mapValues { it.value.code() }
            var promotions = 0
            for (site in sites) {
                val code = before.getValue(site)
                val where = "$name: ${site.type}->${site.name}"
                assertTrue("$where: the log's call comes before the switch", site.at < site.skip)
                val switch = (site.at + 1 until site.skip).last { code[it].opcode == Opcode.INVOKE_STATIC && code[it].callsModeSwitch() }
                val promotion = code[site.skip - 1].takesTrigger()
                if (promotion) promotions++ else assertEquals("$where: on past the switch", switch + 1, site.skip)
                assertTrue("$where: a commit to repeat", site.commit != null)
            }
            assertEquals("$name: the pager's lambda fires its quick promotion right after the switch", 1, promotions)

            closeInstantsAtEnd(sites)

            for (site in sites) {
                val hooked = context.method(site.type, site.name, site.parameters)
                val code = hooked.code()
                val original = before.getValue(site)
                val where = "$name: ${site.type}->${site.name}"
                val at = site.at
                val n = if (site.commit == null) 6 else 7
                assertEquals("$where: the viewer's activity", "Landroidx/fragment/app/Fragment;->getActivity()Landroidx/fragment/app/FragmentActivity;",
                    code[at].referenceText())
                assertEquals("$where: of the viewer", site.viewer, (code[at] as RegisterRangeInstruction).startRegister)
                assertEquals(Opcode.MOVE_RESULT_OBJECT, code[at + 1].opcode)
                assertEquals("$where: the switch", CLOSE_AT_END, code[at + 2].referenceText())
                assertEquals(Opcode.MOVE_RESULT, code[at + 3].opcode)
                assertEquals("$where: off makes Instagram's own call", Opcode.IF_EQZ, code[at + 4].opcode)
                assertEquals("$where: Instagram's own call", at + n, hooked.targetOf(at + 4))
                assertEquals("$where: the log's call made again", original[at].referenceText(), code[at + 5].referenceText())
                assertEquals(original[at].opcode, code[at + 5].opcode)
                assertEquals("$where: then past the switch", Opcode.GOTO_16, code[at + 6].opcode)
                assertEquals("$where: to where the step goes on", site.skip + n, hooked.targetOf(at + 6))
                assertEquals("$where: after the hook, Instagram's log call", original[at].referenceText(), code[at + n].referenceText())
                assertEquals("$where: one hook", 1, code.count { it.referenceText() == CLOSE_AT_END })
                paths.getValue(site).assertPreserved(where, hooked, (at until at + n).toSet())
            }

            // What scripts/injected-mutation-contracts.txt picks for the hook: the methods loading "viewed_all",
            // one of each shape, are the two hooked ones.
            val byType = classes.associateBy { it.type }
            val holders = classes.flatMap { it.methods }.filter { FixtureDex.loads(it, VIEWED_ALL, byType) }
            assertEquals("$name: the rules pick the hooked methods alone", sites.map { "${it.type}->${it.name}" }.sorted(),
                holders.map { "${it.definingClass}->${it.name}" }.sorted())
            checked += name
        }
        for (code in BUILDS) assertTrue("no fixture of build $code among $checked", checked.any { it.contains("-$code") })
    }

    @Test fun theContractsNameEachHook() {
        val contracts = File("../scripts/injected-mutation-contracts.txt").takeIf { it.isFile } ?: File("scripts/injected-mutation-contracts.txt")
        val lines = contracts.readLines().map { it.trim() }
        val rules = listOf(
            "once-call $HIDE_EMPTY_STACK in instance (Ljava/lang/Object;)Ljava/lang/Object; holding $STACK_STATE_FIELD",
        ) + SHAPES.map { "once-call $CLOSE_AT_END in instance $it pooled holding $VIEWED_ALL" }
        for (rule in rules) assertTrue("no rule: $rule", rule in lines)
    }

    /** A build without the stack's binder refuses under the patch's name before anything changes. */
    @Test fun aBuildWithoutTheStackRefuses() {
        val refused = assertThrows(PatchException::class.java) { PatchContexts.of(listOf(ExtensionDex.classDef(INSTANTS))).let { _ -> findEmptyStack() } }
        assertTrue(refused.message, refused.message!!.startsWith("Hide Instants: 0 binders"))
    }

    /** A build where nothing logs the end of the stack refuses rather than leave the camera's permission asking. */
    @Test fun aBuildWithoutTheEndOfTheStackRefuses() {
        val refused = assertThrows(PatchException::class.java) { PatchContexts.of(listOf(ExtensionDex.classDef(INSTANTS))).let { _ -> findInstantsEnds() } }
        assertTrue(refused.message, refused.message!!.startsWith("Hide Instants: nothing logging"))
    }

    /** With the binder but no lambda handing it the states, the patch refuses. */
    @Test fun aBuildWithoutTheStacksLambdaRefuses() {
        val classes = slice(bundles().first()).filterNot { it.type.startsWith(STACK_COLLECTOR_PREFIX) }
        val refused = assertThrows(PatchException::class.java) { PatchContexts.of(classes).let { _ -> findEmptyStack() } }
        assertTrue(refused.message, refused.message!!.startsWith("Hide Instants: 0 lambdas"))
    }

    /** A viewer the patch can't tell is a fragment has no activity to close, so the patch refuses. */
    @Test fun aViewerThatIsNoFragmentRefuses() {
        val classes = slice(bundles().first())
        val viewer = PatchContexts.of(classes).let { _ -> findInstantsEnds() }.first().let { site ->
            val code = classes.single { it.type == site.type }.methods
                .single { it.name == site.name && it.parameterTypes.map(Any::toString) == site.parameters }.code()
            // The switch the hook skips, not one of the null checks earlier in the method.
            val switch = (site.at + 1 until site.skip).last { code[it].opcode == Opcode.INVOKE_STATIC && code[it].callsModeSwitch() }
            ((code[switch] as ReferenceInstruction).reference as MethodReference).parameterTypes[0].toString()
        }
        assertTrue(viewer, viewer.startsWith("LX/"))
        val refused = assertThrows(PatchException::class.java) { PatchContexts.of(classes.filterNot { it.type == viewer }).let { _ -> findInstantsEnds() } }
        assertTrue(refused.message, refused.message!!.contains("which isn't a fragment"))
    }

    private companion object {
        const val INSTANTS = "Lapp/hushgram/extension/instagram/direct/Instants;"
        val BUILDS = listOf(386614099, 386614098, 386614100)
        const val DUMPED_BUILD = 386614099
        const val STACK_COLLECTOR = "${STACK_COLLECTOR_PREFIX}2;"
        const val STACK_STATE_FIELD = "$STACK_COLLECTOR->A00:Ljava/lang/Object;"
        val SHAPES = listOf("(Ljava/lang/Object;)Ljava/lang/Object;", "(Ljava/lang/Object;L*;)Ljava/lang/Object;")
        val REDEX = Regex("LX/[0-9A-Za-z_$]+;")

        private val slices = HashMap<String, List<ClassDef>>()

        fun bundles(): List<File> {
            val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
            return versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
                Fixtures.otherBuilds()
        }

        fun label(bundle: File): String = if (bundle.extension == "apk") bundle.parentFile.name else bundle.name

        /**
         * The classes loading the binder's marker or "viewed_all", their string pools, the stack's lambda, the
         * types the binder checks and their enums, and each camera switch's viewer up to the fragment it
         * extends, with its mode enum. Read once per build for every test here.
         */
        fun slice(bundle: File): List<ClassDef> = slices.getOrPut(bundle.canonicalPath) {
            val supers = HashMap<String, String>()
            val first = FixtureDex.classesLoadingAny(bundle, setOf(STACK_BINDER_MARKER, VIEWED_ALL)) { classDef ->
                classDef.superclass?.let { supers[classDef.type] = it }
                classDef.type.startsWith(STACK_COLLECTOR_PREFIX)
            }
            val byType = first.associateBy { it.type }
            val wanted = HashSet<String>()
            for (method in first.flatMap { it.methods }) {
                val code = method.code()
                if (FixtureDex.loads(method, STACK_BINDER_MARKER, byType)) {
                    method.parameterTypes.mapTo(wanted) { it.toString() }
                    for (instruction in code) {
                        when (val reference = (instruction as? ReferenceInstruction)?.reference) {
                            is TypeReference -> wanted += reference.type
                            is FieldReference -> { wanted += reference.definingClass; wanted += reference.type }
                        }
                    }
                }
                if (FixtureDex.loads(method, VIEWED_ALL, byType)) {
                    for (instruction in code) {
                        val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                        if (instruction.opcode != Opcode.INVOKE_STATIC || reference.parameterTypes.size != 2) continue
                        val mode = reference.parameterTypes[1].toString()
                        if (supers[mode] != "Ljava/lang/Enum;") continue
                        wanted += mode
                        var type: String? = reference.parameterTypes[0].toString()
                        repeat(12) { type = type?.also { wanted += it }?.let { supers[it] } }
                    }
                }
            }
            val objects = wanted.map { it.trimStart('[') }.filter { it.startsWith("L") && !it.startsWith("Ljava/") }.toSet() - byType.keys
            val second = FixtureDex.classes(bundle, objects).values.toList()
            val enums = second.flatMap { it.fields }.map { it.type }.filter { supers[it] == "Ljava/lang/Enum;" }.toSet() - byType.keys -
                second.map { it.type }.toSet()
            val third = if (enums.isEmpty()) emptyList() else FixtureDex.classes(bundle, enums).values.toList()
            FixtureDex.withStringPools(bundle, first + second + third)
        }

        fun BytecodePatchContext.method(type: String, name: String, parameters: List<String>): Method =
            mutableClassDefBy(type).methods.single { it.name == name && it.parameterTypes.map(Any::toString) == parameters }

        fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

        fun Method.shape(): String = "(${parameterTypes.joinToString("")})$returnType"

        fun String.wildcard(): String = REDEX.replace(this, "L*;")

        fun Method.targetOf(index: Int): Int =
            (implementation!!.instructions.toList()[index] as BuilderOffsetInstruction).target.location.index

        fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

        fun Instruction.typeText(): String? = ((this as? ReferenceInstruction)?.reference as? TypeReference)?.type

        fun Instruction.callsModeSwitch(): Boolean {
            val reference = (this as ReferenceInstruction).reference as? MethodReference ?: return false
            return reference.returnType == "V" && reference.parameterTypes.size == 2
        }

        fun Instruction.takesTrigger(): Boolean =
            ((this as? ReferenceInstruction)?.reference as? MethodReference)?.parameterTypes?.any { it.toString() == PROMOTION_TRIGGER } == true
    }
}
