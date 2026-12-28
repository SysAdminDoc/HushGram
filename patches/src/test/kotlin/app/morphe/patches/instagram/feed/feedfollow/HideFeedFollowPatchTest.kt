/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.feedfollow

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.feed.ViewIdFixture
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The ordinary Follow views keep their id coverage. Subscribe's current feed renderer instead
 * needs its native eligibility answer filtered before it builds the button.
 */
class HideFeedFollowPatchTest {
    private val views = listOf(
        "row_feed_profile_header", "inline_follow_button", "follow_in_header", "subscribe_button",
        "subscribe_shortcut_button", "subscribe_shortcut_stub",
    )

    /** The extension the bundle ships has the install the application hook calls. */
    @Test
    fun theExtensionHasTheInstall() {
        val install = ExtensionDex.classDef("$EXTENSION_PACKAGE/feed/FeedFollowButton;").methods.single { it.name == "install" }
        assertTrue(AccessFlags.PUBLIC.isSet(install.accessFlags) && AccessFlags.STATIC.isSet(install.accessFlags))
    }

    @Test
    fun theNativeSubscribeFilterIsPublicAndTakesAnInt() {
        val hook = ExtensionDex.classDef(FEED_BUTTON).methods.single {
            it.name == "showSubscribe" && it.parameterTypes.map(CharSequence::toString) == listOf("I") && it.returnType == "Z"
        }
        assertTrue(AccessFlags.PUBLIC.isSet(hook.accessFlags) && AccessFlags.STATIC.isSet(hook.accessFlags))
    }

