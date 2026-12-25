/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.suggested

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA as MEDIA
import app.morphe.patches.instagram.misc.extension.NAMED_USER as USER
import app.morphe.patches.instagram.download.pandoGetter
import app.morphe.patches.instagram.feed.FeedItemStandIns
import app.morphe.patches.instagram.feed.FeedItemStandIns.instructions
import app.morphe.patches.instagram.feed.home.FEED_MEDIA_CACHE
import app.morphe.patches.instagram.feed.home.HOME_FEED_FILTER
import app.morphe.patches.instagram.feed.home.HomeFeedReads
import app.morphe.patches.instagram.feed.home.HomeFeedResponseFingerprint
import app.morphe.patches.instagram.feed.home.filterHomeFeedItems
import app.morphe.patches.instagram.misc.extension.uniqueMethod
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction31i
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hide suggested posts' post type switches: each item Home reads, from its feed response and its
 * store of the last run, goes through FeedSuggestions.homeItem, beside Hide the home feed's filter
 * in either order, and the stub reading a post's type reads the field the item's factory from a
 * post writes. A build where that field can't be told leaves everything as it was.
 */
class HomeFeedTypesHookTest {
    private val json = "Lfixture/JsonParser;"
    private val response = "Lfixture/HomeFeedResponse;"
    private val store = "Lfixture/HomeFeedStore;"
    private val chain = "Lfixture/ExploreChainResponse;"
    private val helper = ImmutableMethodReference(FeedItemStandIns.ITEM, "A02", listOf(json), FeedItemStandIns.ITEM)
    private val mediaType = "$FEED_SUGGESTIONS->mediaType(Ljava/lang/Object;)I"
    private val liked = "$FEED_SUGGESTIONS->liked(Ljava/lang/Object;)I"
    private val objectStubs = listOf("itemPost", "exploreStory", "storyPost", "storyMedia")
        .map { "$FEED_SUGGESTIONS->$it(Ljava/lang/Object;)Ljava/lang/Object;" }
    private val story = "Lfixture/ExploreStory;"

    private fun method(owner: String, name: String, parameters: List<String>, returns: String, registers: Int, vararg code: Instruction) =
        ImmutableMethod(
            owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns,
            AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null,
            ImmutableMethodImplementation(registers, code.toList(), null, null),
        )

    private fun type(owner: String, vararg methods: Method) =
        ImmutableClassDef(owner, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, methods.toList())

