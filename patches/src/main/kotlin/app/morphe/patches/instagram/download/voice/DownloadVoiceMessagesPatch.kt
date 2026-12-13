/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download.voice

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.download.direct.findSaveFlag
import app.morphe.patches.instagram.download.direct.hookDirectSaveMenu
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.originalName
import app.morphe.patches.instagram.misc.extension.parameterRegister
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation

internal const val VOICE_MESSAGE_PATCH = "Download voice messages"
internal const val VOICE_MESSAGE = "$EXTENSION_PACKAGE/download/VoiceMessage;"
internal const val OFFER_VOICE = "$VOICE_MESSAGE->offer(ILjava/lang/Object;)Z"
internal const val SAVE_VOICE = "$VOICE_MESSAGE->save(Landroid/content/Context;Ljava/lang/Object;)Z"
internal const val AUDIO_BRIDGE = "audio"
internal const val VIEW_MODE_BRIDGE = "viewMode"

/** The trace step right before Instagram reads a voice message's recording address for its player. */
internal const val AUDIO_SOURCE = "prepare audio source link"

/** Two of the keys a voice message's media is parsed from. */
internal const val VIEW_MODE_KEY = "view_mode"
internal const val WAVEFORM_KEY = "waveform_data"

/** The kept name of the chat's media saver, and the message its check of a message's kind throws. */
internal const val MEDIA_SAVER = "DirectThreadMediaSaver"
internal const val SAVER_CHECK = "Invalid message contentType: "

private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val ACTIVITY = "Landroid/app/Activity;"

/** How far past its read of the voice media the player may read that media's [MEDIA]: 26 instructions on 386014758. */
private const val PLAYER_REACH = 40

/**
 * Save in a voice message's long-press menu, saving the recording through HushGram's own save.
 * Included in the default selection with its switch off.
 */
@Suppress("unused")
val downloadVoiceMessagesPatch = bytecodePatch(
    name = "Download voice messages",
    description = "Adds Save to the menu you get when you hold a voice message in a chat. It saves the recording " +
        "as an audio file. Starts off. Turn it on in HushGram settings > Downloads.",
    default = true,
) {
    category("Downloads")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())
    execute {
        requireStatusMethod("voiceMessage")
        val found = findVoiceMessages()
        hookDirectSaveMenu()
        applyVoiceMessages(found)
        enableStatus("voiceMessage")
    }
}

private fun refuse(why: String): Nothing = throw PatchException("$VOICE_MESSAGE_PATCH: $why")

/**
 * The saver's entry, [method], with the declared parameters holding the saver and the request, the
 * request's message field, the saver's activity field and two locals the hook may use at its top.
 */
internal class VoiceSaver(
    val method: MutableMethod,
    val saver: Int,
    val request: Int,
    val message: FieldReference,
    val activity: FieldReference,
    val free: List<Int>,
)

/**
 * The reads the bridges make off a [message]: its [voice] media, that media's [media], the two
 * [steps] turning it into its audio, the audio's [source], the recording's [address], and the
 * voice media's [viewMode]. The first step is static, or on 456 the media's own reading of itself
 * as the model [tree] names. On 458 the second step is handed the model inside a new object, made
 * with the one-argument constructor [wrap].
 */
internal class VoiceReads(
    val message: String,
    val voice: FieldReference,
    val media: FieldReference,
    val steps: List<MethodReference>,
    val source: FieldReference,
    val address: Instruction,
    val viewMode: FieldReference,
    val tree: TreeRead? = null,
    val wrap: MethodReference? = null,
)

/**
 * What 456's player hands the media's reading of itself as a model: the [schema]'s name and the
 * model's [type] id, and the media's own virtual read the bridge makes with them, [call]. 458's
 * read takes the type id first ([typeFirst]).
 */
internal class TreeRead(val schema: String, val type: Int, val call: MethodReference, val typeFirst: Boolean = false)

internal class VoiceMessages(val saver: VoiceSaver, val reads: VoiceReads)

/** Finds every place the patch changes, and every read its bridges make, before anything changes. */
internal fun BytecodePatchContext.findVoiceMessages(): VoiceMessages {
    stubs()
    val (message, _) = findSaveFlag()
    val reads = findVoiceReads(message)
    val saver = findVoiceSaver(message)
    return VoiceMessages(saver, reads)
}

