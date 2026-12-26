/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.keep

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.filterReturnAt
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import app.morphe.patches.instagram.misc.extension.modelMedia

internal const val KEEP_IN_CHAT_PATCH = "Keep in chat"
internal const val KEEP_IN_CHAT = "$EXTENSION_PACKAGE/direct/KeepInChat;"
internal const val VIEW_MODE_HOOK = "$KEEP_IN_CHAT->viewMode(Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/String;"
internal const val MESSAGE_HOOK = "$KEEP_IN_CHAT->messageRead(Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val SAVE_HOOK = "$KEEP_IN_CHAT->storedViewMode(Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/String;"
internal const val QUOTE_HOOK = "$KEEP_IN_CHAT->quoteRead(Ljava/lang/Object;)Ljava/lang/Object;"
internal const val PROCESSING_HOOK = "$KEEP_IN_CHAT->processing(Ljava/lang/Object;)V"
internal const val MIGRATED_HOOK = "$KEEP_IN_CHAT->migrated(Ljava/lang/Object;)V"

/** The trace Instagram loads where it makes a message's photo or video media from its older raven_media format (#871). */
internal const val MIGRATE_TRACE = "DirectMessagePostProcessHelper.migrateToVisualMedia"

/** The media parser's keys for the picture a photo or video message holds and the time its link runs out. */
internal const val PICTURE_KEY = "media"
internal const val EXPIRY_KEY = "url_expire_at_secs"
/** The message parser's key for the message a reply quotes. */
internal const val QUOTE_KEY = "replied_to_message"
private val BytecodePatchContext.PICTURE_TYPE: String get() = modelMedia

/** The account a reader parses for, and the field that holds its user id: both keep their names. */
internal const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
internal const val USER_ID = "$USER_SESSION->userId:Ljava/lang/String;"

/** The JSON key of a photo or video message's view mode, and keys only that message's media has with it. */
internal const val VIEW_MODE = "view_mode"
/** Its keys. seen_user_ids sets it apart from the voice message parser, which reads the first four too. */
internal val VISUAL_MEDIA_KEYS = listOf(VIEW_MODE, "seen_count", "url_expire_at_secs", "expiring_media_action_summary",
    "seen_user_ids")

/**
 * The parser of a photo or video message's media: the one (reader) parse returning an object and
 * loading its keys, held or asked of a string pool (458 pools expiring_media_action_summary there).
 */
internal fun BytecodePatchContext.findVisualMediaParse(): MutableMethod {
    val parses = classesLoadingString(VISUAL_MEDIA_KEYS.last()).flatMap { classDef ->
        classDef.methods.filter { method ->
            method.returnType == OBJECT && method.parameterTypes.size == 1 && VISUAL_MEDIA_KEYS.all { loadsString(method, it) }
        }
    }
    val native = parses.singleOrNull() ?: refuse(
        "expected exactly one photo and video message parser in this Instagram build, found " +
            if (parses.isEmpty()) "none" else parses.joinToString { "${it.definingClass}->${it.name}" },
    )
    return mutableClassDefBy(native.definingClass).methods.single {
        it.name == native.name && it.parameterTypes == native.parameterTypes && it.returnType == native.returnType
    }
}

/** The keys of a direct message's JSON that hold its photo or video media, whether you sent it and who did. */
internal const val VISUAL_MEDIA_KEY = "visual_media"
internal const val MEDIA_ITEM_KEY = "message_item_dict"
internal const val SENT_BY_VIEWER = "is_sent_by_viewer"
internal const val SENDER_KEY = "user_id"

/** The direct message's keys its parser loads, held or asked of a string pool. The reply preview's parser lacks is_sent_by_viewer. */
internal val MESSAGE_KEYS = listOf(VISUAL_MEDIA_KEY, MEDIA_ITEM_KEY, SENT_BY_VIEWER, "raven_media")

/**
 * The shapes of a direct message's parser. Up to 451 it's the (reader) parse that builds the
 * message and returns it. 452 moved each key's read into a static (message, reader, key name) call
 * the parse calls once per key, 08Ak.A01 on 385810270, and Redex asks a string pool for
 * is_sent_by_viewer there.
 */
internal fun Method.isMessageParserShape(): Boolean = isMessageBuilder() || isMessageFieldReader()

private fun Method.isMessageBuilder() = returnType == OBJECT && parameterTypes.size == 1

private fun Method.isMessageFieldReader() = AccessFlags.STATIC.isSet(accessFlags) && returnType == "V" &&
    parameterTypes.size == 3 && parameterTypes.all { it.startsWith("L") } && parameterTypes[2].toString() == STRING

/**
 * The static call a message builder makes, from 458, for each key it doesn't read itself, and the
 * method it calls: the reader of the keys every direct message shares (02kp.A00 on 386421780), a
 * static (reader, message, key name) call loading is_sent_by_viewer, user_id and the rest into
 * fields of the message's superclass. The call hands it the builder's own reader and the message
 * the builder makes. Null for a builder making no such call, and for any other method.
 */
internal fun BytecodePatchContext.messageKeyReader(builder: Method): Pair<Int, Method>? {
    if (!builder.isMessageBuilder()) return null
    val code = builder.implementation?.instructions?.toList() ?: return null
    val message = (code.firstOrNull { it.opcode == Opcode.NEW_INSTANCE } as? OneRegisterInstruction)?.registerA ?: return null
    val reader = builder.implementation!!.registerCount - 1
    val calls = code.indices.filter { at ->
        val call = code[at] as? FiveRegisterInstruction ?: return@filter false
        val target = (code[at] as ReferenceInstruction).reference as? MethodReference ?: return@filter false
        code[at].opcode == Opcode.INVOKE_STATIC && call.registerCount == 3 && call.registerC == reader && call.registerD == message &&
            target.returnType == "V" && target.parameterTypes.lastOrNull()?.toString() == STRING
    }
    val at = calls.singleOrNull() ?: return null
    val target = (code[at] as ReferenceInstruction).reference as MethodReference
    val method = classDefByOrNull(target.definingClass)?.methods?.singleOrNull {
        it.name == target.name && it.returnType == "V" && it.parameterTypes.map(Any::toString) == target.parameterTypes.map(Any::toString)
    } ?: return null
    return if (method.isMessageFieldReader()) at to method else null
}

/**
 * The direct message's parser: the one method of that shape loading all of [MESSAGE_KEYS], held or
 * asked of a pool, among the classes loading message_item_dict. From 458 the builder loads some of
 * them itself and its [messageKeyReader] the rest.
 */
internal fun BytecodePatchContext.findMessageParser(): MutableMethod {
    val parsers = classesLoadingString(MEDIA_ITEM_KEY).flatMap { classDef ->
        classDef.methods.filter { it.isMessageParserShape() }.filter { method ->
            val missing = MESSAGE_KEYS.filterNot { loadsString(method, it) }
            missing.isEmpty() || messageKeyReader(method)?.second?.let { shared -> missing.all { loadsString(shared, it) } } == true
        }
    }
    val native = parsers.singleOrNull() ?: refuse(
        "expected exactly one direct message parser in this Instagram build, found " +
            if (parsers.isEmpty()) "none" else parsers.joinToString { "${it.definingClass}->${it.name}" },
    )
    return mutableClassDefBy(native.definingClass).methods.single {
        it.name == native.name && it.parameterTypes == native.parameterTypes && it.returnType == native.returnType
    }
}

@Suppress("unused")
val keepInChatPatch = bytecodePatch(
    name = "Keep in chat",
    description = "Keeps view once and replayable photos and videos in your chats after you open them, so they " +
        "don't disappear. A photo or video you send stays Instagram's own sent bubble. Starts off. Turn it on " +
        "in HushGram settings > Messages. Meta can see this one.",
    default = true,
) {
    category("Downloads")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())
    execute {
        requireStatusMethod("keepInChat")
        val (parse, store) = findViewModeStore()
        val sent = findSentMessage(parse, store)
        val (writer, read) = findViewModeWrite(parse, store)
        val picture = findKeptPicture(parse, sent.mediaClass)
        val quote = findQuoteReader(sent.parse, sent.mediaClass)
        // Without it the rest still works: a photo in the older format is kept once the chat is read again.
        val migrated = try {
            findMigratedMedia(sent)
        } catch (refusal: PatchException) {
            patchLog.warning("${refusal.message}. $KEEP_IN_CHAT_PATCH goes in without keeping a photo that comes in the older format until the chat is read again.")
            null
        }
        keepViewModeInChat(parse, store)
        keepSentMediaAsSent(sent)
        keepServerViewModeInCache(writer, read)
        giveBackWhatCantShow(picture, quote)
        migrated?.let { keepMigratedMediaInChat(sent, it) }
        enableStatus("keepInChat")
    }
}

