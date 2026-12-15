/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.likes

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureCache
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.feed.likes.ShowHiddenLikeCountsHookTest.Companion.assertBoxedRowHook
import app.morphe.patches.instagram.feed.likes.ShowHiddenLikeCountsHookTest.Companion.assertCountHook
import app.morphe.patches.instagram.feed.likes.ShowHiddenLikeCountsHookTest.Companion.assertDecisionHook
import app.morphe.patches.instagram.feed.likes.ShowHiddenLikeCountsHookTest.Companion.assertRowHook
import app.morphe.patches.instagram.feed.likes.ShowHiddenLikeCountsHookTest.Companion.assertStub
import app.morphe.patches.instagram.feed.likes.ShowHiddenLikeCountsHookTest.Companion.code
import app.morphe.patches.instagram.feed.likes.ShowHiddenLikeCountsHookTest.Companion.reference
import app.morphe.patches.instagram.feed.likes.ShowHiddenLikeCountsHookTest.Companion.snapshot
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import app.morphe.patches.instagram.misc.extension.HELD_GETTER_PREFIX

/**
 * Both hooks on each of 450's seven builds: the one method every like row asks, which tests the
 * flag first and answers hidden at once, and the one like count reader behind the post model,
 * which keeps the count it read for a null test right after.
 */
