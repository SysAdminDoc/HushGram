/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download.video

import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.feed.hold.SPEED_RESET_TAG
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Where Playback speed in a feed post's menu learns which post the feed's player has loaded, on the declared builds. */
class FeedPlayerSiteTest {
    private val anyObject = "Ljava/lang/Object;"

    /**
     * The end of a hold for 2x leads to the feed's player manager, and the manager's own getter of a post
     * reads its record of what's loaded and then the post that record keeps, the two fields the
     * extension's bridge reads. Both are public on public classes, or the extension couldn't read them.
     */
    @Test
    fun eachDeclaredBuildSaysWhichPostTheFeedsPlayerHasLoaded() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
        for (bundle in bundles) {
            val label = bundle.name
            val media = FixtureDex.models(bundle).media
            val classes = slice(bundle, media)
            val context = PatchContexts.of(classes)

            val player = context.findFeedPlayer()
            assertTrue("$label: the feed's player isn't found", player != null)
            player!!

            assertEquals("$label: the record is the manager's", player.manager, player.loaded.definingClass)
            val above = generateSequence(player.loaded.type) { type -> classes.firstOrNull { it.type == type }?.superclass }.toList()
            assertTrue("$label: ${player.post} isn't kept by the record's class or one above it ($above)", player.post.definingClass in above)
            assertEquals("$label: the post is kept as an object", anyObject, player.post.type)
            for (field in listOf(player.loaded, player.post)) {
                val owner = classes.single { it.type == field.definingClass }
                assertTrue("$label: ${owner.type} isn't public", AccessFlags.PUBLIC.isSet(owner.accessFlags))
                val declared = owner.fields.single { it.name == field.name && it.type == field.type }
                assertTrue("$label: $field isn't public", AccessFlags.PUBLIC.isSet(declared.accessFlags) && !AccessFlags.STATIC.isSet(declared.accessFlags))
            }

            val getter = classes.single { it.type == player.manager }.methods.single {
                !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == media && it.parameterTypes.isEmpty()
            }
            val reads = getter.code().filter { it.opcode == Opcode.IGET_OBJECT }.map { (it as ReferenceInstruction).reference.toString() }
            val record = reads.indexOf(player.loaded.toString())
            val post = reads.indexOf(player.post.toString())
            assertTrue("$label: ${getter.name} reads the record, then its post ($reads)", record in 0 until post)
        }
    }

    /** The classes loading the hold's tag, what its end names, the post model, and what the manager's getter of a post reads. */
    private fun slice(bundle: File, media: String): List<ClassDef> {
        val tagged = FixtureDex.classesLoading(bundle, SPEED_RESET_TAG)
        assertTrue("${bundle.name}: no class loads $SPEED_RESET_TAG", tagged.isNotEmpty())
        val classes = FixtureDex.withStringPools(bundle, tagged).toMutableList()
        val named = tagged.flatMap { it.methods }.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "Z" }
            .flatMap { it.code() }.flatMap { it.typesNamed() }.toSet()
        load(bundle, classes, named + media)
        val read = classes.filter { it.type in named }.flatMap { it.methods }
            .filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == media && it.parameterTypes.isEmpty() }
            .flatMap { it.code() }.flatMap { it.typesNamed() }.toSet()
        load(bundle, classes, read)
        return classes
    }

    private fun load(bundle: File, classes: MutableList<ClassDef>, types: Set<String>) {
        val missing = types.filter { type -> type.startsWith("L") && classes.none { it.type == type } }.toSet()
        if (missing.isNotEmpty()) classes += FixtureDex.classes(bundle, missing).values
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.typesNamed(): List<String> = when (val reference = (this as? ReferenceInstruction)?.reference) {
        is FieldReference -> listOf(reference.definingClass, reference.type)
        is MethodReference -> listOf(reference.definingClass)
        is TypeReference -> listOf(reference.type)
        else -> emptyList()
    }
}