private fun refuse(why: String): Nothing = throw PatchException("$KEEP_IN_CHAT_PATCH: $why")

private fun Instruction.string(): String? =
    if (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) ((this as ReferenceInstruction).reference as StringReference).string else null

/**
 * Where the parser of a photo or video message's media stores the view mode it read: the first
 * object store after the parser loads "view_mode", into a text field of the media it builds, and
 * the parser's one store into that field. Nothing may jump straight to the store, which would skip
 * the hook put in front of it.
 */
internal fun BytecodePatchContext.findViewModeStore(): Pair<MutableMethod, Int> {
    val parse = findVisualMediaParse()
    val code = parse.implementation!!.instructions.toList()
    val key = code.indices.filter { code[it].string() == VIEW_MODE }.singleOrNull()
        ?: refuse("the parser doesn't load \"$VIEW_MODE\" once")
    val store = (key + 1 until code.size).firstOrNull { code[it].opcode == Opcode.IPUT_OBJECT }
        ?: refuse("the parser stores no view mode")
    val field = (code[store] as ReferenceInstruction).reference as FieldReference
    if (field.type != "Ljava/lang/String;") refuse("the parser's view mode isn't stored as text")
    val built = code.firstOrNull { it.opcode == Opcode.NEW_INSTANCE }?.let { ((it as ReferenceInstruction).reference as TypeReference).type }
    if (field.definingClass != built) refuse("the view mode goes into ${field.definingClass}, not the media the parser builds")
    val stores = code.count { it.opcode == Opcode.IPUT_OBJECT && (it as ReferenceInstruction).reference == field }
    if (stores != 1) refuse("the parser stores the view mode $stores times")
    if (store in parse.jumpTargets()) refuse("something jumps straight to the view mode's store")
    if ((code[store] as TwoRegisterInstruction).registerA > 15) refuse("the view mode is past v15")
    if ((code[store] as TwoRegisterInstruction).registerB > 15) refuse("the media is past v15")
    return parse to store
}

