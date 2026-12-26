/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download.voice

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.download.direct.DIRECT_SAVE_MENU
import app.morphe.patches.instagram.download.direct.MESSAGE_MENU
import app.morphe.patches.instagram.download.direct.OFFER_DIRECT_SAVE
import app.morphe.patches.instagram.download.direct.SAVE_ACTION
import app.morphe.patches.instagram.download.direct.SAVE_DIRECT
import app.morphe.patches.instagram.download.direct.SaveOffer
import app.morphe.patches.instagram.download.direct.applyDirectSaveOffer
import app.morphe.patches.instagram.download.direct.applyDirectSaver
import app.morphe.patches.instagram.download.direct.findDirectSaveOffer
import app.morphe.patches.instagram.download.direct.findDirectSaver
import app.morphe.patches.instagram.download.direct.findSaveFlag
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Download voice messages: the menu builder hands the answer to whether a message can be saved to
 * the extension, the saver's entry asks the extension first, both bridges read what Instagram's
 * own player and parser read, and anything the patch can't pick out fails it before a change.
 */
class DownloadVoiceMessagesHookTest {
    @Test
    fun theHooksAndBridgesAreInTheExtension() {
        val declared = ExtensionDex.classDef(VOICE_MESSAGE).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (method in listOf(OFFER_VOICE, SAVE_VOICE, "$VOICE_MESSAGE->$AUDIO_BRIDGE(Ljava/lang/Object;)Ljava/lang/String;",
            "$VOICE_MESSAGE->$VIEW_MODE_BRIDGE(Ljava/lang/Object;)Ljava/lang/String;")) {
            assertTrue("$method is not in the extension: $declared", method in declared)
        }
        val menuDeclared = ExtensionDex.classDef(DIRECT_SAVE_MENU).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$OFFER_DIRECT_SAVE is not in the extension: $menuDeclared", OFFER_DIRECT_SAVE in menuDeclared)
    }

