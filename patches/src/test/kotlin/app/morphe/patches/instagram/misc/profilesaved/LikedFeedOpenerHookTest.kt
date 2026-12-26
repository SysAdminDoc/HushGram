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
import app.morphe.patches.instagram.direct.seen.visualCode
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Likes feed row (#1120) on each build's own dex. The row starts ModalActivity on Instagram's liked
 * feed by its registry name with three arguments and no posts. The test proves each build makes that
 * feed the way the row asks for it: one maker of the Liked_Feed contextual feed, requiring exactly the
 * three arguments the row hands it, kept in the registry under the name the row uses, with
 * ModalActivity reading the screen from the extras the row fills and a loader paging feed/liked/.
 */
class LikedFeedOpenerHookTest {
    @Test fun declaredBuildsMakeTheLikedFeedTheWayTheRowOpensIt() = fixtures { check(it) }

    @Test fun otherBuildsMakeTheLikedFeedTheWayTheRowOpensItToo() = otherBuilds { check(it) }

    private fun check(bundle: File) {
        val name = bundle.parentFile.name
        PatchContexts.of(feedClasses(bundle).values)
        val found = try {
            findLikedFeed()
        } catch (failure: PatchException) {
            throw AssertionError("$name: ${failure.message}", failure)
        }
        assertEquals("$name: the maker takes the arguments, the activity and the session", listOf(BUNDLE, FRAGMENT_ACTIVITY),
            found.maker.parameterTypes.take(2).map(Any::toString))
        assertEquals("$name: the maker refuses to go without exactly the row's three arguments",
            LIKED_FEED_ARGUMENTS, requiredArguments(found.maker.visualCode()))
    }

    /** The extension's row names what the patch checked: the activity, its extras, the screen and the three arguments. */
    @Test fun theRowHandsOverWhatThePatchChecks() {
        assertEquals(MODAL_SCREEN, "L" + ExtensionDex.stringConstant(LIKED_FEED, "MODAL_SCREEN").replace('.', '/') + ";")
        assertEquals(SCREEN_NAME_EXTRA, ExtensionDex.stringConstant(LIKED_FEED, "SCREEN_NAME"))
        assertEquals(SCREEN_ARGUMENTS_EXTRA, ExtensionDex.stringConstant(LIKED_FEED, "SCREEN_ARGUMENTS"))
        assertEquals(LIKED_FEED_SCREEN, ExtensionDex.stringConstant(LIKED_FEED, "SCREEN"))
        assertEquals(LIKED_FEED_ARGUMENTS, listOf("MEDIA_IDS", "START", "USERNAME").map { ExtensionDex.stringConstant(LIKED_FEED, it) }.toSet())
    }

    /** Where the patch found the feed it offers the switch, through the whole patch's own run, and changes no code of the feed's. */
    @Test fun thePatchOffersTheRowWhereItFoundTheFeed() = fixtures { bundle ->
        val classes = feedClasses(bundle)
        val context = PatchContexts.of(classes.values + ExtensionDex.classDef(SETTINGS_STATUS))
        val before = context.makerCode()
        savedOnProfilePatch.execute(context)
        assertEquals(bundle.parentFile.name, 1, context.status("likedFeed"))
        assertEquals("${bundle.parentFile.name}: the feed's maker changed", before, context.makerCode())
    }

    /** A build whose liked feed has moved refuses naming the patch, and the patch goes on without the row. */
    @Test fun anEmptyBuildRefusesNamingThePatchAndTheRestGoesOn() {
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(emptyList<ClassDef>()).let { _ -> findLikedFeed() } }
        assertTrue(failure.message, failure.message!!.startsWith("$SAVED_PATCH: "))
        assertNull(PatchContexts.of(emptyList<ClassDef>()).let { _ -> findLikedFeedOrSkip() })

        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS), ExtensionDex.classDef(LIKED_FEED)))
        savedOnProfilePatch.execute(context)
        assertEquals("the bookmark still goes in", 1, context.status("savedOnProfile"))
        assertEquals("the row was offered with no feed found", 0, context.status("likedFeed"))
    }

    /**
     * The required-argument read: the name handed last to each (Bundle, String)String or (Bundle,
     * Object, String)V static call, loaded right there; a name it can't read counts as "?", so a
     * maker asking for something the row can't see never matches.
     */
    @Test fun requiredArgumentsAreTheNamesHandedToTheChecks() {
        val read = ImmutableMethodReference("LX/req;", "A01", listOf(BUNDLE, STRING), STRING)
        val check = ImmutableMethodReference("LX/req;", "A02", listOf(BUNDLE, OBJECT, STRING), "V")
        val optional = ImmutableMethodReference(BUNDLE, "getString", listOf(STRING), STRING)
        val code = listOf(
            ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("A")),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 2, 3, 0, 0, 0, 0, read),
            ImmutableInstruction21c(Opcode.CONST_STRING, 1, ImmutableStringReference("B")),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 3, 3, 2, 1, 0, 0, check),
            ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("C")),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 3, 0, 0, 0, 0, optional),
        )
        assertEquals(setOf("A", "B"), requiredArguments(code))

        val unread = code + listOf(
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 2, 3, 0, 0, 0, 0, read),
        )
        assertEquals(setOf("A", "B", "?"), requiredArguments(unread))
    }

    private fun BytecodePatchContext.status(name: String): Int =
        (classDefBy(SETTINGS_STATUS).methods.first { it.name == name }.implementation!!.instructions.first() as NarrowLiteralInstruction).narrowLiteral

    private fun BytecodePatchContext.makerCode(): List<String> =
        findLikedFeed().maker.visualCode().map { "${it.opcode} ${(it as? com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction)?.reference}" }

    companion object {
        private const val BUNDLE = "Landroid/os/Bundle;"
        private const val STRING = "Ljava/lang/String;"
        private const val OBJECT = "Ljava/lang/Object;"
        private const val FRAGMENT_ACTIVITY = "Landroidx/fragment/app/FragmentActivity;"
        private val cached = FixtureCache<Map<String, ClassDef>>()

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

        /**
         * The classes loading the liked feed's type, its registry name or its loader's path, ModalActivity,
         * the string pools they ask, and the extension's row.
         */
        private fun feedClasses(bundle: File): Map<String, ClassDef> = cached.get(bundle) {
            val found = FixtureDex.classesLoadingAny(bundle, setOf(LIKED_FEED_TYPE, LIKED_FEED_SCREEN, LIKED_FEED_PATH)) {
                it.type == MODAL_SCREEN
            }
            val classes = FixtureDex.withStringPools(bundle, found).associateBy { it.type }.toMutableMap()
            classes[LIKED_FEED] = ImmutableClassDef.of(ExtensionDex.classDef(LIKED_FEED))
            classes
        }
    }
}
