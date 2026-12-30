/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.coexist

import app.morphe.ExtensionDex
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The code half on every build of Instagram 460.0.0.45.74. Each build names its own package by the same
 * uses, Redex's names aside, and every use that means the running app moves while the rest stay.
 */
class CloneCodeTest {
    private val clone = "com.hush.second"

    /**
     * The const-string loads of an authority each build has, and the loads of Instagram's package that stay,
     * as each build's plan counts them. 460 loads 29, 30, 32 and 29 (arm64, armeabi-v7a, x86 and x86_64), as the
     * dex's const-string loads of the manifest's authorities count them, 14 of them com.instagram.fileprovider and
     * the rest one or a few times each, and keeps 95, 96, 95 and 95.
     */
    private val authorityLoads = mapOf(
        "386614099" to 29,
        "386614098" to 30,
        "386614100" to 32,
        "386614101" to 29,
    )
    private val keptLoads = mapOf(
        "386614099" to 95,
        "386614098" to 96,
        "386614100" to 95,
        "386614101" to 95,
    )

    /**
     * The release and debug list checks sit in one shared helper. 460 leaves one of them: R8 knows the answer
     * to the two it inlines (LX/04OG;->A06 still asks for the package and drops it) and to the helper that takes a
     * Context, so only the one that takes a name is left (LX/08Tk;->A0g on 386614099). Its own intents count 13.
     */
    private val uses = mapOf(
        SelfUse.INLINED to 5, SelfUse.PACKAGE_MANAGER to 7, SelfUse.OWN_INTENT to 13,
        SelfUse.NAME_CHECK to 7, SelfUse.CALLER_CHECK to 3, SelfUse.PROVIDER_OWNER to 4, SelfUse.RELEASE_AND_DEBUG to 1,
        SelfUse.DEX_LOAD_REPORT to 2,
    )

    /**
     * The builds whose uses differ from the rest: 460's armeabi-v7a build aims one intent more at Instagram's own
     * package. Every build compares the deeplink launcher's fallback target inline with Meta's package names, and
     * a load that is also compared with a value this can't trace stays.
     */
    private val usesBy = mapOf(
        "386614098" to mapOf(SelfUse.OWN_INTENT to 14),
    )

    /**
     * Google Play's uses, five on every 460 build.
     */
    private val googlePlayUses = mapOf(
        "386614099" to 5,
        "386614098" to 5,
        "386614100" to 5,
        "386614101" to 5,
    )

    /**
     * The share handler's caller check: in BaseShareHandlerActivity or its subclass
     * ClipsMusicShareHandlerActivity, the builds of one version not always agreeing: 460's armeabi-v7a and x86
     * builds have it in the subclass, its arm64 and x86_64 builds in the base class.
     */
    private val shareHandler = mapOf(
        "386614099" to "BaseShareHandlerActivity",
        "386614098" to "ClipsMusicShareHandlerActivity",
        "386614100" to "ClipsMusicShareHandlerActivity",
        "386614101" to "BaseShareHandlerActivity",
    )

    /**
     * The uses in classes Redex leaves named, the same in every build but for [shareHandler]. Redex renames the
     * Play billing classes, so theirs count among the LX/ ones.
     */
    private fun namedUses(build: String) = listOf(
        "Lcom/facebook/common/dextricks/achilles/Achilles; DEX_LOAD_REPORT",
        "Lcom/facebook/common/dextricks/achilles/Achilles; DEX_LOAD_REPORT",
        "Lcom/facebook/rti/mqtt/manager/MqttBackgroundServiceDelegate; NAME_CHECK",
        "Lcom/instagram/common/resources/downloadable/impl/WaitingForStringsActivity; OWN_INTENT",
        "Lcom/instagram/inappbrowser/service/BrowserLiteCallbackService\$BrowserLiteCallbackImpl; CALLER_CHECK",
        "Lcom/instagram/share/handleractivity/${shareHandler.getValue(build)}; CALLER_CHECK",
        "Linstagram/features/stories/fragment/ReelViewerFragment; CALLER_CHECK",
    ).sorted()

    private fun ownPackage() = ExtensionDex.classDef(OWN_PACKAGE_CLASS)

