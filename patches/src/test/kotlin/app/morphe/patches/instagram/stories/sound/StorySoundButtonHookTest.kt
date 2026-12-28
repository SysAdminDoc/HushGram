/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.sound

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.media.taptoplay.REELS_PLAYER_PAUSE
import app.morphe.patches.instagram.media.taptoplay.VIDEO_PLAYER_FIELD
import app.morphe.patches.instagram.stories.autoadvance.STORY_VIEWER
import app.morphe.patches.instagram.stories.follow.BIND_FOLLOW
import app.morphe.patches.instagram.stories.follow.STORY_FOLLOW_BUTTON
import app.morphe.patches.instagram.stories.follow.hideStoryFollow
import app.morphe.patches.instagram.stories.seen.StorySeenHookTest
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StorySoundButtonHookTest {
    /** The hook the patch writes and the stubs it fills are in the StorySoundButton the bundle ships, public and static. */
    @Test
    fun theHookAndTheStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(STORY_SOUND_BUTTON).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (shape in listOf(
            BIND_SOUND_BUTTON.substringAfter("->"), "soundOn(Ljava/lang/Object;)I", "unmute(Ljava/lang/Object;)V",
            "mute(Ljava/lang/Object;)V", "itemView(Ljava/lang/Object;)Landroid/view/View;",
        )) {
            assertTrue("$shape is not in the extension: $declared", shape in declared)
        }
    }

    /**
     * Discussion #1278: on each of the version's three builds the toolbar bind, the viewer's player and its
     * unmute, mute and sound on are found, three different methods of the player's interface; the hook goes in
     * after Hide Follow on stories' hook whichever patch runs first, once, and each stub calls its method on the
     * viewer's player when it has one.
     */
    @Test
    fun eachDeclaredBuildHoldsTheSoundButtonsSites() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("every build of the version", Fixtures.BUILDS, bundles.size)
        for (apk in bundles) {
            val name = if (apk.extension == "apk") apk.parentFile.name else apk.name
            val classes = classes(apk)
            val site = PatchContexts.of(classes).let { _ -> findStorySoundButton(findAudioState().first) }
            assertEquals("$name: the player field", VIDEO_PLAYER_FIELD, site.playerField.name)
            assertEquals("$name: three methods", 3, setOf(site.unmute, site.mute, site.soundOn).size)

            val soundButton = { applyStorySoundButton(findStorySoundButton(findAudioState().first)) }
            for ((order, patches) in listOf("sound button first" to listOf(soundButton, ::hideStoryFollow), "follow first" to listOf(::hideStoryFollow, soundButton))) {
                val what = "$name, $order"
                val context = PatchContexts.of(classes)
                patches.forEach { it() }
                val binder = context.mutableClassDefBy(site.binder).methods.single {
                    it.name == site.binderName && it.parameterTypes.map(Any::toString) == site.binderParameters
                }
                val code = binder.code()
                assertEquals("$what: Hide Follow's hook first", BIND_FOLLOW, code[1].referenceText())
                assertEquals("$what: then this one", listOf(Opcode.MOVE_OBJECT_FROM16, Opcode.INVOKE_STATIC), code.subList(2, 4).map { it.opcode })
                assertEquals("$what: the hook", BIND_SOUND_BUTTON, code[3].referenceText())
                assertEquals("$what: called once", 1, code.count { it.referenceText() == BIND_SOUND_BUTTON })

                val button = context.mutableClassDefBy(STORY_SOUND_BUTTON)
                fun stub(stub: String) = button.methods.single { it.name == stub }.code()
                for ((stub, called) in listOf("soundOn" to "${site.soundOn}()Z", "unmute" to "${site.unmute}()V", "mute" to "${site.mute}()V")) {
                    val filled = stub(stub)
                    assertEquals("$what: $stub reads the viewer's player", listOf(Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.IF_EQZ, Opcode.INVOKE_INTERFACE),
                        filled.take(4).map { it.opcode })
                    assertEquals("$what: $stub's viewer", STORY_VIEWER, filled[0].referenceText())
                    assertEquals("$what: $stub's player", site.playerField.toString(), filled[1].referenceText())
                    assertEquals("$what: $stub calls", "${site.playerField.type}->$called", filled[3].referenceText())
                }
                assertEquals("$what: the item view", site.itemView.toString(), stub("itemView")[1].referenceText())
            }
        }
    }

    /** The toolbar bind's classes, the viewer's, its player's and their implementations, what the audio toggle reads, and the extension's two classes. */
    private fun classes(apk: File): List<ClassDef> {
        val toggles = FixtureDex.classesLoading(apk, REELS_PLAYER_PAUSE)
        val viewerClass = FixtureDex.classes(apk, setOf(STORY_VIEWER)).getValue(STORY_VIEWER)
        val player = viewerClass.fields.single { it.name == VIDEO_PLAYER_FIELD }.type
        val named = (listOf(viewerClass) + toggles).flatMap { c ->
            c.methods.flatMap { m ->
                m.code().flatMap { instruction ->
                    when (val ref = (instruction as? ReferenceInstruction)?.reference) {
                        is MethodReference -> listOf(ref.definingClass, ref.returnType) + ref.parameterTypes.map(Any::toString)
                        is FieldReference -> listOf(ref.definingClass, ref.type)
                        else -> emptyList()
                    }
                }
            }
        }.filter { it.startsWith("L") }.toSet()
        val found = mutableMapOf<String, ClassDef>()
        StorySeenHookTest().fixtureClasses(apk).forEach { found[it.type] = it }
        FixtureDex.classes(apk, named + player + STORY_VIEWER).values.forEach { found.putIfAbsent(it.type, it) }
        toggles.forEach { found.putIfAbsent(it.type, it) }
        FixtureDex.forEach(apk) { dex ->
            for (classDef in dex.classes) {
                if (player in classDef.interfaces) found.putIfAbsent(classDef.type, ImmutableClassDef.of(classDef))
            }
        }
        for (type in listOf(STORY_SOUND_BUTTON, STORY_FOLLOW_BUTTON)) found[type] = ImmutableClassDef.of(ExtensionDex.classDef(type))
        return found.values.toList()
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()
}