/**
 * The reads off a message the bridges make. Right after [AUDIO_SOURCE], Instagram's own player
 * reads the message's voice media and asks it for a pending clip's path. Without one it reads the
 * voice media's [MEDIA], turns that into its audio in two static steps, and reads the audio's
 * source and the source's address, each off the one before. 454's Redex moved that second path
 * out of the voice media's getter (05B6.A00 on 453's 385914557) into the player
 * (StellaDirectMessagingService's binder GxB on 386014758). 456 inlines the first step: the media
 * reads itself as the audio model (`Media.AUC("itas-android", 0x1ce524e1)` in the binder's HBI on
 * 386214574), so its schema and type id are read off the constants loaded before it. x86_64's
 * 386214575 makes that read in a static helper handed the media and the type id
 * (`LX/0066;->A0R`), and the schema is read off the helper. 458 hands the read the type id first
 * (`Media.AH1(0x1ce524e1, "itas-android")` in the binder's A00 on 386421780) and wraps the model in a
 * new object for the second step, which the bridge makes the same way. The bridge takes the second path
 * only: a pending clip's path is a file on the sender's phone, which the saver can't fetch.
 * The voice media's view mode is what its parser, the one method making the voice media while
 * holding [VIEW_MODE_KEY] and [WAVEFORM_KEY], stores the string read for [VIEW_MODE_KEY] in.
 */
internal fun BytecodePatchContext.findVoiceReads(message: String): VoiceReads {
    val players = classesHolding(AUDIO_SOURCE).flatMap { host -> host.methods.filter { AUDIO_SOURCE in it.strings() } }
    val player = players.singleOrNull() ?: refuse("expected one method loading \"$AUDIO_SOURCE\", found ${players.size}")
    val code = player.code()
    val from = code.indexOfFirst { (it.reference() as? StringReference)?.string == AUDIO_SOURCE }

    fun next(after: Int, what: String, test: (Instruction) -> Boolean): Int =
        (after + 1..minOf(after + 6, code.lastIndex)).firstOrNull { test(code[it]) } ?: refuse("the player doesn't read $what")

    val voiceAt = next(from, "the message's voice media") {
        it.opcode == Opcode.IGET_OBJECT && it.field()?.definingClass == message && it.field()!!.type.startsWith("L")
    }
    val voice = code[voiceAt].field()!!
    val voiceHeld = (code[voiceAt] as TwoRegisterInstruction).registerA
    val reach = voiceAt + 1..minOf(voiceAt + PLAYER_REACH, code.lastIndex)
    val mediaAt = reach.filter {
        code[it].opcode == Opcode.IGET_OBJECT && (code[it] as TwoRegisterInstruction).registerB == voiceHeld &&
            code[it].field()?.let { field -> field.definingClass == voice.type && field.type == MEDIA } == true
    }.singleOrNull() ?: refuse("the player doesn't read the voice media's media")

    fun step(after: Int, from: Int, what: String): Int {
        val at = next(after, what) {
            it.opcode == Opcode.INVOKE_STATIC && it.arguments() == listOf(from) && it.call()!!.returnType.startsWith("L") ||
                what == TREE_STEP && (it.readsTree(from, MEDIA) || it.readsTreeThroughHelper(from, MEDIA))
        }
        if (code.getOrNull(at + 1)?.opcode != Opcode.MOVE_RESULT_OBJECT) refuse("the player doesn't keep $what")
        return at
    }
    val mediaHeld = (code[mediaAt] as TwoRegisterInstruction).registerA
    val treeAt = step(mediaAt, mediaHeld, TREE_STEP)
    val tree = when {
        code[treeAt].readsTree(mediaHeld, MEDIA) -> treeRead(code, mediaAt, treeAt)
        code[treeAt].readsTreeThroughHelper(mediaHeld, MEDIA) -> helperTreeRead(code, mediaAt, treeAt)
        else -> null
    }
    val modelHeld = (code[treeAt + 1] as OneRegisterInstruction).registerA
    val wrapAt = wrapOf(code, treeAt + 1, modelHeld)
    val audioAt = step(wrapAt ?: (treeAt + 1), wrapAt?.let { code[it].arguments().first() } ?: modelHeld, "the media's audio")
    val audio = code[audioAt].call()!!.returnType
    val audioHeld = (code[audioAt + 1] as OneRegisterInstruction).registerA
    // The pending clip's path and the media's audio meet at one read of the audio's source, before the media is read.
    val sourceAt = (voiceAt + 1..audioAt).filter {
        code[it].opcode == Opcode.IGET_OBJECT && code[it].field()?.definingClass == audio && (code[it] as TwoRegisterInstruction).registerB == audioHeld
    }.singleOrNull() ?: refuse("the player doesn't read the audio's source")
    val source = code[sourceAt].field()!!
    val addressAt = next(sourceAt, "the recording's address") {
        it.isGetter(source.type) && it.call()!!.returnType == STRING && it.arguments() == listOf((code[sourceAt] as TwoRegisterInstruction).registerA)
    }

    val parsers = classesHolding(VIEW_MODE_KEY, WAVEFORM_KEY).flatMap { host ->
        host.methods.filter { method ->
            VIEW_MODE_KEY in method.strings() && method.code().any { it.opcode == Opcode.NEW_INSTANCE && (it.reference() as? TypeReference)?.type == voice.type }
        }
    }
    val parser = parsers.singleOrNull() ?: refuse("expected one parser of the voice media ${voice.type}, found ${parsers.size}")
    val parsed = parser.code()
    val key = parsed.indexOfFirst { (it.reference() as? StringReference)?.string == VIEW_MODE_KEY }
    val readAt = (key + 1..minOf(key + 6, parsed.lastIndex)).firstOrNull { parsed[it].opcode == Opcode.MOVE_RESULT_OBJECT }
        ?: refuse("the parser doesn't read a value for \"$VIEW_MODE_KEY\"")
    val value = (parsed[readAt] as OneRegisterInstruction).registerA
    val kept = parsed.filter {
        it.opcode == Opcode.IPUT_OBJECT && (it as TwoRegisterInstruction).registerA == value &&
            it.field()?.let { field -> field.definingClass == voice.type && field.type == STRING } == true
    }
    val viewMode = kept.singleOrNull()?.field() ?: refuse("expected the view mode kept in one field of ${voice.type}, found ${kept.size}")
    val steps = listOf(tree?.call ?: code[treeAt].call()!!, code[audioAt].call()!!)
    return VoiceReads(message, voice, code[mediaAt].field()!!, steps, source, code[addressAt], viewMode, tree, wrapAt?.let { code[it].call()!! })
}

