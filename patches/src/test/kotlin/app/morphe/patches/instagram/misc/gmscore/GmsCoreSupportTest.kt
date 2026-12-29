/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.gmscore

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.RepoFiles
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.OptionException
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.playservices.FIREBASE_BROADCAST
import app.morphe.patches.instagram.misc.playservices.PLACEHOLDER_PACKAGE
import app.morphe.patches.instagram.misc.playservices.buildRequestIdentityThroughExtension
import app.morphe.patches.instagram.misc.playservices.firebaseRequestSender
import app.morphe.patches.instagram.misc.playservices.getBroadcastCalls
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import java.io.StringWriter
import java.security.MessageDigest
import java.util.Base64
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/**
 * #748: GmsCore support sends Instagram's requests for Google Play services to microG-RE on every
 * build it declares. Every text it rewrites is one a walk of the whole dex finds, each is rewritten
 * in place with nothing around it moving, Play services' availability check answers success, and
 * Run without Play services still finds Firebase's request sender and builds its identity through
 * the extension, whichever of the two patches runs first. Its option picks microG-RE 8, whose names
 * all start app.morphe (MicroG-RE pull 445, 8.0.0), or 7, whose names start app.revanced, and
 * writes the choice into the extension.
 */
class GmsCoreSupportTest {
    private val microG8 = GmsCoreNames(MICROG_8_VENDOR)
    private val microG7 = GmsCoreNames(MICROG_7_VENDOR)
    private val default = GmsCoreNames(GMS_CORE_DEFAULT_VENDOR)

    // -- What a text becomes ---------------------------------------------------------------------

    @Test
    fun `the names microG-RE answers to are rewritten and nothing else is`() {
        for ((names, vendor) in listOf(microG8 to "app.morphe", microG7 to "app.revanced")) {
            assertEquals(vendor, names.text("com.google"))
            assertEquals("$vendor.android.gms", names.text("com.google.android.gms"))
            assertEquals("$vendor.android.c2dm.intent.REGISTER", names.text("com.google.android.c2dm.intent.REGISTER"))
            assertEquals("$vendor.android.c2dm.intent.UNREGISTER", names.text("com.google.android.c2dm.intent.UNREGISTER"))
            assertEquals("$vendor.android.c2dm.permission.RECEIVE", names.text("com.google.android.c2dm.permission.RECEIVE"))
            assertEquals("$vendor.iid.TOKEN_REQUEST", names.text("com.google.iid.TOKEN_REQUEST"))
            assertEquals("$vendor.android.gms.permission.AD_ID", names.text("com.google.android.gms.permission.AD_ID"))
            assertEquals("$vendor.android.gms.appset.service.START", names.text("com.google.android.gms.appset.service.START"))
            assertEquals("content://$vendor.android.gsf.gservices", names.text("content://com.google.android.gsf.gservices"))
            assertEquals("content://$vendor.android.gsf.gservices/prefix", names.text("content://com.google.android.gsf.gservices/prefix"))
            assertEquals("content://$vendor.settings/partner", names.text("content://com.google.settings/partner"))
            // Firebase's placeholder, its receiver, a module id and a longer authority stay as they are.
            for (text in listOf(
                PLACEHOLDER_PACKAGE, "com.google.firebase.iid.FirebaseInstanceIdReceiver", "com.google.android.gms.flags",
                "com.google.android.gms.version", "content://com.google.android.gsf.gservicesX", "content://com.google",
                "com.google.android.c2dm", "com.googlex", "app.revanced.android.gms", "app.morphe.android.gms", "",
            )) assertNull(text, names.text(text))
        }
    }

    @Test
    fun `every listed name keeps its tail under microG-RE's vendor`() {
        for (names in listOf(microG8, microG7)) {
            for (text in GMS_PERMISSIONS + GMS_ACTIONS + GMS_AUTHORITIES) {
                assertTrue(text, text.startsWith("$GOOGLE_VENDOR."))
                assertEquals(text, names.vendor + text.removePrefix(GOOGLE_VENDOR), names.text(text))
            }
        }
        assertTrue("an action microG-RE 7.2.2 serves only under its own vendor", "com.google.android.gms.ads.service.START" in GMS_ACTIONS)
        assertEquals(17, GMS_PERMISSIONS.size)
        assertEquals(7, GMS_AUTHORITIES.size)
    }