    /** The patch switches its status method on and leaves the others as they were. */
    @Test
    fun theStatusMethodIsSwitchedOn() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)))
        hideFeedFollowPatch.execute(context)
        val status = context.method(SETTINGS_STATUS, FEED_FOLLOW_STATUS).code()
        assertEquals(1, (status.first() as NarrowLiteralInstruction).narrowLiteral)
        val other = context.method(SETTINGS_STATUS, "hideComments").code()
        assertEquals("another patch's status is still off", 0, (other.first() as NarrowLiteralInstruction).narrowLiteral)
    }

    /** On each declared build the patch applies, and the build declares the ids the extension looks for. */
    @Test
    fun eachDeclaredBuildHasTheButtons() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                declares(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildHasTheButtonsToo() {
        for (base in Fixtures.otherBuilds()) declares(base, base.parentFile.name)
    }

    /**
     * #248: a followed creator's Subscribe is a Litho child with no Subscribe view id. The native
     * header's two-boolean state gates just that child, whose tap and impression call the specific
     * subscription loggers. The patch must filter the first answer before its existing branch.
     * These are the actual vendor methods, with no account or subscription manufactured by the test.
     */
    @Test
    fun eachNativeFeedSubscribeGateIsFiltered() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version ->
            Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }
        } + Fixtures.otherBuilds()
        assertEquals("every declared native build", Fixtures.BUILDS, bundles.size)
        val missed = mutableListOf<String>()
        for (bundle in bundles) {
            val label = if (bundle.name == "base.apk") bundle.parentFile.name else bundle.name
            val native = subscribeBuilds.entries.single { label.contains(it.key) }.value
            val classes = FixtureDex.classes(bundle, native.types()).values
            assertEquals("$label: the native subscription chain", native.types(), classes.map { it.type }.toSet())
            val header = classes.single { it.type == native.header }.methods.single {
                it.name == native.method && it.code().any { step -> step.string() == MEDIA_HEADER_STATE }
            }
            val before = header.code().filter { it.opcode != Opcode.NOP }
            val field = "${native.eligibility}->A00:Z"
            // What the header does in the [reach] instructions from [at], and in any static helper of its
            // own class it calls there: 459's 32-bit builds make Subscribe's label and click in one
            // (LX/00T6;->A05 on 386513438, LX/07gZ;->A05 on 386513440), called right after the branch.
            fun madeAfter(at: Int, reach: Int): List<Instruction> {
                val window = before.drop(at).take(reach)
                val helpers = window.mapNotNull { step ->
                    (step.reference() as? MethodReference)?.takeIf {
                        (step.opcode == Opcode.INVOKE_STATIC || step.opcode == Opcode.INVOKE_STATIC_RANGE) && it.definingClass == native.header
                    }
                }
                return window + helpers.flatMap { call ->
                    classes.single { it.type == native.header }.methods.filter {
                        it.name == call.name && it.parameterTypes.map(CharSequence::toString) == call.parameterTypes.map(CharSequence::toString)
                    }.flatMap { it.code() }
                }
            }
            // 453's header read the state twice and 454's to 456's read it once (386214574's LX/018f;->A0p);
            // Subscribe's read is the one its label follows.
            val read = before.indices.single { at ->
                before[at].opcode == Opcode.IGET_BOOLEAN && before[at].referenceText() == field &&
                    madeAfter(at, 12).any { (it as? NarrowLiteralInstruction)?.narrowLiteral == native.label }
            }
            val answer = (before[read] as OneRegisterInstruction).registerA
            assertEquals("$label: only the native CTA's eligibility", Opcode.IF_EQZ, before[read + 1].opcode)
            assertEquals(answer, (before[read + 1] as OneRegisterInstruction).registerA)
            assertTrue("$label: Subscribe's own label", madeAfter(read, 12).any {
                (it as? NarrowLiteralInstruction)?.narrowLiteral == native.label
            })
            assertTrue("$label: Subscribe's click", madeAfter(read, 18).any {
                it.opcode == Opcode.NEW_INSTANCE && it.referenceText() == native.click
            })
            val eligibility = classes.single { it.type == native.eligibility }
            assertEquals("$label: the subscription state", 2, eligibility.fields.count { it.type == "Z" })
            val logger = classes.single { it.type == native.logger }
            val tap = logger.methods.singleOrNull {
                it.code().any { step -> step.string() == "ig_fan_club_subscribe_cta_tap" }
            }
            assertTrue("$label: the CTA tap identifies its logger", tap != null)
            assertTrue("$label: the CTA impression identifies the same logger", logger.methods.any {
                it.code().any { step -> step.string() == "ig_fan_club_subscribe_cta_impression" }
            })
            assertTrue("$label: the click belongs to this header", classes.single { it.type == native.click }.methods.any {
                val code = it.code()
                code.any { step -> step.opcode == Opcode.CHECK_CAST && step.referenceText() == native.header } &&
                    code.any { step -> (step.reference() as? MethodReference)?.let { call ->
                        call.definingClass == native.logger && call.name == tap!!.name
                    } == true }
            })

            // Keep the header's direct native dependencies available to the production finder.
            val references = classes.flatMap { owner -> owner.methods.flatMap { it.code() } }.mapNotNull { step ->
                when (val reference = step.reference()) {
                    is TypeReference -> reference.type
                    is FieldReference -> reference.definingClass
                    is MethodReference -> reference.definingClass
                    else -> null
                }
            }.toSet()
            val context = PatchContexts.of((classes + FixtureDex.classes(bundle, references).values +
                ExtensionDex.classDef(SETTINGS_STATUS) + ExtensionDex.classDef(FEED_BUTTON)).distinctBy { it.type })
            hideFeedFollowPatch.execute(context)
            val patched = context.mutableClassDefBy(native.header).methods.single {
                it.name == header.name && it.parameterTypes.map(CharSequence::toString) == header.parameterTypes.map(CharSequence::toString)
            }
            val code = patched.code().filter { it.opcode != Opcode.NOP }
            fun filtered(steps: List<Instruction>, at: Int): Boolean {
                val call = steps.getOrNull(at + 1)?.reference() as? MethodReference
                return steps[at].opcode == Opcode.IGET_BOOLEAN && steps[at].referenceText() == field && call != null &&
                    call.definingClass == FEED_BUTTON && call.parameterTypes.map(CharSequence::toString) == listOf("I") && call.returnType == "Z"
            }
            val changedRead = code.indices.singleOrNull { filtered(code, it) }
            if (changedRead == null || code.subList(0, changedRead).count { it.referenceText() == field } !=
                before.subList(0, read).count { it.referenceText() == field }
            ) {
                missed += label
                continue
            }
            assertEquals("$label: filters that native answer", Opcode.INVOKE_STATIC_RANGE, code[changedRead + 1].opcode)
            assertEquals(answer, (code[changedRead + 1] as RegisterRangeInstruction).startRegister)
            assertEquals(1, (code[changedRead + 1] as RegisterRangeInstruction).registerCount)
            assertEquals(Opcode.MOVE_RESULT, code[changedRead + 2].opcode)
            assertEquals(answer, (code[changedRead + 2] as OneRegisterInstruction).registerA)
            assertEquals(Opcode.IF_EQZ, code[changedRead + 3].opcode)
            assertEquals(answer, (code[changedRead + 3] as OneRegisterInstruction).registerA)
            val targets = patched.implementation!!.instructions.filterIsInstance<BuilderOffsetInstruction>()
                .map { it.target.location.index }.toSet()
            val rawCode = patched.code()
            val rawRead = rawCode.indices.single { filtered(rawCode, it) }
            assertFalse("$label: no jump bypasses the answer filter", rawRead + 2 in targets || rawRead + 3 in targets)
            val unchanged = code.filterIndexed { index, _ -> index !in changedRead + 1..changedRead + 2 }
            assertEquals("$label: the other header controls stay native", before.map { it.opcode to it.referenceText() },
                unchanged.map { it.opcode to it.referenceText() })
        }
        assertEquals("native feed Subscribe gates still bypass Hide Follow", emptyList<String>(), missed)
    }

    /**
     * 459's 32-bit builds (LX/00T6;->A0o on 386513438): the header makes Subscribe's click and button in a
     * static helper of its own class, right after a branch on a boolean of a part its state holds. That
     * boolean is filtered; read off anything but the part, the header is left alone.
     */
    @Test
    fun aSubscribeMadeInTheHeadersOwnHelperIsFilteredOnItsPartsBoolean() {
        for (spoiled in listOf(false, true)) {
            val context = PatchContexts.of(helperMadeSubscribe(spoiled) + ExtensionDex.classDef(FEED_BUTTON))
            fun bind() = context.mutableClassDefBy(HELPER_HEADER).methods.single { it.name == "bind" }.code()
            val stock = bind()
            val found = runCatching { PatchContexts.on(context) { findFeedSubscribe() } }
            if (spoiled) {
                assertEquals("a boolean read off something else", "Hide Follow on feed posts: expected one native eligibility branch omitting only Subscribe",
                    found.exceptionOrNull()?.message)
                assertEquals(stock.map { it.opcode }, bind().map { it.opcode })
                continue
            }
            val site = found.getOrThrow() ?: error("no site")
            assertEquals("the part's boolean", "$HELPER_PART->eligible:Z", site.field)
            PatchContexts.on(context) { hideFeedSubscribe(site) }
            val code = bind()
            val branch = stock.indexOfFirst { it.opcode == Opcode.IF_EQZ }
            assertEquals("filtered before its branch", "$FEED_BUTTON->showSubscribe(I)Z", code[branch].referenceText())
            assertEquals(0, (code[branch] as RegisterRangeInstruction).startRegister)
            assertEquals(Opcode.MOVE_RESULT, code[branch + 1].opcode)
            assertEquals(Opcode.IF_EQZ, code[branch + 2].opcode)
            assertEquals("the rest stays", stock.map { it.opcode }, (code.take(branch) + code.drop(branch + 2)).map { it.opcode })
        }
    }

    private fun helperMadeSubscribe(spoiled: Boolean): List<ClassDef> {
        val public = AccessFlags.PUBLIC.value
        val static = public or AccessFlags.STATIC.value
        fun method(owner: String, name: String, parameters: List<String>, result: String, registers: Int, flags: Int, body: String) =
            MutableMethod(ImmutableMethod(owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, result, flags,
                null, null, ImmutableMethodImplementation(registers, emptyList(), null, null))).apply {
                addInstructions(0, body.trimIndent())
            }.let(ImmutableMethod::of)
        fun clazz(type: String, methods: List<Method>, fields: List<ImmutableField> = emptyList()) =
            ImmutableClassDef(type, public, "Ljava/lang/Object;", emptyList(), null, null, fields, methods)
        fun field(owner: String, name: String, type: String) = ImmutableField(owner, name, type, public, null, null, null)
        val logger = "Lfixture/SubscribeLogger;"
        val click = "Lfixture/SubscribeClick;"
        val button = "Lfixture/SubscribeButton;"
        val tap = "$logger->tap(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V"
        return listOf(
            clazz(logger, listOf(
                method(logger, "tap", List(3) { "Ljava/lang/String;" }, "V", 5, public,
                    "const-string v0, \"ig_fan_club_subscribe_cta_tap\"\nreturn-void"),
                method(logger, "impression", emptyList(), "V", 2, public,
                    "const-string v0, \"ig_fan_club_subscribe_cta_impression\"\nreturn-void"),
            )),
            clazz(click, listOf(method(click, "onClick", listOf("Landroid/view/View;"), "V", 6, public, """
                iget-object v0, p0, $click->owner:Ljava/lang/Object;
                check-cast v0, $HELPER_HEADER
                const/4 v1, 0x0
                invoke-virtual { v1, v1, v1, v1 }, $tap
                return-void
            """)), listOf(field(click, "owner", "Ljava/lang/Object;"))),
            clazz(HELPER_STATE, emptyList(), listOf(field(HELPER_STATE, "subscribe", HELPER_PART))),
            clazz(HELPER_PART, emptyList(), listOf(field(HELPER_PART, "eligible", "Z"), field(HELPER_PART, "filled", "Z"))),
            clazz(HELPER_HEADER, listOf(
                method(HELPER_HEADER, "make", listOf(HELPER_HEADER, HELPER_STATE), button, 4, static, """
                    new-instance v0, $click
                    new-instance v1, $button
                    return-object v1
                """),
                method(HELPER_HEADER, "bind", listOf("Ljava/lang/Object;"), "Ljava/lang/Object;", 8, public, """
                    const-string v0, "$MEDIA_HEADER_STATE"
                    move-object v5, p1
                    check-cast v5, $HELPER_STATE
                    const/4 v3, 0x0
                    iget-object v4, v5, $HELPER_STATE->subscribe:$HELPER_PART
                    iget-boolean v0, ${if (spoiled) "v3" else "v4"}, $HELPER_PART->eligible:Z
                    if-eqz v0, :skip
                    invoke-static { p0, v5 }, $HELPER_HEADER->make($HELPER_HEADER$HELPER_STATE)$button
                    move-result-object v3
                    :skip
                    return-object v3
                """),
            )),
        )
    }

    private data class NativeSubscribe(
        val header: String, val method: String, val eligibility: String, val click: String, val logger: String, val label: Int,
    ) {
        fun types() = setOf(header, eligibility, click, logger)
    }

    /**
     * 460.0.0.45.74's four builds: each header has one candidate read, followed by Subscribe's label
     * and the click that casts to the header and calls the logger's tap (A06 on arm64, armeabi-v7a and x86). Each
     * click is a merged class whose int picks the button. The header makes it once on arm64,
     * armeabi-v7a and x86_64, whose label is arm64's 0x7f138c78.
     * On x86 it makes LX/0Hcq twice, the first for another button gated by the whole state's A0P, the
     * second for Subscribe gated by LX/06qQ. No helper makes the button on the 32-bit builds any more.
     */
    private val subscribeBuilds = mapOf(
        "386614099" to NativeSubscribe("LX/07OA;", "A0p", "LX/06pY;", "LX/0N9b;", "LX/0HMk;", 0x7f138c78),
        "386614098" to NativeSubscribe("LX/001K;", "A0p", "LX/07gh;", "LX/0PYg;", "LX/02ON;", 0x7f138c7a),
        "386614100" to NativeSubscribe("LX/07YA;", "A0p", "LX/06qQ;", "LX/0PM5;", "LX/0Hcq;", 0x7f138c7a),
        "386614101" to NativeSubscribe("LX/07Hz;", "A0p", "LX/06pK;", "LX/0N8x;", "LX/0HMN;", 0x7f138c78),
    )

    private val FEED_BUTTON = "$EXTENSION_PACKAGE/feed/FeedFollowButton;"
    private val HELPER_HEADER = "Lfixture/MediaHeader;"
    private val HELPER_STATE = "Lfixture/MediaHeaderState;"
    private val HELPER_PART = "Lfixture/SubscribeState;"
    private val MEDIA_HEADER_STATE = "null cannot be cast to non-null type instagram.features.feed.ui.rows.mediaheader.domain.uicontract.MediaHeaderUiState"

    private fun declares(bundle: File, label: String) {
        assertEquals("$label: ids the build doesn't declare", emptyList<String>(),
            ViewIdFixture.missing(ViewIdFixture.resourceTable(bundle), views))
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)))
        hideFeedFollowPatch.execute(context)
        val status = context.method(SETTINGS_STATUS, FEED_FOLLOW_STATUS).code()
        assertEquals("$label: status", 1, (status.first() as NarrowLiteralInstruction).narrowLiteral)
    }

    private fun BytecodePatchContext.method(type: String, name: String): Method = classDefBy(type).methods.first { it.name == name }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference

    private fun Instruction.referenceText(): String? = reference()?.toString()

    private fun Instruction.string(): String? = (reference() as? StringReference)?.string
}