private const val TREE_STEP = "the media's audio model"

/**
 * 458's player hands the second step the audio model inside a new object (`new LX/0V6H(model)`
 * before `LX/06kH;->A01(LX/0V6H;)` on 386421780). The index of that object's one-argument
 * `<init>` handed the model [held], when it comes within a few instructions past [after] and
 * before any static call handed the model itself; null when the player hands the model on as it is.
 */
private fun wrapOf(code: List<Instruction>, after: Int, held: Int): Int? {
    val at = (after + 1..minOf(after + 6, code.lastIndex)).firstOrNull {
        code[it].opcode == Opcode.INVOKE_STATIC && code[it].arguments() == listOf(held) ||
            code[it].opcode == Opcode.INVOKE_DIRECT && code[it].call()?.let { call -> call.name == "<init>" && call.parameterTypes.size == 1 } == true &&
            code[it].arguments().getOrNull(1) == held
    } ?: return null
    if (code[at].opcode == Opcode.INVOKE_STATIC) return null
    val made = code[at - 1]
    val wrap = code[at].call()!!
    if (made.opcode != Opcode.NEW_INSTANCE || (made as OneRegisterInstruction).registerA != code[at].arguments().first() ||
        (made.reference() as? TypeReference)?.type != wrap.definingClass
    ) {
        refuse("the player hands the media's audio model to $wrap without making that object right before")
    }
    return at
}