/** The view mode and the media that holds it pass through the extension on the way in. */
internal fun keepViewModeInChat(parse: MutableMethod, store: Int) {
    val put = parse.implementation!!.instructions[store] as TwoRegisterInstruction
    val mode = put.registerA
    val media = put.registerB
    parse.addInstructions(
        store,
        """
            invoke-static { v$mode, v$media }, $VIEW_MODE_HOOK
            move-result-object v$mode
        """,
    )
}

/**
 * Where Instagram reads a photo or video message's view mode to write it out, which is how its
 * messages go to its cache: the one static (writer, media) method of the media parser's class
 * that reads the view mode field [findViewModeStore] found, and its one read of it. [parse] and
 * [store] are that parser and its store.
 */
internal fun BytecodePatchContext.findViewModeWrite(parse: MutableMethod, store: Int): Pair<MutableMethod, Int> {
    val field = (parse.implementation!!.instructions.toList()[store] as ReferenceInstruction).reference as FieldReference
    fun reads(instruction: Instruction) =
        instruction.opcode == Opcode.IGET_OBJECT && (instruction as ReferenceInstruction).reference == field
    val writers = mutableClassDefBy(parse.definingClass).methods.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && method.parameterTypes.size == 2 &&
            method.parameterTypes[1].toString() == field.definingClass && method.implementation?.instructions?.any(::reads) == true
    }
    val writer = writers.singleOrNull()
        ?: refuse("the media parser's class has ${writers.size} methods writing out the view mode, not one")
    val code = writer.implementation!!.instructions.toList()
    val read = code.indices.filter { reads(code[it]) }.singleOrNull()
        ?: refuse("the media writer reads the view mode more than once")
    if (code.none { it.string() == VIEW_MODE }) refuse("the media writer doesn't write \"$VIEW_MODE\"")
    val get = code[read] as TwoRegisterInstruction
    if (get.registerA > 15) refuse("the written view mode is past v15")
    if (get.registerB > 15) refuse("the written media is past v15")
    if (get.registerA == get.registerB) refuse("the written view mode takes the media's register")
    if (read + 1 >= code.size) refuse("the view mode read ends the media writer")
    return writer to read
}

/**
 * The view mode on its way to the cache passes through the extension with its media, so a media
 * the extension kept in the chat is written with the mode the server sent.
 */
internal fun keepServerViewModeInCache(writer: MutableMethod, read: Int) {
    val get = writer.implementation!!.instructions[read] as TwoRegisterInstruction
    writer.addInstructions(
        read + 1,
        """
            invoke-static { v${get.registerA}, v${get.registerB} }, $SAVE_HOOK
            move-result-object v${get.registerA}
        """,
    )
}

/**
 * Where a direct message's parser has stored what the extension needs to leave the media you sent
 * alone: the message, its two photo or video media fields, its sent-by-you flag and its sender's
 * user id, with the reader it parses from, which holds the signed-in account. The four stores come
 * in whatever order the JSON has its keys, so each is followed by a call, and the extension acts
 * once the media and either the flag or the sender are in.
 */
internal class SentMessage(
    val parse: MutableMethod,
    /** Where to call, in descending order: the instruction after each of the four stores. */
    val after: List<Int>,
    val message: Int,
    val messageClass: String,
    val mediaClass: String,
    val visual: FieldReference,
    val item: FieldReference,
    val sent: FieldReference,
    val sender: FieldReference,
    val viewMode: FieldReference,
    val reader: Int,
    val readerClass: String,
    val session: FieldReference,
)

/**
 * The message parser's four stores, found by the keys before them: the first object store after
 * "visual_media" and after "message_item_dict", into a field holding the media class the media
 * parser builds, the first boolean store after "is_sent_by_viewer" and the first text store after
 * "user_id". All four go into the one message the parser builds and returns, kept in a register
 * nothing else writes. The reader is the parser's parameter, cast to the reader class it reads the
 * account (a UserSession) from, in a register nothing but that cast writes. The media class and its
 * superclasses keep Object's equals and hashCode, since the extension remembers media by identity.
 * [mediaParse] and [viewModeStore] are the media parser and its view mode store from [findViewModeStore].
 *
 * Instagram tells a message you sent by its user_id matching the signed-in account's userId. The
 * live copy of one you've just sent doesn't say is_sent_by_viewer, so the flag alone isn't enough (#114).
 *
 * On 452 the four stores sit in the static call reading one key into the message (see
 * [isMessageParserShape]): the message is its first parameter and the reader its second, already
 * of the reader class, and neither register is written in it. Each store ends its key's case, so
 * the call after it runs once the key is in, as on 451.
 *
 * From 458 the builder stores visual_media and message_item_dict itself and hands is_sent_by_viewer
 * and user_id to its [messageKeyReader], which stores them into the message it's handed. The call
 * after the builder's call to that reader runs once either key is in.
 */
