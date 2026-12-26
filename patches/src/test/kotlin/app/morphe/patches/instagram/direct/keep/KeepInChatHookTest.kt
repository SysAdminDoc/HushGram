/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.keep

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.feed.FeedItemStandIns.instructions
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Keep in chat: the parser of a photo or video message's media hands the view mode it read to the
 * extension before storing it, the message parser hands the extension the message and its reader
 * after the stores that tell whether you sent it, and the media writer hands the view mode to the
 * extension on its way to the cache. Anything the patch can't tell apart fails it before an
 * instruction changes.
 */
class KeepInChatHookTest {
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(KEEP_IN_CHAT).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("viewMode is not in the extension: $declared", VIEW_MODE_HOOK.substringAfter("->") in declared)
        assertTrue("messageRead is not in the extension: $declared", MESSAGE_HOOK.substringAfter("->") in declared)
        assertTrue("storedViewMode is not in the extension: $declared", SAVE_HOOK.substringAfter("->") in declared)
        assertTrue("quoteRead is not in the extension: $declared", QUOTE_HOOK.substringAfter("->") in declared)
        assertTrue("processing is not in the extension: $declared", PROCESSING_HOOK.substringAfter("->") in declared)
        assertTrue("migrated is not in the extension: $declared", MIGRATED_HOOK.substringAfter("->") in declared)
        for (stub in listOf("sentByYou(Ljava/lang/Object;)Z", "senderId(Ljava/lang/Object;)Ljava/lang/String;",
            "viewerId(Ljava/lang/Object;)Ljava/lang/String;", "visualMedia(Ljava/lang/Object;)Ljava/lang/Object;",
            "itemMedia(Ljava/lang/Object;)Ljava/lang/Object;", "setViewMode(Ljava/lang/Object;Ljava/lang/String;)V",
            "linkExpired(Ljava/lang/Object;)Z", "picture(Ljava/lang/Object;)Ljava/lang/Object;", "quotedMedia(Ljava/lang/Object;I)Ljava/lang/Object;",
            "viewModeOf(Ljava/lang/Object;)Ljava/lang/String;", "accountId(Ljava/lang/Object;)Ljava/lang/String;")) {
            assertTrue("$stub is not in the extension: $declared", stub in declared)
        }
    }

    @Test
    fun theMessageCallsFollowTheFourStoresAndTheStubsAreFilled() {
        val context = PatchContexts.of(standIns())
        val (parse, store) = context.findViewModeStore()
        val sent = context.findSentMessage(parse, store)
        keepViewModeInChat(parse, store)
        context.keepSentMediaAsSent(sent)
        assertEquals("the reader register", 3, sent.reader)
        assertEquals("the reader class", READER, sent.readerClass)
        assertMessageHooked("stand-in", context, MESSAGE_PARSER, sent)
        assertStubs("stand-in", context, sent)
    }

    /** 459 reuses the message's register only on its way to throwing, where no store or return follows. */
    @Test
    fun aMessageRegisterReusedOnlyToThrowIsAccepted() {
        val context = PatchContexts.of(standIns(messages = listOf(messageParser(throwsOverMissing = true))))
        val (parse, store) = context.findViewModeStore()
        val sent = context.findSentMessage(parse, store)
        keepViewModeInChat(parse, store)
        context.keepSentMediaAsSent(sent)
        assertMessageHooked("throwing stand-in", context, MESSAGE_PARSER, sent)
    }

    @Test
    fun aMessageItCantTellApartFailsThePatch() {
        refusesSent("found none", standIns(messages = emptyList()))
        refusesSent("Lfixture/OtherMessage", standIns(messages = listOf(messageParser(), messageParser(type = "Lfixture/OtherMessageParser;"))))
        refusesSent("doesn't load", standIns(messages = listOf(messageParser(sentKeyTwice = true))))
        refusesSent("no store after", standIns(messages = listOf(messageParser(sentStore = false))))
        refusesSent("isn't the media the media parser builds", standIns(messages = listOf(messageParser(visualType = "Lfixture/Other;"))))
        refusesSent("into one field", standIns(messages = listOf(messageParser(sameField = true))))
        refusesSent("isn't a flag", standIns(messages = listOf(messageParser(sentType = "I"))))
        refusesSent("another register", standIns(messages = listOf(messageParser(sentInto = 1))))
        refusesSent("which the message", standIns(messages = listOf(messageParser(sentOwner = "Lfixture/Unrelated;"))))
        refusesSent("written 2 times", standIns(messages = listOf(messageParser(writeAgain = true))))
    }

    /** The sender's user_id and the reader's account, which tell a message you sent without is_sent_by_viewer (#114). */
    @Test
    fun aSenderOrAccountItCantTellApartFailsThePatch() {
        refusesSent("no store after \"user_id\"", standIns(messages = listOf(messageParser(senderStore = false))))
        refusesSent("user_id isn't text", standIns(messages = listOf(messageParser(senderType = "Ljava/lang/Object;"))))
        refusesSent("never casts its reader", standIns(messages = listOf(messageParser(castReader = false))))
        refusesSent("the reader register is written 1 times", standIns(messages = listOf(messageParser(writeReader = true))))
        refusesSent("reads 0 accounts", standIns(messages = listOf(messageParser(sessions = 0))))
        refusesSent("reads 2 accounts", standIns(messages = listOf(messageParser(sessions = 2))))
        refusesSent("which the reader", standIns(messages = listOf(messageParser(sessionOwner = "Lfixture/Unrelated;"))))
        refusesSent("has no userId", standIns(userId = false))
        val twoHeld = readerClass(fields = 2)
        refusesSent("the reader holds 2", standIns(messages = listOf(messageParser(sessions = 0), twoHeld)))
    }

    /** 453's parser never reads the account, so it comes from the one account field its reader holds (#114). */
    @Test
    fun anAccountTheParserNeverReadsComesFromTheReader() {
        val context = PatchContexts.of(standIns(messages = listOf(messageParser(sessions = 0), readerClass())))
        val (parse, store) = context.findViewModeStore()
        val sent = context.findSentMessage(parse, store)
        assertEquals("the account field", "$READER->held0:$USER_SESSION", "${sent.session}")
    }

    /** The reader the stand-in parser casts to, holding [fields] accounts. */
    private fun readerClass(fields: Int = 1): ClassDef = ImmutableClassDef(
        READER, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null,
        (0 until fields).map { ImmutableField(READER, "held$it", USER_SESSION, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null) },
        emptyList(),
    )

    /**
     * The extension remembers each media it changed by the object itself, in a WeakHashMap, so a
     * media class or superclass with its own equals or hashCode fails the patch, and so does one it
     * can't read. Overloads that aren't Object's are fine.
     */
    @Test
    fun aMediaThatComparesByMoreThanIdentityFailsThePatch() {
        val ownEquals = method("equals", listOf("Ljava/lang/Object;"), "Z")
        val ownHashCode = method("hashCode", emptyList(), "I")
        refusesSent("the media $MEDIA has its own hashCode in $MEDIA", standIns(media = listOf(media(MEDIA, methods = listOf(ownHashCode)))))
        refusesSent("has its own equals and hashCode in $MEDIA", standIns(media = listOf(media(MEDIA, methods = listOf(ownHashCode, ownEquals)))))
        refusesSent("has its own equals in Lfixture/MediaBase;", standIns(media = listOf(media(MEDIA, "Lfixture/MediaBase;"),
            media("Lfixture/MediaBase;", methods = listOf(ownEquals)))))
        refusesSent("can't read $MEDIA", standIns(media = emptyList()))
        refusesSent("can't read Lfixture/MediaBase;", standIns(media = listOf(media(MEDIA, "Lfixture/MediaBase;"))))

        val overloads = listOf(method("equals", listOf(MEDIA), "Z"), method("hashCode", listOf("I"), "I"))
        val context = PatchContexts.of(standIns(media = listOf(media(MEDIA, methods = overloads))))
        val (parse, store) = context.findViewModeStore()
        assertEquals("overloads aren't Object's", MEDIA, context.findSentMessage(parse, store).mediaClass)
    }

    @Test
    fun theViewModePassesThroughTheExtension() {
        val context = PatchContexts.of(listOf(parser()))
        val (parse, store) = context.findViewModeStore()
        keepViewModeInChat(parse, store)
        assertHooked("stand-in", context, PARSER)
    }

    @Test
    fun theViewModeOnItsWayToTheCachePassesThroughTheExtension() {
        val context = PatchContexts.of(listOf(parser()))
        val (parse, store) = context.findViewModeStore()
        val (writer, read) = context.findViewModeWrite(parse, store)
        keepViewModeInChat(parse, store)
        keepServerViewModeInCache(writer, read)
        assertEquals("the writer", "write", writer.name)
        assertSaved("stand-in", context, PARSER)
    }

    @Test
    fun aMissingOrDoubledParserFailsThePatch() {
        refuses("found none", listOf(parser(keys = VISUAL_MEDIA_KEYS.drop(1))))
        refuses("Lfixture/OtherMedia", listOf(parser(), parser(type = "Lfixture/OtherMediaParser;")))
    }

    @Test
    fun aStoreItCantTellApartFailsThePatch() {
        refuses("doesn't load", listOf(parser(twice = true)))
        refuses("stores no view mode", listOf(parser(store = false)))
        refuses("isn't stored as text", listOf(parser(fieldType = "Ljava/lang/Object;")))
        refuses("not the media the parser builds", listOf(parser(fieldClass = "Lfixture/Other;")))
        refuses("2 times", listOf(parser(storeAgain = true)))
        refuses("jumps straight", listOf(parser(jump = true)))
    }

    @Test
    fun aWriterItCantTellApartFailsThePatch() {
        refusesWrite("has 0 methods writing out the view mode", listOf(parser(writers = 0)))
        refusesWrite("has 2 methods writing out the view mode", listOf(parser(writers = 2)))
        refusesWrite("more than once", listOf(parser(writerReadsTwice = true)))
        refusesWrite("doesn't write \"view_mode\"", listOf(parser(writerKey = false)))
    }

    /** In each declared build: the media parser's one view mode store, through the extension first, and its writer's one read, through it after. */
    @Test
    fun eachDeclaredBuildKeepsTheViewMode() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                // 458 pools expiring_media_action_summary, so the pools the parser asks come too.
                val context = PatchContexts.of(FixtureDex.withStringPools(bundle, FixtureDex.classesHolding(bundle, "url_expire_at_secs")))
                val (parse, store) = context.findViewModeStore()
                val (writer, read) = context.findViewModeWrite(parse, store)
                keepViewModeInChat(parse, store)
                keepServerViewModeInCache(writer, read)
                assertHooked(bundle.name, context, parse.definingClass)
                assertSaved(bundle.name, context, parse.definingClass)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /**
     * In each declared build: the message parser's four stores, a call with the message and the
     * reader after each, the stubs filled from its fields, and the media writer's read through the
     * extension. And the post-processing pass hands the extension its account as it starts and the
     * message after it stores a media made from the older raven_media format into it (#871).
     */
    @Test
    fun eachDeclaredBuildKeepsSentMediaAsSent() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        // The declared build and the other builds of the version, each compiled on its own.
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        run {
            for (bundle in bundles) {
                // 452 asks a string pool for is_sent_by_viewer, so the pool and the classes asking it come too.
                // 458 pools one of the media parser's keys, so the pools the kept classes ask come too.
                // #871: the maker of a photo or video media from the older raven_media format comes too.
                val kept = FixtureDex.withStringPools(bundle, (FixtureDex.classesHolding(bundle, "url_expire_at_secs") +
                    FixtureDex.classesLoading(bundle, "seen_user_ids") + FixtureDex.classesLoading(bundle, "is_sent_by_viewer") +
                    FixtureDex.classesLoading(bundle, MEDIA_ITEM_KEY) + FixtureDex.classes(bundle, setOf(USER_SESSION)).values +
                    FixtureDex.classesLoading(bundle, MIGRATE_TRACE))
                    .distinctBy { it.type }).toMutableList()
                fun holds(m: Method, key: String) =
                    m.implementation?.instructions?.any { i -> (i as? ReferenceInstruction)?.reference.let { r -> r is StringReference && r.string == key } } == true
                fun builtBy(parser: (Method) -> Boolean): String? = kept.flatMap { it.methods }.filter(parser)
                    .flatMap { it.implementation?.instructions?.toList().orEmpty() }
                    .firstOrNull { it.opcode == Opcode.NEW_INSTANCE }
                    ?.let { ((it as ReferenceInstruction).reference as TypeReference).type }
                // From 458 the builder hands is_sent_by_viewer to a static (reader, message, key) call.
                fun handsKeys(m: Method) = m.implementation?.instructions?.any { i ->
                    i.opcode == Opcode.INVOKE_STATIC && ((i as ReferenceInstruction).reference as MethodReference).let { r ->
                        r.returnType == "V" && r.parameterTypes.size == 3 && r.parameterTypes[2].toString() == "Ljava/lang/String;"
                    }
                } == true
                fun isBuilder(m: Method) = m.name == "unsafeParseFromJson" &&
                    (holds(m, "is_sent_by_viewer") || (holds(m, MEDIA_ITEM_KEY) && holds(m, "raven_media") && handsKeys(m)))
                // The message class and its superclasses: the sent flag and the sender live in one of them.
                // And the media class and its superclasses, which must keep Object's equals and hashCode.
                // On 452 the message is the first parameter of the static call reading each of its keys.
                val message = builtBy(::isBuilder)
                    ?: kept.flatMap { it.methods }.firstOrNull { m ->
                        AccessFlags.STATIC.isSet(m.accessFlags) && m.returnType == "V" && m.parameterTypes.size == 3 &&
                            holds(m, MEDIA_ITEM_KEY) && holds(m, "raven_media")
                    }?.parameterTypes?.first()?.toString()
                assertTrue("${bundle.name}: the message class", message != null)
                val media = builtBy { m ->
                    m.returnType == "Ljava/lang/Object;" && m.parameterTypes.size == 1 && holds(m, "seen_user_ids") && holds(m, "view_mode")
                }
                assertTrue("${bundle.name}: the media class", media != null)
                // 453's parser leaves the account in its reader, so the reader it casts to and its superclasses come too.
                val reader = kept.flatMap { it.methods }.firstOrNull(::isBuilder)
                    ?.implementation?.instructions?.firstOrNull { it.opcode == Opcode.CHECK_CAST }
                    ?.let { ((it as ReferenceInstruction).reference as TypeReference).type }
                for (built in listOf(message, media, reader)) {
                    var next: String? = built
                    while (next != null && next != "Ljava/lang/Object;") {
                        val found = FixtureDex.classes(bundle, setOf(next)).values.single()
                        kept += found
                        next = found.superclass
                    }
                }
                // The reply's quote the message holds, whose class has the quote's reader and its two media (#1041).
                val looked = PatchContexts.of(kept.distinctBy { it.type })
                kept += FixtureDex.classes(bundle, setOf(looked.findQuoteField(looked.findMessageParser()).type)).values
                val context = PatchContexts.of(kept.distinctBy { it.type } + ExtensionDex.classDef(KEEP_IN_CHAT))
                val (parse, store) = context.findViewModeStore()
                val sent = context.findSentMessage(parse, store)
                val (writer, read) = context.findViewModeWrite(parse, store)
                val picture = context.findKeptPicture(parse, sent.mediaClass)
                val quote = context.findQuoteReader(sent.parse, sent.mediaClass)
                val migrated = context.findMigratedMedia(sent)
                keepViewModeInChat(parse, store)
                context.keepSentMediaAsSent(sent)
                keepServerViewModeInCache(writer, read)
                context.giveBackWhatCantShow(picture, quote)
                context.keepMigratedMediaInChat(sent, migrated)
                assertMigratedHooked(bundle.name, context, sent, migrated)
                // The contract rules pick the pass as the one instance (account, object) method answering an
                // object that holds its trace, held itself rather than asked of a pool.
                val rulePicks = FixtureDex.classesLoading(bundle, POSTPROCESS).flatMap { it.methods }.filter { m ->
                    !AccessFlags.STATIC.isSet(m.accessFlags) && m.parameterTypes.size == 2 && m.parameterTypes[0].toString() == USER_SESSION &&
                        m.parameterTypes[1].toString().startsWith("LX/") && m.returnType.startsWith("LX/") && holds(m, POSTPROCESS)
                }.map { "${it.definingClass}->${it.name}" }
                assertEquals("${bundle.name}: the contract rules' pick", listOf("${migrated.pass.definingClass}->${migrated.pass.name}"), rulePicks)
                assertMessageHooked(bundle.name, context, sent.parse.definingClass, sent)
                assertStubs(bundle.name, context, sent)
                assertSaved(bundle.name, context, parse.definingClass)
                assertPictureStubs(bundle.name, context, picture, quote, FixtureDex.models(bundle).media)
                assertQuoteHooked(bundle.name, quote)
                assertEquals("${bundle.name}: the sender field", "Ljava/lang/String;", sent.sender.type)
                assertEquals("${bundle.name}: the account field", USER_SESSION, sent.session.type)
                assertEquals("${bundle.name}: the media class read", media, sent.mediaClass)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /**
     * #1041: the stubs that tell a kept photo can't show any more read the picture field and call
     * the media's own link check, the quote stub reads the quote's two media, and the quote's reader
     * hands back every quote through the extension, a branch onto its return included.
     */
    @Test
    fun aPictureThatCantShowAndAReplysQuoteGoThroughTheExtension() {
        val context = PatchContexts.of(quoteStandIns())
        val picture = context.findKeptPicture(context.mutableClassDefBy(PICTURE_PARSER).methods.single(), PICTURE_MEDIA)
        val quote = context.findQuoteReader(context.mutableClassDefBy(QUOTE_PARSER).methods.single(), PICTURE_MEDIA)
        assertEquals("the quote class", QUOTE, quote.quoteClass)
        context.giveBackWhatCantShow(picture, quote)
        assertPictureStubs("stand-in", context, picture, quote)
        assertQuoteHooked("stand-in", quote)
        val code = quote.reader.instructions()
        val call = code.indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString() == QUOTE_HOOK }
        val branch = code.first { it.opcode == Opcode.IF_EQZ } as BuilderOffsetInstruction
        assertEquals("the branch onto the return lands on the call", call, branch.target.location.index)
    }

    @Test
    fun aPictureOrQuoteItCantTellApartFailsThePatch() {
        refusesQuote("is Lfixture/Other;, not", quoteStandIns(pictureType = "Lfixture/Other;"))
        refusesQuote("isn't a Long", quoteStandIns(expiryType = "Ljava/lang/String;"))
        refusesQuote("link runs out, found 0", quoteStandIns(clock = false))
        refusesQuote("isn't public", quoteStandIns(checkPublic = false))
        refusesQuote("holds 1 photo or video media, not two", quoteStandIns(quoteMedia = 1))
        refusesQuote("doesn't load \"replied_to_message\" once", quoteStandIns(quoteKey = false))
        refusesQuote("quote before its store, found 0", quoteStandIns(quoteRead = false))
    }

    /**
     * #871: a photo or video in the older raven_media format gets its media from the post-processing
     * pass, past the media parser. The pass hands the extension its account as it starts, from the
     * account's own register or a copy right before when that's past v15, and the message right
     * after it stores the media it made into the message's visual_media. The stubs read the media's
     * view mode and the account's user id.
     */
    @Test
    fun aPhotoInTheOlderFormatGoesToTheExtension() {
        for (locals in listOf(4, 16)) {
            val context = PatchContexts.of(migrateStandIns(locals = locals))
            val (parse, store) = context.findViewModeStore()
            val sent = context.findSentMessage(parse, store)
            val migrated = context.findMigratedMedia(sent)
            assertEquals("$locals locals: the pass", "postProcess", migrated.pass.name)
            assertEquals("$locals locals: the account's register", locals + 1, migrated.session)
            assertEquals("$locals locals: copied only past v15", locals > 15, migrated.sessionCopy != null)
            context.keepMigratedMediaInChat(sent, migrated)
            assertMigratedHooked("$locals locals", context, sent, migrated)
        }
    }

    @Test
    fun aPassItCantTellApartFailsThePatch() {
        refusesMigrated("found none", migrateStandIns(makers = emptyList()))
        refusesMigrated("found none", migrateStandIns(makers = listOf(maker(trace = false))))
        refusesMigrated("found none", migrateStandIns(makers = listOf(maker(returns = "Lfixture/Other;"))))
        refusesMigrated("$OTHER_MAKER->make", migrateStandIns(makers = listOf(maker(), maker(type = OTHER_MAKER))))
        refusesMigrated("in 0 methods, not one", migrateStandIns(passes = emptyList()))
        refusesMigrated("in 2 methods, not one", migrateStandIns(passes = listOf(pass(), pass(name = "postProcessAgain"))))
        refusesMigrated("doesn't take the account first", migrateStandIns(passes = listOf(pass(static = true))))
        refusesMigrated("doesn't take the account first", migrateStandIns(passes = listOf(pass(accountFirst = false))))
        refusesMigrated("doesn't take the media it makes", migrateStandIns(passes = listOf(pass(takeResult = false))))
        refusesMigrated("right away", migrateStandIns(passes = listOf(pass(between = true))))
        refusesMigrated("jumps to the instruction after the store", migrateStandIns(passes = listOf(pass(jumpAfter = true))))
        refusesMigrated("jumps to the first instruction", migrateStandIns(passes = listOf(pass(jumpFirst = true))))
    }

    /** Both of the pass's calls have their rule, so a patched APK without them, or with them elsewhere, fails the release check. */
    @Test
    fun theOlderFormatsCallsHaveContractRules() {
        val contracts = File("../scripts/injected-mutation-contracts.txt").takeIf { it.isFile } ?: File("scripts/injected-mutation-contracts.txt")
        val lines = contracts.readLines().map { it.trim() }
        for (hook in listOf(PROCESSING_HOOK, MIGRATED_HOOK)) {
            val rule = "once-call $hook in instance ($USER_SESSION" + "LX/*;)LX/*; holding $POSTPROCESS"
            assertTrue("no rule: $rule", rule in lines)
        }
    }

    /** The patch refuses the pass for the reason given, and the message class and the extension's hooks are as they were. */
    private fun refusesMigrated(reason: String, classes: List<ClassDef>) {
        val context = PatchContexts.of(classes)
        val (parse, store) = context.findViewModeStore()
        val sent = context.findSentMessage(parse, store)
        val before = context.mutableClassDefBy(MESSAGE).methods.map { method -> method.instructions().map(::text) }
        val refusal = assertThrows(PatchException::class.java) {
            val migrated = context.findMigratedMedia(sent)
            context.keepMigratedMediaInChat(sent, migrated)
        }
        assertTrue("refused for another reason: ${refusal.message}", refusal.message.orEmpty().contains(reason))
        assertTrue("not the patch's refusal: ${refusal.message}", refusal.message.orEmpty().startsWith("$KEEP_IN_CHAT_PATCH: "))
        val after = context.mutableClassDefBy(MESSAGE).methods.map { method -> method.instructions().map(::text) }
        assertEquals("the message class changed", before, after)
    }

    /**
     * One call with the account in front of the pass's first instruction, a copy of it right before
     * when it's past v15, and one call with the message right after the store of the media the maker
     * made into visual_media. No other method of the message class calls either. The stubs read the
     * media's view mode and the account's user id, a missing account answering null on its own path.
     */
    private fun assertMigratedHooked(what: String, context: BytecodePatchContext, sent: SentMessage, found: MigratedMedia) {
        val owner = context.mutableClassDefBy(found.pass.definingClass)
        fun calling(hook: String) = owner.methods.filter { m -> m.instructions().any { (it as? ReferenceInstruction)?.reference?.toString() == hook } }
        assertEquals("$what: methods handed the account", listOf(found.pass.name), calling(PROCESSING_HOOK).map { it.name })
        assertEquals("$what: methods handing over the message", listOf(found.pass.name), calling(MIGRATED_HOOK).map { it.name })
        val code = found.pass.instructions()
        fun calls(hook: String) = code.indices.filter { (code[it] as? ReferenceInstruction)?.reference?.toString() == hook }

        val processing = calls(PROCESSING_HOOK).single()
        val handed = code[processing] as FiveRegisterInstruction
        assertEquals("$what: the account call's arguments", 1, handed.registerCount)
        val account = found.pass.parameterRegisterNumber(0)
        if (account <= 15) {
            assertEquals("$what: the account call comes first", 0, processing)
            assertEquals("$what: the account's own register", account, handed.registerC)
        } else {
            assertEquals("$what: the copy comes first", 1, processing)
            val copy = code[0] as TwoRegisterInstruction
            assertEquals("$what: the copy", Opcode.MOVE_OBJECT_FROM16, code[0].opcode)
            assertEquals("$what: the copy's source", account, copy.registerB)
            assertEquals("$what: the copy's register", copy.registerA, handed.registerC)
            assertTrue("$what: the copy is a local up to v15", copy.registerA <= 15 && copy.registerA < found.pass.localRegisterCount())
        }

        val migrated = calls(MIGRATED_HOOK).single()
        val store = code[migrated - 1]
        assertEquals("$what: the store", Opcode.IPUT_OBJECT, store.opcode)
        assertEquals("$what: into visual_media", "${sent.visual}", (store as ReferenceInstruction).reference.toString())
        val handedOver = code[migrated] as FiveRegisterInstruction
        assertEquals("$what: the message call's arguments", 1, handedOver.registerCount)
        assertEquals("$what: the message the store went into", (store as TwoRegisterInstruction).registerB, handedOver.registerC)
        assertEquals("$what: the media made", Opcode.MOVE_RESULT_OBJECT, code[migrated - 2].opcode)
        assertEquals("$what: the media's register", store.registerA, (code[migrated - 2] as OneRegisterInstruction).registerA)
        val maker = (code[migrated - 3] as ReferenceInstruction).reference as MethodReference
        assertEquals("$what: the maker's media", sent.mediaClass, maker.returnType)

        val extension = context.mutableClassDefBy(KEEP_IN_CHAT)
        fun body(name: String) = extension.methods.single { it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) }.instructions()
        fun refers(name: String, opcode: Opcode, to: String) = body(name).any { it.opcode == opcode && (it as ReferenceInstruction).reference.toString() == to }
        assertTrue("$what: viewModeOf's cast", refers("viewModeOf", Opcode.CHECK_CAST, sent.mediaClass))
        assertTrue("$what: viewModeOf", refers("viewModeOf", Opcode.IGET_OBJECT, "${sent.viewMode}"))
        assertTrue("$what: accountId's cast", refers("accountId", Opcode.CHECK_CAST, USER_SESSION))
        assertTrue("$what: accountId", refers("accountId", Opcode.IGET_OBJECT, USER_ID))
        val accountId = body("accountId")
        val check = accountId.indexOfFirst { it.opcode == Opcode.IF_NEZ }
        assertTrue("$what: accountId checks its account", check > 0)
        assertEquals("$what: accountId's null", Opcode.CONST_4, accountId[check + 1].opcode)
        assertEquals("$what: accountId's null return", Opcode.RETURN_OBJECT, accountId[check + 2].opcode)
    }

    /** The stand-ins of [standIns], the message class holding [passes], and [makers]. */
    private fun migrateStandIns(locals: Int = 4, passes: List<ImmutableMethod> = listOf(pass(locals = locals)), makers: List<ClassDef> = listOf(maker())) =
        standIns(messageMethods = passes) + makers

    /** A maker of a photo or video media from the older format, loading its trace (or not) and answering [returns]. */
    private fun maker(type: String = MAKER, returns: String = MEDIA, trace: Boolean = true): ClassDef {
        val code = mutableListOf<Instruction>()
        if (trace) code += ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(MIGRATE_TRACE))
        code += ImmutableInstruction21c(Opcode.NEW_INSTANCE, 0, ImmutableTypeReference(returns))
        code += ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0)
        val make = ImmutableMethod(type, "make", listOf(ImmutableMethodParameter(RAVEN, null, null), ImmutableMethodParameter("Ljava/lang/String;", null, null)),
            returns, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value, null, null, ImmutableMethodImplementation(3, code, null, null))
        return ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, listOf(make))
    }

    /**
     * Shaped like 460's 02Gy.A0Q: copies this to v3 at the top, loads its trace, reads the message's
     * older raven media, skips the rest without one, makes the media with the maker, takes it and
     * stores it into visual_media, then goes on and returns the message. [locals] sets where this
     * and the account sit (past v15 from 15 locals). [jumpAfter] skips onto the instruction after the
     * store instead of onto the return, and [jumpFirst] puts a goto back to the top past the return.
     */
    private fun pass(
        name: String = "postProcess",
        locals: Int = 4,
        static: Boolean = false,
        accountFirst: Boolean = true,
        takeResult: Boolean = true,
        between: Boolean = false,
        jumpAfter: Boolean = false,
        jumpFirst: Boolean = false,
    ): ImmutableMethod {
        val visual = ImmutableFieldReference(MESSAGE, "visual", MEDIA)
        val make = ImmutableMethodReference(MAKER, "make", listOf(RAVEN, "Ljava/lang/String;"), MEDIA)
        val head = listOf<Instruction>(
            ImmutableInstruction22x(Opcode.MOVE_OBJECT_FROM16, 3, locals),
            ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(POSTPROCESS)),
            ImmutableInstruction22c(Opcode.IGET_OBJECT, 1, 3, ImmutableFieldReference(MESSAGE, "raven", RAVEN)),
        )
        val made = mutableListOf<Instruction>(ImmutableInstruction35c(Opcode.INVOKE_STATIC, 2, 1, 0, 0, 0, 0, make))
        if (takeResult) made += ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1)
        if (between) made += ImmutableInstruction10x(Opcode.NOP)
        made += ImmutableInstruction22c(Opcode.IPUT_OBJECT, 1, 3, visual)
        val afterStore = ImmutableInstruction11n(Opcode.CONST_4, 0, 0)
        // The skip's offset counts code units from the if-eqz itself.
        val onto = 2 + made.sumOf { it.codeUnits } + if (jumpAfter) 0 else afterStore.codeUnits
        val code = (head + ImmutableInstruction21t(Opcode.IF_EQZ, 1, onto) + made + afterStore + ImmutableInstruction11x(Opcode.RETURN_OBJECT, 3)).toMutableList()
        if (jumpFirst) code += ImmutableInstruction10t(Opcode.GOTO, -code.sumOf { it.codeUnits })
        val parameters = listOf(USER_SESSION, "Lfixture/Thread;").let { if (accountFirst) it else it.reversed() }
        val flags = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value or if (static) AccessFlags.STATIC.value else 0
        return ImmutableMethod(MESSAGE, name, parameters.map { ImmutableMethodParameter(it, null, null) }, MESSAGE, flags, null, null,
            ImmutableMethodImplementation(locals + 3, code, null, null))
    }

    /** The patch refuses the picture or quote finders for the reason given, and nothing has changed. */
    private fun refusesQuote(reason: String, classes: List<ClassDef>) {
        val context = PatchContexts.of(classes)
        val before = classes.associate { it.type to it.methods.map { method -> method.instructions().map(::text) } }
        val refusal = assertThrows(PatchException::class.java) {
            val picture = context.findKeptPicture(context.mutableClassDefBy(PICTURE_PARSER).methods.single(), PICTURE_MEDIA)
            val quote = context.findQuoteReader(context.mutableClassDefBy(QUOTE_PARSER).methods.single(), PICTURE_MEDIA)
            context.giveBackWhatCantShow(picture, quote)
        }
        assertTrue("refused for another reason: ${refusal.message}", refusal.message.orEmpty().contains(reason))
        for (classDef in classes) {
            val after = context.mutableClassDefBy(classDef.type).methods.map { method -> method.instructions().map(::text) }
            assertEquals("${classDef.type} changed", before.getValue(classDef.type), after)
        }
    }

    /** linkExpired calls the media's link check, picture reads its picture, quotedMedia reads the quote's two media. */
    private fun assertPictureStubs(
        what: String, context: BytecodePatchContext, picture: KeptPicture, quote: QuoteReader,
        media: String = "Lcom/instagram/feed/media/Media;",
    ) {
        val extension = context.mutableClassDefBy(KEEP_IN_CHAT)
        fun body(name: String) = extension.methods.single { it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) }.instructions()
        fun refers(name: String, opcode: Opcode, to: String) = body(name).any { it.opcode == opcode && (it as ReferenceInstruction).reference.toString() == to }
        assertTrue("$what: linkExpired", refers("linkExpired", Opcode.INVOKE_VIRTUAL, "${picture.expired}"))
        assertTrue("$what: linkExpired's cast", refers("linkExpired", Opcode.CHECK_CAST, picture.mediaClass))
        assertTrue("$what: picture", refers("picture", Opcode.IGET_OBJECT, "${picture.picture}"))
        assertEquals("$what: the picture's type", media, picture.picture.type)
        assertEquals("$what: the quote's media", 2, quote.media.distinct().size)
        for (media in quote.media) assertTrue("$what: quotedMedia reads $media", refers("quotedMedia", Opcode.IGET_OBJECT, "$media"))
        assertTrue("$what: quotedMedia's cast", refers("quotedMedia", Opcode.CHECK_CAST, quote.quoteClass))
    }

    /** Every return-object of the quote's reader comes right after the hook's call, its answer and a cast back to the quote. */
    private fun assertQuoteHooked(what: String, quote: QuoteReader) {
        val code = quote.reader.instructions()
        val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
        assertTrue("$what: the reader returns", returns.isNotEmpty())
        assertEquals("$what: one call per return", returns.size,
            code.count { (it as? ReferenceInstruction)?.reference?.toString() == QUOTE_HOOK })
        for (at in returns) {
            val returned = (code[at] as OneRegisterInstruction).registerA
            assertEquals("$what: the cast", Opcode.CHECK_CAST, code[at - 1].opcode)
            assertEquals("$what: the cast's type", quote.reader.returnType, (code[at - 1] as ReferenceInstruction).reference.toString())
            assertEquals("$what: the answer", Opcode.MOVE_RESULT_OBJECT, code[at - 2].opcode)
            assertEquals("$what: the answer's register", returned, (code[at - 2] as OneRegisterInstruction).registerA)
            assertEquals("$what: the call", QUOTE_HOOK, (code[at - 3] as ReferenceInstruction).reference.toString())
            assertEquals("$what: the call's register", returned, (code[at - 3] as RegisterRangeInstruction).startRegister)
        }
    }

    /** The patch refuses for the reason given, and hooks no message. */
    private fun refusesSent(reason: String, classes: List<ClassDef>) {
        val context = PatchContexts.of(classes)
        val refusal = assertThrows(PatchException::class.java) {
            val (parse, store) = context.findViewModeStore()
            val sent = context.findSentMessage(parse, store)
            keepViewModeInChat(parse, store)
            context.keepSentMediaAsSent(sent)
        }
        assertTrue("refused for another reason: ${refusal.message}", refusal.message.orEmpty().contains(reason))
        for (classDef in classes.filter { it.methods.any { m -> m.name == "parseMessage" } }) {
            val after = context.mutableClassDefBy(classDef.type).methods.flatMap { method -> method.instructions().map(::text) }
            assertTrue("${classDef.type} was hooked", after.none { it.contains("messageRead") })
        }
    }

    /**
     * One call after each of the four stores the parser makes itself, on the message's register and
     * the reader's, and no others. From 458 the builder hands is_sent_by_viewer and user_id to its
     * shared key reader, so the stores it doesn't make come as one call after its call to that reader.
     */
    private fun assertMessageHooked(what: String, context: BytecodePatchContext, parser: String, found: SentMessage) {
        val method = context.mutableClassDefBy(parser).methods.single { m ->
            m.instructions().any { (it as? ReferenceInstruction)?.reference?.toString() == MESSAGE_HOOK }
        }
        val code = method.instructions()
        val calls = code.indices.filter { (code[it] as? ReferenceInstruction)?.reference?.toString() == MESSAGE_HOOK }
        val fields = setOf(found.visual, found.item, found.sent, found.sender).map { "$it" }.toSet()
        val own = fields.filter { field ->
            code.any { (it.opcode == Opcode.IPUT_OBJECT || it.opcode == Opcode.IPUT_BOOLEAN) && (it as ReferenceInstruction).reference.toString() == field }
        }.toSet()
        val keyReader = context.messageKeyReader(method)?.second
        val keyReaderCall = keyReader?.let { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        val expected = if (own == fields) own else own + listOfNotNull(keyReaderCall)
        assertTrue("$what: the stores the parser doesn't make go to its shared key reader", own == fields || keyReaderCall != null)
        assertEquals("$what: message calls", expected.size, calls.size)
        val stores = calls.map { (code[it - 1] as ReferenceInstruction).reference.toString() }
        assertEquals("$what: the stores the calls follow", expected, stores.toSet())
        for (call in calls) {
            assertEquals("$what: the call", Opcode.INVOKE_STATIC, code[call].opcode)
            val before = code[call - 1]
            // A store's message is its object register; the key reader is handed (reader, message, key).
            val message = if (before is TwoRegisterInstruction) before.registerB else (before as FiveRegisterInstruction).registerD
            val invoke = code[call] as FiveRegisterInstruction
            assertEquals("$what: the call's registers", 2, invoke.registerCount)
            assertEquals("$what: the message register", message, invoke.registerC)
            assertEquals("$what: the reader register", found.reader, invoke.registerD)
        }
        // The builder's one parameter, or on 452 the key reader's second (after the message).
        val readerParameter = if (AccessFlags.STATIC.isSet(method.accessFlags)) 1 else 0
        assertEquals("$what: the reader is the parser's reader parameter", method.parameterRegisterNumber(readerParameter), found.reader)
        if (AccessFlags.STATIC.isSet(method.accessFlags)) {
            assertEquals("$what: the message is the key reader's first parameter", method.parameterRegisterNumber(0), found.message)
        }
    }

    /** The stubs read and write the fields the patch found. */
    private fun assertStubs(what: String, context: BytecodePatchContext, found: SentMessage) {
        val extension = context.mutableClassDefBy(KEEP_IN_CHAT)
        fun body(name: String) = extension.methods.single { it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) }.instructions()
        fun reads(name: String, opcode: Opcode, field: String) = body(name).any { it.opcode == opcode && (it as ReferenceInstruction).reference.toString() == field }
        fun cast(name: String) = (body(name).first { it.opcode == Opcode.CHECK_CAST } as ReferenceInstruction).reference.toString()
        assertTrue("$what: sentByYou", reads("sentByYou", Opcode.IGET_BOOLEAN, "${found.sent}"))
        assertTrue("$what: senderId", reads("senderId", Opcode.IGET_OBJECT, "${found.sender}"))
        assertTrue("$what: viewerId's account", reads("viewerId", Opcode.IGET_OBJECT, "${found.session}"))
        assertTrue("$what: viewerId's user id", reads("viewerId", Opcode.IGET_OBJECT, USER_ID))
        assertTrue("$what: visualMedia", reads("visualMedia", Opcode.IGET_OBJECT, "${found.visual}"))
        assertTrue("$what: itemMedia", reads("itemMedia", Opcode.IGET_OBJECT, "${found.item}"))
        assertTrue("$what: setViewMode", body("setViewMode").any { it.opcode == Opcode.IPUT_OBJECT && (it as ReferenceInstruction).reference == found.viewMode })
        assertEquals("$what: the message class", found.messageClass, cast("sentByYou"))
        assertEquals("$what: the sender's message class", found.messageClass, cast("senderId"))
        assertEquals("$what: the reader class", found.readerClass, cast("viewerId"))
        // A reader with no account answers null on a path of its own, never through the user id read.
        val viewer = body("viewerId")
        val check = viewer.indexOfFirst { it.opcode == Opcode.IF_NEZ }
        assertTrue("$what: viewerId checks its account", check > 0)
        assertEquals("$what: viewerId's null", Opcode.CONST_4, viewer[check + 1].opcode)
        assertEquals("$what: viewerId's null return", Opcode.RETURN_OBJECT, viewer[check + 2].opcode)
    }

    /** The patch refuses for the reason given, and nothing has changed. */
    private fun refuses(reason: String, classes: List<ClassDef>) {
        val context = PatchContexts.of(classes)
        val before = classes.associate { it.type to it.methods.map { method -> method.instructions().map(::text) } }
        val refusal = assertThrows(PatchException::class.java) {
            val (parse, store) = context.findViewModeStore()
            keepViewModeInChat(parse, store)
        }
        assertTrue("refused for another reason: ${refusal.message}", refusal.message.orEmpty().contains(reason))
        for (classDef in classes) {
            val after = context.mutableClassDefBy(classDef.type).methods.map { method -> method.instructions().map(::text) }
            assertEquals("${classDef.type} changed", before.getValue(classDef.type), after)
        }
    }

    /** The patch refuses the media writer for the reason given, and nothing has changed. */
    private fun refusesWrite(reason: String, classes: List<ClassDef>) {
        val context = PatchContexts.of(classes)
        val before = classes.associate { it.type to it.methods.map { method -> method.instructions().map(::text) } }
        val refusal = assertThrows(PatchException::class.java) {
            val (parse, store) = context.findViewModeStore()
            val (writer, read) = context.findViewModeWrite(parse, store)
            keepViewModeInChat(parse, store)
            keepServerViewModeInCache(writer, read)
        }
        assertTrue("refused for another reason: ${refusal.message}", refusal.message.orEmpty().contains(reason))
        for (classDef in classes) {
            val after = context.mutableClassDefBy(classDef.type).methods.map { method -> method.instructions().map(::text) }
            assertEquals("${classDef.type} changed", before.getValue(classDef.type), after)
        }
    }

    /** The parser loads "view_mode", and its store of the mode follows the hook's call and answer on the same register. */
    private fun assertHooked(what: String, context: BytecodePatchContext, parser: String) {
        val calls = context.mutableClassDefBy(parser).methods.sumOf { method ->
            method.instructions().count { (it as? ReferenceInstruction)?.reference?.toString() == VIEW_MODE_HOOK }
        }
        assertEquals("$what: view mode calls in the parser", 1, calls)
        val code = context.mutableClassDefBy(parser).methods.single { method ->
            method.instructions().any { (it as? ReferenceInstruction)?.reference?.toString() == VIEW_MODE_HOOK }
        }.instructions()
        val call = code.indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString() == VIEW_MODE_HOOK }
        val store = code[call + 2]
        assertTrue("$what: the hook comes after the key", code.take(call).any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == VIEW_MODE })
        assertEquals("$what: the answer", Opcode.MOVE_RESULT_OBJECT, code[call + 1].opcode)
        assertEquals("$what: the store", Opcode.IPUT_OBJECT, store.opcode)
        assertEquals("$what: the store's type", "Ljava/lang/String;", ((store as ReferenceInstruction).reference as FieldReference).type)
        val mode = (store as TwoRegisterInstruction).registerA
        assertEquals("$what: the answer's register", mode, (code[call + 1] as OneRegisterInstruction).registerA)
    }

    /** The media writer's one read of the view mode is followed by the cache hook's call and answer on the read's registers, and nothing else calls it. */
    private fun assertSaved(what: String, context: BytecodePatchContext, parser: String) {
        val methods = context.mutableClassDefBy(parser).methods.filter { method ->
            method.instructions().any { (it as? ReferenceInstruction)?.reference?.toString() == SAVE_HOOK }
        }
        assertEquals("$what: methods calling the cache hook", 1, methods.size)
        val writer = methods.single()
        assertTrue("$what: the writer is static", AccessFlags.STATIC.isSet(writer.accessFlags))
        val code = writer.instructions()
        val calls = code.indices.filter { (code[it] as? ReferenceInstruction)?.reference?.toString() == SAVE_HOOK }
        assertEquals("$what: cache hook calls", 1, calls.size)
        val call = calls.single()
        val read = code[call - 1]
        assertEquals("$what: the read", Opcode.IGET_OBJECT, read.opcode)
        assertEquals("$what: the read's type", "Ljava/lang/String;", ((read as ReferenceInstruction).reference as FieldReference).type)
        val invoke = code[call] as FiveRegisterInstruction
        assertEquals("$what: the mode", (read as TwoRegisterInstruction).registerA, invoke.registerC)
        assertEquals("$what: the media", read.registerB, invoke.registerD)
        assertEquals("$what: the answer", Opcode.MOVE_RESULT_OBJECT, code[call + 1].opcode)
        assertEquals("$what: the answer's register", read.registerA, (code[call + 1] as OneRegisterInstruction).registerA)
        assertTrue("$what: the key is written after", code.drop(call).any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == VIEW_MODE })
    }

    private fun text(instruction: Instruction): String = when (val reference = (instruction as? ReferenceInstruction)?.reference) {
        null -> instruction.opcode.name
        is StringReference -> "\"${reference.string}\""
        else -> "${instruction.opcode.name} $reference"
    }

    private fun standIns(
        messages: List<ClassDef> = listOf(messageParser()),
        userId: Boolean = true,
        media: List<ClassDef> = listOf(media(MEDIA)),
        messageMethods: List<ImmutableMethod> = emptyList(),
    ): List<ClassDef> =
        listOf(parser(), messageClass("Lfixture/Message;", "Lfixture/MessageBase;", messageMethods), messageClass("Lfixture/MessageBase;", "Ljava/lang/Object;"),
            userSession(userId), ExtensionDex.classDef(KEEP_IN_CHAT)) + messages + media

    private fun messageClass(type: String, superclass: String, methods: List<ImmutableMethod> = emptyList()): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value, superclass, null, null, null, null, methods)

    /** The media the media parser builds, or a superclass of it, with the methods given. */
    private fun media(type: String, superclass: String = "Ljava/lang/Object;", methods: List<ImmutableMethod> = emptyList()): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value, superclass, null, null, null, null,
            methods.map { ImmutableMethod(type, it.name, it.parameters, it.returnType, it.accessFlags, null, null, null) })

    /** A public abstract method, its class filled in by [media]. */
    private fun method(name: String, parameters: List<String>, returns: String): ImmutableMethod = ImmutableMethod(
        "Lfixture/Unset;", name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns,
        AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, null, null, null,
    )

    /** Instagram's account class, with its userId or without. */
    private fun userSession(userId: Boolean): ClassDef = ImmutableClassDef(
        USER_SESSION, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null,
        if (userId) listOf(ImmutableField(USER_SESSION, "userId", "Ljava/lang/String;", AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null))
        else emptyList(),
        emptyList(),
    )

    /**
     * Shaped like 457's: a media parser storing the link's end after "url_expire_at_secs" and the
     * picture after "media" into the media it builds, whose class checks the link's end against the
     * clock, and a message parser reading a reply's quote with a static call between
     * "replied_to_message" and its store. The quote's reader branches onto its one return.
     */
    private fun quoteStandIns(
        pictureType: String = "Lcom/instagram/feed/media/Media;",
        expiryType: String = "Ljava/lang/Long;",
        clock: Boolean = true,
        checkPublic: Boolean = true,
        quoteMedia: Int = 2,
        quoteKey: Boolean = true,
        quoteRead: Boolean = true,
    ): List<ClassDef> {
        val expiry = ImmutableFieldReference(PICTURE_MEDIA, "expires", expiryType)
        val parse = listOf<Instruction>(
            ImmutableInstruction21c(Opcode.NEW_INSTANCE, 2, ImmutableTypeReference(PICTURE_MEDIA)),
            ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(EXPIRY_KEY)),
            ImmutableInstruction22c(Opcode.IPUT_OBJECT, 1, 2, expiry),
            ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(PICTURE_KEY)),
            ImmutableInstruction22c(Opcode.IPUT_OBJECT, 1, 2, ImmutableFieldReference(PICTURE_MEDIA, "picture", pictureType)),
            ImmutableInstruction11x(Opcode.RETURN_OBJECT, 2),
        )
        val check = mutableListOf<Instruction>(ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, 1, expiry))
        if (clock) check += ImmutableInstruction35c(Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0,
            ImmutableMethodReference("Ljava/lang/System;", "currentTimeMillis", emptyList(), "J"))
        check += ImmutableInstruction11n(Opcode.CONST_4, 0, 0)
        check += ImmutableInstruction11x(Opcode.RETURN, 0)
        val media = ImmutableClassDef(PICTURE_MEDIA, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, listOf(
            ImmutableMethod(PICTURE_MEDIA, "expired", emptyList(), "Z",
                if (checkPublic) AccessFlags.PUBLIC.value or AccessFlags.FINAL.value else AccessFlags.PRIVATE.value, null, null,
                ImmutableMethodImplementation(2, check, null, null)),
        ))
        val pictureParser = ImmutableClassDef(PICTURE_PARSER, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, listOf(
            ImmutableMethod(PICTURE_PARSER, "parse", listOf(ImmutableMethodParameter("Lfixture/Reader;", null, null)), "Ljava/lang/Object;",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, ImmutableMethodImplementation(4, parse, null, null)),
        ))
        val read = ImmutableMethodReference(QUOTE, "read", listOf("Lfixture/Reader;"), QUOTE)
        val message = mutableListOf<Instruction>(ImmutableInstruction21c(Opcode.NEW_INSTANCE, 2, ImmutableTypeReference(MESSAGE)))
        if (quoteKey) message += ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(QUOTE_KEY))
        if (quoteRead) {
            message += ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 3, 0, 0, 0, 0, read)
            message += ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1)
        }
        message += ImmutableInstruction22c(Opcode.IPUT_OBJECT, 1, 2, ImmutableFieldReference(MESSAGE, "quote", QUOTE))
        message += ImmutableInstruction11x(Opcode.RETURN_OBJECT, 2)
        val messageParser = ImmutableClassDef(QUOTE_PARSER, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, listOf(
            ImmutableMethod(QUOTE_PARSER, "parse", listOf(ImmutableMethodParameter("Lfixture/Reader;", null, null)), "Ljava/lang/Object;",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, ImmutableMethodImplementation(4, message, null, null)),
        ))
        // const/4 v0, 0; if-eqz v1 onto the return; new-instance v0; return-object v0 (v1 is the reader).
        val reader = listOf<Instruction>(
            ImmutableInstruction11n(Opcode.CONST_4, 0, 0),
            ImmutableInstruction21t(Opcode.IF_EQZ, 1, 4),
            ImmutableInstruction21c(Opcode.NEW_INSTANCE, 0, ImmutableTypeReference(QUOTE)),
            ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
        )
        val quote = ImmutableClassDef(QUOTE, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null,
            (0 until quoteMedia).map { ImmutableField(QUOTE, "media$it", PICTURE_MEDIA, AccessFlags.PUBLIC.value, null, null, null) } +
                ImmutableField(QUOTE, "text", "Ljava/lang/String;", AccessFlags.PUBLIC.value, null, null, null),
            listOf(ImmutableMethod(QUOTE, "read", listOf(ImmutableMethodParameter("Lfixture/Reader;", null, null)), QUOTE,
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, ImmutableMethodImplementation(2, reader, null, null))),
        )
        return listOf(media, pictureParser, messageParser, quote, ExtensionDex.classDef(KEEP_IN_CHAT))
    }

    private companion object {
        const val PICTURE_PARSER = "Lfixture/PictureParser;"
        const val PICTURE_MEDIA = "Lfixture/PictureMedia;"
        const val QUOTE_PARSER = "Lfixture/QuoteMessageParser;"
        const val QUOTE = "Lfixture/Quote;"
        const val MESSAGE_PARSER = "Lfixture/MessageParser;"
        const val MESSAGE = "Lfixture/Message;"
        const val READER = "Lfixture/SessionReader;"
        const val MAKER = "Lfixture/Maker;"
        const val OTHER_MAKER = "Lfixture/OtherMaker;"
        const val RAVEN = "Lfixture/Raven;"
        /** The trace the post-processing pass loads, which its contract rules pick it by (02Gy.A0Q on 460). */
        const val POSTPROCESS = "DirectMessage.postprocess.%s"

        /**
         * Shaped like Instagram's message parser: casts its reader (the last register, v3) in place,
         * builds the message into v2, reads the account from the reader, loads its keys and stores the
         * two media, the sent flag and the sender into it, and returns it. The flag and the sender sit
         * in the message's superclass, as 032z does.
         */
        fun messageParser(
            type: String = MESSAGE_PARSER,
            message: Int = 2,
            sentKeyTwice: Boolean = false,
            sentStore: Boolean = true,
            visualType: String = MEDIA,
            sameField: Boolean = false,
            sentType: String = "Z",
            sentInto: Int = message,
            sentOwner: String = "Lfixture/MessageBase;",
            writeAgain: Boolean = false,
            senderStore: Boolean = true,
            senderType: String = "Ljava/lang/String;",
            castReader: Boolean = true,
            writeReader: Boolean = false,
            sessions: Int = 1,
            sessionOwner: String = READER,
            throwsOverMissing: Boolean = false,
        ): ClassDef {
            val reader = 3
            val visual = ImmutableFieldReference(MESSAGE, "visual", visualType)
            val item = if (sameField) visual else ImmutableFieldReference(MESSAGE, "item", MEDIA)
            val sent = ImmutableFieldReference(sentOwner, "sent", sentType)
            val sender = ImmutableFieldReference("Lfixture/MessageBase;", "sender", senderType)
            val code = mutableListOf<Instruction>()
            if (castReader) code += ImmutableInstruction21c(Opcode.CHECK_CAST, reader, ImmutableTypeReference(READER))
            code += ImmutableInstruction21c(Opcode.NEW_INSTANCE, message, ImmutableTypeReference(MESSAGE))
            if (writeAgain) code += ImmutableInstruction21c(Opcode.NEW_INSTANCE, message, ImmutableTypeReference(MESSAGE))
            for (i in 0 until sessions) {
                code += ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, reader,
                    ImmutableFieldReference(sessionOwner, "session$i", USER_SESSION))
            }
            if (writeReader) code += ImmutableInstruction21c(Opcode.CONST_STRING, reader, ImmutableStringReference("not a reader"))
            code += ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("raven_media"))
            code += ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("visual_media"))
            code += ImmutableInstruction22c(Opcode.IPUT_OBJECT, 1, message, visual)
            code += ImmutableInstruction10t(Opcode.GOTO, 1)
            code += ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("message_item_dict"))
            code += ImmutableInstruction22c(Opcode.IPUT_OBJECT, 1, message, item)
            code += ImmutableInstruction10t(Opcode.GOTO, 1)
            code += ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("is_sent_by_viewer"))
            if (sentKeyTwice) code += ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("is_sent_by_viewer"))
            if (sentStore) code += ImmutableInstruction22c(Opcode.IPUT_BOOLEAN, 0, sentInto, sent)
            code += ImmutableInstruction10t(Opcode.GOTO, 1)
            code += ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("user_id"))
            if (senderStore) code += ImmutableInstruction22c(Opcode.IPUT_OBJECT, 1, message, sender)
            code += ImmutableInstruction10t(Opcode.GOTO, 1)
            code += ImmutableInstruction11x(Opcode.RETURN_OBJECT, message)
            // 459 throws over a missing field with the exception's text in the message's register.
            if (throwsOverMissing) {
                code += ImmutableInstruction21c(Opcode.CONST_STRING, message, ImmutableStringReference("JSON field value was null for non-nullable type"))
                code += ImmutableInstruction11x(Opcode.THROW, 0)
            }
            val parse = ImmutableMethod(
                type, "parseMessage", listOf(ImmutableMethodParameter("Lfixture/Reader;", null, null)), "Ljava/lang/Object;",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, ImmutableMethodImplementation(reader + 1, code, null, null),
            )
            return ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, listOf(parse))
        }

        const val PARSER = "Lfixture/MediaParser;"
        const val MEDIA = "Lfixture/Media;"

        /**
         * Shaped like Instagram's parser: builds the media, loads its keys, then reads the view mode into v0 and stores it.
         * Its class also holds the static writer, which reads the view mode into v0 and then writes the key.
         */
        fun parser(
            type: String = PARSER,
            keys: List<String> = VISUAL_MEDIA_KEYS,
            twice: Boolean = false,
            store: Boolean = true,
            fieldType: String = "Ljava/lang/String;",
            fieldClass: String = MEDIA,
            storeAgain: Boolean = false,
            jump: Boolean = false,
            writers: Int = 1,
            writerReadsTwice: Boolean = false,
            writerKey: Boolean = true,
        ): ClassDef {
            val field = ImmutableFieldReference(fieldClass, "mode", fieldType)
            val code = mutableListOf<Instruction>(ImmutableInstruction21c(Opcode.NEW_INSTANCE, 2, ImmutableTypeReference(MEDIA)))
            for (key in keys.reversed() + (if (twice) listOf(VIEW_MODE) else emptyList())) {
                code += ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(key))
            }
            // A jump back to the store, from past the return, to show the patch won't put the hook where a jump skips it.
            code += ImmutableInstruction10x(Opcode.NOP)
            if (store) code += ImmutableInstruction22c(Opcode.IPUT_OBJECT, 0, 2, field)
            if (storeAgain) code += ImmutableInstruction22c(Opcode.IPUT_OBJECT, 0, 2, field)
            code += ImmutableInstruction11x(Opcode.RETURN_OBJECT, 2)
            if (jump) code += ImmutableInstruction10t(Opcode.GOTO, -3)
            val parse = ImmutableMethod(
                type, "parse", listOf(ImmutableMethodParameter("Lfixture/Reader;", null, null)), "Ljava/lang/Object;",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, ImmutableMethodImplementation(5, code, null, null),
            )
            // The writer: v1 is the JSON writer, v2 the media.
            val written = ImmutableFieldReference(MEDIA, "mode", "Ljava/lang/String;")
            val writerMethods = (0 until writers).map { n ->
                val write = mutableListOf<Instruction>(ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, 2, written))
                if (writerReadsTwice) write += ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, 2, written)
                if (writerKey) write += ImmutableInstruction21c(Opcode.CONST_STRING, 1, ImmutableStringReference(VIEW_MODE))
                write += ImmutableInstruction10x(Opcode.RETURN_VOID)
                ImmutableMethod(
                    type, if (n == 0) "write" else "write$n",
                    listOf(ImmutableMethodParameter("Lfixture/Writer$n;", null, null), ImmutableMethodParameter(MEDIA, null, null)), "V",
                    AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, ImmutableMethodImplementation(3, write, null, null),
                )
            }
            return ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, listOf(parse) + writerMethods)
        }
    }
}