/** The registers a media's reading of itself as a model is handed its schema name and its type id in, in whichever order it takes them. */
private fun Instruction.treeArguments(): Pair<Int, Int> {
    val arguments = arguments()
    return if (call()!!.parameters() == listOf("I", STRING)) arguments[2] to arguments[1] else arguments[1] to arguments[2]
}

/** A model's schema name as the bridge loads it again: plain enough to write into smali as is. */
private val SCHEMA_NAME = Regex("[A-Za-z0-9_.-]+")

/** 456's first step: a virtual (String, int) call on the media [from] holds, answering an object; (int, String) on 458. */
private fun Instruction.readsTree(from: Int, media: String): Boolean {
    val call = call() ?: return false
    return opcode == Opcode.INVOKE_VIRTUAL && call.definingClass == media && call.parameters().let { it == listOf(STRING, "I") || it == listOf("I", STRING) } &&
        call.returnType.startsWith("L") && arguments().firstOrNull() == from
}

/**
 * 386214575's first step: a static helper handed the media [from] holds first, then the type id and a
 * zero, answering an object (`LX/0066;->A0R(Media;II)LX/0C4S;` on x86_64).
 */
private fun Instruction.readsTreeThroughHelper(from: Int, media: String): Boolean {
    val call = call() ?: return false
    return opcode == Opcode.INVOKE_STATIC && call.parameters() == listOf(media, "I", "I") &&
        call.returnType.startsWith("L") && arguments().firstOrNull() == from
}

/** The schema name and type id the media's reading at [at] is handed, each the last constant written to its register since [after]. */
private fun treeRead(code: List<Instruction>, after: Int, at: Int): TreeRead {
    val (schemaHeld, typeHeld) = code[at].treeArguments()
    val schema = (code.lastWrite(after, at, schemaHeld)?.reference() as? StringReference)?.string?.takeIf { it.matches(SCHEMA_NAME) }
        ?: refuse("the player doesn't load the schema it reads the media's audio model in right before")
    val type = (code.lastWrite(after, at, typeHeld) as? NarrowLiteralInstruction)?.narrowLiteral
        ?: refuse("the player doesn't load the type id it reads the media's audio model as right before")
    return TreeRead(schema, type, code[at].call()!!, code[at].call()!!.parameters().first() == "I")
}

/**
 * The same as [treeRead] for the helper at [at]: the helper loads the schema and makes the media's
 * read with the type id the player loaded, then throws on a null answer. The bridge makes that read
 * itself, so its own null check answers instead.
 */
private fun BytecodePatchContext.helperTreeRead(code: List<Instruction>, after: Int, at: Int): TreeRead {
    val called = code[at].call()!!
    val where = "the player's model helper ${called.definingClass}->${called.name}"
    val helper = classDefByOrNull(called.definingClass)?.methods?.singleOrNull {
        it.name == called.name && it.parameters() == called.parameters() && it.returnType == called.returnType
    } ?: refuse("$where isn't in the app")
    val body = helper.code()
    val media = helper.parameterRegisterNumber(0)
    val typeHeld = helper.parameterRegisterNumber(1)
    val reads = body.indices.filter { body[it].readsTree(media, MEDIA) && body[it].treeArguments().second == typeHeld }
    val read = reads.singleOrNull() ?: refuse("$where reads the media's audio model ${reads.size} times, not once")
    val overwritten = (0 until read).any { index ->
        val written = body[index]
        written is OneRegisterInstruction && (written.registerA == media || written.registerA == typeHeld) && written.opcode.setsRegister()
    }
    if (overwritten) {
        refuse("$where writes over the media or the type id before reading the model")
    }
    val schema = (body.lastWrite(-1, read, body[read].treeArguments().first)?.reference() as? StringReference)?.string?.takeIf { it.matches(SCHEMA_NAME) }
        ?: refuse("$where doesn't load the schema it reads the media's audio model in right before")
    val type = (code.lastWrite(after, at, code[at].arguments()[1]) as? NarrowLiteralInstruction)?.narrowLiteral
        ?: refuse("the player doesn't load the type id it hands $where right before")
    return TreeRead(schema, type, body[read].call()!!, body[read].call()!!.parameters().first() == "I")
}

