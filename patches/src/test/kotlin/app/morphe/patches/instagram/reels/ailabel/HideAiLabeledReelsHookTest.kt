/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.ailabel

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.feed.FeedItemStandIns
import app.morphe.patches.instagram.feed.FeedItemStandIns.assertFilteredBeforeReturn
import app.morphe.patches.instagram.misc.extension.HELD_GETTER_PREFIX
import app.morphe.patches.instagram.misc.extension.LIVE_TREE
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
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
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
            AI_STORY_FILTER.substringAfter("->"),
            "hidesLabeledPosts()Z",
            "labeledPost(Ljava/lang/Object;)Z",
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
     * Media's label getter is the one the patch writes on the holder field Media's refresh copies
     * ai_label_info into, and the label's two getters are the tree-backed class's, called through the
     * interface. The class holding the same type name with no hashes, Instagram's own copy of a label,
     * isn't taken for the tree. The stubs read the item's post, the post's label and the label's two fields.
     */
    @Test
    fun theLabelIsReadThroughItsInterface() {
        val context = PatchContexts.of(standIns())
        val sites = findAiLabel()

        assertEquals("$HELD_GETTER_PREFIX$AI_LABEL_FIELD", sites.getter.name)
        val getter = context.mutableClassDefBy(MEDIA).methods.single { it.name == sites.getter.name }.code()
        assertEquals(
            "the getter reads the holder",
            listOf("const", "iget-object $MEDIA->A00:$HOLDER", "iget-object $HOLDER->A0B:$LABEL", "return-object"),
            getter.map { listOfNotNull(it.opcode.name, it.referenceText()).joinToString(" ") }, // opcode-name-ok: the mnemonic is the text compared
        )
        assertEquals(LABEL, sites.labelType)
        assertEquals("reads", sites.reads)
        assertEquals("text", sites.text)

        fillAiLabelStubs(page(), sites)
        assertStubsFilled("the stand-in", context, ITEM, "post", sites)
    }

    /**
     * The feed part fills feedPost to read the post field the item's factory from a post writes, and
     * each item the parse helper answers goes through the feed filter. The other helper stays.
     */
    @Test
    fun theFeedHelperAnswersThroughTheFeedFilter() {
        val context = PatchContexts.of(FeedItemStandIns.classes(listOf("MEDIA"), postWrites = listOf("A0v")) + ExtensionDex.classDef(AI_LABELED_REELS))

        hideAiLabeledFeedPosts()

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

            hideAiLabeledFeedPosts()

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

            hideAiLabeledFeedPosts()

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

    /**
     * In the loop building an account's stories, each post goes to the story filter right after the
     * cast to Media, in a register nothing reads after that, and a yes jumps to the block noting a left
     * out story's time. Everything of Instagram's stays where it was.
     */
    @Test
    fun theStoryLoopAsksTheStoryFilter() {
        val context = PatchContexts.of(standIns() + storyStandIn())
        val before = storyStandIn().single().methods.single().code()

        hideAiLabeledStories()

        val after = context.mutableClassDefBy(REEL).methods.single().code()
        val cast = before.indexOfFirst { it.opcode == Opcode.CHECK_CAST }
        assertEquals("size", before.size + 3, after.size)
        assertEquals("the hook", "invoke-static/range $AI_STORY_FILTER", listOfNotNull(after[cast + 1].opcode.name, after[cast + 1].referenceText()).joinToString(" "))
        assertEquals("the post's register", 4, (after[cast + 1] as RegisterRangeInstruction).startRegister)
        assertEquals("the answer", Opcode.MOVE_RESULT, after[cast + 2].opcode)
        assertEquals("the answer's register", 3, (after[cast + 2] as OneRegisterInstruction).registerA)
        assertEquals("the branch", Opcode.IF_NEZ, after[cast + 3].opcode)
        assertEquals("the branch reads the answer", 3, (after[cast + 3] as OneRegisterInstruction).registerA)
        val left = targetOf(after, cast + 3)
        assertEquals("the branch lands on the left out block", "invoke-static $TIMES", listOfNotNull(after[left].opcode.name, after[left].referenceText()).joinToString(" "))
        val text = { code: List<Instruction> -> code.map { listOfNotNull(it.opcode.name, it.referenceText()).joinToString(" ") } }
        assertEquals("Instagram's code", text(before), text(after.take(cast + 1) + after.drop(cast + 4)))
    }

    /** A loop it can't read exactly, two casts or no left out block, stays as it is and the Reels part applies. */
    @Test
    fun aStoryLoopItCantReadStaysAsItIs() {
        for (shape in listOf(storyStandIn(casts = 2), storyStandIn(leftOut = false))) {
            val context = PatchContexts.of(standIns() + shape)
            val before = shape.single().methods.single().code().size

            hideAiLabeledStories()

            assertEquals("the loop was touched", before, context.mutableClassDefBy(REEL).methods.single().code().size)
        }
    }

    /**
     * In each 460 build the finder takes the loop of the one method the contract rule picks, the
     * instance (session)List method holding _cloned and election:hallpass (04sp.A0j on 386614099).
     * Read off the code here: the cast is to the build's Media, the block it jumps to reads that post
     * and adds its time to a list Instagram later asks whether it holds the latest story's time (the
     * ring's seen state), and the hook lands right after the cast.
     */
    @Test
    fun eachDeclaredBuildAsksAtTheStoryLoop() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        for (bundle in bundles) checkStories(if (bundle.name == "base.apk") bundle.parentFile.name else bundle.name, bundle)
        assertTrue("no fixture of a declared build", bundles.isNotEmpty())
    }

    private fun checkStories(label: String, bundle: File) {
        val media = FixtureDex.models(bundle).media
        val creators = FixtureDex.withStringPools(bundle, FixtureDex.classesCreating(bundle, setOf(STORY_ITEM_TYPE)))
        val context = PatchContexts.of(creators + ExtensionDex.classDef(AI_LABELED_REELS))

        val loop = findStoryLoop()

        val holders = FixtureDex.classesLoadingAny(bundle, setOf(CLONED, HALLPASS))
        val byType = holders.associateBy { it.type }
        val picked = holders.flatMap { it.methods }.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == LIST &&
                method.parameterTypes.map(Any::toString) == listOf(SESSION) &&
                FixtureDex.loads(method, CLONED, byType) && FixtureDex.loads(method, HALLPASS, byType)
        }.map { "${it.definingClass}->${it.name}" }
        assertEquals("$label: the contract rule picks the story loop's method alone", listOf("${loop.method.definingClass}->${loop.method.name}"), picked)

        val code = loop.method.code()
        assertEquals("$label: the cast", "check-cast $media", listOfNotNull(code[loop.cast].opcode.name, code[loop.cast].referenceText()).joinToString(" "))
        val reads = code[loop.leftOut].let { call -> (call as? FiveRegisterInstruction)?.let { listOf(it.registerC).take(it.registerCount) } ?: (call as RegisterRangeInstruction).let { listOf(it.startRegister) } }
        assertEquals("$label: the left out block reads the post", listOf(loop.media), reads)
        val time = (loop.leftOut until code.size).first { code[it].method()?.let { m -> m.definingClass == "Ljava/lang/Long;" && m.name == "valueOf" } == true }
        assertTrue("$label: the block is straight up to the time", (loop.leftOut until time).none { code[it].opcode.name.startsWith("if-") || code[it].opcode.name.startsWith("goto") })
        val list = (code[time + 2] as FiveRegisterInstruction).registerC
        val seen = code.indices.filter { at ->
            at > time && code[at].method()?.name == "contains" && (code[at] as? FiveRegisterInstruction)?.registerC == list &&
                code[at - 2].method()?.let { it.definingClass == "Ljava/lang/Long;" && it.name == "valueOf" } == true
        }
        assertTrue("$label: nothing asks the left out times for the latest story's", seen.isNotEmpty())

        hideAiLabeledStories()

        val after = context.mutableClassDefBy(loop.method.definingClass).methods.single {
            it.name == loop.method.name && it.parameterTypes.map(Any::toString) == listOf(SESSION)
        }.code()
        assertEquals("$label: size", code.size + 3, after.size)
        assertEquals("$label: the hook", "invoke-static/range $AI_STORY_FILTER", listOfNotNull(after[loop.cast + 1].opcode.name, after[loop.cast + 1].referenceText()).joinToString(" "))
        assertEquals("$label: the hook's post", loop.media, (after[loop.cast + 1] as RegisterRangeInstruction).startRegister)
        assertEquals("$label: the branch lands on the left out block", loop.leftOut + 3, targetOf(after, loop.cast + 3))
    }

    /** The index [at]'s branch lands on, by the code units of the instructions before it. */
    private fun targetOf(code: List<Instruction>, at: Int): Int {
        val address = IntArray(code.size + 1)
        code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
        return address.indexOf(address[at] + (code[at] as OffsetInstruction).codeOffset)
    }

    private fun feedPostBody(context: app.morphe.patcher.patch.BytecodePatchContext) =
        context.mutableClassDefBy(AI_LABELED_REELS).methods.single { it.name == "feedPost" }.code()
            .map { listOfNotNull(it.opcode.name, it.referenceText()).joinToString(" ") }

    /** A build the finder can't read exactly fails at patch time, saying what it found, before anything is written. */
    @Test
    fun anythingItCantFindExactlyFailsThePatch() {
        val cases = listOf(
            standIns(cases = 0) to "expected one case of $MEDIA's refresh holding $AI_LABEL_FIELD",
            standIns(cases = 2) to "expected one case of $MEDIA's refresh holding $AI_LABEL_FIELD",
            standIns(mediaPublic = false) to "$MEDIA isn't public, so the extension can't reach its label",
            standIns(labelInterface = false) to "$LABEL, which $MEDIA holds $AI_LABEL_FIELD as, isn't a public interface",
            standIns(typeName = "XDTAIGMAccountLabelInfo") to "expected one $AI_LABEL_TYPE_NAME class implementing $LABEL to read $READS_LABEL_FIELD, found []",
            standIns(treeImplements = false) to "expected one $AI_LABEL_TYPE_NAME class implementing $LABEL to read $READS_LABEL_FIELD, found []",
            standIns(twoTrees = true) to "expected one $AI_LABEL_TYPE_NAME class implementing $LABEL to read $READS_LABEL_FIELD, found [$TREE, Lfixture/LabelTree2;]",
            standIns(declaresReads = false) to "$LABEL doesn't declare reads, the getter for $READS_LABEL_FIELD",
            standIns(textReturns = "Ljava/lang/CharSequence;") to "expected one getter on $TREE answering Ljava/lang/String; for $LABEL_TEXT_FIELD, found []",
            standIns(extension = false) to "the extension has no $AI_LABELED_REELS",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(expected, PatchException::class.java) { findAiLabel() }
            assertTrue("$expected: ${failure.message}", failure.message == "Hide AI-labeled reels: $expected")
            assertTrue("$expected: a getter was written", context.mutableClassDefBy(MEDIA).methods.none { it.name.startsWith(HELD_GETTER_PREFIX) })
        }
    }

    /** The declared build: Instagram's own AI label, read the way Instagram decides to show it. */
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
     * - The getter is the one the patch writes for Media's held ai_label_info, and the label's
     *   getters are the ones of the class whose type name is XDTAILabelInfo loading the hashes of
     *   should_read_attribution_label and attribution_label_text.
     * - Instagram's test for showing the AI label under a reel reads the held label, asks its
     *   interface for the flag and the text and hands them to one check. That check answers only past
     *   Boolean.TRUE.equals on the flag and String.length on the text, which is the positive label
     *   the extension takes.
     * - The Reels impression logger, which names the label's type "ai_label_type", reads the same
     *   three fields off the post's tree by their hashes.
     */
    private fun checkBuild(label: String, bundle: File) {
        val MEDIA = FixtureDex.models(bundle).media
        val media = FixtureDex.classes(bundle, setOf(MEDIA)).values.single()
        // Media keeps the label in its holder object with no getter (the refresh LX/06xt;->A09 copies
        // it into LX/09a3;->A0B:LX/0Kfa; on 386614099): the patch writes one answering the held value's
        // type, and Instagram's own code reads the holder's field and asks the label's interface for
        // the flag and the text.
        assertTrue("$label: Media has a getter loading $AI_LABEL_FIELD's hash", media.methods.none {
            it.parameterTypes.isEmpty() && !AccessFlags.STATIC.isSet(it.accessFlags) && it.loads(AI_LABEL_FIELD.hashCode())
        })
        val held = heldFieldIn(media, AI_LABEL_FIELD, FixtureDex.holders(bundle)) ?: error("$label: Media doesn't hold $AI_LABEL_FIELD")
        val labelType = held.value.type
        fun Method.readsLabel() = code().any { instruction ->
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
                classDef.methods.filter { method -> method.code().any { it.method()?.isShowCheck() == true } && method.readsLabel() }
                    .forEach { shows += ImmutableMethod.of(it) }
            }
        }
        val named = FixtureDex.classesLoading(bundle, AI_LABEL_TYPE_NAME)
        val classes = FixtureDex.withStringPools(bundle, (listOf(media) + interfaces + implementers + named).distinctBy { it.type })
        val context = PatchContexts.of(classes + ExtensionDex.classDef(AI_LABELED_REELS))

        val sites = findAiLabel()

        assertEquals("$label: Media's label getter", "$HELD_GETTER_PREFIX$AI_LABEL_FIELD", sites.getter.name)
        assertEquals("$label: the label interface", labelType, sites.labelType)
        // The tree asks a Redex pool for its type name (LX/0AQ8;->getTypeName asks LX/0018;->A00 on
        // 386614099), so it's among the classes loading it either way, not only those holding the literal.
        val namedTypes = named.mapTo(HashSet()) { it.type }
        val tree = implementers.single { classDef -> classDef.type in namedTypes && classDef.methods.any { it.loads(READS_LABEL_FIELD.hashCode()) } }
        assertTrue("$label: ${sites.reads} reads $READS_LABEL_FIELD", tree.methods.single { it.name == sites.reads && it.parameterTypes.isEmpty() }.loads(READS_LABEL_FIELD.hashCode()))
        assertTrue("$label: ${sites.text} reads $LABEL_TEXT_FIELD", tree.methods.single { it.name == sites.text && it.parameterTypes.isEmpty() }.loads(LABEL_TEXT_FIELD.hashCode()))

        // They're the methods reading Media's held label, asking its interface for the two and handing
        // them and a switch to the check (LX/0Dh2;->A00 hands them to LX/06vG;->A01 on 386614099).
        assertTrue("$label: Instagram's tests for showing the AI label under a reel", shows.isNotEmpty())
        val checks = shows.map { method ->
            for ((field, getterName) in listOf(READS_LABEL_FIELD to sites.reads, LABEL_TEXT_FIELD to sites.text)) {
                val reads = method.code().any { instruction ->
                    instruction.method()?.let { it.definingClass == labelType && it.name == getterName } == true
                }
                assertTrue("$label: ${method.definingClass}->${method.name} doesn't read $field", reads)
            }
            method.code().mapNotNull { it.method() }.filter { it.isShowCheck() }.distinctBy { "${it.definingClass}->${it.name}" }.single()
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
            listOf(AI_LABEL_FIELD, READS_LABEL_FIELD, LABEL_TEXT_FIELD).all { method.loads(it.hashCode()) } || method.readsLabel() &&
                called.any { it.definingClass == labelType && it.name == sites.reads && it.returnType == BOOLEAN } &&
                called.any { it.definingClass == labelType && it.name == sites.text && it.returnType == STRING }
        }
        assertTrue("$label: nothing logging ai_label_type reads ${sites.reads} and ${sites.text}", logger.isNotEmpty())

        fillAiLabelStubs(page(), sites)
        assertStubsFilled(label, context, ITEM, "post", sites, MEDIA)
    }

    /** [mediaType] is the Media the stubs cast to: the stand-ins' own, or the build's (LX/06xt; on 386614099). */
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
     * Instagram's check for a positive AI label: (the label's flag, its text, one switch) to a yes or no, or to the
     * label's kind as an Integer (LX/06vG;->A04 and A01 on 386614099).
     */
    private fun MethodReference.isShowCheck(): Boolean =
        (returnType == "Z" || returnType == "Ljava/lang/Integer;") && parameterTypes.map(Any::toString) == listOf(BOOLEAN, STRING, "Z")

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
        const val HOLDER = "Lfixture/MediaFields;"
        const val ITEM = "Lfixture/ClipsItem;"
        const val SESSION = "Lcom/instagram/common/session/UserSession;"
        const val OBJECT = "Ljava/lang/Object;"
        const val BOOLEAN = "Ljava/lang/Boolean;"
        const val STRING = "Ljava/lang/String;"
        const val LIST = "Ljava/util/List;"
        const val REEL = "Lfixture/Reel;"
        const val STORY_ITEM_TYPE = "Lcom/instagram/model/reels/ReelItem;"
        const val TIMES = "Lfixture/Times;->of($MEDIA)J"

        /** The two strings the contract rule picks the story loop's method by. */
        const val CLONED = "_cloned"
        const val HALLPASS = "election:hallpass"
        val PUBLIC = AccessFlags.PUBLIC.value
        val ABSTRACT = AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value

        /** The page's sites as far as the stubs read them: the item type and its post field. */
        fun page() = ReelsPageSites("Lfixture/Callback;", "success", "Lfixture/Source;", 0, 0, 0, "module", ITEM, "post")

        /**
         * Stand-ins shaped like 460's: Media with no getter for ai_label_info, its static refresh
         * copying the label out of its tree into its holder object, [cases] times (LX/06xt;->A09
         * writes LX/09a3;->A0B on 386614099), the label interface the holder's field is typed as, the
         * tree-backed class answering XDTAILabelInfo with a getter per field, and Instagram's own copy
         * of a label, which holds the type name and no hashes.
         */
        fun standIns(
            cases: Int = 1,
            mediaPublic: Boolean = true,
            labelInterface: Boolean = true,
            typeName: String = AI_LABEL_TYPE_NAME,
            treeImplements: Boolean = true,
            twoTrees: Boolean = false,
            declaresReads: Boolean = true,
            textReturns: String = STRING,
            extension: Boolean = true,
        ): List<ClassDef> {
            val case = """
                iget-object v0, p0, $MEDIA->A00:$HOLDER
                iget-object v1, p0, $MEDIA->A01:$LIVE_TREE
                const v2, ${AI_LABEL_FIELD.hashCode()}
                const-class v3, $TREE
                invoke-virtual { v1, v2, v3 }, $LIVE_TREE->getOptionalTreeValueByHashCode(ILjava/lang/Class;)Ljava/lang/Object;
                move-result-object v1
                check-cast v1, $LABEL
                iput-object v1, v0, $HOLDER->A0B:$LABEL
            """.trimIndent()
            val refresh = method(
                MEDIA, "A09", listOf(MEDIA, "[I"), "V", PUBLIC or AccessFlags.STATIC.value, 6,
                (List(cases) { case } + "return-void").joinToString("\n"),
            )
            val media = ImmutableClassDef(
                MEDIA, if (mediaPublic) PUBLIC else 0, OBJECT, null, null, null,
                listOf(field(MEDIA, "A00", HOLDER), field(MEDIA, "A01", LIVE_TREE)), listOf(refresh),
            )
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

        /**
         * An account's stories built the way 460's 04sp.A0j builds them: each post the iterator hands
         * over is cast to Media, a post on the hidden list is skipped, one Instagram doesn't show goes
         * to the block adding its time to the left out list, and the rest become story items. [casts]
         * 2 adds a second cast of an iterator's post, and without [leftOut] the block notes no time.
         */
        fun storyStandIn(casts: Int = 1, leftOut: Boolean = true): List<ClassDef> {
            val second = if (casts > 1) {
                """
                    iget-object v2, p0, $REEL->more:Ljava/util/List;
                    invoke-interface {v2}, Ljava/util/List;->iterator()Ljava/util/Iterator;
                    move-result-object v2
                    invoke-interface {v2}, Ljava/util/Iterator;->next()Ljava/lang/Object;
                    move-result-object v4
                    check-cast v4, $MEDIA
                """
            } else {
                ""
            }
            val left = if (leftOut) {
                """
                    invoke-static {v4}, $TIMES
                    move-result-wide v5
                    invoke-static {v5, v6}, Ljava/lang/Long;->valueOf(J)Ljava/lang/Long;
                    move-result-object v5
                    invoke-virtual {v1, v5}, Ljava/util/AbstractCollection;->add(Ljava/lang/Object;)Z
                """
            } else {
                "const/4 v5, 0x0"
            }
            val body = """
                new-instance v0, Ljava/util/ArrayList;
                invoke-direct {v0}, Ljava/util/ArrayList;-><init>()V
                new-instance v1, Ljava/util/ArrayList;
                invoke-direct {v1}, Ljava/util/ArrayList;-><init>()V
                $second
                iget-object v2, p0, $REEL->posts:Ljava/util/List;
                invoke-interface {v2}, Ljava/util/List;->iterator()Ljava/util/Iterator;
                move-result-object v2
                :loop
                invoke-interface {v2}, Ljava/util/Iterator;->hasNext()Z
                move-result v3
                if-eqz v3, :done
                invoke-interface {v2}, Ljava/util/Iterator;->next()Ljava/lang/Object;
                move-result-object v4
                check-cast v4, $MEDIA
                iget-object v3, p0, $REEL->hidden:Ljava/util/Set;
                invoke-interface {v3, v4}, Ljava/util/Set;->contains(Ljava/lang/Object;)Z
                move-result v3
                if-nez v3, :loop
                invoke-virtual {v4}, $MEDIA->shown()Z
                move-result v3
                if-eqz v3, :left
                new-instance v3, $STORY_ITEM_TYPE
                invoke-direct {v3, v4}, $STORY_ITEM_TYPE-><init>($MEDIA)V
                invoke-virtual {v0, v3}, Ljava/util/AbstractCollection;->add(Ljava/lang/Object;)Z
                goto :loop
                :left
                $left
                goto :loop
                :done
                return-object v0
            """
            val build = method(REEL, "build", listOf(SESSION), LIST, PUBLIC or AccessFlags.FINAL.value, 9,
                body.lines().joinToString("\n") { it.trim() })
            return listOf(ImmutableClassDef(REEL, PUBLIC, OBJECT, null, null, null, null, listOf(build)))
        }

        fun field(owner: String, name: String, type: String) = ImmutableField(owner, name, type, PUBLIC, null, null, null)

        fun abstract(type: String, name: String, returns: String): Method =
            ImmutableMethod(type, name, emptyList(), returns, ABSTRACT, null, null, null)

        fun method(type: String, name: String, parameters: List<String>, returns: String, flags: Int, registers: Int, body: String): Method =
            ImmutableMethod.of(
                MutableMethod(
                    ImmutableMethod(
                        type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                        ImmutableMethodImplementation(registers, emptyList(), null, null),
                    ),
                ).apply { addInstructions(0, body.trimIndent().lines().filter { it.isNotBlank() }.joinToString("\n")) },
            )
    }
}