internal fun BytecodePatchContext.findSentMessage(mediaParse: MutableMethod, viewModeStore: Int): SentMessage {
    val viewMode = (mediaParse.implementation!!.instructions.toList()[viewModeStore] as ReferenceInstruction).reference as FieldReference
    val mediaClass = viewMode.definingClass
    val parse = findMessageParser()
    val fieldReader = parse.isMessageFieldReader()
    val code = parse.implementation!!.instructions.toList()
    // From 458 the builder hands is_sent_by_viewer and user_id to the shared key reader, which
    // stores them into the message it's handed; the hook then goes after the builder's call to it.
    val shared = messageKeyReader(parse)
    val sharedCode = shared?.second?.implementation?.instructions?.toList()
    fun keysAt(inCode: List<Instruction>, key: String) = inCode.indices.filter { stringLoadedAt(inCode, it) == key }
    /** The store after [key]'s load, in the parser, or in the shared key reader when the parser doesn't load it (true). */
    fun storeAfter(key: String, opcode: Opcode): Pair<Int, Boolean> {
        val own = keysAt(code, key)
        val inShared = own.isEmpty() && sharedCode != null
        val inCode = if (inShared) sharedCode!! else code
        val keyAt = (if (inShared) keysAt(inCode, key) else own).singleOrNull()
            ?: refuse("the message parser doesn't load \"$key\" once")
        val at = (keyAt + 1 until inCode.size).firstOrNull { inCode[it].opcode == opcode }
            ?: refuse("the message parser has no store after \"$key\"")
        return at to inShared
    }
    val visualStore = storeAfter(VISUAL_MEDIA_KEY, Opcode.IPUT_OBJECT)
    val itemStore = storeAfter(MEDIA_ITEM_KEY, Opcode.IPUT_OBJECT)
    val sentStore = storeAfter(SENT_BY_VIEWER, Opcode.IPUT_BOOLEAN)
    val senderStore = storeAfter(SENDER_KEY, Opcode.IPUT_OBJECT)
    fun field(store: Pair<Int, Boolean>) =
        ((if (store.second) sharedCode!! else code)[store.first] as ReferenceInstruction).reference as FieldReference
    val visual = field(visualStore)
    val item = field(itemStore)
    val sent = field(sentStore)
    val sender = field(senderStore)
    if (visual.type != mediaClass) refuse("the message's $VISUAL_MEDIA_KEY isn't the media the media parser builds")
    if (item.type != mediaClass) refuse("the message's $MEDIA_ITEM_KEY isn't the media the media parser builds")
    if (visual == item) refuse("$VISUAL_MEDIA_KEY and $MEDIA_ITEM_KEY go into one field")
    if (visual.definingClass != item.definingClass) refuse("$VISUAL_MEDIA_KEY and $MEDIA_ITEM_KEY go into different classes")
    if (sent.type != "Z") refuse("the message's $SENT_BY_VIEWER isn't a flag")
    if (sender.type != STRING) refuse("the message's $SENDER_KEY isn't text")

    val firstParameter = parse.implementation!!.registerCount - 3
    val messageClass: String
    val message: Int
    if (fieldReader) {
        messageClass = parse.parameterTypes[0].toString()
        message = firstParameter
    } else {
        val built = code.firstOrNull { it.opcode == Opcode.NEW_INSTANCE } as? ReferenceInstruction
        messageClass = (built?.reference as? TypeReference)?.type ?: refuse("the message parser builds nothing")
        message = (built as OneRegisterInstruction).registerA
    }
    if (message > 15) refuse("the message is past v15")
    val all = listOf(visualStore, itemStore, sentStore, senderStore)
    val stores = all.filterNot { it.second }.map { it.first }
    for (store in stores) {
        if ((code[store] as TwoRegisterInstruction).registerB != message) refuse("a message store goes into another register than the message")
    }
    // The shared key reader's message is its second parameter, which the builder's call hands it.
    val sharedMessage = shared?.second?.implementation?.registerCount?.minus(2)
    for (store in all.filter { it.second }.map { it.first }) {
        if ((sharedCode!![store] as TwoRegisterInstruction).registerB != sharedMessage) {
            refuse("the shared key reader stores into another register than the message it's handed")
        }
    }
    val sharedCall = shared?.first?.takeIf { all.any { it.second } }
    fun ancestors(type: String) = generateSequence(type) { classDefByOrNull(it)?.superclass }.toList()
    val messageAncestors = ancestors(messageClass)
    for (owner in listOf(visual.definingClass, item.definingClass, sent.definingClass, sender.definingClass)) {
        if (owner !in messageAncestors) refuse("a message field is in $owner, which the message $messageClass isn't")
    }
    // The extension remembers each media it rewrote in a WeakHashMap, which finds a key by its
    // equals and hashCode. Object's compare by identity, so one media never answers for another,
    // but a media class or superclass with its own could hand one media another's view mode.
    for (type in ancestors(mediaClass).takeWhile { it != OBJECT }) {
        val classDef = classDefByOrNull(type) ?: refuse("can't read $type, so can't tell whether the media $mediaClass compares by identity")
        val own = classDef.methods.filter { method ->
            val parameters = method.parameterTypes.map(Any::toString)
            (method.name == "equals" && method.returnType == "Z" && parameters == listOf(OBJECT)) ||
                (method.name == "hashCode" && method.returnType == "I" && parameters.isEmpty())
        }.map { it.name }.sorted()
        if (own.isNotEmpty()) {
            refuse("the media $mediaClass has its own ${own.joinToString(" and ")} in $type, so the extension can't remember it by identity")
        }
    }
    // The register holds the message for the whole parse: only the new-instance writes it, a
    // wide result in the register before it would overwrite it too.
    fun Instruction.writesRegister(register: Int, except: Opcode? = null): Boolean {
        val written = (this as? OneRegisterInstruction)?.registerA ?: return false
        return opcode != except && ((opcode.setsRegister() && written == register) ||
            (opcode.setsWideRegister() && (written == register || written + 1 == register)))
    }
    fun writes(register: Int, except: Opcode? = null) = code.count { it.writesRegister(register, except) }
    // The builder writes the message once, with its new-instance. The key reader is handed it. 459's
    // builder also reuses the register for the text of the NullPointerException it throws over a
    // missing field (02Pl.unsafeParseFromJson on 386513489, three times); those paths only throw,
    // so a write counts only when a store, the call to the key reader or the return can follow it.
    val flow = ControlFlow.of(parse)
    val uses = (stores + listOfNotNull(sharedCall) + code.indices.filter {
        code[it].opcode == Opcode.RETURN_OBJECT && (code[it] as OneRegisterInstruction).registerA == message
    }).toSet()
    fun reachesUse(from: Int): Boolean {
        val seen = HashSet<Int>()
        val pending = ArrayDeque(flow.normal[from] + flow.exceptional[from])
        while (pending.isNotEmpty()) {
            val at = pending.removeFirst()
            if (at in uses) return true
            if (!seen.add(at)) continue
            pending += flow.normal[at]
            pending += flow.exceptional[at]
        }
        return false
    }
    val messageWrites = code.indices.count { code[it].writesRegister(message) && reachesUse(it) }
    if (messageWrites != (if (fieldReader) 0 else 1)) refuse("the message register is written $messageWrites times")
    if (!fieldReader && !code.any { it.opcode == Opcode.RETURN_OBJECT && (it as OneRegisterInstruction).registerA == message }) {
        refuse("the message parser doesn't return the message")
    }

    // The builder's reader is its one parameter, in the last register, cast in place to the class
    // holding the account. The key reader's is its second, already of that class.
    val reader = if (fieldReader) firstParameter + 1 else parse.implementation!!.registerCount - 1
    if (reader > 15) refuse("the message parser's reader is past v15")
    val readerClass = if (fieldReader) {
        parse.parameterTypes[1].toString()
    } else {
        val cast = code.firstOrNull { it.opcode == Opcode.CHECK_CAST && (it as OneRegisterInstruction).registerA == reader }
            ?: refuse("the message parser never casts its reader")
        ((cast as ReferenceInstruction).reference as TypeReference).type
    }
    val readerWrites = writes(reader, if (fieldReader) null else Opcode.CHECK_CAST)
    if (readerWrites != 0) refuse("the reader register is written $readerWrites times")
    val sessions = code.filter { instruction ->
        instruction.opcode == Opcode.IGET_OBJECT && (instruction as TwoRegisterInstruction).registerB == reader &&
            ((instruction as ReferenceInstruction).reference as FieldReference).type == USER_SESSION
    }.map { (it as ReferenceInstruction).reference as FieldReference }.distinct()
    if (sessions.size > 1) refuse("the message parser reads ${sessions.size} accounts from its reader, not one")
    // 453's parser no longer reads the account, but its reader still holds it in a field of its own.
    val held = if (sessions.isNotEmpty()) emptyList() else ancestors(readerClass).flatMap { owner ->
        classDefByOrNull(owner)?.fields?.filter { it.type == USER_SESSION && !AccessFlags.STATIC.isSet(it.accessFlags) }.orEmpty()
    }.map(ImmutableFieldReference::of)
    if (sessions.isEmpty() && held.size != 1) {
        refuse("the message parser reads 0 accounts from its reader, and the reader holds ${held.size}, not one")
    }
    val session = sessions.singleOrNull() ?: held.single()
    if (session.definingClass !in ancestors(readerClass)) {
        refuse("the reader's account is in ${session.definingClass}, which the reader $readerClass isn't")
    }
    val userSession = classDefByOrNull(USER_SESSION) ?: refuse("there's no $USER_SESSION")
    if (userSession.fields.none { it.name == "userId" && it.type == STRING }) refuse("$USER_SESSION has no userId")

    val hooked = stores + listOfNotNull(sharedCall)
    val after = hooked.map { it + 1 }.sortedDescending()
    if (after.any { it >= code.size }) refuse("a message store ends the parser")
    if (after.distinct().size != hooked.size) refuse("two message stores are one instruction")
    return SentMessage(parse, after, message, messageClass, mediaClass, visual, item, sent, sender, viewMode, reader, readerClass, session)
}

