/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.ailabel

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.feed.FeedItemStandIns
import app.morphe.patches.instagram.feed.FeedItemStandIns.assertFilteredBeforeReturn
import app.morphe.patches.instagram.misc.extension.HELD_GETTER_PREFIX
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA as MEDIA
import app.morphe.patches.instagram.misc.extension.heldFieldIn
import app.morphe.patches.instagram.reels.partnership.ReelsPageSites
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HideAiLabeledReelsHookTest {
    /** The page and feed filters and the five stubs the patch fills are in the AiLabeledReels the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(AI_LABELED_REELS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (wanted in listOf(
            AI_PAGE_FILTER.substringAfter("->"),
            AI_FEED_FILTER.substringAfter("->"),
            "media(Ljava/lang/Object;)Ljava/lang/Object;",
            "feedPost(Ljava/lang/Object;)Ljava/lang/Object;",
            "labelInfo(Ljava/lang/Object;)Ljava/lang/Object;",
            "readsLabel(Ljava/lang/Object;)Ljava/lang/Boolean;",
            "labelText(Ljava/lang/Object;)Ljava/lang/String;",
        )) {
            assertTrue("$wanted is not in the extension: $declared", wanted in declared)
        }
    }

    /**
     * Media's label getter is the one loading the hash of ai_label_info, and the label's two getters
     * are the tree-backed class's, called through the interface. The class holding the same type
     * name with no hashes, Instagram's own copy of a label, isn't taken for the tree. The stubs read
     * the item's post, the post's label and the label's two fields.
     */
    @Test
    fun theLabelIsReadThroughItsInterface() {
        val context = PatchContexts.of(standIns())
        val sites = context.findAiLabel()

        assertEquals("label", sites.getter.name)
        assertEquals(LABEL, sites.labelType)
        assertEquals("reads", sites.reads)
        assertEquals("text", sites.text)

        context.fillAiLabelStubs(page(), sites)
        assertStubsFilled("the stand-in", context, ITEM, "post", sites)
    }

    /**
     * The feed part fills feedPost to read the post field the item's factory from a post writes, and
     * each item the parse helper answers goes through the feed filter. The other helper stays.
     */
    @Test
    fun theFeedHelperAnswersThroughTheFeedFilter() {
        val context = PatchContexts.of(FeedItemStandIns.classes(listOf("MEDIA"), postWrites = listOf("A0v")) + ExtensionDex.classDef(AI_LABELED_REELS))

        context.hideAiLabeledFeedPosts()

        val item = context.mutableClassDefBy(FeedItemStandIns.ITEM)
        assertFilteredBeforeReturn("helper", item.methods.single { it.name == "A02" }, AI_FEED_FILTER)
        assertEquals("the factory was touched", 3, item.methods.single { it.name == "A01" }.code().size)
        assertEquals(
            "feedPost",
            listOf("check-cast ${FeedItemStandIns.ITEM}", "iget-object ${FeedItemStandIns.ITEM}->A0v:${FeedItemStandIns.MEDIA}", "return-object"),
            feedPostBody(context),
        )
    }

    /** A feed it can't read exactly changes nothing there and leaves the Reels part to apply. */
    @Test
    fun aFeedItCantReadLeavesTheFeedAsItIs() {
        val cases = listOf(
            FeedItemStandIns.classes(listOf("MEDIA"), helpers = 2, postWrites = listOf("A0v")),
            FeedItemStandIns.classes(listOf("MEDIA"), postWrites = emptyList()),
            FeedItemStandIns.classes(listOf("MEDIA"), postWrites = listOf("A0u", "A0v")),
        )
        for ((at, classes) in cases.withIndex()) {
            val context = PatchContexts.of(classes + ExtensionDex.classDef(AI_LABELED_REELS))

            context.hideAiLabeledFeedPosts()

            val item = context.mutableClassDefBy(FeedItemStandIns.ITEM)
            for (helper in item.methods.filter { it.name != "A01" }) {
                assertEquals("case $at: ${helper.name} was touched", 5, helper.code().size)
            }
            assertEquals("case $at: feedPost", listOf("const/4", "return-object"), feedPostBody(context))
        }
    }

    /**
     * In each declared build the feed part reads the item's post from the field the parser fills
     * from media_or_ad, a Media, and every return of the parse helper answers through the filter.
     */
    @Test
    fun eachDeclaredBuildFiltersTheFeedsPosts() {
        for (fixture in FeedItemStandIns.fixtures()) {
            val name = fixture.bundle.name
            val media = FixtureDex.models(fixture.bundle).media
            val context = PatchContexts.of(fixture.classes + ExtensionDex.classDef(AI_LABELED_REELS))

            context.hideAiLabeledFeedPosts()

            val before = fixture.helper
            val after = context.mutableClassDefBy(fixture.itemType).methods.single {
                it.name == before.name && it.parameterTypes.map(Any::toString) == before.parameterTypes.map(Any::toString)
            }
            val returns = before.code().count { it.opcode == Opcode.RETURN_OBJECT }
            assertEquals("$name: helper size", before.code().size + 3 * returns, after.code().size)
            assertFilteredBeforeReturn(name, after, AI_FEED_FILTER)

            val body = feedPostBody(context)
            assertEquals("$name: feedPost", 3, body.size)
            assertEquals("$name: feedPost cast", "check-cast ${fixture.itemType}", body[0])
            val field = body[1].substringAfter("iget-object ")
            assertTrue("$name: feedPost reads $field, not a Media of the item", field.startsWith("${fixture.itemType}->") && field.endsWith(":$media"))
            val parser = fixture.classes.flatMap { it.methods }.single { method ->
                method.returnType == OBJECT && method.parameterTypes.size == 1 &&
                    method.code().any { it.string() == "media_or_ad" } && method.code().any { it.string() == "clips_netego" }
            }
            val filled = parser.code().filter { it.opcode == Opcode.IPUT_OBJECT }.mapNotNull { it.referenceText() }
            assertTrue("$name: the parser doesn't fill $field among $filled", field in filled)
        }
    }

    private fun feedPostBody(context: app.morphe.patcher.patch.BytecodePatchContext) =
        context.mutableClassDefBy(AI_LABELED_REELS).methods.single { it.name == "feedPost" }.code()
            .map { listOfNotNull(it.opcode.name, it.referenceText()).joinToString(" ") }

    /** A build the finder can't read exactly fails at patch time, saying what it found, before anything is written. */
    @Test
    fun anythingItCantFindExactlyFailsThePatch() {
        val cases = listOf(
            standIns(getters = 0) to "expected one getter on $MEDIA for $AI_LABEL_FIELD, found []",
            standIns(getters = 2) to "expected one getter on $MEDIA for $AI_LABEL_FIELD, found [label, label2]",
            standIns(getterPublic = false) to "$MEDIA->label isn't public, so the extension can't reach it",
            standIns(labelInterface = false) to "$LABEL, which $MEDIA->label answers, isn't a public interface",
            standIns(typeName = "XDTAIGMAccountLabelInfo") to "expected one $AI_LABEL_TYPE_NAME class implementing $LABEL to read $READS_LABEL_FIELD, found []",
            standIns(treeImplements = false) to "expected one $AI_LABEL_TYPE_NAME class implementing $LABEL to read $READS_LABEL_FIELD, found []",
            standIns(twoTrees = true) to "expected one $AI_LABEL_TYPE_NAME class implementing $LABEL to read $READS_LABEL_FIELD, found [$TREE, Lfixture/LabelTree2;]",
            standIns(declaresReads = false) to "$LABEL doesn't declare reads, the getter for $READS_LABEL_FIELD",
            standIns(textReturns = "Ljava/lang/CharSequence;") to "expected one getter on $TREE answering Ljava/lang/String; for $LABEL_TEXT_FIELD, found []",
            standIns(extension = false) to "the extension has no $AI_LABELED_REELS",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(expected, PatchException::class.java) { context.findAiLabel() }
            assertTrue("$expected: ${failure.message}", failure.message == "Hide AI-labeled reels: $expected")
        }
    }

    /** The declared build of 451: Instagram's own AI label, read the way Instagram decides to show it. */
    @Test
    fun theDeclaredBuildReadsTheLabelInstagramShows() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                checkBuild(bundle.name, bundle)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /** The same in the other builds (#77, #95), where every class and getter has another short name. */
    @Test
    fun everyOtherBuildReadsTheLabelInstagramShows() {
        val checked = Fixtures.otherBuilds().map { bundle ->
            checkBuild(bundle.parentFile.name, bundle)
            bundle.parentFile.name
        }
        assertEquals("the other builds: $checked", Fixtures.OTHER_BUILDS, checked.size)
    }

    /**
     * Patches the slice of [bundle] the finder reads and checks what it found against Instagram's
     * own use of the label, read off the code here rather than the finder:
     *
     * - The getter is Media's one loading the hash of ai_label_info, and the label's getters are the
     *   ones of the class whose type name is XDTAILabelInfo loading the hashes of
     *   should_read_attribution_label and attribution_label_text.
     * - Instagram's test for showing the AI label under a reel (each copy, marked
     *   ClipsMediaItemInfoUtil_shouldShowAIGMMediaLabelSubtitle up to 455) reads those three fields
     *   and hands the flag and the text to one check. That check answers true only past Boolean.TRUE.equals on
     *   the flag and String.length on the text, which is the positive label the extension takes.
     * - The Reels impression logger, which names the label's type "ai_label_type", reads the same
     *   two getters through the same interface off the same Media getter, or on 460 the same three
     *   fields by their hashes.
     */
    private fun checkBuild(label: String, bundle: File) {
        val MEDIA = FixtureDex.models(bundle).media
        val media = FixtureDex.classes(bundle, setOf(MEDIA)).values.single()
        val getter = media.methods.singleOrNull { it.parameterTypes.isEmpty() && !AccessFlags.STATIC.isSet(it.accessFlags) && it.loads(AI_LABEL_FIELD.hashCode()) }
        // 458 keeps the label in Media's holder object (LX/05xE;->A0B:LX/0tfe; on 386421780) with no
        // getter: the patch writes one answering the held value's type, and Instagram's own code reads
        // the holder's field and asks the label's interface for the flag and the text.
        val held = if (getter == null) heldFieldIn(media, AI_LABEL_FIELD, FixtureDex.holders(bundle)) else null
        assertTrue("$label: Media neither reads nor holds $AI_LABEL_FIELD", getter != null || held != null)
        val labelType = getter?.returnType ?: held!!.value.type
        fun Method.readsLabel() = if (held == null) loads(AI_LABEL_FIELD.hashCode()) else code().any { instruction ->
            (instruction.reference() as? FieldReference)?.let {
                it.definingClass == held.value.definingClass && it.name == held.value.name && it.type == held.value.type
            } == true
        }
        val implementers = mutableListOf<ClassDef>()
        val interfaces = mutableListOf<ClassDef>()
        val shows = mutableListOf<Method>()
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                if (classDef.type == labelType) interfaces += ImmutableClassDef.of(classDef)
                if (labelType in classDef.interfaces) implementers += ImmutableClassDef.of(classDef)
                classDef.methods.filter { method -> method.code().any { it.method()?.isShowCheck(held != null) == true } && method.readsLabel() }
                    .forEach { shows += ImmutableMethod.of(it) }
            }
        }
        val named = FixtureDex.classesLoading(bundle, AI_LABEL_TYPE_NAME)
        val classes = FixtureDex.withStringPools(bundle, (listOf(media) + interfaces + implementers + named).distinctBy { it.type })
        val context = PatchContexts.of(classes + ExtensionDex.classDef(AI_LABELED_REELS))

        val sites = context.findAiLabel()

        assertEquals("$label: Media's label getter", getter?.name ?: "$HELD_GETTER_PREFIX$AI_LABEL_FIELD", sites.getter.name)
        assertEquals("$label: the label interface", labelType, sites.labelType)
        // 455's arm64 builds ask a Redex pool for the type name (LX/0005;->A00 on 386113969), so the
        // tree is among the classes loading it either way, not only those holding the literal.
        val namedTypes = named.mapTo(HashSet()) { it.type }
        val tree = implementers.single { classDef -> classDef.type in namedTypes && classDef.methods.any { it.loads(READS_LABEL_FIELD.hashCode()) } }
        assertTrue("$label: ${sites.reads} reads $READS_LABEL_FIELD", tree.methods.single { it.name == sites.reads && it.parameterTypes.isEmpty() }.loads(READS_LABEL_FIELD.hashCode()))
        assertTrue("$label: ${sites.text} reads $LABEL_TEXT_FIELD", tree.methods.single { it.name == sites.text && it.parameterTypes.isEmpty() }.loads(LABEL_TEXT_FIELD.hashCode()))

        // 455 marked both copies (LX/02Ke;->A0C and the one inlined into the attribution list builder,
        // LX/055a;->A03, on 386113969). 456 dropped the marker, so they're the methods reading Media's
        // label field and handing a flag and a text to the check (LX/00z9;->A0B and A0C on 386214574,
        // where A0B calls it twice).
        assertTrue("$label: Instagram's tests for showing the AI label under a reel", shows.isNotEmpty())
        // On 458 that's the method reading Media's held label and asking its interface for the two
        // (LX/0E0N;->A00 on 386421780), with a check answering the label's kind as an Integer. On 459
        // it's LX/0DlY;->A00 on 386513489, handing only the flag, the text and a switch to LX/07A8;->A01.
        val checks = shows.map { method ->
            for ((field, getterName) in listOf(READS_LABEL_FIELD to sites.reads, LABEL_TEXT_FIELD to sites.text)) {
                val reads = if (held == null) method.loads(field.hashCode()) else method.code().any { instruction ->
                    instruction.method()?.let { it.definingClass == labelType && it.name == getterName } == true
                }
                assertTrue("$label: ${method.definingClass}->${method.name} doesn't read $field", reads)
            }
            method.code().mapNotNull { it.method() }.filter { it.isShowCheck(held != null) }.distinctBy { "${it.definingClass}->${it.name}" }.single()
        }.distinctBy { "${it.definingClass}->${it.name}" }
        for (check in checks) {
            val body = FixtureDex.classes(bundle, setOf(check.definingClass)).values.single().methods.single {
                it.name == check.name && it.parameterTypes.map(Any::toString) == check.parameterTypes.map(Any::toString)
            }
            // Every parameter is one register wide, the first right after the locals.
            val takes = check.parameterTypes.map(Any::toString)
            val first = body.implementation!!.registerCount - takes.size
            val flag = first + takes.indexOf(BOOLEAN)
            val text = first + takes.indexOf(STRING)
            val code = body.code()
            assertTrue("$label: the check doesn't ask Boolean.TRUE.equals(flag)", code.any { instruction ->
                instruction.method()?.let { it.definingClass == OBJECT && it.name == "equals" } == true &&
                    (instruction as? FiveRegisterInstruction)?.registerD == flag
            })
            assertTrue("$label: the check doesn't ask the text's length", code.any { instruction ->
                instruction.method()?.let { it.definingClass == STRING && it.name == "length" } == true &&
                    (instruction as? FiveRegisterInstruction)?.registerC == text
            })
        }

        val logger = FixtureDex.classesLoading(bundle, "ai_label_type").flatMap { it.methods }.filter { method ->
            val called = method.code().mapNotNull { it.method() }
            // 460's loggers read the label off the post's tree by the same three keys (LX/08v4;->A01 on 386614099).
            listOf(AI_LABEL_FIELD, READS_LABEL_FIELD, LABEL_TEXT_FIELD).all { method.loads(it.hashCode()) } || (if (held == null) called.any { it.definingClass == MEDIA && it.name == sites.getter.name } else method.readsLabel()) &&
                called.any { it.definingClass == labelType && it.name == sites.reads && it.returnType == BOOLEAN } &&
                called.any { it.definingClass == labelType && it.name == sites.text && it.returnType == STRING }
        }
        assertTrue("$label: nothing logging ai_label_type reads ${sites.reads} and ${sites.text}", logger.isNotEmpty())

        context.fillAiLabelStubs(page(), sites)
        assertStubsFilled(label, context, ITEM, "post", sites, MEDIA)
    }

    /** [mediaType] is the Media the stubs cast to: the stand-ins' own, or the build's (LX/05uN; on 458). */
    private fun assertStubsFilled(
        what: String, context: app.morphe.patcher.patch.BytecodePatchContext, item: String, mediaField: String, sites: AiLabelSites,
        mediaType: String = MEDIA,
    ) {
        val stubs = context.mutableClassDefBy(AI_LABELED_REELS).methods
        fun body(name: String) = stubs.single { it.name == name && it.parameterTypes.map(Any::toString) == listOf(OBJECT) }.code()
            .map { listOfNotNull(it.opcode.name, it.referenceText()).joinToString(" ") }
        assertEquals(
            "$what: media",
            listOf("instance-of $item", "if-nez", "const/4", "return-object", "check-cast $item", "iget-object $item->$mediaField:$mediaType", "return-object"),
            body("media"),
        )
        assertEquals(
            "$what: labelInfo",
            listOf("check-cast $mediaType", "invoke-virtual $mediaType->${sites.getter.name}()${sites.labelType}", "move-result-object", "return-object"),
            body("labelInfo"),
        )
        assertEquals(
            "$what: readsLabel",
            listOf("check-cast ${sites.labelType}", "invoke-interface ${sites.labelType}->${sites.reads}()$BOOLEAN", "move-result-object", "return-object"),
            body("readsLabel"),
        )
        assertEquals(
            "$what: labelText",
            listOf("check-cast ${sites.labelType}", "invoke-interface ${sites.labelType}->${sites.text}()$STRING", "move-result-object", "return-object"),
            body("labelText"),
        )
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Method.loads(value: Int) = code().any { it is NarrowLiteralInstruction && it.opcode.name.startsWith("const") && it.narrowLiteral == value }

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference

    private fun Instruction.method() = reference() as? MethodReference

    /**
     * Instagram's check for a positive AI label: (session, the label's flag, its text, two switches) to a yes or no, or on
     * 458 ([kinds]) also to the label's kind as an Integer (LX/03Dk;->A01 on 386421780), which asks the same two first.
     * 459 dropped the check's mobile config read, and Redex the session and the switch only that read used: (the flag,
     * the text, one switch) to the kind (LX/07A8;->A01 on 386513489).
     */
    private fun MethodReference.isShowCheck(kinds: Boolean = false): Boolean {
        val takes = parameterTypes.map(Any::toString)
        return (returnType == "Z" || kinds && returnType == "Ljava/lang/Integer;") &&
            (takes == listOf(SESSION, BOOLEAN, STRING, "Z", "Z") || kinds && takes == listOf(BOOLEAN, STRING, "Z"))
    }

    private fun Instruction.string() = (reference() as? StringReference)?.string

    private fun Instruction.referenceText(): String? = when (val reference = reference()) {
        is MethodReference -> "${reference.definingClass}->${reference.name}(${reference.parameterTypes.joinToString("")})${reference.returnType}"
        is TypeReference -> reference.type
        is com.android.tools.smali.dexlib2.iface.reference.FieldReference -> "${reference.definingClass}->${reference.name}:${reference.type}"
        else -> null
    }

    private companion object {
        const val LABEL = "Lfixture/Label;"
        const val TREE = "Lfixture/LabelTree;"
        const val ITEM = "Lfixture/ClipsItem;"
        const val SESSION = "Lcom/instagram/common/session/UserSession;"
        const val OBJECT = "Ljava/lang/Object;"
        const val BOOLEAN = "Ljava/lang/Boolean;"
        const val STRING = "Ljava/lang/String;"
        val PUBLIC = AccessFlags.PUBLIC.value
        val ABSTRACT = AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value

        /** The page's sites as far as the stubs read them: the item type and its post field. */
        fun page() = ReelsPageSites("Lfixture/Callback;", "success", "Lfixture/Source;", 0, 0, 0, "module", ITEM, "post")

        /**
         * Stand-ins shaped like 451's: Media with one getter loading ai_label_info's hash, the label
         * interface it answers, the tree-backed class answering XDTAILabelInfo with a getter per
         * field, and Instagram's own copy of a label, which holds the type name and no hashes.
         */
        fun standIns(
            getters: Int = 1,
            getterPublic: Boolean = true,
            labelInterface: Boolean = true,
            typeName: String = AI_LABEL_TYPE_NAME,
            treeImplements: Boolean = true,
            twoTrees: Boolean = false,
            declaresReads: Boolean = true,
            textReturns: String = STRING,
            extension: Boolean = true,
        ): List<ClassDef> {
            val labelGetters = (1..getters).map { i ->
                method(
                    MEDIA, if (i == 1) "label" else "label$i", emptyList(), LABEL,
                    if (getterPublic) PUBLIC or AccessFlags.FINAL.value else AccessFlags.PRIVATE.value, 2,
                    """
                        const v0, ${AI_LABEL_FIELD.hashCode()}
                        const/4 v0, 0x0
                        return-object v0
                    """,
                )
            }
            val media = ImmutableClassDef(MEDIA, PUBLIC, OBJECT, null, null, null, null, labelGetters)
            val interfaceMethods = listOfNotNull(
                if (declaresReads) abstract(LABEL, "reads", BOOLEAN) else null,
                abstract(LABEL, "text", STRING),
            )
            val label = if (labelInterface) {
                ImmutableClassDef(LABEL, ABSTRACT or AccessFlags.INTERFACE.value, OBJECT, null, null, null, null, interfaceMethods)
            } else {
                ImmutableClassDef(LABEL, PUBLIC, OBJECT, null, null, null, null, emptyList())
            }
            fun tree(type: String) = ImmutableClassDef(
                type, PUBLIC or AccessFlags.FINAL.value, OBJECT, if (treeImplements) listOf(LABEL) else null, null, null, null,
                listOf(
                    method(type, "getTypeName", emptyList(), STRING, PUBLIC, 1, "const-string v0, \"$typeName\"\nreturn-object v0"),
                    method(type, "reads", emptyList(), BOOLEAN, PUBLIC, 2, "const v0, ${READS_LABEL_FIELD.hashCode()}\nconst/4 v0, 0x0\nreturn-object v0"),
                    method(type, "text", emptyList(), textReturns, PUBLIC, 2, "const v0, ${LABEL_TEXT_FIELD.hashCode()}\nconst/4 v0, 0x0\nreturn-object v0"),
                ),
            )
            val copy = ImmutableClassDef(
                "Lfixture/LabelData;", PUBLIC or AccessFlags.FINAL.value, OBJECT, listOf(LABEL), null, null, null,
                listOf(
                    method("Lfixture/LabelData;", "<init>", emptyList(), "V", PUBLIC or AccessFlags.CONSTRUCTOR.value, 2,
                        "const-string v0, \"$AI_LABEL_TYPE_NAME\"\nreturn-void"),
                    method("Lfixture/LabelData;", "reads", emptyList(), BOOLEAN, PUBLIC, 1, "const/4 v0, 0x0\nreturn-object v0"),
                    method("Lfixture/LabelData;", "text", emptyList(), STRING, PUBLIC, 1, "const/4 v0, 0x0\nreturn-object v0"),
                ),
            )
            return listOfNotNull(
                media, label, tree(TREE), copy,
                if (twoTrees) tree("Lfixture/LabelTree2;") else null,
                if (extension) ExtensionDex.classDef(AI_LABELED_REELS) else null,
            )
        }

        fun abstract(type: String, name: String, returns: String): Method =
            ImmutableMethod(type, name, emptyList(), returns, ABSTRACT, null, null, null)

        fun method(type: String, name: String, parameters: List<String>, returns: String, flags: Int, registers: Int, body: String): Method =
            ImmutableMethod.of(
                MutableMethod(
                    ImmutableMethod(
                        type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                        ImmutableMethodImplementation(registers, emptyList(), null, null),
                    ),
                ).apply { addInstructionsWithLabels(0, body.trimIndent().lines().filter { it.isNotBlank() }.joinToString("\n")) },
            )
    }
}