    /** Every name of each microG-RE comes from its one prefix, as its build makes them from basePackageName. */
    @Test
    fun `each microG-RE's own names come from its vendor`() {
        assertEquals("app.morphe.android.gms", microG8.gmsPackage)
        assertEquals("app.morphe.android.c2dm.", microG8.c2dm)
        assertEquals("app.morphe.android.gms.SPOOFED_PACKAGE_NAME", microG8.spoofedPackageMetadata)
        assertEquals("app.morphe.android.gms.SPOOFED_PACKAGE_SIGNATURE", microG8.spoofedSignatureMetadata)
        assertEquals("app.revanced.android.gms", microG7.gmsPackage)
        assertEquals("app.revanced.android.c2dm.", microG7.c2dm)
        assertEquals("app.revanced.android.gms.SPOOFED_PACKAGE_NAME", microG7.spoofedPackageMetadata)
        assertEquals("app.revanced.android.gms.SPOOFED_PACKAGE_SIGNATURE", microG7.spoofedSignatureMetadata)
        assertEquals("8.0 is stable, so it's the default", MICROG_8_VENDOR, GMS_CORE_DEFAULT_VENDOR)
    }

    @Test
    fun `the certificate microG-RE shows Google is Instagram's original one`() {
        val source = File(RepoFiles.root, "extensions/instagram/src/main/java/app/hushgram/extension/instagram/misc/InstagramSignature.java").readText()
        val block = source.substringAfter("ORIGINAL_CERTIFICATE =").substringBefore(";")
        val der = Base64.getDecoder().decode(Regex("\"([^\"]*)\"").findAll(block).joinToString("") { it.groupValues[1] })
        val sha1 = MessageDigest.getInstance("SHA-1").digest(der).joinToString("") { "%02x".format(it) }
        assertEquals(INSTAGRAM_CERTIFICATE_SHA1, sha1)
        for (names in listOf(microG8, microG7)) {
            assertEquals(mapOf(names.spoofedPackageMetadata to "com.instagram.android", names.spoofedSignatureMetadata to sha1),
                names.signatureSpoofMetadata)
        }
    }

    @Test
    fun `the patch is opt in, has no switch and checks everything before the manifest changes`() {
        assertEquals(GMS_CORE_PATCH, gmsCoreSupportPatch.name)
        assertFalse(gmsCoreSupportPatch.default)
        assertEquals("Updates", gmsCoreSupportPatch.category)
        assertTrue(gmsCoreSupportPatch.description!!.contains("no switch"))
        assertTrue(gmsCoreSupportPatch.description!!.contains("microG-RE"))
        assertTrue(gmsCoreManifestPatch in gmsCoreSupportPatch.dependencies)
        assertTrue(gmsCorePreflightPatch in gmsCoreManifestPatch.dependencies)
    }

    @Test
    fun `the option picks microG-RE 8 or 7 and nothing else`() {
        val options = gmsCoreSupportPatch.options
        assertEquals(setOf("gmsCoreVendor"), options.keys)
        val option = options.getValue("gmsCoreVendor")
        assertTrue("the manifest half reads the same option", option === gmsCoreVendorOption)
        assertEquals(MICROG_8_VENDOR, option.default)
        assertEquals(mapOf("MicroG 8 and later" to "app.morphe", "MicroG 7 and older" to "app.revanced"), option.values)
        assertTrue(option.required)
        for (text in listOf(option.title!!, option.description!!)) {
            assertFalse(text, Regex("[;\u2013\u2014]| - ").containsMatchIn(text))
        }
        try {
            assertEquals(MICROG_8_VENDOR, chosenGmsCore().vendor)
            options.set("gmsCoreVendor", MICROG_7_VENDOR)
            assertEquals(MICROG_7_VENDOR, chosenGmsCore().vendor)
            for (other in listOf("com.google", "app.morphe.android.gms", "")) {
                assertThrows(other, OptionException.ValueValidationException::class.java) { options.set("gmsCoreVendor", other) }
            }
        } finally {
            option.reset()
        }
        assertEquals(MICROG_8_VENDOR, chosenGmsCore().vendor)
    }