private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"

/**
 * Fills the extension's message stubs with Instagram's own fields, then calls the extension with
 * the message and the reader after each of the four stores. A store's next instruction can be where
 * other paths jump (a skipped null), and those keep their label on it, so only a path that went
 * through the store gets the call.
 */
internal fun BytecodePatchContext.keepSentMediaAsSent(found: SentMessage) {
    val extension = mutableClassDefBy(KEEP_IN_CHAT)
    for (hook in listOf(MESSAGE_HOOK, SAVE_HOOK)) extension.requireHook(hook)
    val sentByYou = extension.stub("sentByYou", listOf(OBJECT), "Z")
    val senderId = extension.stub("senderId", listOf(OBJECT), STRING)
    val viewerId = extension.stub("viewerId", listOf(OBJECT), STRING)
    val visualMedia = extension.stub("visualMedia", listOf(OBJECT), OBJECT)
    val itemMedia = extension.stub("itemMedia", listOf(OBJECT), OBJECT)
    val setViewMode = extension.stub("setViewMode", listOf(OBJECT, STRING), "V")

    sentByYou.addInstructions(
        0,
        """
            check-cast p0, ${found.messageClass}
            iget-boolean p0, p0, ${found.sent}
            return p0
        """,
    )
    senderId.addInstructions(
        0,
        """
            check-cast p0, ${found.messageClass}
            iget-object p0, p0, ${found.sender}
            return-object p0
        """,
    )
    // A reader with no account answers null on a path of its own.
    viewerId.addInstructions(
        0,
        """
            check-cast p0, ${found.readerClass}
            iget-object p0, p0, ${found.session}
            if-nez p0, :account
            const/4 p0, 0x0
            return-object p0
            :account
            iget-object p0, p0, $USER_ID
            return-object p0
        """,
    )
    visualMedia.addInstructions(
        0,
        """
            check-cast p0, ${found.messageClass}
            iget-object p0, p0, ${found.visual}
            return-object p0
        """,
    )
    itemMedia.addInstructions(
        0,
        """
            check-cast p0, ${found.messageClass}
            iget-object p0, p0, ${found.item}
            return-object p0
        """,
    )
    setViewMode.addInstructions(
        0,
        """
            check-cast p0, ${found.mediaClass}
            iput-object p1, p0, ${found.viewMode}
            return-void
        """,
    )
    // Highest first, so the earlier indices stay where they were found.
    for (at in found.after) {
        found.parse.addInstructions(
            at,
            "invoke-static { v${found.message}, v${found.reader} }, $MESSAGE_HOOK",
        )
    }
}

