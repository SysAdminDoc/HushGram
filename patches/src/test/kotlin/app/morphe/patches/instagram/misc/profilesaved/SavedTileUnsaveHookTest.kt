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
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The unsave button on Saved posts (#1142) on each build's own dex: the patch finds the save call
 * Instagram's Clips template browser makes and the tile binds Saved's grid screen makes, writes the
 * save and the screen's name into the extension's stubs, and has each tile bind hand its picture,
 * session, screen and post to the extension before anything of its own runs.
 */
class SavedTileUnsaveHookTest {
    @Test fun declaredBuildsHandSavedTilesToTheExtension() = fixtures { check(it) }

    @Test fun otherBuildsHandSavedTilesToTheExtensionToo() = otherBuilds { check(it) }

    private fun check(bundle: File) {
        val name = bundle.parentFile.name
        val context = PatchContexts.of(tileClasses(bundle).values)
        val found = try {
            findSavedTileUnsave()
        } catch (failure: PatchException) {
            throw AssertionError("$name: ${failure.message}", failure)
        }
        assertEquals("$name: the save call takes Activity, Context and the session first",
            listOf("Landroid/app/Activity;", "Landroid/content/Context;", USER_SESSION),
            found.save.parameterTypes.take(3).map(Any::toString))
        assertEquals("getModuleName", found.moduleName.name)
        assertTrue("$name: a tile bind", found.binds.isNotEmpty())
        val stock = found.binds.associate { it.method.toString() to it.method.visualCode().map { kind(it.opcode) } }
        for (bind in found.binds) {
            assertEquals("$name: the picture", IMAGE_BUTTON, bind.image.type)
            assertEquals("$name: the session", USER_SESSION, bind.session.type)
            assertEquals("$name: the post", found.media, bind.media.type)
        }

        hookSavedTileUnsave(found)

        for (bind in found.binds) {
            val code = bind.method.visualCode()
            assertEquals("$name: the hook comes first", HOOK, code.take(HOOK.size).map { it.opcode })
            assertEquals(TILE_BOUND_HOOK, (code[HOOK.size - 1].visualReference() as MethodReference).signature())
            assertEquals("$name: the picture from the holder", bind.image.signature(), field(code[2]))
            assertEquals("$name: the session from the binder", listOf(bind.binder.signature(), bind.session.signature()),
                listOf(field(code[4]), field(code[5])))
            assertEquals("$name: the screen", bind.module.signature(), field(code[7]))
            assertEquals("$name: the post from the item", bind.media.signature(), field(code[10]))
            assertEquals("$name: Instagram's own code follows unchanged", stock.getValue(bind.method.toString()),
                code.drop(HOOK.size).map { kind(it.opcode) })
        }
        val names = context.stub(MODULE_NAME_STUB).visualCode()
        assertEquals(Opcode.INSTANCE_OF, names.first().opcode)
        assertTrue("$name: asks the screen its name", names.any { (it.visualReference() as? MethodReference)?.signature() == found.moduleName.signature() })
        val unsave = context.stub(UNSAVE_STUB).visualCode()
        assertTrue("$name: asks the save controller", unsave.any {
            it.opcode == Opcode.INVOKE_VIRTUAL_RANGE && (it.visualReference() as MethodReference).signature() == found.save.signature()
        })
        assertEquals("$name: picks the state by name", setOf(SAVED_STATE, NOT_SAVED_STATE),
            unsave.mapNotNull { (it.visualReference() as? StringReference)?.string }.toSet())
    }

    /** A build where neither side matches refuses naming the patch, and the patch goes on without the button. */
    @Test fun anEmptyBuildRefusesNamingThePatchAndTheRestGoesOn() {
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(emptyList<ClassDef>()).let { _ -> findSavedTileUnsave() } }
        assertTrue(failure.message, failure.message!!.startsWith("$SAVED_PATCH: "))
        assertNull(PatchContexts.of(emptyList<ClassDef>()).let { _ -> findSavedTileUnsaveOrSkip() })

        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS), ExtensionDex.classDef(SAVED_UNSAVE)))
        savedOnProfilePatch.execute(context)
        assertEquals("the bookmark still goes in", 1, context.status("savedOnProfile"))
        assertEquals("the button was offered with nothing written", 0, context.status("savedTileUnsave"))
        assertEquals("the stub was written anyway", listOf(Opcode.CONST_4, Opcode.RETURN), context.stub(UNSAVE_STUB).visualCode().map { it.opcode })
    }

    /** Where the patch hooked the tiles it offers the switch, through the whole patch's own run. */
    @Test fun thePatchOffersTheButtonWhereItHookedTheTiles() = fixtures { bundle ->
        val context = PatchContexts.of(tileClasses(bundle).values + ExtensionDex.classDef(SETTINGS_STATUS))
        savedOnProfilePatch.execute(context)
        assertEquals(bundle.parentFile.name, 1, context.status("savedTileUnsave"))
    }

    private fun BytecodePatchContext.status(name: String): Int =
        (classDefBy(SETTINGS_STATUS).methods.first { it.name == name }.implementation!!.instructions.first() as NarrowLiteralInstruction).narrowLiteral

    private fun BytecodePatchContext.stub(name: String): Method = mutableClassDefBy(SAVED_UNSAVE).methods.single { it.name == name }

    companion object {
        private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
        private val HOOK = listOf(
            Opcode.MOVE_OBJECT_FROM16, Opcode.CHECK_CAST, Opcode.IGET_OBJECT,
            Opcode.MOVE_OBJECT_FROM16, Opcode.IGET_OBJECT, Opcode.IGET_OBJECT,
            Opcode.MOVE_OBJECT_FROM16, Opcode.IGET_OBJECT,
            Opcode.MOVE_OBJECT_FROM16, Opcode.CHECK_CAST, Opcode.IGET_OBJECT,
            Opcode.INVOKE_STATIC_RANGE,
        )
        private val cached = FixtureCache<Map<String, ClassDef>>()

        private fun field(instruction: com.android.tools.smali.dexlib2.iface.instruction.Instruction): String =
            ((instruction as ReferenceInstruction).reference as FieldReference).signature()

        /** An insert can push a branch past a plain goto's reach, which widens it. */
        private fun kind(opcode: Opcode): Opcode = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode

        private fun fixtures(check: (File) -> Unit) {
            val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
            val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
            assertTrue("no fixture of a declared build", bundles.isNotEmpty())
            bundles.forEach(check)
        }

        private fun otherBuilds(check: (File) -> Unit) {
            for (base in Fixtures.otherBuilds()) {
                try {
                    check(base)
                } catch (failure: Throwable) {
                    throw AssertionError("${base.parentFile.name}: ${failure.message}", failure)
                }
            }
        }

        /** The types [classes]' code names: classes, fields' owners and types, calls' owners and parameters. */
        private fun named(classes: Collection<ClassDef>): Set<String> = classes.flatMap { it.methods }
            .flatMap { it.implementation?.instructions?.toList() ?: emptyList() }
            .flatMap { instruction ->
                when (val reference = (instruction as? ReferenceInstruction)?.reference) {
                    is MethodReference -> listOf(reference.definingClass) + reference.parameterTypes.map(Any::toString)
                    is FieldReference -> listOf(reference.definingClass, reference.type)
                    is TypeReference -> listOf(reference.type)
                    else -> emptyList()
                }
            }.filter { it.startsWith("L") }.toSet()

        /**
         * The template browser and Saved's grid screen with their string pools, the classes the
         * browser's code names (the save controller, the holder, the post, the screen and the state),
         * the classes the screen makes, what those name and the fields they hold (the tile binder, the
         * view holder, the item and the screen's type), the superclasses of all of it, and the
         * extension's SavedUnsave.
         */
        internal fun tileClasses(bundle: File): Map<String, ClassDef> = cached.get(bundle) {
            val classes = LinkedHashMap<String, ClassDef>()
            fun add(found: Collection<ClassDef>) = found.forEach { classes.putIfAbsent(it.type, it) }
            val browsers = FixtureDex.classesLoading(bundle, TEMPLATE_BROWSER)
            val screens = FixtureDex.classesLoading(bundle, SAVED_MODULE)
            add(browsers)
            add(screens)
            val made = screens.flatMap { it.methods }.flatMap { it.implementation?.instructions?.toList() ?: emptyList() }
                .filter { it.opcode == Opcode.NEW_INSTANCE }.map { ((it as ReferenceInstruction).reference as TypeReference).type }.toSet()
            add(FixtureDex.classes(bundle, (named(browsers) + made) - classes.keys).values)
            val makes = made.mapNotNull { classes[it] }
            add(FixtureDex.classes(bundle, (named(makes) + makes.flatMap { it.fields }.map { it.type }) - classes.keys).values)
            repeat(4) { add(FixtureDex.classes(bundle, classes.values.mapNotNull { it.superclass }.toSet() - classes.keys).values) }
            classes[SAVED_UNSAVE] = ImmutableClassDef.of(ExtensionDex.classDef(SAVED_UNSAVE))
            classes
        }
    }
}