    // -- The extension -----------------------------------------------------------------------------

    /** The extension's own prefixes match the patch's, and its stub answers the default until patched. */
    @Test
    fun `the extension knows both microG-RE and answers the default unpatched`() {
        assertEquals(MICROG_8_VENDOR, ExtensionDex.stringConstant(MICROG_EXTENSION, "MICROG_8_VENDOR"))
        assertEquals(MICROG_7_VENDOR, ExtensionDex.stringConstant(MICROG_EXTENSION, "MICROG_7_VENDOR"))
        val stub = ExtensionDex.classDef(MICROG_EXTENSION).methods.single { it.name == "patchedVendor" }
        assertEquals("()Ljava/lang/String;", "(${stub.parameterTypes.joinToString("")})${stub.returnType}")
        assertTrue("static", AccessFlags.STATIC.isSet(stub.accessFlags))
        assertEquals(listOf(GMS_CORE_DEFAULT_VENDOR), stub.implementation!!.instructions.mapNotNull { it.loaded() })
    }

    @Test
    fun `the patch writes the chosen microG-RE into the extension`() {
        for (names in listOf(microG8, microG7)) {
            val context = PatchContexts.of(listOf(ExtensionDex.classDef(MICROG_EXTENSION)))
            writeGmsCoreVendor(names)
            val code = context.patched("$MICROG_EXTENSION->patchedVendor()Ljava/lang/String;").implementation!!.instructions.toList()
            assertEquals(Opcode.CONST_STRING, code[0].opcode)
            assertEquals(names.vendor, code[0].loaded())
            assertEquals(Opcode.RETURN_OBJECT, code[1].opcode)
            assertEquals((code[0] as OneRegisterInstruction).registerA, (code[1] as OneRegisterInstruction).registerA)
        }
    }

    // -- The manifest ----------------------------------------------------------------------------

