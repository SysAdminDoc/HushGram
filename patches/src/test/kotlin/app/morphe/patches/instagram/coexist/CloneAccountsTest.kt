/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.coexist

import app.morphe.PatchContexts
import app.morphe.patcher.Patcher
import app.morphe.patcher.PatcherConfig
import app.morphe.patcher.PatcherContext
import app.morphe.patcher.PatcherResult
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.ResourcePatchContext
import app.morphe.patcher.resource.ResourceMode
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Document
import java.io.File
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Install next to Instagram gives the copy an account type of its own, since Android lets one installed
 * app own www.instagram.com and Meta's Instagram already does beside it (#240): the authenticator's XML
 * declares the copy's type and no AccountManager call in the copy's code is handed Instagram's.
 */
class CloneAccountsTest {
    @get:Rule val folder = TemporaryFolder()

    private val clone = "com.hush.second"
    private val type = "com.hush.second.www.instagram.com"

    /**
     * Each 460 build hands AccountManager Instagram's type four times by a string of its own: getAccountsByType
     * twice by a const-string (LX/0aox;->onSuccess and FamilyAppsUserValuesProvider on 386614099) and twice by
     * LX/0000;->A00(0x119), the pool that also answers the host for links (LX/0FPi;->A00 and LX/0FWz;->A02). Three
     * enums list Meta's apps by account type, Facebook's com.facebook.auth.login first: the FX accounts' LX/0Cbf,
     * whose entry the account Instagram adds for itself reads (LX/0UXU;->invoke builds the Account from it), and
     * the SSO sources LX/05Hb and LX/0CZP.
     */
    private val uses = mapOf(AccountUse.ACCOUNT_CALL to 4, AccountUse.APP_TABLE to 3)

    /**
     * The loads of the host that stay, in host checks, host lists and links. armeabi-v7a loads it once more,
     * for a link's host check that builds its list of two hosts by a call (LX/0bbS;->A00 on 386614098).
     */
    private val keptLoads = mapOf("386614099" to 27, "386614098" to 28, "386614100" to 27)

    @Test fun theCopysTypeIsInstagramsWithThePackageInFront() {
        assertEquals(type, cloneAccountType(clone))
        assertEquals("$DEFAULT_PACKAGE.www.instagram.com", cloneAccountType(DEFAULT_PACKAGE))
    }