/** The extension's static stub [name], which the patch fills in. */
private fun MutableClass.stub(name: String, parameters: List<String>, returns: String): MutableMethod = methods.singleOrNull {
    it.name == name && it.returnType == returns && AccessFlags.STATIC.isSet(it.accessFlags) &&
        it.parameterTypes.map(Any::toString) == parameters
} ?: refuse("$KEEP_IN_CHAT has no static $returns $name(${parameters.joinToString("")})")

private fun MutableClass.requireHook(hook: String) {
    if (methods.none { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == hook &&
            AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags) }
    ) refuse("the extension has no public static $hook")
}

/**
 * What tells that a kept photo or video can't show any more (#1041): the field of the media that
 * holds its picture, and Instagram's own check of whether the picture's link has run out. The media
 * parser stores the picture after it loads "media" and the link's end after "url_expire_at_secs",
 * both into the media it builds, and the media class has one public instance method answering a
 * flag that reads that time and the clock.
 */
internal class KeptPicture(val mediaClass: String, val picture: FieldReference, val expired: MethodReference)

private const val CLOCK = "Ljava/lang/System;->currentTimeMillis()J"

internal fun BytecodePatchContext.findKeptPicture(mediaParse: MutableMethod, mediaClass: String): KeptPicture {
    val code = mediaParse.implementation!!.instructions.toList()
    fun storeAfter(key: String): FieldReference {
        val at = code.indices.filter { stringLoadedAt(code, it) == key }.singleOrNull()
            ?: refuse("the media parser doesn't load \"$key\" once")
        val store = (at + 1 until code.size).firstOrNull { code[it].opcode == Opcode.IPUT_OBJECT }
            ?: refuse("the media parser stores nothing after \"$key\"")
        val field = (code[store] as ReferenceInstruction).reference as FieldReference
        if (field.definingClass != mediaClass) refuse("the media parser's \"$key\" goes into ${field.definingClass}, not the media $mediaClass")
        return field
    }
    val picture = storeAfter(PICTURE_KEY)
    if (picture.type != PICTURE_TYPE) refuse("the media's \"$PICTURE_KEY\" is ${picture.type}, not $PICTURE_TYPE")
    val expiry = storeAfter(EXPIRY_KEY)
    if (expiry.type != "Ljava/lang/Long;") refuse("the media's \"$EXPIRY_KEY\" isn't a Long")
    val media = classDefByOrNull(mediaClass) ?: refuse("can't read the media $mediaClass")
    val checks = media.methods.filter { method ->
        val body = method.implementation?.instructions?.toList() ?: emptyList()
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "Z" && method.parameterTypes.isEmpty() &&
            body.any { it.opcode == Opcode.IGET_OBJECT && (it as ReferenceInstruction).reference == expiry } &&
            body.any { (it as? ReferenceInstruction)?.reference?.toString() == CLOCK }
    }
    val check = checks.singleOrNull() ?: refuse("expected one check of when the media's link runs out, found ${checks.size}")
    if (!AccessFlags.PUBLIC.isSet(check.accessFlags)) refuse("the media's link check ${check.name} isn't public")
    return KeptPicture(mediaClass, picture, ImmutableMethodReference.of(check))
}