    private fun reader(owner: String, name: String, parameter: String, returns: String, vararg strings: String) =
        type(
            owner,
            method(
                owner, name, listOf(parameter), returns, 3,
                *(strings.map { ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(it)) } + listOf(
                    ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 2, 0, 0, 0, 0, helper),
                    ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0),
                    ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
                )).toTypedArray(),
            ),
        )

    /** A getter of Media answering an Integer and holding the hash of [field]. */
    private fun integerGetter(name: String, field: String) = mediaGetter(name, field, "Ljava/lang/Integer;")

    /** A getter of Media answering [returns] and holding the hash of [field]. */
    private fun mediaGetter(name: String, field: String, returns: String, flags: Int = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value) =
        getter(MEDIA, name, field, returns, flags)

    /** A getter of [owner] answering [returns] and holding the hash of [field]. */
    private fun getter(owner: String, name: String, field: String, returns: String, flags: Int = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value) =
        ImmutableMethod(
            owner, name, emptyList(), returns, flags, null, null,
            ImmutableMethodImplementation(
                1,
                listOf(ImmutableInstruction31i(Opcode.CONST, 0, field.hashCode()), ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0)),
                null, null,
            ),
        )

    /** Media's has_liked getter, as 438 names it. */
    private fun likedGetter(flags: Int = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value) =
        mediaGetter("A41", "has_liked", "Ljava/lang/Boolean;", flags)

    /** Media's user getter, as 438 names it. */
    private fun userGetter(flags: Int = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value) = mediaGetter("A3R", "user", USER, flags)

    /**
     * The user's class with its username getter, as 438 names it, and its is_professional_account and
     * account_type getters, as 454 names them, unless [accountType] is false.
     */
    private fun user(
        classFlags: Int = AccessFlags.PUBLIC.value,
        getterFlags: Int = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
        accountType: Boolean = true,
    ) = ImmutableClassDef(
        USER, classFlags, "Ljava/lang/Object;", null, null, null, null,
        listOf(getter(USER, "A89", "username", "Ljava/lang/String;", getterFlags)) + if (!accountType) emptyList() else listOf(
            getter(USER, "A5X", "is_professional_account", "Ljava/lang/Boolean;", getterFlags),
            getter(USER, "A6G", "account_type", "Ljava/lang/Integer;", getterFlags),
        ),
    )

    /** Media's coauthor_producers getter, as 454 names it. */
    private fun coauthorsGetter() = mediaGetter("A8y", "coauthor_producers", "Ljava/util/List;")

    /** Media as the stubs read it: like_count beside media_type, has_liked, user and coauthor_producers. */
    private fun media(
        getters: List<Method> = listOf(
            integerGetter("A6L", "like_count"), integerGetter("A6M", "media_type"), likedGetter(), userGetter(), coauthorsGetter(),
            mediaGetter("A7q", "taken_at", "Ljava/lang/Long;"),
        ),
    ) = type(MEDIA, *getters.toTypedArray())

    /**
     * Home's response with a second return, for a response it can't read, that a branch lands on
     * directly, as the parser's early return of null can.
     */
    private fun branchingResponse(): ClassDef {
        val parser = MutableMethod(
            ImmutableMethod(
                response, "unsafeParseFromJson", listOf(ImmutableMethodParameter(json, null, null)), "Ljava/lang/Object;",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, ImmutableMethodImplementation(3, emptyList(), null, null),
            ),
        )
        parser.addInstructionsWithLabels(
            0,
            """
                const-string v0, "feed_items"
                const-string v0, "pull_to_refresh_window_ms"
                if-eqz p1, :none
                invoke-static { p1 }, $helper
                move-result-object v0
                return-object v0
                :none
                return-object p1
            """,
        )
        return type(response, ImmutableMethod.of(parser))
    }

    /**
     * The suggested post unit as 451 has it: its constructor names XDTExploreStory, and its map of
     * itself reads A02 right before "media" and A03 right before "media_or_ad".
     */
    private fun storyUnit(postFlags: Int = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value): ClassDef = ImmutableClassDef(
        story, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null,
        listOf("A02", "A03").map { ImmutableField(story, it, MEDIA, postFlags, null, null, null) },
        listOf(
            method(story, "<init>", emptyList(), "V", 1,
                ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("XDTExploreStory")),
                ImmutableInstruction10x(Opcode.RETURN_VOID)),
            method(story, "A00", emptyList(), "V", 2,
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, 1, ImmutableFieldReference(story, "A02", MEDIA)),
                ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("media")),
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, 1, ImmutableFieldReference(story, "A03", MEDIA)),
                ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("media_or_ad")),
                ImmutableInstruction10x(Opcode.RETURN_VOID)),
        ),
    )

    /** [built] with the feed item holding the suggested post unit [unit] in its field A04. */
    private fun withStory(built: List<ClassDef>, unit: ClassDef = storyUnit()): List<ClassDef> = built.map { c ->
        if (c.type != FeedItemStandIns.ITEM) c else ImmutableClassDef(
            c.type, c.accessFlags, c.superclass, c.interfaces, c.sourceFile, c.annotations,
            c.fields.toList() + ImmutableField(c.type, "A04", story, AccessFlags.PUBLIC.value, null, null, null), c.methods,
        )
    } + unit

    /** The feed item stand-ins, Home's response and store, Explore's chain, Media and the extension's FeedSuggestions. */
    private fun classes(postWrites: List<String> = listOf("A0u"), branching: Boolean = false): List<ClassDef> =
        FeedItemStandIns.classes(kindNames = listOf("MEDIA"), postWrites = postWrites) + listOf(
            if (branching) branchingResponse() else reader(response, "unsafeParseFromJson", json, "Ljava/lang/Object;", "feed_items", "pull_to_refresh_window_ms"),
            reader(store, "A00", "[B", FeedItemStandIns.ITEM),
            type(FEED_MEDIA_CACHE, method(FEED_MEDIA_CACHE, "<init>", emptyList(), "V", 1,
                ImmutableInstruction21c(Opcode.NEW_INSTANCE, 0, ImmutableTypeReference(store)),
                ImmutableInstruction10x(Opcode.RETURN_VOID))),
            reader(chain, "unsafeParseFromJson", json, "Ljava/lang/Object;", "chain_pagination_token", "more_available"),
            media(),
            user(),
            ExtensionDex.classDef(FEED_SUGGESTIONS),
            ExtensionDex.classDef(HIDDEN_ACCOUNTS),
        )

    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(FEED_SUGGESTIONS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$FEED_SUGGESTIONS->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(HOME_TYPES_FILTER, mediaType, liked, HOME_PAGE_STARTS, HOME_PAGE_PARSED) + objectStubs) assertTrue("$hook is not in the extension: $declared", hook in declared)
    }

    /**
     * Each page of Home's feed response is marked: the start first thing in its parser, and the end
     * right before each return, a return a branch lands on included. Home's store and Explore's chain
     * get no marks, so their reads never count toward a page of Home's own.
     */
    @Test
    fun onlyHomesResponseMarksItsPages() {
        for (branching in listOf(false, true)) {
            val context = PatchContexts.of(classes(branching = branching))

            requireNotNull(context.homeFeedTypesOrWarn()).write()

            val code = context.mutableClassDefBy(response).methods.single().instructions()
            assertTrue("branching $branching: the start first", code[0].calls(HOME_PAGE_STARTS))
            assertEquals("branching $branching: one start", 1, code.count { it.calls(HOME_PAGE_STARTS) })
            val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
            assertEquals(if (branching) 2 else 1, returns.size)
            for (at in returns) assertTrue("branching $branching: the end before the return at $at", code[at - 1].calls(HOME_PAGE_PARSED))
            assertEquals("branching $branching: one end per return", returns.size, code.count { it.calls(HOME_PAGE_PARSED) })
            if (branching) {
                val jump = code.indexOfFirst { it.opcode == Opcode.IF_EQZ }
                assertTrue("the branch to the early return marks the end", code[target(code, jump)].calls(HOME_PAGE_PARSED))
            }
            assertEquals("branching $branching: the filter still after the read", listOf(HOME_TYPES_FILTER), filtersAfterRead(code))
            for (owner in listOf(store, chain)) {
                val other = context.mutableClassDefBy(owner).methods.single().instructions()
                assertTrue("$owner is marked", other.none { it.calls(HOME_PAGE_STARTS) || it.calls(HOME_PAGE_PARSED) })
            }
        }
    }

    /**
     * On each build of the declared version, Home's feed response parser is found and marked: the
     * start first thing, and the end before each return. The declared bundle's parser has the two
     * returns its contract rule counts.
     */
    @Test
    fun eachBuildMarksHomesPages() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
        val others = Fixtures.otherBuilds()
        assertTrue("no fixture of a declared build", bundles.isNotEmpty())
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, others.size)
        var checked = 0
        for (bundle in bundles + others) {
            val where = "${bundle.parentFile.name}/${bundle.name}"
            val classes = mutableListOf<ClassDef>()
            FixtureDex.forEach(bundle) { dex ->
                if (dex.stringSection.none { it == "pull_to_refresh_window_ms" }) return@forEach
                for (classDef in dex.classes) {
                    if (classDef.methods.any { it.holds("pull_to_refresh_window_ms") }) classes += ImmutableClassDef.of(classDef)
                }
            }
            val context = PatchContexts.of(classes.distinctBy { it.type })
            val parser = context.uniqueMethod("test", "Home's feed response parser", HomeFeedResponseFingerprint)
            val reads = HomeFeedReads(FeedItemStandIns.ITEM, listOf(parser to emptyList<Pair<Int, Int>>()))
            val returns = reads.pageReturns()
            assertTrue("$where: the parser returns", returns > 0)
            if (bundle in bundles) assertEquals("$where: the returns the contract rule counts", 2, returns)

            assertEquals(where, returns, reads.markPages(HOME_PAGE_STARTS, HOME_PAGE_PARSED))

            val code = parser.instructions()
            assertTrue("$where: the start first", code[0].calls(HOME_PAGE_STARTS))
            val ends = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
            assertEquals(where, returns, ends.size)
            for (at in ends) assertTrue("$where: the end before the return at $at", code[at - 1].calls(HOME_PAGE_PARSED))
            checked++
        }
        assertEquals("every build was checked", bundles.size + others.size, checked)
    }

    /** The index of the instruction the branch at [at] lands on. */
    private fun target(code: List<Instruction>, at: Int): Int {
        val address = IntArray(code.size + 1)
        code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
        return address.indexOf(address[at] + (code[at] as OffsetInstruction).codeOffset)
    }

    /** Home's two reads answer through homeItem; Explore's chain and the feed item helper don't. */
    @Test
    fun onlyHomesReadsAnswerThroughTheTypeFilter() {
        val context = PatchContexts.of(classes())

        assertEquals(2, requireNotNull(context.homeFeedTypesOrWarn()).write())

        for (owner in listOf(response, store)) {
            val code = context.mutableClassDefBy(owner).methods.single().instructions()
            assertEquals("$owner: the filters after the read", listOf(HOME_TYPES_FILTER), filtersAfterRead(code))
        }
        val chained = context.mutableClassDefBy(chain).methods.single().instructions()
        assertEquals("Explore's chain was touched", 5, chained.size)
        val item = context.mutableClassDefBy(FeedItemStandIns.ITEM)
        assertEquals("the helper was touched", 5, item.methods.single { it.name == "A02" }.instructions().size)
    }

    /** The opcodes and the one reference of FeedSuggestions' stub [name] as written. */
    private fun stub(context: app.morphe.patcher.patch.BytecodePatchContext, name: String) =
        context.mutableClassDefBy(FEED_SUGGESTIONS).methods.single { it.name == name }.instructions()

    /** [code] casts p0 to [type], reads [field] of it and answers it, with p0 alone. */
    private fun assertReadsField(what: String, code: List<Instruction>, type: String, field: String) {
        assertEquals(what, listOf(Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.RETURN_OBJECT), code.take(3).map { it.opcode })
        assertEquals(what, type, ((code[0] as ReferenceInstruction).reference as TypeReference).type)
        assertEquals(what, field, ((code[1] as ReferenceInstruction).reference as FieldReference).toString())
        val p0 = (code[0] as OneRegisterInstruction).registerA
        assertTrue("$what uses p0 alone", code.take(3).all { it !is OneRegisterInstruction || it.registerA == p0 })
    }

    /**
     * The item's post stub casts the item and answers the post field the factory writes. The type
     * stub takes a post and answers its media_type through the getter holding its hash, returning
     * 0 on its own when the post doesn't say.
     */
    @Test
    fun theStubsReadTheFactorysPostFieldAndItsType() {
        val context = PatchContexts.of(classes())

        requireNotNull(context.homeFeedTypesOrWarn()).write()

        assertReadsField("itemPost", stub(context, "itemPost"), FeedItemStandIns.ITEM, "${FeedItemStandIns.ITEM}->A0u:$MEDIA")
        val code = stub(context, "mediaType")
        assertEquals(
            listOf(
                Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.IF_NEZ, Opcode.CONST_4, Opcode.RETURN,
                Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT, Opcode.RETURN,
            ),
            code.take(9).map { it.opcode },
        )
        assertEquals(MEDIA, ((code[0] as ReferenceInstruction).reference as TypeReference).type)
        assertEquals("$MEDIA->A6M()Ljava/lang/Integer;", ((code[1] as ReferenceInstruction).reference as MethodReference).toString())
        assertEquals("Ljava/lang/Integer;->intValue()I", ((code[6] as ReferenceInstruction).reference as MethodReference).toString())
        val p0 = (code[0] as OneRegisterInstruction).registerA
        assertTrue("the body uses p0 alone", code.take(9).filterIsInstance<OneRegisterInstruction>().all { it.registerA == p0 })
    }

    /**
     * Hide posts you've liked's stub takes a post and answers its has_liked, unboxed, through the
     * Boolean getter holding its hash, returning 0 when the post doesn't say, so it stays.
     */
    /** Hide older posts' stub takes a post and answers its taken_at through the getter holding its hash, with p0 alone (#1047). */
    @Test
    fun theAgeStubReadsThePostsTakenAt() {
        val context = PatchContexts.of(classes())

        requireNotNull(context.homePostAgeOrWarn()).write()

        val code = stub(context, "takenAt")
        assertEquals(
            listOf(Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT),
            code.take(4).map { it.opcode },
        )
        assertEquals(MEDIA, ((code[0] as ReferenceInstruction).reference as TypeReference).type)
        assertEquals("$MEDIA->A7q()Ljava/lang/Long;", ((code[1] as ReferenceInstruction).reference as MethodReference).toString())
        val p0 = (code[0] as OneRegisterInstruction).registerA
        assertTrue("the body uses p0 alone", code.take(4).filterIsInstance<OneRegisterInstruction>().all { it.registerA == p0 })
    }

    @Test
    fun theLikedStubReadsThePostsHasLiked() {
        val context = PatchContexts.of(classes())

        requireNotNull(context.homeFeedTypesOrWarn()).write()

        val code = stub(context, "liked")
        assertEquals(
            listOf(
                Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.IF_NEZ, Opcode.CONST_4, Opcode.RETURN,
                Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT, Opcode.RETURN,
            ),
            code.take(9).map { it.opcode },
        )
        assertEquals(MEDIA, ((code[0] as ReferenceInstruction).reference as TypeReference).type)
        assertEquals("$MEDIA->A41()Ljava/lang/Boolean;", ((code[1] as ReferenceInstruction).reference as MethodReference).toString())
        assertEquals("Ljava/lang/Boolean;->booleanValue()Z", ((code[6] as ReferenceInstruction).reference as MethodReference).toString())
        val p0 = (code[0] as OneRegisterInstruction).registerA
        assertTrue("the body uses p0 alone", code.take(9).filterIsInstance<OneRegisterInstruction>().all { it.registerA == p0 })
    }

    /**
     * With the suggested post unit in the item (451 sends every suggested post on Home that way, its
     * own post field empty), its stubs read the item's unit field, the unit's "media_or_ad" post and
     * its "media" post (#192).
     */
    @Test
    fun theSuggestedPostUnitsStubsReadItsPosts() {
        val context = PatchContexts.of(withStory(classes()))

        requireNotNull(context.homeFeedTypesOrWarn()).write()

        assertReadsField("exploreStory", stub(context, "exploreStory"), FeedItemStandIns.ITEM, "${FeedItemStandIns.ITEM}->A04:$story")
        assertReadsField("storyPost", stub(context, "storyPost"), story, "$story->A03:$MEDIA")
        assertReadsField("storyMedia", stub(context, "storyMedia"), story, "$story->A02:$MEDIA")
        assertReadsField("itemPost", stub(context, "itemPost"), FeedItemStandIns.ITEM, "${FeedItemStandIns.ITEM}->A0u:$MEDIA")
    }

    /**
     * Without a unit the item holds, or with one whose posts the extension can't reach, the unit's
     * stubs keep answering null as built, and the rest is written, so posts from accounts you follow
     * still go.
     */
    @Test
    fun aUnitThatCantBeReadLeavesItsStubsAsBuilt() {
        val asBuilt = ExtensionDex.classDef(FEED_SUGGESTIONS).methods.single { it.name == "exploreStory" }.instructions().map { it.opcode }
        for ((case, built) in listOf(
            "no unit" to classes(),
            "private posts" to withStory(classes(), storyUnit(postFlags = AccessFlags.PRIVATE.value or AccessFlags.FINAL.value)),
        )) {
            val context = PatchContexts.of(built)

            requireNotNull(context.homeFeedTypesOrWarn()) { case }.write()

            for (name in listOf("exploreStory", "storyPost", "storyMedia")) {
                assertEquals("$case: $name", asBuilt, stub(context, name).map { it.opcode })
            }
            assertReadsField("$case: itemPost", stub(context, "itemPost"), FeedItemStandIns.ITEM, "${FeedItemStandIns.ITEM}->A0u:$MEDIA")
        }
    }

    /**
     * HiddenAccounts.authorOfPost, which Hide posts from this account reads a menu's post with, takes
     * the Media itself and reads its user and the user's username, null when there is no user.
     */
    @Test
    fun thePostAuthorStubReadsTheMediasUserAndTheUsername() {
        val context = PatchContexts.of(classes())

        requireNotNull(context.homeFeedTypesOrWarn()).write()

        val code = context.mutableClassDefBy(HIDDEN_ACCOUNTS).methods.single { it.name == "authorOfPost" }.instructions()
        assertEquals(
            listOf(
                Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.IF_NEZ, Opcode.CONST_4,
                Opcode.RETURN_OBJECT, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT,
            ),
            code.take(9).map { it.opcode },
        )
        assertEquals(MEDIA, ((code[0] as ReferenceInstruction).reference as TypeReference).type)
        assertEquals("$MEDIA->A3R()$USER", ((code[1] as ReferenceInstruction).reference as MethodReference).toString())
        assertEquals("$USER->A89()Ljava/lang/String;", ((code[6] as ReferenceInstruction).reference as MethodReference).toString())
        val p0 = (code[0] as OneRegisterInstruction).registerA
        assertTrue("the body uses p0 alone", code.take(9).filterIsInstance<OneRegisterInstruction>().all { it.registerA == p0 })
    }

    /**
     * Hide posts from business and creator accounts' stubs: two take a post and answer its user and
     * its coauthor_producers, the accounts on a collab post (Instagram 454 sends a collab post's user
     * as a bare record, the account you follow among the coauthors). Two take a user and answer its
     * is_professional_account plus one (2 for a business or creator account, 1 for a personal one)
     * and its account_type, each returning 0 on its own when the user doesn't say (#579).
     */
    @Test
    fun theProfessionalStubsReadThePostsAccountsAndTheirTypes() {
        val context = PatchContexts.of(classes())

        requireNotNull(context.homeProfessionalOrWarn()).write()

        for ((name, getter) in listOf("postUser" to "A3R()$USER", "coauthors" to "A8y()Ljava/util/List;")) {
            val code = stub(context, name)
            assertEquals(
                name,
                listOf(Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT),
                code.take(4).map { it.opcode },
            )
            assertEquals(name, MEDIA, ((code[0] as ReferenceInstruction).reference as TypeReference).type)
            assertEquals(name, "$MEDIA->$getter", ((code[1] as ReferenceInstruction).reference as MethodReference).toString())
            val p0 = (code[0] as OneRegisterInstruction).registerA
            assertTrue("$name uses p0 alone", code.take(4).filterIsInstance<OneRegisterInstruction>().all { it.registerA == p0 })
        }

        val reads = listOf(
            Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.IF_NEZ, Opcode.CONST_4, Opcode.RETURN,
            Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT,
        )
        for ((name, getter, unbox) in listOf(
            Triple("professional", "A5X()Ljava/lang/Boolean;", "Ljava/lang/Boolean;->booleanValue()Z"),
            Triple("accountType", "A6G()Ljava/lang/Integer;", "Ljava/lang/Integer;->intValue()I"),
        )) {
            val code = stub(context, name)
            val ends = if (name == "professional") listOf(Opcode.ADD_INT_LIT8, Opcode.RETURN) else listOf(Opcode.RETURN)
            assertEquals(name, reads + ends, code.take(reads.size + ends.size).map { it.opcode })
            assertEquals(name, USER, ((code[0] as ReferenceInstruction).reference as TypeReference).type)
            assertEquals(name, "$USER->$getter", ((code[1] as ReferenceInstruction).reference as MethodReference).toString())
            assertEquals(name, unbox, ((code[6] as ReferenceInstruction).reference as MethodReference).toString())
            if (name == "professional") assertEquals(1, (code[8] as NarrowLiteralInstruction).narrowLiteral)
            val p0 = (code[0] as OneRegisterInstruction).registerA
            assertTrue("$name uses p0 alone", code.take(reads.size + ends.size).filterIsInstance<OneRegisterInstruction>().all { it.registerA == p0 })
        }
    }

    /**
     * A user whose account type the extension can't read leaves Hide posts from business and creator
     * accounts out, its stubs as built, and the other type switches in.
     */
    @Test
    fun aUserWithoutAnAccountTypeKeepsTheOtherTypeSwitches() {
        val asBuilt = ExtensionDex.classDef(FEED_SUGGESTIONS).methods.single { it.name == "professional" }.instructions().map { it.opcode }
        val context = PatchContexts.of(classes().map { if (it.type == USER) user(accountType = false) else it })

        assertNull(context.homeProfessionalOrWarn())
        requireNotNull(context.homeFeedTypesOrWarn()).write()

        assertEquals(asBuilt, stub(context, "professional").map { it.opcode })
        assertEquals(asBuilt, stub(context, "accountType").map { it.opcode })
        for (name in listOf("postUser", "coauthors")) {
            val built = ExtensionDex.classDef(FEED_SUGGESTIONS).methods.single { it.name == name }.instructions().map { it.opcode }
            assertEquals(name, built, stub(context, name).map { it.opcode })
        }
        assertEquals(Opcode.CHECK_CAST, stub(context, "liked").first().opcode)
    }

    /** With Hide the home feed in too, each read goes through both filters once, whichever applied first. */
    @Test
    fun besideHideTheHomeFeedEachReadPassesBothFiltersOnce() {
        for (homeFirst in listOf(true, false)) {
            val context = PatchContexts.of(classes())
            if (homeFirst) context.filterHomeFeedItems()
            requireNotNull(context.homeFeedTypesOrWarn()).write()
            if (!homeFirst) context.filterHomeFeedItems()

            for (owner in listOf(response, store)) {
                val filters = filtersAfterRead(context.mutableClassDefBy(owner).methods.single().instructions())
                assertEquals("$owner, home first $homeFirst", setOf(HOME_FEED_FILTER, HOME_TYPES_FILTER), filters.toSet())
                assertEquals("$owner, home first $homeFirst", 2, filters.size)
            }
        }
    }

    /** A factory writing no post field, or two, leaves the switches out and every class as it was. */
    @Test
    fun aPostFieldThatCantBeToldLeavesEverythingUnchanged() {
        for (writes in listOf(emptyList<String>(), listOf("A0u", "A0v"))) {
            val built = classes(postWrites = writes)
            val context = PatchContexts.of(built)
            val before = built.associate { it.type to it.methods.sumOf { m -> m.instructions().size } }

            assertNull("factory writing $writes", context.homeFeedTypesOrWarn())

            val after = built.associate { c -> c.type to context.classDefBy(c.type).methods.sumOf { it.instructions().size } }
            assertEquals(before, after)
        }
    }

    /**
     * A feed item class, a media_type, has_liked, user or username getter the extension can't reach,
     * or one of them that can't be told, leaves the switches out and every class as it was.
     */
    @Test
    fun whatTheExtensionCantReachLeavesEverythingUnchanged() {
        val hiddenGetter = ImmutableMethod(
            MEDIA, "A6M", emptyList(), "Ljava/lang/Integer;", AccessFlags.PRIVATE.value or AccessFlags.FINAL.value, null, null,
            ImmutableMethodImplementation(
                1,
                listOf(ImmutableInstruction31i(Opcode.CONST, 0, "media_type".hashCode()), ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0)),
                null, null,
            ),
        )
        val privateGetter = classes().map { if (it.type == MEDIA) type(MEDIA, integerGetter("A6L", "like_count"), hiddenGetter, likedGetter(), userGetter()) else it }
        val privateItem = classes().map { classDef ->
            if (classDef.type != FeedItemStandIns.ITEM) classDef else ImmutableClassDef(
                classDef.type, AccessFlags.FINAL.value, classDef.superclass, classDef.interfaces, classDef.sourceFile,
                classDef.annotations, classDef.fields, classDef.methods,
            )
        }
        val privateLiked = classes().map {
            if (it.type == MEDIA) type(MEDIA, integerGetter("A6L", "like_count"), integerGetter("A6M", "media_type"),
                likedGetter(AccessFlags.PRIVATE.value or AccessFlags.FINAL.value), userGetter()) else it
        }
        val noLiked = classes().map {
            if (it.type == MEDIA) type(MEDIA, integerGetter("A6L", "like_count"), integerGetter("A6M", "media_type"), userGetter()) else it
        }
        val twoLiked = classes().map {
            if (it.type == MEDIA) type(MEDIA, integerGetter("A6M", "media_type"), likedGetter(),
                mediaGetter("A42", "has_liked", "Ljava/lang/Boolean;"), userGetter()) else it
        }
        val private = AccessFlags.PRIVATE.value or AccessFlags.FINAL.value
        val withMedia = { getters: List<Method> -> classes().map { if (it.type == MEDIA) media(getters) else it } }
        val withUser = { user: ClassDef -> classes().map { if (it.type == USER) user else it } }
        val noUser = withMedia(listOf(integerGetter("A6M", "media_type"), likedGetter()))
        val privateUser = withMedia(listOf(integerGetter("A6M", "media_type"), likedGetter(), userGetter(private)))
        val twoUsers = withMedia(listOf(integerGetter("A6M", "media_type"), likedGetter(), userGetter(), mediaGetter("A3S", "user", USER)))
        val privateUserClass = withUser(user(classFlags = AccessFlags.FINAL.value))
        val privateUsername = withUser(user(getterFlags = private))
        val noUsername = withUser(type(USER))
        for ((case, built) in listOf(
            "private getter" to privateGetter, "private item" to privateItem, "private has_liked getter" to privateLiked,
            "no has_liked getter" to noLiked, "two has_liked getters" to twoLiked,
            "no user getter" to noUser, "private user getter" to privateUser, "two user getters" to twoUsers,
            "private user class" to privateUserClass, "private username getter" to privateUsername,
            "no username getter" to noUsername,
        )) {
            val context = PatchContexts.of(built)
            val before = built.associate { it.type to it.methods.sumOf { m -> m.instructions().size } }

            assertNull(case, context.homeFeedTypesOrWarn())

            val after = built.associate { c -> c.type to context.classDefBy(c.type).methods.sumOf { it.instructions().size } }
            assertEquals(case, before, after)
        }
    }

    /**
     * In each declared build, the post field the item's factory from a post writes is the one its
     * parser fills from "media_or_ad", and Media has one getter for media_type.
     */
    @Test
    fun eachDeclaredBuildFindsThePostAndItsType() {
        for (fixture in FeedItemStandIns.fixtures()) {
            val name = fixture.bundle.name
            val MEDIA = FixtureDex.models(fixture.bundle).media
            val context = PatchContexts.of(fixture.classes)

            val post = context.itemPost(fixture.itemType)
            val getter = context.pandoGetter("test", MEDIA, "media_type", "Ljava/lang/Integer;")
            assertTrue("$name: Media is public", AccessFlags.PUBLIC.isSet(context.classDefBy(MEDIA).accessFlags))
            assertTrue("$name: ${getter.name} is public", AccessFlags.PUBLIC.isSet(getter.accessFlags))

            val parsers = fixture.classes.flatMap { it.methods }.filter { method ->
                method.returnType == "Ljava/lang/Object;" && method.parameterTypes.size == 1 &&
                    method.holds("media_or_ad") && method.holds("clips_netego")
            }
            val parser = parsers.singleOrNull() ?: error("$name: expected one feed item parser, found ${parsers.size}")
            val filled = parser.instructions().filter { it.opcode == Opcode.IPUT_OBJECT }
                .map { (it as ReferenceInstruction).reference as FieldReference }
                .filter { it.definingClass == fixture.itemType && it.type == MEDIA }
                .map { it.name }
            assertTrue("$name: the parser fills ${post.name} among $filled", post.name in filled)

            // Every suggested post on 451's Home comes in this unit, the item's own post field empty (#192).
            val unit = context.exploreStoryPosts(fixture.itemType)
            assertTrue("$name: the unit's two posts are two fields", unit.mediaOrAd.name != unit.media.name)
        }
    }

    /**
     * On every build of the declared version, the declared bundle and each other build alike, Media
     * is public and has exactly one public getter answering media_type as an Integer, one answering
     * has_liked as a Boolean, one answering user as a User and one answering coauthor_producers as a
     * List, and User is public with one public
     * getter answering username, the getters the stubs call.
     */
    @Test
    fun everyBuildHasThePostGettersTheStubsCall() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
        val others = Fixtures.otherBuilds()
        assertTrue("no fixture of a declared build", bundles.isNotEmpty())
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, others.size)
        var checked = 0
        for (bundle in bundles + others) {
            val MEDIA = FixtureDex.models(bundle).media
            val USER = FixtureDex.models(bundle).user
            val where = "${bundle.parentFile.name}/${bundle.name}"
            val context = PatchContexts.of(FixtureDex.classes(bundle, setOf(MEDIA, USER) + FixtureDex.models(bundle).holders).values)
            assertTrue("$where: Media is public", AccessFlags.PUBLIC.isSet(context.classDefBy(MEDIA).accessFlags))
            assertTrue("$where: User is public", AccessFlags.PUBLIC.isSet(context.classDefBy(USER).accessFlags))
            for ((owner, field, returns) in listOf(
                Triple(MEDIA, "media_type", "Ljava/lang/Integer;"), Triple(MEDIA, "has_liked", "Ljava/lang/Boolean;"),
                Triple(MEDIA, "user", USER), Triple(USER, "username", "Ljava/lang/String;"),
                Triple(USER, "is_professional_account", "Ljava/lang/Boolean;"), Triple(USER, "account_type", "Ljava/lang/Integer;"),
                Triple(MEDIA, "coauthor_producers", "Ljava/util/List;"),
            )) {
                val getter = context.pandoGetter("test", owner, field, returns)
                assertTrue("$where: ${getter.name} for $field is public", AccessFlags.PUBLIC.isSet(getter.accessFlags))
                assertFalse("$where: ${getter.name} for $field is static", AccessFlags.STATIC.isSet(getter.accessFlags))
            }
            checked++
        }
        assertEquals("every build was checked", bundles.size + others.size, checked)
    }

    /** The extension filters right after each read of the helper in [code], in order. */
    private fun filtersAfterRead(code: List<Instruction>): List<String> {
        val reads = code.indices.filter { code[it].calls(helper.toString()) }
        assertEquals("one read", 1, reads.size)
        val after = reads.single() + 2
        return generateSequence(after) { it + 3 }
            .takeWhile { it < code.size && code[it].opcode == Opcode.INVOKE_STATIC_RANGE }
            .map { ((code[it] as ReferenceInstruction).reference as MethodReference).toString() }
            .toList()
    }

    private fun Instruction.calls(reference: String): Boolean =
        ((this as? ReferenceInstruction)?.reference as? MethodReference)?.toString() == reference

    private fun Method.holds(string: String): Boolean =
        instructions().any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == string }
}
