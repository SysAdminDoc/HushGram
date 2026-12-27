/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe

import com.google.gson.JsonParser
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Morphe Manager's simple mode applies every patch whose `use` is true, so a patch outside it is
 * one most people never see. People kept asking for features that already existed because they
 * sat outside it. Every switch-gated patch is in now, with its switch off until the reader turns it
 * on, and a patch kept out needs a reason written here.
 */
class DefaultSelectionPolicyTest {
    private val keptOut = mapOf(
        "Change version code" to "Raises the version code for good: going back means uninstalling, " +
            "and every later build needs it too.",
        "GmsCore support" to "Sends Instagram's Play services requests to microG-RE when you patch, so a phone " +
            "without microG-RE may get no push notifications, with no switch to put Google's route back.",
        "Install next to Instagram" to "Moves the build to a package of its own, so it installs as a second app " +
            "with its own data and sign-in instead of updating the Instagram already on the phone.",
        "Pure black dark mode" to "Rewrites Instagram's colors when you patch, with no switch to turn it off.",
        "View DM photos and videos anonymously" to "A test feature until the sender's side is checked " +
            "with two accounts.",
    )

    private fun shippedPatches() = run {
        val catalog = File("../patches-list.json").takeIf { it.isFile } ?: File("patches-list.json")
        assertTrue("could not find the patch list from ${File(".").absolutePath}", catalog.isFile)
        JsonParser.parseString(catalog.readText()).asJsonObject.getAsJsonArray("patches")
            .map { it.asJsonObject }
    }

    @Test
    fun `every patch outside the default selection has a written reason`() {
        assertTrue("a reason can't be blank", keptOut.values.none { it.isBlank() })
        val outside = shippedPatches().filter { !it.get("use").asBoolean }.map { it.get("name").asString }
        assertEquals(
            "a patch left out of the default selection needs a reason here, and one put back needs its entry removed",
            keptOut.keys.sorted(),
            outside.sorted(),
        )
    }

    @Test
    fun `the declarations agree with the catalog`() {
        val root = File("src/main/kotlin").takeIf { it.isDirectory } ?: File("patches/src/main/kotlin")
        assertTrue("could not find the patch sources from ${File(".").absolutePath}", root.isDirectory)
        val header = Regex(
            """(?:\bpatch|bytecodePatch|resourcePatch|rawResourcePatch)\(\s*\n(?:\s*//[^\n]*\n)*\s*name = "([^"]+)",(.*?)\n\) \{""",
            RegexOption.DOT_MATCHES_ALL,
        )
        val declared = root.walkTopDown().filter { it.extension == "kt" }
            .flatMap { file -> header.findAll(file.readText()).map { it.groupValues[1] to it.groupValues[2] } }
            .toList()
        assertEquals(
            "every shipped patch is found among the declarations",
            shippedPatches().map { it.get("name").asString }.sorted(),
            declared.map { it.first }.sorted(),
        )
        val outside = declared.filter { (_, rest) -> "default = false," in rest }.map { it.first }
        assertEquals("regenerate the catalog: :patches:generatePatchesList", keptOut.keys.sorted(), outside.sorted())
    }

    /**
     * A description is what Manager shows beside the checkbox, so it's where a reader learns that a
     * patch they got by default does nothing until they turn it on, and where.
     */
    @Test
    fun `every description says where its switch is or that there isn't one`() {
        val unexplained = shippedPatches().filter { patch ->
            val description = patch.get("description").asString
            "HushGram settings" !in description && "no switch" !in description
        }.map { it.get("name").asString }
        assertEquals("a description that doesn't say where its switch is", emptyList<String>(), unexplained.sorted())
    }