/**
 * Where a reply's quote of a message is read (#1041): [reader] is the static call the message
 * parser makes between loading "replied_to_message" and storing the quote into the message, the
 * one Instagram reads a quote with wherever one comes in. Its class holds the quoted message's two
 * photo or video media ([media]), of the class the media parser builds.
 */
internal class QuoteReader(val reader: MutableMethod, val quoteClass: String, val media: List<FieldReference>)

/** The message parser's store of a reply's quote and the static call that reads it. */
private fun BytecodePatchContext.quoteRead(messageParse: Method): Pair<FieldReference, MethodReference> {
    val code = messageParse.implementation!!.instructions.toList()
    val key = code.indices.filter { stringLoadedAt(code, it) == QUOTE_KEY }.singleOrNull()
        ?: refuse("the message parser doesn't load \"$QUOTE_KEY\" once")
    val store = (key + 1 until code.size).firstOrNull { code[it].opcode == Opcode.IPUT_OBJECT }
        ?: refuse("the message parser stores nothing after \"$QUOTE_KEY\"")
    val field = (code[store] as ReferenceInstruction).reference as FieldReference
    val reads = (key + 1 until store).map { code[it] }
        .filter { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE }
        .map { (it as ReferenceInstruction).reference as MethodReference }
        .filter { it.returnType == field.type && it.parameterTypes.size == 1 }
    val read = reads.singleOrNull() ?: refuse("expected one static read of the quote before its store, found ${reads.size}")
    return field to read
}

/** The message field a reply's quote goes into, whose class [findQuoteReader] reads. */
internal fun BytecodePatchContext.findQuoteField(messageParse: Method): FieldReference = quoteRead(messageParse).first

internal fun BytecodePatchContext.findQuoteReader(messageParse: Method, mediaClass: String): QuoteReader {
    val (field, read) = quoteRead(messageParse)
    val quote = classDefByOrNull(field.type) ?: refuse("can't read the quote ${field.type}")
    val media = quote.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == mediaClass }.map { ImmutableFieldReference.of(it) }
    if (media.size != 2) refuse("the quote ${field.type} holds ${media.size} photo or video media, not two")
    val reader = classDefByOrNull(read.definingClass)?.let { mutableClassDefBy(read.definingClass) }?.methods?.singleOrNull {
        it.name == read.name && AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == read.returnType &&
            it.parameterTypes.map(Any::toString) == read.parameterTypes.map(Any::toString)
    } ?: refuse("can't read the quote's reader $read")
    if (reader.implementation?.instructions?.none { it.opcode == Opcode.RETURN_OBJECT } != false) refuse("the quote's reader returns nothing")
    return QuoteReader(reader, field.type, media)
}

/**
 * Fills the extension's picture and quote stubs, then passes every quote the reader returns
 * through the extension, which gives the photo or video it quotes the view mode it came with.
 */
internal fun BytecodePatchContext.giveBackWhatCantShow(picture: KeptPicture, quote: QuoteReader) {
    val extension = mutableClassDefBy(KEEP_IN_CHAT)
    extension.requireHook(QUOTE_HOOK)
    extension.stub("linkExpired", listOf(OBJECT), "Z").addInstructions(
        0,
        """
            check-cast p0, ${picture.mediaClass}
            invoke-virtual { p0 }, ${picture.expired.definingClass}->${picture.expired.name}()Z
            move-result p0
            return p0
        """,
    )
    extension.stub("picture", listOf(OBJECT), OBJECT).addInstructions(
        0,
        """
            check-cast p0, ${picture.mediaClass}
            iget-object p0, p0, ${picture.picture}
            return-object p0
        """,
    )
    extension.stub("quotedMedia", listOf(OBJECT, "I"), OBJECT).addInstructions(
        0,
        """
            check-cast p0, ${quote.quoteClass}
            if-nez p1, :second
            iget-object p0, p0, ${quote.media[0]}
            return-object p0
            :second
            iget-object p0, p0, ${quote.media[1]}
            return-object p0
        """,
    )
    // Each return's place is taken before any code goes in, and follows its instruction after.
    val returns = quote.reader.implementation!!.instructions.filter { it.opcode == Opcode.RETURN_OBJECT }.map { it.location }
    for (at in returns) quote.reader.filterReturnAt(KEEP_IN_CHAT_PATCH, at.index, QUOTE_HOOK, quote.reader.returnType)
}

/**
 * Where Instagram's post-processing makes a message's photo or video media from its older
 * raven_media format (#871). The media parser never reads that media, so its view mode never passes
 * through [VIEW_MODE_HOOK]. The maker is the one static method loading [MIGRATE_TRACE] that answers
 * the media class (02Wy.A00 on 386614099), and the pass is the one method of the message class that
 * calls it (02Gy.A0Q): an instance method taking the account (a UserSession) first, which stores the
 * media the maker hands back straight into the message's visual_media field. Instagram's own view
 * once viewer calls the same maker for the photo it opens, outside the message class, and is left
 * alone.
 *
 * [PROCESSING_HOOK] goes in front of the pass's first instruction with the account, read there from
 * its own register, since Redex reuses a parameter's register further down. Past v15 it's copied to
 * a local first, which nothing has written yet there. [MIGRATED_HOOK] goes right after the store
 * with the message the store went into, a register an iput-object keeps at v15 or below. Nothing may
 * jump to either place.
 */
