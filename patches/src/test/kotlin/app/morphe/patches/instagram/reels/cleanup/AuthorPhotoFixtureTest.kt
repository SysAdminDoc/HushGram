/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hide the author's photo on reels (#927). The author-info component's render makes the photo's
 * component and adds it first to its row's list; these hold that place on the real builds: the
 * photo is a component of its own whose render makes the profile picture's, it goes into a new list
 * once, and the hook goes in right after that add with the list and the photo, found again where a
 * guard put first in the render has moved it.
 */
class AuthorPhotoFixtureTest {
    @Test
    fun theHookIsInTheExtensionAndTakesTheRowAndThePhoto() {
        val method = ExtensionDex.classDef(DECLUTTER).methods.single { it.name == "leaveOutAuthorPhoto" }
        assertEquals(listOf("Ljava/lang/Object;", "Ljava/lang/Object;"), method.parameterTypes.map(Any::toString))
        assertEquals("V", method.returnType)
        assertTrue("public", AccessFlags.PUBLIC.isSet(method.accessFlags))
        assertTrue("static", AccessFlags.STATIC.isSet(method.accessFlags))
        assertEquals("$DECLUTTER->leaveOutAuthorPhoto(Ljava/lang/Object;Ljava/lang/Object;)V", LEAVE_OUT_AUTHOR_PHOTO)
    }

    @Test
    fun eachDeclaredBuildLeavesThePhotoOut() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                leavesThePhotoOut(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildLeavesThePhotoOutToo() {
        val builds = Fixtures.otherBuilds()
        for (apk in builds) leavesThePhotoOut(apk, apk.parentFile.name)
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, builds.size)
    }

    private fun leavesThePhotoOut(bundle: File, label: String) {
        val classes = photoClasses(bundle)
        val context = PatchContexts.of(classes)
        val found = context.findAuthorPhoto()
        val before = found.render.code()

        // Stock: the render loads the author info's name, and adds the photo it makes to a list once.
        assertTrue("$label: the render loads $AUTHOR_INFO", context.pooled(found.render, AUTHOR_INFO))
        assertFalse("$label: the render is no picture's", context.pooled(found.render, AUTHOR_PHOTO_RENDER))
        val add = before[found.add] as FiveRegisterInstruction
        assertEquals("$label: the add is a call", Opcode.INVOKE_VIRTUAL, before[found.add].opcode)
        assertEquals("$label: an add", "add", ((add as ReferenceInstruction).reference as MethodReference).name)
        assertEquals("$label: to the list", found.list, add.registerC)
        assertEquals("$label: of the photo", found.photo, add.registerD)
        assertTrue("$label: the photo is made in the render", before.any {
            it.opcode == Opcode.NEW_INSTANCE && ((it as ReferenceInstruction).reference as TypeReference).type == found.photoType
        })

        // A guard put first in the render since moves the add one on; the hook still goes right after it.
        val render = context.mutableClassDefBy(found.render.definingClass).methods.single { it.sameAs(found.render) }
        render.addInstructions(0, "nop")
        context.leaveOutAuthorPhoto(found)
        val after = context.mutableClassDefBy(found.render.definingClass).methods.single { it.sameAs(found.render) }.code()

        assertEquals("$label: the nop and the hook added", before.size + 2, after.size)
        assertEquals("$label: the add as it was", before[found.add].opcode, after[found.add + 1].opcode)
        val hook = after[found.add + 2]
        assertEquals("$label: the call", Opcode.INVOKE_STATIC, hook.opcode)
        assertEquals("$label: the hook", LEAVE_OUT_AUTHOR_PHOTO, (hook as ReferenceInstruction).reference.toString())
        val call = hook as FiveRegisterInstruction
        assertEquals("$label: with the list and the photo", 2, call.registerCount)
        assertEquals("$label: the list first", found.list, call.registerC)
        assertEquals("$label: then the photo", found.photo, call.registerD)
        assertEquals("$label: the rest as it was", before.map(::kind), (after.subList(1, found.add + 2) + after.drop(found.add + 3)).map(::kind))
        assertEquals("$label: one hook", 1, after.count { (it as? ReferenceInstruction)?.reference?.toString() == LEAVE_OUT_AUTHOR_PHOTO })
    }

    /** Without the profile picture's renders there's no photo to find, and the patch fails. */
    @Test
    fun aBuildWithoutTheProfilePictureFailsThePatch() {
        val bundle = declaredBundle()
        val classes = photoClasses(bundle)
        val context = PatchContexts.of(classes)
        val found = context.findAuthorPhoto()
        // The classes whose instance methods load the picture's name, the renders among them; the pools stay.
        val photoRenders = classes.filter { classDef ->
            classDef.type != found.photoType && classDef.type != found.render.definingClass && classDef.methods.any { method ->
                !AccessFlags.STATIC.isSet(method.accessFlags) && context.pooled(method, AUTHOR_PHOTO_RENDER)
            }
        }.map { it.type }.toSet()
        assertTrue("the picture's render is among them", photoRenders.isNotEmpty())
        val without = PatchContexts.of(classes.filter { it.type !in photoRenders })
        val failure = assertThrows(PatchException::class.java) { without.findAuthorPhoto() }
        assertTrue(failure.message, failure.message!!.contains("loads \"$AUTHOR_PHOTO_RENDER\""))
    }

    /** Without the photo's component, nothing the render makes draws the picture, and the patch fails. */
    @Test
    fun aRenderMakingNoPhotoFailsThePatch() {
        val bundle = declaredBundle()
        val classes = photoClasses(bundle)
        val photoType = PatchContexts.of(classes).findAuthorPhoto().photoType
        val without = PatchContexts.of(classes.filter { it.type != photoType })
        val failure = assertThrows(PatchException::class.java) { without.findAuthorPhoto() }
        assertTrue(failure.message, failure.message!!.contains("found 0"))
    }

    private fun declaredBundle(): File {
        val version = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.first()
        return Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }.first()
    }

    /**
     * The classes loading the author info's or the profile picture's name, with the pools they ask,
     * and the classes of what their methods make, the photo's component among them.
     */
    private fun photoClasses(bundle: File): List<ClassDef> {
        val loading = FixtureDex.classesLoadingAny(bundle, setOf(AUTHOR_INFO, AUTHOR_PHOTO_RENDER))
        assertTrue("no class loads $AUTHOR_INFO", loading.isNotEmpty())
        val have = loading.map { it.type }.toSet()
        val made = loading.flatMap { it.methods }.flatMap { it.code() }.filter { it.opcode == Opcode.NEW_INSTANCE }
            .map { ((it as ReferenceInstruction).reference as TypeReference).type }.toSet() - have
        val all = loading + FixtureDex.classes(bundle, made).values.map { ImmutableClassDef.of(it) }
        return FixtureDex.withStringPools(bundle, all).distinctBy { it.type }
    }

    private fun BytecodePatchContext.pooled(method: Method, value: String): Boolean = loadsString(method, value)

    private fun Method.sameAs(other: Method) = name == other.name && returnType == other.returnType &&
        parameterTypes.map(Any::toString) == other.parameterTypes.map(Any::toString)

    /** The patcher may widen a jump the insert pushes past its reach, which changes nothing. */
    private fun kind(instruction: Instruction): Opcode = when (instruction.opcode) {
        Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
        else -> instruction.opcode
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()
}