/** The last instruction between [after] and [at] (both left out) writing [register], if any. */
private fun List<Instruction>.lastWrite(after: Int, at: Int, register: Int): Instruction? = (after + 1 until at).lastOrNull { index ->
    val written = this[index]
    written is OneRegisterInstruction && written.registerA == register && written.opcode.setsRegister()
}?.let(this::get)

/**
 * The saver's entry: in the class keeping [MEDIA_SAVER] as its name, the static method that checks a
 * message's kind holds [SAVER_CHECK], and the one other static method taking the same parameters
 * calls it. Its parameters include the saver and a request whose one field of the message type
 * holds the message, and the saver has one activity. Up to 457 the saver's own code loaded its
 * name; 458's asks a string pool for it, so there the name is read off the class's kept-name field.
 */
internal fun BytecodePatchContext.findVoiceSaver(message: String): VoiceSaver {
    val savers = classesHolding(SAVER_CHECK).filter { holder ->
        holder.originalName() == MEDIA_SAVER || holder.methods.any { MEDIA_SAVER in it.strings() }
    }
    val saver = savers.singleOrNull() ?: refuse("expected one class named \"$MEDIA_SAVER\" holding \"$SAVER_CHECK\", found ${savers.size}")
    val statics = saver.methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" }
    val checkers = statics.filter { SAVER_CHECK in it.strings() }
    val checker = checkers.singleOrNull() ?: refuse("expected one check of a message's kind in ${saver.type}, found ${checkers.size}")
    val entries = statics.filter { method ->
        method !== checker && method.parameters() == checker.parameters() &&
            method.code().any { it.call()?.let { call -> call.definingClass == saver.type && call.name == checker.name && call.parameters() == checker.parameters() } == true }
    }
    val entry = entries.singleOrNull() ?: refuse("expected one entry calling ${saver.type}->${checker.name}, found ${entries.size}")
    val parameters = entry.parameters()
    val selves = parameters.indices.filter { parameters[it] == saver.type }
    val self = selves.singleOrNull() ?: refuse("the saver's entry takes ${selves.size} savers")
    val requests = parameters.indices.mapNotNull { index ->
        val type = classDefByOrNull(parameters[index]) ?: return@mapNotNull null
        type.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == message }.singleOrNull()?.let { index to it }
    }
    val (request, held) = requests.singleOrNull() ?: refuse("expected one request holding the message in the saver's entry, found ${requests.size}")
    val activities = saver.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == ACTIVITY }
    val activity = activities.singleOrNull() ?: refuse("expected one activity on ${saver.type}, found ${activities.size}")
    val mutable = mutableClassDefBy(saver.type).methods.single { it.name == entry.name && it.parameters() == parameters && it.returnType == "V" }
    val free = mutable.freeLocalsAt(VOICE_MESSAGE_PATCH, 0, 2)
    return VoiceSaver(mutable, self, request, held, activity, free)
}

/** Only called once [findVoiceMessages] found everything. */
internal fun BytecodePatchContext.applyVoiceMessages(found: VoiceMessages) {
    val saver = found.saver
    val (held, activity) = saver.free
    saver.method.addInstructionsWithLabels(
        0,
        """
            iget-object v$held, ${saver.method.parameterRegister(saver.request)}, ${saver.message}
            iget-object v$activity, ${saver.method.parameterRegister(saver.saver)}, ${saver.activity}
            invoke-static { v$activity, v$held }, $SAVE_VOICE
            move-result v$held
            if-eqz v$held, :instagram
            return-void
        """,
        ExternalLabel("instagram", saver.method.getInstruction(0)),
    )

    val reads = found.reads
    val address = reads.address.call()!!
    val tree = reads.tree
    val toTree = if (tree == null) "invoke-static { v1 }, ${reads.steps[0]}" else """
        const-string v2, "${tree.schema}"
        const v3, ${tree.type}
        invoke-virtual { v1, ${if (tree.typeFirst) "v3, v2" else "v2, v3"} }, ${reads.steps[0]}
    """.trimIndent()
    val wrap = reads.wrap
    val toAudio = if (wrap == null) "invoke-static { v1 }, ${reads.steps[1]}" else """
        new-instance v2, ${wrap.definingClass}
        invoke-direct { v2, v1 }, $wrap
        invoke-static { v2 }, ${reads.steps[1]}
    """.trimIndent()
    replace(
        AUDIO_BRIDGE, if (tree != null) 4 else if (wrap != null) 3 else 2,
        """
            const/4 v0, 0x0
            if-eqz p0, :none
            instance-of v1, p0, ${reads.message}
            if-eqz v1, :none
            check-cast p0, ${reads.message}
            iget-object v1, p0, ${reads.voice}
            if-eqz v1, :none
            iget-object v1, v1, ${reads.media}
            if-eqz v1, :none
            $toTree
            move-result-object v1
            if-eqz v1, :none
            $toAudio
            move-result-object v1
            if-eqz v1, :none
            iget-object v1, v1, ${reads.source}
            if-eqz v1, :none
            ${invoke(reads.address)} { v1 }, $address
            move-result-object v0
            :none
            return-object v0
        """,
    )
    replace(
        VIEW_MODE_BRIDGE, 2,
        """
            const/4 v0, 0x0
            if-eqz p0, :none
            instance-of v1, p0, ${reads.message}
            if-eqz v1, :none
            check-cast p0, ${reads.message}
            iget-object v1, p0, ${reads.voice}
            if-eqz v1, :none
            iget-object v0, v1, ${reads.viewMode}
            :none
            return-object v0
        """,
    )
}