class NativeHiddenLikeCountsTest {
    @Test fun everyBuildHandsTheFlagAndTheCountThroughTheHooks() {
        val checked = mutableListOf<String>()
        for (bundle in bundles()) {
            val name = bundle.absolutePath
            val classes = nativeClasses(bundle)
            val context = PatchContexts.of(classes.values + ExtensionDex.classDef(HIDDEN_LIKE_COUNTS))
            val anchors = context.findHiddenLikeCounts()

            assertTrue("$name: the decider takes the session, then the poster's id and the flag (452 adds a surface before them)", isDecide(anchors.decider.parameterTypes.map(Any::toString)))
            assertEquals(name, "Z", anchors.decider.returnType)
            // The flag is the boolean right after the id; 455 adds one more after it (LX/02Le;->A07 on 386113969).
            val types = anchors.decider.parameterTypes.map(Any::toString)
            val id = types.lastIndexOf("Ljava/lang/String;")
            assertTrue("$name: only booleans follow the id", types.drop(id + 1) in listOf(listOf("Z"), listOf("Z", "Z")))
            assertEquals("$name: the flag is the register after the id's", anchors.decider.implementation!!.registerCount - (types.size - id - 1), anchors.flag)
            assertEquals("$name: the poster's id is the register before it", anchors.flag - 1, anchors.poster)
            assertEquals("$name: the poster is read with the interface the flag is", anchors.treeFlagRead.definingClass,
                anchors.childRead.definingClass)
            assertEquals("$name: a poster's data is the same interface", anchors.treeFlagRead.definingClass, anchors.childRead.returnType)
            assertEquals("$name: the id is read off the same interface", anchors.treeFlagRead.definingClass, anchors.textRead.definingClass)
            assertEquals("$name: the id is a string", "Ljava/lang/String;", anchors.textRead.returnType)
            assertTrue("$name: the reader is static", AccessFlags.STATIC.isSet(anchors.counter.accessFlags))
            assertEquals(name, "I", anchors.counter.returnType)
            assertEquals(name, 1, anchors.counter.parameterTypes.size)
            val countRead = anchors.counter.code()[anchors.countAt - 1].methodReference()
            assertEquals("$name: the stub reads with the interface the count is read with", countRead.definingClass,
                anchors.treeFlagRead.definingClass)

            assertTrue("$name: every like row is found, ${anchors.rows.size}", anchors.rows.size >= 3)
            assertEquals("$name: the count is read with the interface the flag is", anchors.treeFlagRead.definingClass,
                anchors.countRead.definingClass)
            for (row in anchors.rows) {
                val rowCode = row.method.code()
                if (row.box != null) {
                    // 457's armeabi-v7a banner row and 458's like count model read through a static helper answering a boolean.
                    assertEquals("$name: ${row.method} keeps the boolean", Opcode.MOVE_RESULT, rowCode[row.at].opcode)
                    val helper = rowCode[row.at - 1].methodReference()
                    assertEquals("$name: ${row.method} asks a static helper", Opcode.INVOKE_STATIC, rowCode[row.at - 1].opcode)
                    assertTrue("$name: $helper takes the tree, then an object and the key or the key and a boolean",
                        helper.parameterTypes.drop(1).map(Any::toString) in OUTLINED_TAILS)
                    assertTrue("$name: ${row.method}'s box is a local", row.box!! < row.method.implementation!!.registerCount - row.method.parameterTypes.size)
                    continue
                }
                assertEquals("$name: ${row.method} keeps the flag", Opcode.MOVE_RESULT_OBJECT, rowCode[row.at].opcode)
                assertEquals("$name: ${row.method} reads the flag the way the reader does", anchors.treeFlagRead.toString(),
                    rowCode[row.at - 1].methodReference().toString())
            }

            val rowMethods = anchors.rows.map { it.method.toString() }.toSet()
            val build = BUILD_ROWS.keys.firstOrNull { name.contains("-$it") }
            if (build != null) {
                // Every method loading the flag's key and asking the decider somewhere after it is a row,
                // however far after the read it asks (74 instructions in 458's 03Ok.A01) and however it reads.
                val asking = classes.values.filter { it.type != context.POST_MODEL }.flatMap { it.methods }.filter { method ->
                    val body = method.code()
                    val load = body.indexOfFirst { it.opcode in CONSTS && (it as NarrowLiteralInstruction).narrowLiteral == LIKES_HIDDEN_KEY }
                    load >= 0 && body.drop(load + 1).any { (it as? ReferenceInstruction)?.reference?.toString() == anchors.decider.toString() }
                }.map { it.toString() }.toSet()
                assertTrue("$name: ${OWN_READS - asking} no longer read the flag and ask the decider", asking.containsAll(OWN_READS))
                assertEquals("$name: the rows are the methods reading the flag and asking the decider", asking - OWN_READS, rowMethods)
                assertEquals("$name: rows", BUILD_ROWS.getValue(build), rowMethods.size)
            }
            val hooked = setOf(anchors.decider.toString(), anchors.counter.toString()) + rowMethods
            val decider = anchors.decider.code()
            val counter = anchors.counter.code()
            val originalRows = anchors.rows.associate { it.method.toString() to it.method.code() }
            val before = classes.values.associate { it.type to snapshot(it.methods.filter { method -> method.toString() !in hooked }) }
            context.applyHiddenLikeCounts(anchors)

            assertDecisionHook(context.mutableClassDefBy(anchors.decider.definingClass).methods.single { it.toString() == anchors.decider.toString() }, decider, anchors.flag)
            assertCountHook(context.mutableClassDefBy(anchors.counter.definingClass).methods.single { it.toString() == anchors.counter.toString() },
                counter, anchors.countAt, anchors.tree, anchors.count)
            assertStub(context.mutableClassDefBy(HIDDEN_LIKE_COUNTS).methods.single { it.name == TREE_FLAG_STUB },
                anchors.treeFlagRead.toString())
            assertStub(context.mutableClassDefBy(HIDDEN_LIKE_COUNTS).methods.single { it.name == TREE_COUNT_STUB },
                anchors.countRead.toString())
            assertStub(context.mutableClassDefBy(HIDDEN_LIKE_COUNTS).methods.single { it.name == TREE_CHILD_STUB },
                anchors.childRead.toString())
            assertStub(context.mutableClassDefBy(HIDDEN_LIKE_COUNTS).methods.single { it.name == TREE_TEXT_STUB },
                anchors.textRead.toString())
            for ((type, rows) in anchors.rows.groupBy { it.method.definingClass }) {
                for (method in context.mutableClassDefBy(type).methods.filter { it.toString() in rowMethods }) {
                    val here = rows.filter { it.method.toString() == method.toString() }.sortedBy { it.at }
                    val hookCode = method.code()
                    assertEquals("$name: $method hooked once per read", here.size, hookCode.count { it.reference() == ROW_READ })
                    val row = here.singleOrNull() ?: continue
                    val box = row.box
                    if (box == null) {
                        assertRowHook(method, originalRows.getValue(method.toString()), row.at, row.tree, row.flag, row.treeField)
                    } else {
                        assertBoxedRowHook(method, originalRows.getValue(method.toString()), row.at, row.tree, row.flag, box)
                    }
                }
            }
            // 458 keeps the two fields in a holder object, so the patch adds a getter for each to the post model.
            val written = context.mutableClassDefBy(context.POST_MODEL).methods.filter { it.name.startsWith(HELD_GETTER_PREFIX) }
            assertTrue("$name: only the two fields' getters are written, ${written.map { it.name }}",
                written.map { it.name }.toSet() - setOf(HELD_GETTER_PREFIX + LIKES_HIDDEN_FIELD, HELD_GETTER_PREFIX + LIKE_COUNT_FIELD) ==
                    emptySet<String>())
            for (type in classes.keys) {
                assertEquals("$name: $type changed past the two hooks", before[type],
                    snapshot(context.mutableClassDefBy(type).methods.filter { it.toString() !in hooked && it !in written }))
            }
            checked += name
        }
        for (code in BUILDS) assertTrue("no fixture of build $code among $checked", checked.any { it.contains("-$code") })
    }

