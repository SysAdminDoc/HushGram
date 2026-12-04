/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.heartbeat

import app.morphe.RepoFiles
import app.morphe.patches.instagram.coexist.CloneFixtures
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Stop Instagram's background helpers (#341) turns components off by name, so every name on its list
 * is held to every build of the declared Instagram: a receiver or service as the list says, in the main
 * process, not exported, with nothing listening for outside intents, and no meta-data. Without
 * meta-data, Instagram's component manager turns a component on again after each update and then
 * broadcasts ENABLING_CMPS_DONE, which the switch answers by turning the helpers off again. A
 * default-state or persist_state note would change when that manager acts.
 */
class BackgroundHelpersManifestTest {
    private val helper = Regex("""new Helper\("([A-Za-z0-9_.]+)", (true|false)\)""")

    /** The list in the extension, as (class name, is a receiver). */
    private fun helpers(): List<Pair<String, Boolean>> {
        val source = File(
            RepoFiles.root,
            "extensions/instagram/src/main/java/app/hushgram/extension/instagram/misc/BackgroundHelpers.java",
        ).readText()
        return helper.findAll(source).map { it.groupValues[1] to (it.groupValues[2] == "true") }.toList()
    }

    private fun Element.children(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    @Test
    fun theListNamesTwoHelpers() {
        assertEquals(
            listOf(
                "com.instagram.util.startup.appwarmer.KeepWarmReceiver" to true,
                "com.instagram.util.startup.tracking.TaskLifeDetectingService" to false,
            ),
            helpers(),
        )
    }

    @Test
    fun eachHelperIsInEveryBuildAsTheListSays() {
        val list = helpers()
        for ((build, file) in CloneFixtures.builds()) {
            val application = CloneFixtures.manifest(file).documentElement.children("application").single()
            for ((name, receiver) in list) {
                val tag = if (receiver) "receiver" else "service"
                val found = application.children(tag).filter { it.getAttribute("android:name") == name }
                assertEquals("$build has $name as a $tag", 1, found.size)
                val component = found.single()
                assertEquals("$build $name runs in the main process", "", component.getAttribute("android:process"))
                assertEquals("$build $name isn't exported", "false", component.getAttribute("android:exported"))
                assertTrue("$build $name takes no outside intents", component.children("intent-filter").isEmpty())
                assertTrue(
                    "$build $name carries none of the component manager's notes",
                    component.children("meta-data").isEmpty(),
                )
                val other = if (receiver) "service" else "receiver"
                assertTrue(
                    "$build has no $other named $name",
                    application.children(other).none { it.getAttribute("android:name") == name },
                )
            }
        }
    }
}