private fun invoke(call: Instruction) = if (call.opcode == Opcode.INVOKE_INTERFACE) "invoke-interface" else "invoke-virtual"

/** Throws unless the extension has both hooks and both bridges to fill. */
private fun BytecodePatchContext.stubs() {
    val extension = classDefByOrNull(VOICE_MESSAGE) ?: refuse("the extension has no $VOICE_MESSAGE")
    for (hook in listOf(OFFER_VOICE, SAVE_VOICE)) {
        if (extension.methods.none { it.signature() == hook && AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }) {
            refuse("the extension has no public static $hook")
        }
    }
    for (name in listOf(AUDIO_BRIDGE, VIEW_MODE_BRIDGE)) {
        extension.methods.singleOrNull {
            it.name == name && it.parameters() == listOf(OBJECT) && it.returnType == STRING && AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: refuse("$VOICE_MESSAGE has no static String $name(Object)")
    }
}

private fun BytecodePatchContext.replace(name: String, registers: Int, body: String) {
    val owner = mutableClassDefBy(VOICE_MESSAGE)
    val stub = owner.methods.single { it.name == name && it.parameters() == listOf(OBJECT) && it.returnType == STRING }
    val replacement = ImmutableMethod(stub.definingClass, stub.name, stub.parameters, stub.returnType,
        stub.accessFlags, stub.annotations, stub.hiddenApiRestrictions,
        ImmutableMethodImplementation(registers + 1, emptyList(), null, null)).toMutable().apply {
        addInstructionsWithLabels(0, body.trimIndent())
    }
    owner.methods.remove(stub)
    owner.methods.add(replacement)
}

/** A no-argument call on [type], virtual or through an interface. */
private fun Instruction.isGetter(type: String): Boolean {
    val call = call() ?: return false
    return (opcode == Opcode.INVOKE_VIRTUAL || opcode == Opcode.INVOKE_INTERFACE) && call.definingClass == type && call.parameterTypes.isEmpty()
}

private fun Instruction.setsLiteral(register: Int, value: Int): Boolean =
    (opcode == Opcode.CONST_4 || opcode == Opcode.CONST_16 || opcode == Opcode.CONST) &&
        (this as OneRegisterInstruction).registerA == register && (this as NarrowLiteralInstruction).narrowLiteral == value

private fun Method.signature() = "$definingClass->$name(${parameters().joinToString("")})$returnType"
private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()
private fun Method.parameters(): List<String> = parameterTypes.map { it.toString() }
private fun Method.strings(): Set<String> = code().mapNotNull { (it.reference() as? StringReference)?.string }.toSet()
private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference
private fun Instruction.call() = reference() as? MethodReference
private fun Instruction.field() = reference() as? FieldReference
private fun MethodReference.parameters(): List<String> = parameterTypes.map { it.toString() }
private fun Instruction.arguments(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}