    private fun parse(xml: String): Document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())

    private fun Document.text(): String = StringWriter().also {
        TransformerFactory.newInstance().newTransformer().transform(DOMSource(this), StreamResult(it))
    }.toString()

    private fun Document.all(tag: String): List<Element> =
        getElementsByTagName(tag).let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }

    /**
     * The parts of 460's manifest the reroute reads, as aapt2 dumps them from each of its four builds, the Play
     * services version a reference to the app's own integer.
     */
    private fun instagramManifest(queries: Boolean = true) = parse(
        """<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.instagram.android">
            <uses-permission android:name="android.permission.INTERNET"/>
            <uses-permission android:name="com.google.android.c2dm.permission.RECEIVE"/>
            <application android:name="com.instagram.app.InstagramAppShell">
                <meta-data android:name="com.google.android.gms.version" android:value="@integer/google_play_services_version"/>
                <receiver android:name="com.google.firebase.iid.FirebaseInstanceIdReceiver"
                    android:permission="com.google.android.c2dm.permission.SEND" android:enabled="false" android:exported="true">
                    <intent-filter><action android:name="com.google.android.c2dm.intent.RECEIVE"/></intent-filter>
                </receiver>
            </application>
            ${if (queries) """<queries><intent><action android:name="android.intent.action.VIEW"/></intent></queries>""" else ""}
        </manifest>""",
    )

    @Test
    fun `the manifest names microG-RE's push names, its package and what it shows Google`() {
        for ((names, vendor) in listOf(microG8 to "app.morphe", microG7 to "app.revanced")) {
            val manifest = instagramManifest()
            rerouteManifestToGmsCore(manifest, names)
            val permissions = manifest.all("uses-permission").map { it.getAttribute("android:name") }
            assertEquals(listOf("android.permission.INTERNET", "$vendor.android.c2dm.permission.RECEIVE"), permissions)
            val receiver = manifest.all("receiver").single()
            assertEquals("$vendor.android.c2dm.permission.SEND", receiver.getAttribute("android:permission"))
            assertEquals("the receiver keeps its class", "com.google.firebase.iid.FirebaseInstanceIdReceiver", receiver.getAttribute("android:name"))
            assertEquals("$vendor.android.c2dm.intent.RECEIVE", manifest.all("action").first().getAttribute("android:name"))
            val queries = manifest.all("queries").single()
            assertEquals(listOf("$vendor.android.gms"), manifest.all("package").map { it.getAttribute("android:name") })
            assertTrue("microG-RE joins Instagram's own query block", manifest.all("package").single().parentNode === queries)
            val metadata = manifest.all("meta-data").associate { it.getAttribute("android:name") to it.getAttribute("android:value") }
            assertEquals("@integer/google_play_services_version", metadata["com.google.android.gms.version"])
            assertEquals("com.instagram.android", metadata["$vendor.android.gms.SPOOFED_PACKAGE_NAME"])
            assertEquals(INSTAGRAM_CERTIFICATE_SHA1, metadata["$vendor.android.gms.SPOOFED_PACKAGE_SIGNATURE"])
            assertEquals("nothing of the other microG-RE", 3, metadata.size)
            assertTrue(manifest.all("meta-data").all { it.parentNode === manifest.all("application").single() })
        }
    }

    @Test
    fun `a manifest with no query block gets one ahead of the application`() {
        val manifest = instagramManifest(queries = false)
        rerouteManifestToGmsCore(manifest, default)
        val queries = manifest.all("queries").single()
        assertEquals(default.gmsPackage, (queries.firstChild as Element).getAttribute("android:name"))
        var next = queries.nextSibling
        while (next != null && next !is Element) next = next.nextSibling
        assertEquals("application", (next as Element).tagName)
    }

    @Test
    fun `a manifest it can't reroute is refused unchanged`() {
        for ((names, other) in listOf(microG8 to microG7, microG7 to microG8)) {
            val again = instagramManifest().also { rerouteManifestToGmsCore(it, names) }
            val otherFirst = instagramManifest().also { rerouteManifestToGmsCore(it, other) }
            val noPush = parse("""<manifest package="com.instagram.android"><application/></manifest>""")
            val spoofed = listOf(names, other).map { by ->
                instagramManifest().also { manifest ->
                    manifest.all("application").single().appendChild(manifest.createElement("meta-data").apply {
                        setAttribute("android:name", by.spoofedPackageMetadata)
                        setAttribute("android:value", "com.example")
                    })
                }
            }
            val named = listOf(names, other).map { by ->
                instagramManifest().also { manifest ->
                    manifest.all("queries").single().appendChild(manifest.createElement("package").apply {
                        setAttribute("android:name", by.gmsPackage)
                    })
                }
            }
            for (manifest in listOf(again, otherFirst, noPush) + spoofed + named) {
                val before = manifest.text()
                assertThrows(PatchException::class.java) { rerouteManifestToGmsCore(manifest, names) }
                assertEquals(before, manifest.text())
            }
        }
    }

    // -- Every declared build ----------------------------------------------------------------------

    @Test
    fun eachDeclaredBundleReroutes() {
        var checked = 0
        for (version in AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                reroutes(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    @Test
    fun eachOtherBuildReroutes() {
        for (base in Fixtures.otherBuilds()) reroutes(base, base.parentFile.name)
    }

    private fun Method.key() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

    private fun Instruction.loaded(): String? =
        if (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) ((this as ReferenceInstruction).reference as StringReference).string else null

    private fun BytecodePatchContext.stock(key: String): Method =
        classDefBy(key.substringBefore("->")).methods.single { it.key() == key }

    private fun BytecodePatchContext.patched(key: String): Method =
        mutableClassDefBy(key.substringBefore("->")).methods.single { it.key() == key }

    private fun reroutes(bundle: File, label: String) {
        // The oracle: every const-string in the whole dex that a rewrite applies to, and every static
        // String field that would need one, read without the patcher's string index.
        val oracle = sortedSetOf<String>()
        val holders = LinkedHashMap<String, ClassDef>()
        val fields = mutableListOf<String>()
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                var holds = false
                for (method in classDef.methods) {
                    method.implementation?.instructions?.forEachIndexed { index, instruction ->
                        val text = instruction.loaded() ?: return@forEachIndexed
                        if (default.text(text) != null) {
                            oracle += "${method.key()}@$index $text"
                            holds = true
                        }
                    }
                }
                for (field in classDef.staticFields) {
                    val value = (field.initialValue as? StringEncodedValue)?.value ?: continue
                    if (default.text(value) != null) fields += "${classDef.type}->${field.name} = $value"
                }
                if (holds) holders[classDef.type] = ImmutableClassDef.of(classDef)
            }
        }
        val asked = FixtureDex.classesLoadingAny(bundle, setOf("MetadataValueReader", PLACEHOLDER_PACKAGE))
        val kept = FixtureDex.withStringPools(bundle, (holders.values + asked).distinctBy { it.type })
            .distinctBy { it.type }.map { ImmutableClassDef.of(it) }
        assertEquals("$label: a static String field names a text the patch would leave behind", emptyList<String>(), fields)

        val context = PatchContexts.of(kept)
        val plan = resolveGmsCore(default)
        assertEquals("$label: the patch's sites are the dex's", oracle,
            plan.texts.mapTo(sortedSetOf()) { "${it.method.key()}@${it.index} ${it.from}" })
        for (required in GMS_CORE_REQUIRED_TEXTS) assertTrue("$label: names $required", plan.texts.any { it.from == required })
        val availability = plan.availability.key()
        val methods = plan.texts.map { it.method.key() }.toSet() - availability
        val stock = methods.associateWith { key -> context.stock(key).implementation!!.instructions.map { it.opcode } }

        applyGmsCore(plan)
        for (site in plan.texts) {
            val loaded = context.patched(site.method.key()).implementation!!.instructions.toList()
                .let { it[site.index + if (site.method.key() == availability) 2 else 0] }
            assertEquals("$label ${site.method.key()}@${site.index}", site.text, loaded.loaded())
            val original = site.method.implementation!!.instructions.toList()[site.index] as OneRegisterInstruction
            assertEquals("$label: same register", original.registerA, (loaded as OneRegisterInstruction).registerA)
        }
        for ((key, opcodes) in stock) {
            assertEquals("$label $key: nothing added, taken away or turned into another instruction", opcodes,
                context.patched(key).implementation!!.instructions.map { it.opcode })
        }
        val answer = context.patched(availability).implementation!!.instructions.toList()
        assertEquals("$label: the availability check loads its answer first", Opcode.CONST, answer[0].opcode)
        assertEquals("$label: and it's success", 0, (answer[0] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("$label: and returns it", Opcode.RETURN, answer[1].opcode)
        assertEquals("$label: from the register it loaded", (answer[0] as OneRegisterInstruction).registerA,
            (answer[1] as OneRegisterInstruction).registerA)

        // Run without Play services, after GmsCore support and before it.
        val after = firebaseRequestSender()
        coexists(context, after, label, reroutedFirst = true)
        val before = PatchContexts.of(kept)
        coexists(before, firebaseRequestSender(), label, reroutedFirst = false)
    }

    private fun coexists(context: BytecodePatchContext, found: Method, label: String, reroutedFirst: Boolean) {
        val what = "$label, GmsCore support ${if (reroutedFirst) "first" else "second"}"
        val sender = context.mutableClassDefBy(found.definingClass).methods.single { it.key() == found.key() }
        sender.buildRequestIdentityThroughExtension()
        if (!reroutedFirst) PatchContexts.on(context) { applyGmsCore(resolveGmsCore(default)) }
        val code = context.patched(found.key()).implementation!!.instructions.toList()
        val texts = code.mapNotNull { it.loaded() }
        assertTrue("$what: the sender asks microG-RE", default.gmsPackage in texts)
        assertTrue("$what: with microG-RE's register action", "app.morphe.android.c2dm.intent.REGISTER" in texts)
        assertTrue("$what: and keeps Firebase's placeholder", PLACEHOLDER_PACKAGE in texts)
        assertFalse("$what: no Play services left", "com.google.android.gms" in texts)
        assertTrue("$what: no stock PendingIntent left", context.patched(found.key()).getBroadcastCalls().isEmpty())
        assertEquals("$what: the extension builds it", 1, code.count { (it as? ReferenceInstruction)?.reference?.toString() == FIREBASE_BROADCAST })
    }
}
