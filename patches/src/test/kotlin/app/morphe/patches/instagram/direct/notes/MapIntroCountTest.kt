/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.notes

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
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Skip the map's introduction (#995) on each 460 build: every read of how many times the introduction has
 * shown hands the count to the hook right after it lands in its register, the hook's answer takes its place,
 * and nothing else in those methods moves. The two phone builds have no getter: the notes row's check and the
 * introduction's check read it themselves, as 457's 386314340 did (#995 again, its patch refused there).
 * The x86 and x86_64 builds, 386614100 and 386614101, have the getter most 457 builds had, and both checks ask it.
 */
class MapIntroCountTest {
    @Test fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(NOTES_ROW).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$MAP_INTRO_SHOWN is not in the extension: $declared", MAP_INTRO_SHOWN.substringAfter("->") in declared)
    }

    @Test fun everyReadOfTheCountOnEveryBuildGoesThroughTheHook() {
        val checked = mutableListOf<String>()
        for (bundle in bundles()) {
            val name = bundle.absolutePath
            val classes = slice(bundle).first
            val context = PatchContexts.of(classes + ExtensionDex.classDef(NOTES_ROW))
            val reads = findMapIntroCount()
            assertTrue("$name: something reads the count", reads.isNotEmpty())
            val methods = reads.groupBy { Triple(it.type, it.name, it.parameters) }
            val stock = methods.keys.associateWith { key -> context.method(key).let { NeutralNativePath(it) to it.code() } }
            for (read in reads) {
                val before = stock.getValue(Triple(read.type, read.name, read.parameters)).second
                assertEquals("$name: ${read.type}->${read.name} puts the count in a register", Opcode.MOVE_RESULT, before[read.read].opcode)
                assertEquals(name, read.register, (before[read.read] as OneRegisterInstruction).registerA)
            }
            // What scripts/injected-mutation-contracts.txt picks for the hook on each build.
            // The dismissal's read, which adds one and writes the count back, isn't among them.
            val shapes = methods.keys.map { context.method(it).shape() }.sorted()
            if (GETTER_BUILDS.any { name.contains("-$it") }) {
                assertEquals("$name: one getter reads it", 1, shapes.size)
                assertTrue("$name: a static getter of the preferences: $shapes", shapes.single().matches(Regex("static \\(LX/\\w+;\\)I")))
            } else {
                assertEquals("$name: the notes row's check and the introduction's check read it themselves",
                    listOf("instance ($USER_SESSION)Z", "static (${USER_SESSION}J)Z"), shapes)
            }
            assertEquals("$name: once each", shapes.size, reads.size)

            skipMapIntro(reads)

            for ((key, here) in methods) {
                val hooked = context.method(key)
                val after = hooked.code()
                val where = "$name: ${key.first}->${key.second}"
                assertEquals("$where: one hook per read", here.size, after.count { it.referenceText() == MAP_INTRO_SHOWN })
                val added = mutableSetOf<Int>()
                for ((n, read) in here.sortedBy { it.read }.withIndex()) {
                    val shifted = read.read + 1 + 2 * n
                    assertEquals("$where: the count is read first", Opcode.MOVE_RESULT, after[shifted - 1].opcode)
                    assertEquals("$where: the hook comes right after", MAP_INTRO_SHOWN, after[shifted].referenceText())
                    assertEquals("$where: it's given the count", read.register, (after[shifted] as RegisterRangeInstruction).startRegister)
                    assertEquals("$where: its answer replaces it", Opcode.MOVE_RESULT, after[shifted + 1].opcode)
                    assertEquals("$where: in the same register", read.register, (after[shifted + 1] as OneRegisterInstruction).registerA)
                    added += setOf(shifted, shifted + 1)
                }
                stock.getValue(key).first.assertPreserved(name, hooked, added)
            }
            checked += name
        }
        for (code in BUILDS) assertTrue("no fixture of build $code among $checked", checked.any { it.contains("-$code") })
    }

    /** A build without the count refuses under the patch's name before anything changes. */
    @Test fun aBuildWithoutTheCountRefuses() {
        val refused = assertThrows(PatchException::class.java) { PatchContexts.of(listOf(ExtensionDex.classDef(NOTES_ROW))).let { _ -> findMapIntroCount() } }
        assertTrue(refused.message, refused.message!!.startsWith("Hide the notes row: "))
    }

    /** With the preference but none of its reads, the patch refuses rather than leave the introduction showing. */
    @Test fun aBuildWithTheCountButNoReadOfItRefuses() {
        val (classes, holders) = slice(bundles().first())
        val refused = assertThrows(PatchException::class.java) {
            PatchContexts.of(FixtureDex.withStringPools(bundles().first(), classes.filter { it.type in holders }).map { it.withoutReads() } +
                ExtensionDex.classDef(NOTES_ROW)).let { _ -> findMapIntroCount() }
        }
        assertTrue(refused.message, refused.message!!.startsWith("Hide the notes row: nothing reads the count"))
    }

    private companion object {
        val BUILDS = listOf(386614099, 386614098, 386614100, 386614101)
        /** The builds that read the count through one static getter, as the contracts' on and except say. */
        val GETTER_BUILDS = listOf(386614100, 386614101)
        const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"

        /** The classes naming the preference, every class reading one of their static object fields, and their string pools, with the types naming it. */
        fun slice(bundle: File): Pair<List<ClassDef>, Set<String>> {
            val holders = FixtureDex.classesLoading(bundle, MAP_INTRO_COUNT)
            val types = holders.mapTo(HashSet()) { it.type }
            val users = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it in types } }) { method ->
                method.implementation?.instructions?.any {
                    it.opcode == Opcode.SGET_OBJECT && ((it as ReferenceInstruction).reference as FieldReference).definingClass in types
                } == true
            }.mapTo(HashSet()) { it.definingClass }
            val classes = (holders + FixtureDex.classes(bundle, users - types).values).distinctBy { it.type }
            return FixtureDex.withStringPools(bundle, classes) to types
        }

        /** The class with every method but its setup taken out, so nothing reads what it sets up. */
        fun ClassDef.withoutReads(): ClassDef = ImmutableClassDef(
            type, accessFlags, superclass, interfaces, sourceFile, annotations, fields, methods.filter { it.name == "<clinit>" },
        )

        fun BytecodePatchContext.method(key: Triple<String, String, List<String>>): Method =
            mutableClassDefBy(key.first).methods.single { it.name == key.second && it.parameterTypes.map(Any::toString) == key.third }

        fun Method.shape(): String =
            (if (AccessFlags.STATIC.isSet(accessFlags)) "static" else "instance") + " (${parameterTypes.joinToString("")})$returnType"

        fun bundles(): List<File> {
            val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
            return versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
                Fixtures.otherBuilds()
        }

        fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

        fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()
    }
}