    /**
     * "Starts off" or "Starts on" is a promise about the switch the patch turns on, so it has to be
     * that switch's default. Hide suggested stories and Hide Meta AI said "Starts off" while their
     * switches started on. It's checked against each family's main switch, the first one
     * PatchFamily lists for it.
     */
    @Test
    fun `a description that says how its switch starts matches the switch`() {
        val settings = listOf("../extensions", "extensions")
            .map { File(it, "instagram/src/main/java/app/hushgram/extension/instagram/settings") }
            .firstOrNull { it.isDirectory }
        assertTrue("could not find the extension's settings from ${File(".").absolutePath}", settings != null)
        val defaults = Regex("""public static final \w+Setting (\w+) =\s*new \w+Setting\("[^"]+",\s*(TRUE|FALSE)""")
            // Settings is split into a chain of classes by topic: read Settings.java and every class it extends there.
            .findAll(generateSequence(File(settings, "Settings.java")) { file ->
                Regex("""\bclass \w+ extends (\w+)""").find(file.readText())?.let { File(settings, "${it.groupValues[1]}.java") }
                    ?.takeIf { it.isFile }
            }.joinToString("\n") { it.readText() })
            .associate { it.groupValues[1] to (it.groupValues[2] == "TRUE") }
        val masters = Regex("""\n {4}[A-Z_]+\(FamilyNames\.\w+, "(\w+)", (?:null|"[^"]*")((?:,\s*Settings\.\w+)*)""")
            .findAll(File(settings, "PatchFamily.java").readText())
            .mapNotNull { family ->
                Regex("""Settings\.(\w+)""").find(family.groupValues[2])?.let { family.groupValues[1] to it.groupValues[1] }
            }.toMap()
        // A family a feature registers from its own folder: a *Feature.java extending RegisteredFamily names its
        // switches in super(name, patch name, switches...) and declares them, and its patch calls
        // enableFeatureStatus with the class's type. Its main switch is keyed by that type.
        val javaRoot = settings!!.parentFile.parentFile.parentFile.parentFile.parentFile
        val featureDefaults = javaRoot.walkTopDown().filter { it.isFile && it.name.endsWith("Feature.java") }.mapNotNull { file ->
            val text = file.readText()
            if (!Regex("""\bclass\s+${file.nameWithoutExtension}\s+extends\s+RegisteredFamily\b""").containsMatchIn(text)) return@mapNotNull null
            val first = Regex("""super\(\s*"[^"]+",\s*"[^"]+",\s*(\w+)""").find(text)?.groupValues?.get(1) ?: return@mapNotNull null
            val default = Regex("""\b$first\s*=\s*new BooleanSetting\("[^"]+",\s*(TRUE|FALSE)""").find(text)?.groupValues?.get(1)
                ?: return@mapNotNull null
            "L" + file.relativeTo(javaRoot).invariantSeparatorsPath.removeSuffix(".java") + ";" to (default == "TRUE")
        }.toMap()
        val allDefaults = defaults + featureDefaults.mapKeys { "feature ${it.key}" }
        val root = File("src/main/kotlin").takeIf { it.isDirectory } ?: File("patches/src/main/kotlin")
        val name = Regex("""(?:\bpatch|bytecodePatch|resourcePatch|rawResourcePatch)\(\s*\n(?:\s*//[^\n]*\n)*\s*name = "([^"]+)",""")
        val switchesOf = root.walkTopDown().filter { it.extension == "kt" }.mapNotNull { file ->
            val text = file.readText()
            name.findAll(text).map { it.groupValues[1] }.toList().singleOrNull()?.let { only ->
                only to (Regex("""enableStatus\("(\w+)"\)""").findAll(text).mapNotNull { masters[it.groupValues[1]] } +
                    Regex("""enableFeatureStatus\("([^"]+)"\)""").findAll(text)
                        .map { "feature " + it.groupValues[1].replace("\$EXTENSION_PACKAGE", "Lapp/hushgram/extension/instagram") }
                        .filter { it in allDefaults }).toSet()
            }
        }.toMap()
        val checked = mutableMapOf<String, Boolean>()
        val wrong = shippedPatches().mapNotNull { patch ->
            val description = patch.get("description").asString
            val says = when {
                "Starts off." in description -> false
                "Starts on." in description -> true
                else -> return@mapNotNull null
            }
            val patchName = patch.get("name").asString
            val known = switchesOf[patchName].orEmpty().filter { allDefaults[it] != null }
            if (known.isNotEmpty()) checked[patchName] = says
            val off = known.filter { allDefaults[it] != says }
            if (off.isEmpty()) null else "$patchName says it starts ${if (says) "on" else "off"}, but $off doesn't"
        }
        assertEquals("a description that disagrees with its switch's default", emptyList<String>(), wrong)
        // A pattern that stops matching would leave nothing to compare and pass on its own.
        assertEquals("Hide suggested stories wasn't checked against its switch", true, checked["Hide suggested stories"])
        assertTrue("no \"Starts off\" description was checked against its switch", checked.containsValue(false))
    }
}