    @Test fun dexBackedInstructionReReadsFindTheSameAnchors() {
        for (bundle in bundles().take(1)) {
            val copied = PatchContexts.of(nativeClasses(bundle).values + ExtensionDex.classDef(HIDDEN_LIKE_COUNTS)).findHiddenLikeCounts()
            val context = PatchContexts.of(FixtureDex.classesAsRead(bundle, nativeClasses(bundle).keys).values +
                ExtensionDex.classDef(HIDDEN_LIKE_COUNTS))
            val anchors = context.findHiddenLikeCounts()
            assertEquals(copied.decider.toString(), anchors.decider.toString())
            assertEquals(copied.counter.toString(), anchors.counter.toString())
            assertEquals(listOf(copied.poster, copied.flag, copied.countAt, copied.tree, copied.count),
                listOf(anchors.poster, anchors.flag, anchors.countAt, anchors.tree, anchors.count))
            assertEquals(listOf(copied.childRead.toString(), copied.textRead.toString()),
                listOf(anchors.childRead.toString(), anchors.textRead.toString()))
            val decider = anchors.decider.code()
            val counter = anchors.counter.code()
            assertEquals(copied.rows.map { it.method.toString() to it.at }, anchors.rows.map { it.method.toString() to it.at })
            context.applyHiddenLikeCounts(anchors)
            assertDecisionHook(context.mutableClassDefBy(anchors.decider.definingClass).methods.single { it.toString() == anchors.decider.toString() }, decider, anchors.flag)
            assertCountHook(context.mutableClassDefBy(anchors.counter.definingClass).methods.single { it.toString() == anchors.counter.toString() },
                counter, anchors.countAt, anchors.tree, anchors.count)
        }
    }

    private companion object {
        val BUILDS = listOf(386513489)

        /**
         * How many methods load the flag's key and ask the decider after it, by build, counted in the
         * build's own dex: on 386513489, 006E.A00, 00dB.A02, 01U4.A02, 01fE.A0N, 06tL.A09, 06tL.A0A,
         * 06uC.A00, 06uC.A02, 0Ao7.A02 (the like count model, keeping the flag over its tree) and
         * 0Ozj.A00, less [OWN_READS].
         */
        val BUILD_ROWS = mapOf(386513489 to 10)

        /**
         * Methods that load the flag's key and ask the decider after it, but whose read isn't what the
         * decider is asked about. 386513489's long video header (0dlG.A01) reads the flag through
         * 00N3.A1G only to drop its view count itself, and asks the decider some 500 instructions on
         * about the flag 0inE.A00 read into 0i6l, out of reach of its own read
         * (ShowHiddenLikeCountsHookTest.aDeciderCallOutOfReachIsNoRow).
         */
        val OWN_READS = setOf(
            "LX/0dlG;->A01(LX/0jtw;LX/0dlG;LX/0oxq;LX/0kvJ;LX/0jk7;)LX/0iFY;",
        )

        /** What an outlined flag read takes after the tree: 457's (Object, int) or 458's (int, boolean). */
        val OUTLINED_TAILS = listOf(listOf("Ljava/lang/Object;", "I"), listOf("I", "Z"))
        const val SESSION = "Lcom/instagram/common/session/UserSession;"
        fun isDecide(types: List<String>) =
            types.size in 3..5 && types.first() == SESSION && (
                types[types.size - 2] == "Ljava/lang/String;" && types.last() == "Z" ||
                    types.size >= 4 && types[types.size - 3] == "Ljava/lang/String;" && types.takeLast(2) == listOf("Z", "Z")
                )
        val CONSTS = setOf(Opcode.CONST, Opcode.CONST_16, Opcode.CONST_HIGH16, Opcode.CONST_4)
        val cached = FixtureCache<Map<String, ClassDef>>()

        fun bundles(): List<File> {
            val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
            return versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
                Fixtures.otherBuilds()
        }

        /**
         * The post model, every class loading either key, and the classes of every method taking the
         * session, an id and a boolean that those call: what the patch reads, and the decider among them.
         */
        fun nativeClasses(bundle: File): Map<String, ClassDef> = cached.get(bundle) {
            val found = mutableMapOf<String, ClassDef>()
            val asked = mutableSetOf<String>()
            val post = FixtureDex.models(bundle).media
            FixtureDex.forEach(bundle) { dex ->
                for (classDef in dex.classes) {
                    if (classDef.type in found) continue
                    if (classDef.type != post && classDef.methods.none { it.loadsAKey() }) continue
                    found[classDef.type] = ImmutableClassDef.of(classDef)
                    for (method in classDef.methods) {
                        for (instruction in method.code()) {
                            val called = (instruction as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                            if (called.returnType == "Z" && isDecide(called.parameterTypes.map(Any::toString))) asked += called.definingClass
                            // 457's armeabi-v7a reads the banner row's flag through a static (tree, Object, int)Z
                            // helper, 458 the like count model's through a (tree, int, boolean)Z one.
                            if (instruction.opcode == Opcode.INVOKE_STATIC && called.returnType == "Z" &&
                                called.parameterTypes.size == 3 && called.parameterTypes.drop(1).map(Any::toString) in OUTLINED_TAILS
                            ) {
                                asked += called.definingClass
                            }
                        }
                    }
                }
            }
            found + FixtureDex.classes(bundle, asked - found.keys)
        }

        fun Method.loadsAKey(): Boolean = code().any {
            it.opcode in CONSTS && (it as NarrowLiteralInstruction).narrowLiteral.let { value -> value == LIKES_HIDDEN_KEY || value == LIKE_COUNT_KEY }
        }

        fun com.android.tools.smali.dexlib2.iface.instruction.Instruction.methodReference(): MethodReference =
            (this as ReferenceInstruction).reference as MethodReference
    }
}