    @Test
    fun theBuilderAsksTheExtensionWithTheAnswerAndTheMessage() {
        val context = context()
        applyDirectSaveOffer(findDirectSaveOffer())
        applyVoiceMessages(findVoiceMessages())

        val code = context.method(BUILDER, "build").instructions()
        val at = code.indexOfFirst { it.referenceText() == OFFER_DIRECT_SAVE }
        val ask = code[at - 2] as FiveRegisterInstruction
        val answer = (code[at - 1] as OneRegisterInstruction).registerA
        val offer = code[at] as FiveRegisterInstruction
        assertEquals("$KIND->canSave(Lcom/instagram/common/session/UserSession;$MESSAGE)Z", code[at - 2].referenceText())
        assertEquals("the answer, then the message asked about", listOf(answer, ask.registerE), listOf(offer.registerC, offer.registerD))
        assertEquals("the extension's answer replaces Instagram's", answer, (code[at + 1] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.MOVE_RESULT, code[at + 1].opcode)
        assertEquals("then Instagram's own check", Opcode.IF_EQZ, code[at + 2].opcode)
        assertEquals(answer, (code[at + 2] as OneRegisterInstruction).registerA)
        assertEquals("once", 1, code.count { it.referenceText() == OFFER_DIRECT_SAVE })
    }

    @Test
    fun theSaverAsksTheExtensionFirst() {
        val context = context()
        applyVoiceMessages(findVoiceMessages())

        val code = context.method(SAVER, "save").instructions()
        val message = code[0] as TwoRegisterInstruction
        val activity = code[1] as TwoRegisterInstruction
        assertEquals("$REQUEST->message:$MESSAGE", code[0].referenceText())
        assertEquals("off the request", 2, message.registerB - context.method(SAVER, "save").locals())
        assertEquals("$SAVER->activity:Landroid/app/Activity;", code[1].referenceText())
        assertEquals("off the saver", 0, activity.registerB - context.method(SAVER, "save").locals())
        val save = code[2] as FiveRegisterInstruction
        assertEquals(SAVE_DIRECT, code[2].referenceText())
        assertEquals(listOf(activity.registerA, message.registerA), listOf(save.registerC, save.registerD))
        assertEquals(listOf(Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.RETURN_VOID), code.subList(3, 6).map { it.opcode })
        assertEquals("a no goes on to Instagram's own save", "$SAVER->check(${SAVER_PARAMETERS.joinToString("")})V", code[6].referenceText())
    }

    @Test
    fun theBridgesReadWhatInstagramReads() {
        val context = context()
        applyVoiceMessages(findVoiceMessages())

        val audio = context.method(VOICE_MESSAGE, AUDIO_BRIDGE).instructions()
        assertEquals(
            listOf(
                "$MESSAGE->voice:$VOICE", "$VOICE->media:$FEED_MEDIA", "$TREE->of($FEED_MEDIA)$TREE", "$VOICE_MEDIA->of($TREE)$VOICE_MEDIA",
                "$VOICE_MEDIA->source:$SOURCE", "$SOURCE->url()Ljava/lang/String;",
            ),
            audio.filter { it.opcode in READS }.map { it.referenceText() },
        )
        assertTrue("a pending clip's path isn't read", audio.none { it.referenceText()?.contains("pendingPath") == true })
        assertEquals("the source is an interface", Opcode.INVOKE_INTERFACE, audio.single { it.referenceText()?.endsWith("url()Ljava/lang/String;") == true }.opcode)
        assertEquals(Opcode.INSTANCE_OF, audio.first { it.opcode == Opcode.INSTANCE_OF }.opcode)
        val mode = context.method(VOICE_MESSAGE, VIEW_MODE_BRIDGE).instructions()
        assertEquals(listOf("$MESSAGE->voice:$VOICE", "$VOICE->viewMode:Ljava/lang/String;"), mode.filter { it.opcode in READS }.map { it.referenceText() })
    }

    /**
     * 456's player has the media read itself as the audio model, handed a schema name and a type
     * id, then checks the answer before the second step. The bridge loads the same two constants.
     */
    @Test
    fun aMediaReadingItselfAsTheModelIsReadTheSameWay() {
        val context = context(player = player(tree = true))
        val found = findVoiceMessages()
        assertEquals("the schema", "itas-android", found.reads.tree!!.schema)
        assertEquals("the type id", 0x1ce524e1, found.reads.tree!!.type)
        applyVoiceMessages(found)

        val audio = context.method(VOICE_MESSAGE, AUDIO_BRIDGE).instructions()
        assertEquals(
            listOf(
                "$MESSAGE->voice:$VOICE", "$VOICE->media:$FEED_MEDIA", "$FEED_MEDIA->tree(Ljava/lang/String;I)$TREE",
                "$VOICE_MEDIA->of($TREE)$VOICE_MEDIA", "$VOICE_MEDIA->source:$SOURCE", "$SOURCE->url()Ljava/lang/String;",
            ),
            audio.filter { it.opcode in READS }.map { it.referenceText() },
        )
        val read = audio.indexOfFirst { it.referenceText() == "$FEED_MEDIA->tree(Ljava/lang/String;I)$TREE" }
        val (media, schema, type) = (audio[read] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD, it.registerE) }
        assertEquals("the schema's load", "itas-android", (audio.last { audio.indexOf(it) < read && (it as? OneRegisterInstruction)?.registerA == schema }.reference() as StringReference).string)
        assertEquals("the type's load", 0x1ce524e1, (audio.last { audio.indexOf(it) < read && (it as? OneRegisterInstruction)?.registerA == type } as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("the media's register", (audio[read - 3] as OneRegisterInstruction).registerA, media)
    }

    @Test
    fun aModelReadWithoutItsSchemaFailsThePatch() = refuses("doesn't load the schema") {
        context(player = player(tree = true, schema = false)).let { _ -> findVoiceMessages() }
    }

    /**
     * 458's player hands the media's read the type id first, and hands the second step the answer
     * inside a new object. The bridge makes the same read and the same object.
     */
    @Test
    fun aModelHandedOnInsideANewObjectIsReadTheSameWay() {
        val context = context(player = player(tree = true, wrapped = true))
        val found = findVoiceMessages()
        assertEquals("the schema", "itas-android", found.reads.tree!!.schema)
        assertEquals("the type id", 0x1ce524e1, found.reads.tree!!.type)
        applyVoiceMessages(found)

        val audio = context.method(VOICE_MESSAGE, AUDIO_BRIDGE).instructions()
        assertEquals(
            listOf(
                "$MESSAGE->voice:$VOICE", "$VOICE->media:$FEED_MEDIA", "$FEED_MEDIA->tree(ILjava/lang/String;)$TREE",
                "$VOICE_MEDIA->of($WRAP)$VOICE_MEDIA", "$VOICE_MEDIA->source:$SOURCE", "$SOURCE->url()Ljava/lang/String;",
            ),
            audio.filter { it.opcode in READS }.map { it.referenceText() },
        )
        val read = audio.indexOfFirst { it.referenceText() == "$FEED_MEDIA->tree(ILjava/lang/String;)$TREE" }
        val (type, schema) = (audio[read] as FiveRegisterInstruction).let { listOf(it.registerD, it.registerE) }
        assertEquals("the schema's load", "itas-android", (audio.last { audio.indexOf(it) < read && (it as? OneRegisterInstruction)?.registerA == schema }.reference() as StringReference).string)
        assertEquals("the type's load", 0x1ce524e1, (audio.last { audio.indexOf(it) < read && (it as? OneRegisterInstruction)?.registerA == type } as NarrowLiteralInstruction).narrowLiteral)
        val made = audio.indexOfFirst { it.opcode == Opcode.NEW_INSTANCE }
        assertEquals("the object made", WRAP, (audio[made].reference() as TypeReference).type)
        assertEquals("$WRAP-><init>($TREE)V", audio[made + 1].referenceText())
        val init = audio[made + 1] as FiveRegisterInstruction
        assertEquals("the object it fills", (audio[made] as OneRegisterInstruction).registerA, init.registerC)
        assertEquals("the object is handed the model", (audio[read + 1] as OneRegisterInstruction).registerA, init.registerD)
        assertEquals("$VOICE_MEDIA->of($WRAP)$VOICE_MEDIA", audio[made + 2].referenceText())
        assertEquals("the second step is handed the object", init.registerC, (audio[made + 2] as FiveRegisterInstruction).registerC)
    }

    @Test
    fun anObjectMadeSomewhereElseFailsThePatch() = refuses("without making that object right before") {
        context(player = player(tree = true, wrapped = true, madeBefore = false)).let { _ -> findVoiceMessages() }
    }

    /**
     * x86_64's 386214575 hands the media and the type id to a static helper, which loads the schema,
     * makes the same read and throws on a null answer. The bridge makes the media's read itself, with
     * the helper's schema and the player's type id, so a null answer reads as no address.
     */
    @Test
    fun aModelReadThroughAHelperIsReadTheSameWay() {
        val context = context(player = player(helper = true), extra = listOf(modelHelper()))
        val found = findVoiceMessages()
        assertEquals("the schema", "itas-android", found.reads.tree!!.schema)
        assertEquals("the type id", 0x1ce524e1, found.reads.tree!!.type)
        applyVoiceMessages(found)

        val audio = context.method(VOICE_MESSAGE, AUDIO_BRIDGE).instructions()
        assertEquals(
            listOf(
                "$MESSAGE->voice:$VOICE", "$VOICE->media:$FEED_MEDIA", "$FEED_MEDIA->tree(Ljava/lang/String;I)$TREE",
                "$VOICE_MEDIA->of($TREE)$VOICE_MEDIA", "$VOICE_MEDIA->source:$SOURCE", "$SOURCE->url()Ljava/lang/String;",
            ),
            audio.filter { it.opcode in READS }.map { it.referenceText() },
        )
        val read = audio.indexOfFirst { it.referenceText() == "$FEED_MEDIA->tree(Ljava/lang/String;I)$TREE" }
        val (schema, type) = (audio[read] as FiveRegisterInstruction).let { listOf(it.registerD, it.registerE) }
        assertEquals("the schema's load", "itas-android", (audio.last { audio.indexOf(it) < read && (it as? OneRegisterInstruction)?.registerA == schema }.reference() as StringReference).string)
        assertEquals("the type's load", 0x1ce524e1, (audio.last { audio.indexOf(it) < read && (it as? OneRegisterInstruction)?.registerA == type } as NarrowLiteralInstruction).narrowLiteral)
    }

    @Test
    fun aHelperWithoutTheSchemaFailsThePatch() = refuses("doesn't load the schema") {
        context(player = player(helper = true), extra = listOf(modelHelper(schema = false))).let { _ -> findVoiceMessages() }
    }

    @Test
    fun aHelperReadingTheModelTwiceFailsThePatch() = refuses("reads the media's audio model 2 times") {
        context(player = player(helper = true), extra = listOf(modelHelper(twice = true))).let { _ -> findVoiceMessages() }
    }

    /**
     * The x86_64 build 385611440 looks the message up through a static copy of the lookup taking
     * one more argument, copied into place between loading the name and the call.
     */
    @Test
    fun aLookupWithACopyBeforeItIsFound() {
        val context = context(menu = menu(lookup = OUTLINED_LOOKUP))
        val (message, flag) = findSaveFlag()
        assertEquals(MESSAGE, message)
        assertEquals("$MODEL->canSave:Z", flag.toString())
    }

    /** A copy over the name's register means the call isn't handed the name. */
    @Test
    fun aNameCopiedOverBeforeTheLookupFailsThePatch() = refuses("isn't handed to the call that looks the message up") {
        context(menu = menu(lookup = "move-object v1, v2\n$OUTLINED_CALL")).let { _ -> findVoiceMessages() }
    }

    @Test
    fun twoFlagsGuardingSaveFailThePatch() = refuses("expected one boolean of the menu's model guarding Save, found 2") {
        context(menu = menu(secondFlag = "other")).let { _ -> findVoiceMessages() }
    }

    @Test
    fun aSaveWithoutTheFlagFailsThePatch() = refuses("isn't added only when") {
        context(menu = menu(secondGuard = false)).let { _ -> findVoiceMessages() }
    }

    @Test
    fun aFlagStoredFromSomethingElseFailsThePatch() = refuses("doesn't store the flag straight from a parameter") {
        context(model = model(computed = true)).let { _ -> findDirectSaveOffer() }
    }

    @Test
    fun aBuilderWhoseNoGoesElsewhereFailsThePatch() = refuses("expected one place the model's builder asks") {
        context(builder = builder(noSetsZero = false)).let { _ -> findDirectSaveOffer() }
    }

    @Test
    fun aJumpToTheBuildersCheckFailsThePatch() = refuses("something jumps to the builder's check") {
        context(builder = builder(jumpToCheck = true)).let { _ -> findDirectSaveOffer() }
    }

    @Test
    fun aViewModeKeptTwiceFailsThePatch() = refuses("expected the view mode kept in one field") {
        context(parser = parser(keptTwice = true)).let { _ -> findVoiceMessages() }
    }

    @Test
    fun aPlayerReadingSomethingElseFailsThePatch() = refuses("the player doesn't read the recording's address") {
        context(player = player(address = "I")).let { _ -> findVoiceMessages() }
    }

    @Test
    fun aSaverWithoutAnEntryFailsThePatch() = refuses("expected one entry calling") {
        context(saver = saver(entry = false)).let { _ -> findVoiceMessages() }
    }

    @Test
    fun aSaverWithTwoActivitiesFailsThePatch() = refuses("expected one activity") {
        context(saver = saver(activities = 2)).let { _ -> findVoiceMessages() }
    }

    /**
     * In each declared build, and in each other build of a declared version: the builder's one check
     * of a message's kind gets the hook, the saver's entry asks first, and both bridges are written
     * from Instagram's own reads. 385611440 calls a static copy of the lookup (#95).
     */
    @Test
    fun eachDeclaredBuildOffersSaveOnVoiceMessages() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                val (context, offer, found) = offersSaveIn(bundle, bundle.name)
                val builder = context.mutableClassDefBy(offer.method.definingClass).methods.single {
                    it.name == offer.method.name && it.parameterTypes == offer.method.parameterTypes
                }
                val saver = context.mutableClassDefBy(found.saver.method.definingClass).methods.single {
                    it.name == found.saver.method.name && it.parameterTypes == found.saver.method.parameterTypes
                }
                if (bundle.name == "instagram-460.0.0.45.74-386614099.apks") {
                    // Where it lands on 460's declared build, read off the dex by hand.
                    val at = builder.instructions().indexOfFirst { it.referenceText() == OFFER_DIRECT_SAVE }
                    assertEquals(
                        DECLARED_SITES,
                        listOf(
                            "${builder.definingClass}->${builder.name}", builder.instructions()[at - 2].referenceText(),
                            "${saver.definingClass}->${saver.name}", saver.instructions()[0].referenceText(), saver.instructions()[1].referenceText(),
                        ) + context.method(VOICE_MESSAGE, AUDIO_BRIDGE).instructions().filter { it.opcode in READS }.map { it.referenceText() } +
                            context.method(VOICE_MESSAGE, VIEW_MODE_BRIDGE).instructions().filter { it.opcode in READS }.map { it.referenceText() },
                    )
                }
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
        for (base in Fixtures.otherBuilds()) offersSaveIn(base, base.parentFile.name)
    }

    /** Finds and applies everything in [bundle], checks the hooks went in, and hands back the context and what it found. */
    private fun offersSaveIn(bundle: java.io.File, label: String): Triple<BytecodePatchContext, SaveOffer, VoiceMessages> {
        val FEED_MEDIA = FixtureDex.models(bundle).media
        val holding = listOf(MESSAGE_MENU, SAVE_ACTION, AUDIO_SOURCE, VIEW_MODE_KEY, SAVER_CHECK)
            .flatMap { FixtureDex.classesHolding(bundle, it) }.distinctBy { it.type }
        // The menu's action singletons too: on 451's 385713073 its Save action asks a string pool
        // for its name, so it holds no SaveMedia of its own.
        val actions = holding.flatMap { it.methods }.filter { it.loads(MESSAGE_MENU) }.flatMap { it.instructions() }
            .filter { it.opcode == Opcode.SGET_OBJECT }.mapNotNull { (it.reference() as? FieldReference)?.takeIf { f -> f.definingClass == f.type }?.type }
            .filter { type -> holding.none { it.type == type } }.toSet()
        val held = FixtureDex.withStringPools(bundle, holding + FixtureDex.classes(bundle, actions).values).distinctBy { it.type }
        val extension = ExtensionDex.classDef(VOICE_MESSAGE)
        val menuExtension = ExtensionDex.classDef(DIRECT_SAVE_MENU)
        val (_, flag) = PatchContexts.of(held + extension + menuExtension).let { _ -> findSaveFlag() }
        val model = flag.definingClass
        val builders = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it == model } }) { method ->
            method.instructions().any { it.opcode == Opcode.NEW_INSTANCE && (it.reference() as TypeReference).type == model }
        }.map { it.definingClass }
        val entryTypes = held.filter { it.methods.any { method -> method.loads(SAVER_CHECK) } }
            .flatMap { it.methods }.flatMap { it.parameterTypes.map(Any::toString) }.filter { it.startsWith("L") }
        // x86_64's 386214575 reads the media's audio model in a static helper the player hands the media.
        val helpers = held.flatMap { it.methods }.filter { it.loads(AUDIO_SOURCE) }.flatMap { it.instructions() }
            .filter { it.opcode == Opcode.INVOKE_STATIC }.mapNotNull { it.reference() as? MethodReference }
            .filter { it.parameterTypes.firstOrNull()?.toString() == FEED_MEDIA }.map { it.definingClass }
        val extra = FixtureDex.classes(bundle, (builders + entryTypes + model + helpers).toSet()).values
        val context = PatchContexts.of((held + extra).distinctBy { it.type } + extension + menuExtension)

        val offer = findDirectSaveOffer()
        applyDirectSaveOffer(offer)
        val found = findVoiceMessages()
        applyVoiceMessages(found)

        val builder = context.mutableClassDefBy(offer.method.definingClass).methods.single {
            it.name == offer.method.name && it.parameterTypes == offer.method.parameterTypes
        }
        assertEquals("$label: one offer", 1, builder.instructions().count { it.referenceText() == OFFER_DIRECT_SAVE })
        val saver = context.mutableClassDefBy(found.saver.method.definingClass).methods.single {
            it.name == found.saver.method.name && it.parameterTypes == found.saver.method.parameterTypes
        }
        assertEquals("$label: the saver asks first", SAVE_DIRECT, saver.instructions()[2].referenceText())
        // Save chat photos and videos asks for the same hook, which goes in once (#1264).
        applyDirectSaver(findDirectSaver(found.reads.message))
        assertEquals("$label: one saver hook", 1, saver.instructions().count { it.referenceText() == SAVE_DIRECT })
        for (bridge in listOf(AUDIO_BRIDGE, VIEW_MODE_BRIDGE)) {
            assertTrue("$label: $bridge reads the message",
                context.method(VOICE_MESSAGE, bridge).instructions().any { it.opcode == Opcode.CHECK_CAST })
        }
        return Triple(context, offer, found)
    }

    private fun refuses(reason: String, patch: () -> Unit) {
        val refusal = assertThrows(PatchException::class.java) { patch() }
        assertTrue("refused for another reason: ${refusal.message}", refusal.message.orEmpty().contains(reason))
    }

    private fun BytecodePatchContext.method(type: String, name: String): Method = mutableClassDefBy(type).methods.single { it.name == name }

    private fun Method.instructions(): List<Instruction> = implementation?.instructions?.toList().orEmpty()
    private fun Method.locals(): Int = implementation!!.registerCount - (if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1) - parameterTypes.size
    private fun Method.loads(string: String) = instructions().any {
        ((it.reference()) as? com.android.tools.smali.dexlib2.iface.reference.StringReference)?.string == string
    }
    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference
    private fun Instruction.referenceText(): String? = reference()?.toString()

    private companion object {
        /**
         * On 460.0.0.45.74's 386614099: the builder and the ask before the offer, the saver's entry and its
         * first two reads, then the audio bridge's reads and the view mode bridge's. The builder is the
         * merged lambda 08CY's invoke, asking 0Jgw.AS0 about the message 02Gy. The saver's entry
         * is 0Drk.A03, whose request 0AEU holds the message. The audio reads are 03Li's media 06xt,
         * the media's own AK0 tree read with the type id and "itas-android" as Stella's player
         * (StellaDirectMessagingService$binder$1.A00) makes it, 06xH.A02 to its audio 06yV, handed the
         * tree itself, then 06yV.A09 and its B9s. The view mode stays in 03Li.A0D. (459's 386513489
         * had 08Sy, 0KyF.AOz, 02Pk, 0HFm.A03, 0Bzq, 03Uc, 06ym.AH5, 07TA.A01 through a new 0Z8U, 07bW
         * and 01oJ.B67.)
         */
        val DECLARED_SITES = listOf(
            "LX/08CY;->invoke", "LX/0Jgw;->AS0(Lcom/instagram/common/session/UserSession;LX/02Gy;)Z",
            "LX/0Drk;->A03", "LX/0AEU;->A00:LX/02Gy;", "LX/0Drk;->A00:Landroid/app/Activity;",
            "LX/02Gy;->A0L:LX/03Li;", "LX/03Li;->A02:LX/06xt;",
            "LX/06xt;->AK0(ILjava/lang/String;)Lcom/facebook/graphql/modelutil/GraphQLData;", "LX/06xH;->A02(LX/08mW;)LX/06yV;",
            "LX/06yV;->A09:LX/02OD;", "LX/02OD;->B9s()Ljava/lang/String;",
            "LX/02Gy;->A0L:LX/03Li;", "LX/03Li;->A0D:Ljava/lang/String;",
        )

        const val MENU = "Lfixture/ThreadFragment;"
        const val ACTION = "Lfixture/SaveMediaAction;"
        const val OTHER_ACTION = "Lfixture/OtherSaveMediaAction;"
        const val MODEL = "Lfixture/MenuModel;"
        const val BUILDER = "Lfixture/MenuModelBuilder;"
        const val KIND = "Lfixture/MessageKind;"
        const val MESSAGE = "Lfixture/Message;"
        const val PLAYER = "Lfixture/VoicePlayer;"
        const val VOICE = "Lfixture/Voice;"
        const val VOICE_MEDIA = "Lfixture/VoiceMedia;"
        const val SOURCE = "Lfixture/AudioSource;"
        const val TREE = "Lfixture/AudioTree;"
        const val WRAP = "Lfixture/AudioTreeHolder;"
        const val MODEL_HELPER = "Lfixture/ModelHelper;"
        const val FEED_MEDIA = "Lcom/instagram/feed/media/Media;"
        const val PARSER = "Lfixture/VoiceParser;"
        const val JSON = "Lfixture/Json;"
        const val SAVER = "Lfixture/MediaSaver;"
        const val REQUEST = "Lfixture/SaveRequest;"
        const val SESSION = "Lcom/instagram/common/session/UserSession;"
        val SAVER_PARAMETERS = listOf(SAVER, "Lfixture/Media;", REQUEST, KIND)
        val READS = setOf(Opcode.IGET_OBJECT, Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_INTERFACE, Opcode.INVOKE_STATIC)
        const val PUBLIC_FINAL = 0x0011
        const val PUBLIC_STATIC = 0x0009

        fun context(
            menu: ClassDef = menu(),
            model: ClassDef = model(),
            builder: ClassDef = builder(),
            player: ClassDef = player(),
            parser: ClassDef = parser(),
            saver: ClassDef = saver(),
            extra: List<ClassDef> = emptyList(),
        ) = PatchContexts.of(listOf(menu, action(ACTION), action(OTHER_ACTION), model, builder, player, parser, saver, request(), ExtensionDex.classDef(VOICE_MESSAGE), ExtensionDex.classDef(DIRECT_SAVE_MENU)) + extra)

        /** 438's lookup, called right after the name is loaded into v1. */
        const val DIRECT_LOOKUP = "invoke-virtual { v2, v1 }, Lfixture/Cache;->find(Ljava/lang/String;)$MESSAGE"

        /** 385611440's static copy of the lookup, with one more argument. */
        const val OUTLINED_CALL = "invoke-static { v2, v1, v4 }, Lfixture/Cache;->find(Lfixture/Cache;Ljava/lang/String;Z)$MESSAGE"

        /** 385611440's lookup: its extra argument copied into place, then the static copy. */
        const val OUTLINED_LOOKUP = "move v4, v2\n$OUTLINED_CALL"

        /** Shaped like 450's X.0GiO.HWZ: looks the message up, then adds Save twice behind the model's boolean. */
        fun menu(secondFlag: String = "canSave", secondGuard: Boolean = true, lookup: String = DIRECT_LOOKUP): ClassDef {
            val second = if (secondFlag == "canSave") "" else "iget-boolean v0, p2, $MODEL->$secondFlag:Z"
            val body = """
                const/4 v2, 0x0
                const-string v1, "$MESSAGE_MENU"
                $lookup
                move-result-object v3
                iget-boolean v0, p2, $MODEL->canSave:Z
                if-eqz v0, :second
                if-nez v3, :second
                sget-object v1, $ACTION->INSTANCE:$ACTION
                invoke-static { v1 }, Lfixture/Rows;->add(Ljava/lang/Object;)V
                :second
                $second
                ${if (secondGuard) "if-eqz v0, :end" else "if-eqz v3, :end"}
                sget-object v1, $ACTION->INSTANCE:$ACTION
                invoke-static { v1 }, Lfixture/Rows;->add(Ljava/lang/Object;)V
                :end
                return-void
            """
            return ImmutableClassDef(
                MENU, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null,
                listOf(method(MENU, "show", listOf("Landroid/graphics/PointF;", MODEL), 8, body, PUBLIC_FINAL)),
            )
        }

        /**
         * Shaped like 450's X.0eDg: a Save action, named in its toString. 450 has two more of these
         * (X.0HsW and X.0HuY) for other menus, and the chat's menu reads only its own.
         */
        fun action(type: String): ClassDef = ImmutableClassDef(
            type, PUBLIC_FINAL, "Ljava/lang/Object;", null, null, null,
            listOf(ImmutableField(type, "INSTANCE", type, PUBLIC_STATIC or AccessFlags.FINAL.value, null, null, null)),
            listOf(method(type, "toString", emptyList(), 2, "const-string v0, \"$SAVE_ACTION\"\nreturn-object v0", PUBLIC_FINAL, "Ljava/lang/String;")),
        )

        /** Shaped like 450's X.05Xs: a boolean per action, each from its own constructor parameter. */
        fun model(computed: Boolean = false): ClassDef {
            val canSave = if (computed) "xor-int/lit8 v0, p2, 0x1" else "move v0, p2"
            return ImmutableClassDef(
                MODEL, PUBLIC_FINAL, "Ljava/lang/Object;", null, null, null,
                listOf("canSave", "other").map { ImmutableField(MODEL, it, "Z", PUBLIC_FINAL, null, null, null) },
                listOf(
                    method(MODEL, "<init>", listOf("Z", "Z"), 4, """
                        $canSave
                        iput-boolean v0, p0, $MODEL->canSave:Z
                        iput-boolean p1, p0, $MODEL->other:Z
                        return-void
                    """, AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value),
                ),
            )
        }

        /** Shaped like 450's X.09xN.invoke: asks the message's kind, and sets the model's Save boolean from the answer. */
        fun builder(noSetsZero: Boolean = true, jumpToCheck: Boolean = false): ClassDef {
            val body = """
                ${if (jumpToCheck) "if-eqz p1, :check" else "nop"}
                invoke-interface { p3, p1, p2 }, $KIND->canSave($SESSION$MESSAGE)Z
                move-result v0
                :check
                if-eqz v0, :no
                const/16 v5, 0x1
                goto :made
                :no
                ${if (noSetsZero) "const/16 v5, 0x0" else "const/16 v4, 0x0"}
                :made
                const/4 v4, 0x0
                new-instance v6, $MODEL
                invoke-direct { v6, v4, v5 }, $MODEL-><init>(ZZ)V
                return-void
            """
            return ImmutableClassDef(
                BUILDER, PUBLIC_FINAL, "Ljava/lang/Object;", null, null, null, null,
                listOf(method(BUILDER, "build", listOf(SESSION, MESSAGE, KIND), 12, body, PUBLIC_FINAL)),
            )
        }

        /**
         * Shaped like the player's read in 454's StellaDirectMessagingService binder (GxB on 386014758):
         * a pending clip's path first, otherwise the voice media's media turned into its audio, both
         * paths meeting at the read of the audio's source.
         */
        fun player(
            address: String = "Ljava/lang/String;",
            tree: Boolean = false,
            schema: Boolean = true,
            helper: Boolean = false,
            wrapped: Boolean = false,
            madeBefore: Boolean = true,
        ): ClassDef {
            val make = "new-instance v1, $WRAP"
            val toTree = when {
                helper -> listOf(
                    "const v2, 0x1ce524e1",
                    "const/4 v3, 0x0",
                    "invoke-static { v0, v2, v3 }, $MODEL_HELPER->read(${FEED_MEDIA}II)$TREE",
                ).joinToString("\n")
                !tree -> "invoke-static { v0 }, $TREE->of($FEED_MEDIA)$TREE"
                // 458's A00 on 386421780: the schema, the type id, then the read taking the type id first.
                wrapped -> listOfNotNull(
                    make.takeIf { !madeBefore },
                    "const-string v3, \"itas-android\"",
                    "const v2, 0x1ce524e1",
                    "invoke-virtual { v0, v2, v3 }, $FEED_MEDIA->tree(ILjava/lang/String;)$TREE",
                ).joinToString("\n")
                else -> listOfNotNull(
                    "const v2, 0x1ce524e1",
                    "const-string v3, \"itas-android\"".takeIf { schema },
                    "invoke-virtual { v0, v3, v2 }, $FEED_MEDIA->tree(Ljava/lang/String;I)$TREE",
                ).joinToString("\n")
            }
            val check = if (tree && !wrapped) "invoke-static { v0, v2 }, Lfixture/Checks;->notNull(Ljava/lang/Object;I)V" else ""
            val toAudio = if (!wrapped) "invoke-static { v0 }, $VOICE_MEDIA->of($TREE)$VOICE_MEDIA" else listOfNotNull(
                make.takeIf { madeBefore },
                "invoke-direct { v1, v0 }, $WRAP-><init>($TREE)V",
                "invoke-static { v1 }, $VOICE_MEDIA->of($WRAP)$VOICE_MEDIA",
            ).joinToString("\n")
            val body = """
                const-string v0, "$AUDIO_SOURCE"
                invoke-static { v0 }, Lfixture/Trace;->step(Ljava/lang/String;)V
                if-eqz p1, :none
                iget-object v1, p1, $MESSAGE->voice:$VOICE
                if-eqz v1, :none
                invoke-virtual { v1 }, $VOICE->pendingPath()Ljava/lang/String;
                move-result-object v0
                if-eqz v0, :media
                invoke-static { v0 }, Lfixture/Clip;->audio(Ljava/lang/String;)$VOICE_MEDIA
                move-result-object v0
                :read
                iget-object v0, v0, $VOICE_MEDIA->source:$SOURCE
                if-eqz v0, :none
                invoke-interface { v0 }, $SOURCE->url()$address
                :none
                const/4 v0, 0x0
                return-object v0
                :media
                iget-object v0, v1, $VOICE->media:$FEED_MEDIA
                if-eqz v0, :none
                $toTree
                move-result-object v0
                $check
                $toAudio
                move-result-object v0
                goto :read
            """
            return ImmutableClassDef(
                PLAYER, PUBLIC_FINAL, "Ljava/lang/Object;", null, null, null, null,
                listOf(method(PLAYER, "link", listOf(MESSAGE), if (tree || helper) 6 else 4, body, PUBLIC_FINAL, "Ljava/lang/String;")),
            )
        }

        /**
         * Shaped like x86_64 386214575's LX/0066;->A0R: loads the schema, has the media read itself
         * as the model with the type id it was handed, and throws on a null answer.
         */
        fun modelHelper(schema: Boolean = true, twice: Boolean = false): ClassDef {
            val read = "invoke-virtual { p0, v0, p1 }, $FEED_MEDIA->tree(Ljava/lang/String;I)$TREE"
            val body = listOfNotNull(
                "const-string v0, \"itas-android\"".takeIf { schema },
                read.takeIf { twice },
                read,
                "move-result-object v0",
                "invoke-static { v0, p2 }, Lfixture/Checks;->notNull(Ljava/lang/Object;I)V",
                "return-object v0",
            ).joinToString("\n")
            return ImmutableClassDef(
                MODEL_HELPER, PUBLIC_FINAL, "Ljava/lang/Object;", null, null, null, null,
                listOf(method(MODEL_HELPER, "read", listOf(FEED_MEDIA, "I", "I"), 4, body, PUBLIC_STATIC, TREE)),
            )
        }

        /** Shaped like 450's X.04q2: parses the voice media, keeping the view mode in its own field. */
        fun parser(keptTwice: Boolean = false): ClassDef {
            val body = """
                const-string v0, "$VIEW_MODE_KEY"
                invoke-virtual { p1, v0 }, $JSON->has(Ljava/lang/String;)Z
                move-result v0
                invoke-virtual { p1 }, $JSON->text()Ljava/lang/String;
                move-result-object v2
                const-string v0, "$WAVEFORM_KEY"
                invoke-virtual { p1 }, $JSON->text()Ljava/lang/String;
                move-result-object v3
                new-instance v1, $VOICE
                invoke-direct { v1 }, $VOICE-><init>()V
                iput-object v2, v1, $VOICE->viewMode:Ljava/lang/String;
                ${if (keptTwice) "iput-object v2, v1, $VOICE->mode:Ljava/lang/String;" else "nop"}
                iput-object v3, v1, $VOICE->waveform:Ljava/lang/String;
                return-object v1
            """
            return ImmutableClassDef(
                PARSER, PUBLIC_FINAL, "Ljava/lang/Object;", null, null, null, null,
                listOf(method(PARSER, "parse", listOf(JSON), 6, body, PUBLIC_FINAL, "Ljava/lang/Object;")),
            )
        }

        /** Shaped like 450's X.0Prd: a static entry that hands everything to the check of a message's kind. */
        fun saver(entry: Boolean = true, activities: Int = 1): ClassDef {
            val parameters = SAVER_PARAMETERS
            val check = "$SAVER->check(${parameters.joinToString("")})V"
            return ImmutableClassDef(
                SAVER, PUBLIC_FINAL, "Ljava/lang/Object;", null, null, null,
                (1..activities).map { ImmutableField(SAVER, if (it == 1) "activity" else "activity$it", "Landroid/app/Activity;", PUBLIC_FINAL, null, null, null) },
                listOf(
                    method(SAVER, "name", emptyList(), 2, "const-string v0, \"$MEDIA_SAVER\"\nreturn-object v0", PUBLIC_FINAL, "Ljava/lang/String;"),
                    method(SAVER, "check", parameters, 6, "const-string v0, \"$SAVER_CHECK\"\nreturn-void", PUBLIC_STATIC or AccessFlags.FINAL.value),
                    method(SAVER, "save", parameters, 6,
                        if (entry) "invoke-static { p0, p1, p2, p3 }, $check\nreturn-void" else "return-void",
                        PUBLIC_STATIC or AccessFlags.FINAL.value),
                ),
            )
        }

        /** Shaped like 450's X.0Cpp: the message to save and its kind. */
        fun request(): ClassDef = ImmutableClassDef(
            REQUEST, PUBLIC_FINAL, "Ljava/lang/Object;", null, null, null,
            listOf(ImmutableField(REQUEST, "message", MESSAGE, PUBLIC_FINAL, null, null, null)),
            null,
        )

        fun method(type: String, name: String, parameters: List<String>, registers: Int, body: String, access: Int, returns: String = "V"): Method {
            val mutable = MutableMethod(
                ImmutableMethod(type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, access, null, null,
                    ImmutableMethodImplementation(registers, emptyList(), null, null)),
            ).apply { addInstructions(0, body.trimIndent()) }
            return ImmutableMethod.of(mutable)
        }
    }
}