    @Test fun everyBuildMovesItsOwnUsesAndKeepsTheRest() {
        val builds = CloneFixtures.builds()
        assertEquals(authorityLoads.keys, builds.keys)
        // Every build is checked before any failure is reported, so one run shows each build's counts.
        val failures = builds.mapNotNull { (build, file) ->
            runCatching { checkBuild(build, file) }.exceptionOrNull()?.let { "[$build] ${it.message}" }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private fun checkBuild(build: String, file: java.io.File) {
        run {
            val authorities = readCloneManifest(CloneFixtures.manifest(file)).authorities
            val classes = CloneFixtures.classes(file, authorities)
            if (build == "386614099") {
                val withoutAnswer = PatchContexts.of(classes).let { _ -> planClone(clone, authorities) }
                val refusal = assertThrows(PatchException::class.java) { withoutAnswer.requireComplete() }
                assertTrue(refusal.message, refusal.message!!.contains("OwnPackage.name()"))
            }
            val context = PatchContexts.of(classes + ownPackage())
            val plan = planClone(clone, authorities)
            plan.requireComplete()
            println("[$build] ${plan.summary()}")
            plan.sites.forEach { println("[$build]   $it") }

            assertEquals("[$build] uses", uses + usesBy[build].orEmpty() + (SelfUse.GOOGLE_PLAY to googlePlayUses[build]), SelfUse.entries.associateWith(plan::count))
            assertEquals("[$build] uses in named classes", namedUses(build), plan.sites.filter { it.use != null && !it.type.startsWith("LX/") }
                .map { "${it.type} ${it.use!!.name}" }.sorted())
            assertTrue("[$build] each use moves to the copy", plan.sites.filter { it.use != null }.all { it.to == clone })
            assertEquals("[$build] authority loads", authorityLoads[build], plan.rewrites.count { it.use == null })
            assertTrue("[$build] each authority load names the copy's", plan.rewrites.filter { it.use == null }.all { it.to!!.removePrefix("content://").startsWith("$clone.") })
            assertEquals("[$build] kept loads", keptLoads[build], plan.kept.size)
            assertTrue("[$build] the extension's answer", plan.ownPackage?.to == clone)

            applyClone(plan)

            val after = planClone(clone, authorities)
            assertEquals("[$build] no use is left", 0, after.sites.count { it.use != null })
            assertEquals("[$build] no load names an authority Instagram declares, pooled or not", emptyList<CloneSite>(), after.authorities)
            assertEquals("[$build] the kept loads are untouched", plan.kept.map { "$it" }, after.kept.map { "$it" })
            val answer = context.classDefBy(OWN_PACKAGE_CLASS).methods.single { it.name == "name" }.implementation!!.instructions
                .filter { it.opcode == Opcode.CONST_STRING || it.opcode == Opcode.CONST_STRING_JUMBO }
                .map { ((it as ReferenceInstruction).reference as StringReference).string }
            assertEquals("[$build] OwnPackage.name()", listOf(clone), answer)
        }
    }

    @Test fun codeWithoutInstagramsUsesIsRefused() {
        val empty = PatchContexts.of(listOf(ownPackage())).let { _ -> planClone(clone, listOf("com.instagram.fileprovider")) }
        val refusal = assertThrows(PatchException::class.java) { empty.requireComplete() }
        assertTrue(refusal.message, refusal.message!!.contains("found no code that loads $INSTAGRAM"))
    }

    @Test fun theExtensionAnswersWithOneStringThePatchCanMove() {
        val method = ownPackage().methods.single { it.name == "name" }
        val strings = method.implementation!!.instructions.mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }
        assertEquals(listOf(INSTAGRAM), strings)
    }

    /** A return launched through an application context, or launched twice, is refused before anything changes. */
    @Test fun aLanguagePackReturnOutsideTheActivityIsRefusedWithoutChangingCode() {
        for ((case, original) in listOf(
            "through an application context" to waitingForStrings(4, throughApplication = true),
            "twice" to waitingForStrings(4, copies = 2),
        )) {
            val context = PatchContexts.of(listOf(original))
            val before = context.mutableClassDefBy(WAITING_FOR_STRINGS).methods.single().implementation!!.instructions.toList()
            assertThrows(case, PatchException::class.java) { keepLanguagePackReturnInTask() }
            assertEquals(case, before, context.classDefBy(WAITING_FOR_STRINGS).methods.single().implementation!!.instructions.toList())
        }
    }

    /**
     * Every 460 build launches the return from the activity itself (WaitingForStringsActivity.A01 on
     * 386614099), so the patch finds nothing to change and changes nothing.
     */
    @Test fun languagePackReturnFromTheActivityIsLeftAsItIs() {
        val context = PatchContexts.of(listOf(waitingForStrings(4)))
        val before = context.mutableClassDefBy(WAITING_FOR_STRINGS).methods.single().implementation!!.instructions.toList()
        keepLanguagePackReturnInTask()
        assertEquals(before, context.classDefBy(WAITING_FOR_STRINGS).methods.single().implementation!!.instructions.toList())
    }

    private fun waitingForStrings(registers: Int, copies: Int = 1, throughApplication: Boolean = false): ImmutableClassDef {
        val method = MutableMethod(ImmutableMethod(
            WAITING_FOR_STRINGS, "resume", listOf(ImmutableMethodParameter(WAITING_FOR_STRINGS, null, null)), "V",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null,
            ImmutableMethodImplementation(registers, emptyList(), null, null),
        ))
        val launch = if (throughApplication) {
            """
                invoke-static/range {p0 .. p0}, Lx/Contexts;->application(Landroid/content/Context;)Landroid/content/Context;
                move-result-object v1
                invoke-static {v1, v2}, Lx/Launchers;->openPublic(Landroid/content/Context;Landroid/content/Intent;)Z
            """.trimIndent()
        } else {
            "invoke-static {p0, v2}, Lx/Launchers;->openPublic(Landroid/content/Context;Landroid/content/Intent;)Z"
        }
        method.addInstructions(0, """
            const/4 v2, 0x0
            const-string v0, "com.instagram.android"
            invoke-virtual {v2, v0}, Landroid/content/Intent;->setPackage(Ljava/lang/String;)Landroid/content/Intent;
            ${List(copies) { launch }.joinToString("\n")}
            invoke-virtual/range {p0 .. p0}, Landroid/app/Activity;->finish()V
            return-void
        """.trimIndent())
        return ImmutableClassDef(WAITING_FOR_STRINGS, AccessFlags.PUBLIC.value, "Landroid/app/Activity;",
            null, null, null, emptyList(), listOf(method))
    }
}