    @Test fun everyBuildHandsAccountManagerTheCopysTypeAndKeepsTheLinks() {
        val failures = CloneFixtures.builds().mapNotNull { (build, file) ->
            runCatching { checkCode(build, file) }.exceptionOrNull()?.let { "[$build] ${it.message}" }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private fun checkCode(build: String, file: File) {
        val classes = CloneFixtures.classesLoading(file) { it == INSTAGRAM_ACCOUNT_TYPE }
        val context = PatchContexts.of(classes)
        val plan = context.planCloneAccounts(clone)
        println("[$build] ${plan.summary()}")
        plan.sites.forEach { println("[$build]   $it") }
        plan.requireComplete()
        assertEquals("[$build] uses", uses, AccountUse.entries.associateWith(plan::count))
        assertEquals("[$build] links keep the host", keptLoads[build], plan.sites.count { it.use == null })
        assertTrue("[$build] the tables are enums", plan.sites.filter { it.use == AccountUse.APP_TABLE }
            .all { site -> classes.single { it.type == site.type }.superclass == "Ljava/lang/Enum;" && site.method == "<clinit>()V" })

        context.applyCloneAccounts(plan)

        val after = context.planCloneAccounts(clone)
        assertEquals("[$build] no use is left", emptyList<String>(), after.moves.map { "$it" })
        assertEquals("[$build] the links are untouched", plan.sites.filter { it.use == null }.map { "$it" }, after.sites.map { "$it" })
        val classesAfter = classes.map { context.classDefBy(it.type) }
        assertEquals("[$build] the copy's type is loaded once per use", plan.moves.size, classesAfter.sumOf { classDef ->
            classDef.methods.sumOf { method -> method.implementation?.instructions?.count { it.text() == type } ?: 0 }
        })
        assertEquals("[$build] AccountManager calls given Instagram's type", emptyList<String>(), accountCallsOnInstagram(context, classesAfter))
        for (table in classesAfter.filter { it.superclass == "Ljava/lang/Enum;" && loads(it, "com.facebook.auth.login") }) {
            assertTrue("[$build] ${table.type} still lists Instagram's type", !loads(table, INSTAGRAM_ACCOUNT_TYPE))
            assertTrue("[$build] ${table.type} lists the copy's type", loads(table, type))
        }
    }

    private fun Instruction.text(): String? =
        if (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) ((this as ReferenceInstruction).reference as StringReference).string else null

    private fun loads(classDef: ClassDef, text: String) =
        classDef.methods.any { method -> method.implementation?.instructions?.any { it.text() == text } == true }

    /**
     * Read from each call back: every AccountManager call and new Account in [classes] whose String argument
     * was last set, a few instructions before and through moves, to Instagram's type, loaded or a pool's answer.
     */
    private fun accountCallsOnInstagram(context: BytecodePatchContext, classes: List<ClassDef>): List<String> {
        val pools = Pools(context)
        val found = mutableListOf<String>()
        for (classDef in classes) for (method in classDef.methods) {
            val code = method.implementation?.instructions?.toList() ?: continue
            for (at in code.indices) {
                val called = (code[at] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                if (called.definingClass != "Landroid/accounts/AccountManager;" &&
                    !(called.definingClass == "Landroid/accounts/Account;" && called.name == "<init>")
                ) {
                    continue
                }
                for (register in arguments(code[at])) {
                    var held = register
                    var text: String? = null
                    for (back in at - 1 downTo maxOf(0, at - 24)) {
                        val write = code[back]
                        if (!write.writes(held)) continue
                        if (write.opcode == Opcode.MOVE_OBJECT || write.opcode == Opcode.MOVE_OBJECT_FROM16 || write.opcode == Opcode.MOVE_OBJECT_16) {
                            held = (write as TwoRegisterInstruction).registerB
                            continue
                        }
                        text = pools.loadAt(code, back)?.text
                        break
                    }
                    if (text == INSTAGRAM_ACCOUNT_TYPE) found += "${classDef.type}->${method.name}@$at ${called.name}"
                }
            }
        }
        return found
    }

    /** A class whose [body] loads Instagram's type somewhere, as one static method. */
    private fun holder(name: String, registers: Int, body: String): ImmutableClassDef {
        val method = MutableMethod(ImmutableMethod(
            name, "run", emptyList(), "V", AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null,
            ImmutableMethodImplementation(registers, emptyList(), null, null),
        ))
        method.addInstructionsWithLabels(0, body.trimIndent())
        return ImmutableClassDef(name, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, emptyList(), listOf(method))
    }

    /** An enum listing Meta's apps by account type, as 460's are: Facebook's, then Instagram's, at one argument. */
    private fun table(): ImmutableClassDef {
        val name = "Lx/Apps;"
        val init = ImmutableMethod(
            name, "<init>", listOf(
                ImmutableMethodParameter("Ljava/lang/String;", null, null),
                ImmutableMethodParameter("I", null, null),
                ImmutableMethodParameter("Ljava/lang/String;", null, null),
            ), "V", AccessFlags.PRIVATE.value or AccessFlags.CONSTRUCTOR.value, null, null,
            ImmutableMethodImplementation(4, listOf(
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            ), null, null),
        )
        val clinit = MutableMethod(ImmutableMethod(
            name, "<clinit>", emptyList(), "V", AccessFlags.STATIC.value or AccessFlags.CONSTRUCTOR.value, null, null,
            ImmutableMethodImplementation(6, emptyList(), null, null),
        ))
        clinit.addInstructionsWithLabels(0, """
            const-string v4, "com.facebook.auth.login"
            const-string v2, "FACEBOOK"
            const/4 v1, 0x0
            new-instance v0, Lx/Apps;
            invoke-direct {v0, v2, v1, v4}, Lx/Apps;-><init>(Ljava/lang/String;ILjava/lang/String;)V
            const-string v2, "INSTAGRAM"
            const/4 v1, 0x1
            const-string v4, "www.instagram.com"
            new-instance v0, Lx/Apps;
            move-object v5, v4
            invoke-direct {v0, v2, v1, v5}, Lx/Apps;-><init>(Ljava/lang/String;ILjava/lang/String;)V
            return-void
        """.trimIndent())
        return ImmutableClassDef(name, AccessFlags.PUBLIC.value or AccessFlags.ENUM.value, "Ljava/lang/Enum;", null, null, null,
            emptyList(), listOf(init, clinit))
    }

    private val accounts = """
        const/4 v1, 0x0
        const-string v0, "www.instagram.com"
        invoke-virtual {v1, v0}, Landroid/accounts/AccountManager;->getAccountsByType(Ljava/lang/String;)[Landroid/accounts/Account;
        move-result-object v2
        const-string v0, "www.instagram.com"
        const-string v3, "someone"
        new-instance v2, Landroid/accounts/Account;
        invoke-direct {v2, v3, v0}, Landroid/accounts/Account;-><init>(Ljava/lang/String;Ljava/lang/String;)V
        return-void
    """

    private val link = """
        const/4 v1, 0x0
        const-string v0, "www.instagram.com"
        invoke-virtual {v1, v0}, Landroid/net/Uri${'$'}Builder;->authority(Ljava/lang/String;)Landroid/net/Uri${'$'}Builder;
        const-string v0, "www.instagram.com"
        const-string v2, "someone"
        new-instance v3, Landroid/accounts/Account;
        invoke-direct {v3, v0, v2}, Landroid/accounts/Account;-><init>(Ljava/lang/String;Ljava/lang/String;)V
        return-void
    """

    /**
     * The type handed to AccountManager, to an Account as its type and to a table's constructor beside
     * Facebook's moves; the host in a link, and the name an Account is given, stay.
     */
    @Test fun onlyTheAccountUsesMove() {
        val context = PatchContexts.of(listOf(holder("Lx/Accounts;", 4, accounts), holder("Lx/Link;", 4, link), table()))
        val plan = context.planCloneAccounts(clone)
        plan.requireComplete()
        assertEquals(mapOf(AccountUse.ACCOUNT_CALL to 2, AccountUse.APP_TABLE to 1), AccountUse.entries.associateWith(plan::count))
        assertEquals(listOf("Lx/Link;", "Lx/Link;"), plan.sites.filter { it.use == null }.map { it.type })
        context.applyCloneAccounts(plan)
        val after = context.planCloneAccounts(clone)
        assertEquals(0, after.moves.size)
        assertEquals(2, after.sites.size)
        val strings = context.classDefBy("Lx/Accounts;").methods.single().implementation!!.instructions.mapNotNull { it.text() }
        assertEquals(listOf(type, type, "someone"), strings)
        val table = context.classDefBy("Lx/Apps;").methods.single { it.name == "<clinit>" }.implementation!!.instructions.mapNotNull { it.text() }
        assertEquals(listOf("com.facebook.auth.login", "FACEBOOK", "INSTAGRAM", type), table)
    }

    /** Code that never hands Instagram's type to AccountManager, or lists no table of Meta's apps, is refused. */
    @Test fun codeWithoutTheAccountUsesIsRefused() {
        for ((classes, missing) in listOf(
            listOf(holder("Lx/Link;", 4, link), table()) to "AccountManager",
            listOf(holder("Lx/Accounts;", 4, accounts), holder("Lx/Link;", 4, link)) to "table",
        )) {
            val refusal = assertThrows(PatchException::class.java) { PatchContexts.of(classes).planCloneAccounts(clone).requireComplete() }
            assertTrue(refusal.message, refusal.message!!.contains(missing))
        }
    }

    @Test fun theChangedCodeIsRefusedWithoutChangingAnything() {
        val context = PatchContexts.of(listOf(holder("Lx/Accounts;", 4, accounts), table()))
        val plan = context.planCloneAccounts(clone)
        val stale = AccountPlan(plan.accountType, plan.sites.map { AccountSite(it.type, it.method, it.index + 1, it.register, it.pooled, it.use, it.why) })
        assertThrows(PatchException::class.java) { context.applyCloneAccounts(stale) }
        assertEquals(plan.sites.map { "$it" }, context.planCloneAccounts(clone).sites.map { "$it" })
    }

    private fun parse(xml: String): Document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.trimIndent().byteInputStream())

    private fun authenticatorXml(accountType: String) =
        """<account-authenticator xmlns:android="http://schemas.android.com/apk/res/android" android:accountType="$accountType" />"""

    @Test fun theManifestNamesItsAuthenticatorsEachOnce() {
        val manifest = parse("""
            <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.instagram.android">
                <application>
                    <service android:name=".Auth">
                        <intent-filter><action android:name="android.accounts.AccountAuthenticator" /></intent-filter>
                        <meta-data android:name="android.accounts.AccountAuthenticator" android:resource="@xml/authenticator" />
                    </service>
                    <service android:name=".Again">
                        <meta-data android:name="android.accounts.AccountAuthenticator" android:resource="@xml/authenticator" />
                        <meta-data android:name="something.else" android:resource="@xml/other" />
                    </service>
                </application>
            </manifest>
        """)
        assertEquals(listOf("xml/authenticator"), manifestAuthenticators(manifest))
        for ((text, why) in listOf(
            """<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application /></manifest>""" to "no account authenticator",
            """<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application><service>
                <meta-data android:name="android.accounts.AccountAuthenticator" android:resource="@android:xml/x" />
            </service></application></manifest>""" to "not one of the app's resources",
        )) {
            val refusal = assertThrows(PatchException::class.java) { manifestAuthenticators(parse(text)) }
            assertTrue(refusal.message, refusal.message!!.contains(why))
        }
    }

    @Test fun anAuthenticatorThatIsntInstagramsIsRefused() {
        val res = folder.newFolder("res")
        File(res, "xml").mkdirs()
        File(res, "xml/authenticator.xml").writeText(authenticatorXml(INSTAGRAM_ACCOUNT_TYPE))
        File(res, "xml-v31").mkdirs()
        File(res, "xml-v31/authenticator.xml").writeText(authenticatorXml(INSTAGRAM_ACCOUNT_TYPE))
        assertEquals(listOf("res/xml/authenticator.xml", "res/xml-v31/authenticator.xml"), readAuthenticators(res, listOf("xml/authenticator")))
        File(res, "xml-v31/authenticator.xml").writeText(authenticatorXml("com.example"))
        val other = assertThrows(PatchException::class.java) { readAuthenticators(res, listOf("xml/authenticator")) }
        assertTrue(other.message, other.message!!.contains("\"com.example\""))
        val missing = assertThrows(PatchException::class.java) { readAuthenticators(res, listOf("xml/gone")) }
        assertTrue(missing.message, missing.message!!.contains("wasn't decoded"))

        val authenticator = parse(authenticatorXml(INSTAGRAM_ACCOUNT_TYPE))
        moveAuthenticator(authenticator, clone)
        assertEquals(type, authenticator.documentElement.getAttribute("android:accountType"))
        assertThrows(PatchException::class.java) { moveAuthenticator(authenticator, clone) }
    }

    /**
     * Each build decoded on request, as Manager decodes it: the manifest's one authenticator is
     * xml/authenticator (res/scj.xml or res/sck.xml in the APK), declaring Instagram's type, and the copy's
     * type is what the encoded resources carry.
     */
    @Test fun everyBuildsAuthenticatorDeclaresTheCopysTypeThroughTheEncoder() {
        val failures = CloneFixtures.builds().mapNotNull { (build, file) ->
            runCatching { checkAuthenticator(build, file) }.exceptionOrNull()?.let { "[$build] $it" }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private fun checkAuthenticator(build: String, file: File) {
        val work = folder.newFolder("authenticator-$build")
        val apk = if (file.extension == "apks") {
            File(work, "base.apk").also { base ->
                ZipFile(file).use { bundle -> bundle.getInputStream(bundle.getEntry("base.apk")).use { input -> base.outputStream().use(input::copyTo) } }
            }
        } else {
            file
        }
        val patched = File(work, "patched.apk")
        onRequest(apk, File(work, "patch")) { context ->
            val authenticators = context.document("AndroidManifest.xml").use { manifestAuthenticators(it) }
            assertEquals(listOf("xml/authenticator"), authenticators)
            context.decodeAuthenticators(authenticators)
            val files = readAuthenticators(context.get("res"), authenticators)
            assertEquals(listOf("res/xml/authenticator.xml"), files)
            for (path in files) context.document(path).use { moveAuthenticator(it, clone) }
            encoded(context).copyTo(patched)
        }
        onRequest(patched, File(work, "check")) { context ->
            context.decodeAuthenticators(listOf("xml/authenticator"))
            val moved = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(context.get("res"), "xml/authenticator.xml"))
            assertEquals(type, moved.documentElement.getAttribute("android:accountType"))
        }
        work.deleteRecursively()
    }

    /** [apk]'s manifest decoded and the rest left for decode(), as Manager's patcher decodes on request, pinned to morphe-patcher 2.9.1. */
    private fun <T> onRequest(apk: File, workspace: File, block: (ResourcePatchContext) -> T): T {
        val config = PatcherConfig(apkFile = apk, temporaryFilesPath = workspace)
        PatcherConfig::class.java.getMethod("setResourceMode\$morphe_patcher", ResourceMode::class.java)
            .invoke(config, ResourceMode.FULL)
        return Patcher(config).use { patcher ->
            // PatcherBehavior is internal to the patcher, so it's reached by its JVM name.
            val onRequest = Class.forName("app.morphe.patcher.PatcherBehavior").getField("ON_REQUEST_RESOURCE_DECODING").get(null)
            PatcherConfig::class.java.getMethod("setBehaviors\$morphe_patcher", Set::class.java).invoke(config, setOf(onRequest))
            val context = PatcherContext::class.java.getMethod("getResourceContext\$morphe_patcher")
                .invoke(patcher.context) as ResourcePatchContext
            ResourcePatchContext::class.java.getMethod("decodeResources\$morphe_patcher", ResourceMode::class.java)
                .invoke(context, ResourceMode.FULL)
            block(context)
        }
    }

    private fun encoded(context: ResourcePatchContext): File {
        val result = ResourcePatchContext::class.java.getMethod("get").invoke(context) as PatcherResult.PatchedResources
        return requireNotNull(result.resourcesApk) { "the patcher encoded no resources APK" }
    }
}