internal class MigratedMedia(
    val pass: MutableMethod,
    /** The account's register on entry, and the local it's copied to when it's past v15. */
    val session: Int,
    val sessionCopy: Int?,
    /** The instruction after the store, and the message's register there. */
    val after: Int,
    val message: Int,
)

internal fun BytecodePatchContext.findMigratedMedia(sent: SentMessage): MigratedMedia {
    val makers = classesLoadingString(MIGRATE_TRACE).flatMap { classDef ->
        classDef.methods.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == sent.mediaClass && loadsString(method, MIGRATE_TRACE)
        }
    }
    val maker = makers.singleOrNull() ?: refuse(
        "expected one maker of a photo or video media from the older format, found " +
            if (makers.isEmpty()) "none" else makers.joinToString { "${it.definingClass}->${it.name}" },
    )
    fun makes(instruction: Instruction): Boolean {
        if (instruction.opcode != Opcode.INVOKE_STATIC && instruction.opcode != Opcode.INVOKE_STATIC_RANGE) return false
        val target = (instruction as ReferenceInstruction).reference as MethodReference
        return target.definingClass == maker.definingClass && target.name == maker.name && target.returnType == maker.returnType &&
            target.parameterTypes.map(Any::toString) == maker.parameterTypes.map(Any::toString)
    }
    val owner = sent.visual.definingClass
    val callers = (classDefByOrNull(owner) ?: refuse("can't read the message class $owner")).methods.filter { method ->
        method.implementation?.instructions?.any(::makes) == true
    }
    val caller = callers.singleOrNull()
        ?: refuse("$owner makes a photo or video media from the older format in ${callers.size} methods, not one")
    val where = "$owner->${caller.name}"
    if (AccessFlags.STATIC.isSet(caller.accessFlags) || caller.parameterTypes.firstOrNull()?.toString() != USER_SESSION) {
        refuse("$where doesn't take the account first")
    }
    val pass = mutableClassDefBy(owner).methods.single {
        it.name == caller.name && it.parameterTypes == caller.parameterTypes && it.returnType == caller.returnType
    }
    val code = pass.implementation!!.instructions.toList()
    val call = code.indices.filter { makes(code[it]) }.singleOrNull() ?: refuse("$where makes the media more than once")
    val result = code.getOrNull(call + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction
        ?: refuse("$where doesn't take the media it makes")
    val store = code.getOrNull(call + 2)?.takeIf {
        it.opcode == Opcode.IPUT_OBJECT && (it as ReferenceInstruction).reference == sent.visual
    } as? TwoRegisterInstruction
        ?: refuse("$where doesn't store the media it makes into the message's $VISUAL_MEDIA_KEY right away")
    if (store.registerA != result.registerA) refuse("$where stores another media into the message's $VISUAL_MEDIA_KEY")
    val after = call + 3
    if (after >= code.size) refuse("the store ends $where")
    val targets = pass.jumpTargets()
    if (0 in targets) refuse("something jumps to the first instruction of $where")
    if (after in targets) refuse("something jumps to the instruction after the store in $where")
    val session = pass.parameterRegisterNumber(0)
    val sessionCopy = if (session > 15) pass.freeLocalsAt(KEEP_IN_CHAT_PATCH, 0, 1).single() else null
    return MigratedMedia(pass, session, sessionCopy, after, store.registerB)
}

/**
 * Fills the extension's view mode and account stubs, then hands the extension the account as the
 * post-processing pass starts and the message right after the pass stores a media made from the
 * older format into it. The extension keeps that media in the chat as [VIEW_MODE_HOOK] would have.
 */
internal fun BytecodePatchContext.keepMigratedMediaInChat(sent: SentMessage, found: MigratedMedia) {
    val extension = mutableClassDefBy(KEEP_IN_CHAT)
    for (hook in listOf(PROCESSING_HOOK, MIGRATED_HOOK)) extension.requireHook(hook)
    val viewModeOf = extension.stub("viewModeOf", listOf(OBJECT), STRING)
    val accountId = extension.stub("accountId", listOf(OBJECT), STRING)
    viewModeOf.addInstructions(
        0,
        """
            check-cast p0, ${sent.mediaClass}
            iget-object p0, p0, ${sent.viewMode}
            return-object p0
        """,
    )
    // No account answers null on a path of its own.
    accountId.addInstructions(
        0,
        """
            check-cast p0, $USER_SESSION
            if-nez p0, :account
            const/4 p0, 0x0
            return-object p0
            :account
            iget-object p0, p0, $USER_ID
            return-object p0
        """,
    )
    // The store's call goes in first, so the first instruction is still where it was found.
    found.pass.addInstructions(found.after, "invoke-static { v${found.message} }, $MIGRATED_HOOK")
    val session = found.sessionCopy ?: found.session
    found.pass.addInstructions(
        0,
        found.sessionCopy?.let { "move-object/from16 v$it, v${found.session}\n" }.orEmpty() +
            "invoke-static { v$session }, $PROCESSING_HOOK",
    )
}
