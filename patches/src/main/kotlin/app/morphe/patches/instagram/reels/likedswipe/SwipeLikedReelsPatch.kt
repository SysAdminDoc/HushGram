/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.likedswipe

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.direct.reels.VIEWER_CONFIG
import app.morphe.patches.instagram.direct.reels.VIEWER_SOURCE
import app.morphe.patches.instagram.download.reel.rewriteStub
import app.morphe.patches.instagram.feed.back.enumConstantName
import app.morphe.patches.instagram.misc.comment.arguments
import app.morphe.patches.instagram.misc.comment.call
import app.morphe.patches.instagram.misc.comment.code
import app.morphe.patches.instagram.misc.comment.field
import app.morphe.patches.instagram.misc.comment.writes
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.reels.savedswipe.ConfigReads
import app.morphe.patches.instagram.reels.savedswipe.MEDIA_ID_LABEL
import app.morphe.patches.instagram.reels.savedswipe.origin
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Swipe through liked reels"

/** The extension's side of Swipe through liked reels (#1143). */
internal const val LIKED_REELS = "$EXTENSION_PACKAGE/reels/LikedReels;"
internal const val LIKED_REELS_OPENED =
    "$LIKED_REELS->opened(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"

/**
 * What the Likes grid's open loads: the type a reel's tile hands it, and the entry points of the
 * single post a photo's or a video's tile opens. Only the Likes open loads all three.
 */
internal const val REEL_TYPE = "clips"
internal const val PHOTO_THUMBNAIL = "photo_thumbnail"
internal const val VIDEO_THUMBNAIL = "video_thumbnail"

/** The viewer source the Likes grid opens a reel with, and the one Instagram pages a fixed list of reels with. */
internal const val LIKED_SOURCE = "FEED_LIKED"
internal const val LIST_SOURCE = "TAGGED_MEDIA_VIEWER"

/** What the Reels viewer config's toString prints in front of the list of reels a fixed list viewer pages through. */
internal const val MEDIA_IDS_LABEL = ", sourceMediaIds="

internal const val IMMUTABLE_LIST = "Lcom/google/common/collect/ImmutableList;"
private const val COLLECTION = "Ljava/util/Collection;"
private const val LIST = "Ljava/util/List;"
private const val ACTIVITY = "Landroidx/fragment/app/FragmentActivity;"
private const val SESSION = "Lcom/instagram/common/session/UserSession;"
private const val TEXT = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"

private val STATIC_CALLS = setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)
private val CALLS = STATIC_CALLS + setOf(
    Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE, Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE,
    Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE, Opcode.INVOKE_SUPER, Opcode.INVOKE_SUPER_RANGE,
)

/** How a builder field of each type is read and written, by the field's type. */
private val FIELD_COPIES = mapOf(
    Opcode.IPUT_OBJECT to ("iget-object" to "iput-object"),
    Opcode.IPUT_BOOLEAN to ("iget-boolean" to "iput-boolean"),
    Opcode.IPUT_BYTE to ("iget-byte" to "iput-byte"),
    Opcode.IPUT_CHAR to ("iget-char" to "iput-char"),
    Opcode.IPUT_SHORT to ("iget-short" to "iput-short"),
    Opcode.IPUT to ("iget" to "iput"),
)
private val WIDE_WRITES = setOf(Opcode.IPUT_WIDE)

/**
 * Swipe through liked reels (#1143). Your activity > Likes is a Bloks grid, and a tap on a reel there
 * opens the Reels viewer as a liked one (FEED_LIKED) with only that reel's id, so every swipe after
 * it is a reel Instagram picks. With the switch on, the extension reads the reels the grid has loaded,
 * in order, and the viewer is built instead as the one Instagram pages a fixed list of reels with
 * (TAGGED_MEDIA_VIEWER, a tagged ad's reels), on the tapped reel, with the reels from it on, so the
 * swipes go through them and stop at the last. Photos, videos and carousels open as before.
 *
 * The Likes open makes the viewer's builder, sets the reel and builds it right before opening it over
 * the activity, so the patch hands the extension the builder there, with the activity and the Bloks
 * context the open was handed, and builds what it answers. The builder's source is final, so the list
 * viewer is a new builder, made with the list source, the old one's session and every field the
 * open set on the old one, and the reels. Anything the extension can't read in order keeps
 * Instagram's own builder. In the default selection with its switch off: it changes where a swipe in
 * Reels goes, so it's the user's pick.
 */
@Suppress("unused")
val swipeLikedReelsPatch = bytecodePatch(
    name = "Swipe through liked reels",
    description = "A reel you open from Likes in Your activity swipes through the reels you liked, in the order Likes " +
        "shows them, instead of ones Instagram picks, and stops at the last one it has loaded. Photos and carousels " +
        "open as before. Starts off. Turn it on in HushGram settings > Reels.",
) {
    category("Interaction")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("likedReelsSwipe")
        val found = findLikedReelsOpen()
        hookLikedReelsOpen(found)
        enableStatus("likedReelsSwipe")
    }
}

private fun refuse(why: String): Nothing = throw PatchException("$PATCH: $why")

/**
 * What the patch reads and writes. The Likes grid's [open] makes its viewer [builder] in register
 * [builderRegister] and builds it at instruction [build], then opens it over the activity in register
 * [activity], which it took from its Bloks context, the parameter in register [bloks]. The builder
 * keeps its session in [session], the reel it opens on in [mediaId] and the reels a list viewer
 * pages through in [mediaIds]; the open sets each of [copied] before building it. [listSource] is
 * the list viewer's source. Each field is a `class->name:type` reference.
 */
internal class LikedReelsOpen(
    val open: Method,
    val build: Int,
    val builderRegister: Int,
    val activity: Int,
    val bloks: Int,
    val builder: String,
    val session: String,
    val mediaId: String,
    val mediaIds: String,
    val copied: List<String>,
    val listSource: String,
)

private fun isPublic(flags: Int) = AccessFlags.PUBLIC.isSet(flags)
private fun isStatic(flags: Int) = AccessFlags.STATIC.isSet(flags)

private fun Instruction.madeType(): String? =
    if (opcode == Opcode.NEW_INSTANCE) ((this as ReferenceInstruction).reference as? TypeReference)?.type else null

/**
 * Finds [LikedReelsOpen] before anything changes. The open is the one method loading [REEL_TYPE],
 * [PHOTO_THUMBNAIL] and [VIDEO_THUMBNAIL] that makes a Reels viewer's builder, once, from a
 * [LIKED_SOURCE] constant and a session, and builds it once, straight after setting its fields with
 * no jump in between, then hands the built config to a static open taking the activity first. That
 * activity comes from a static read of a parameter, the Bloks context, which the method never writes.
 * The builder fields the list viewer sets are the ones its build hands the config for the fields the
 * config's toString prints after [MEDIA_ID_LABEL] and [MEDIA_IDS_LABEL]. Everything the extension's
 * bridges touch is public, and every register the hook names fits four bits. Fails when any of it
 * isn't so.
 */
internal fun BytecodePatchContext.findLikedReelsOpen(): LikedReelsOpen {
    val opens = classesLoadingString(PHOTO_THUMBNAIL).flatMap { it.methods }.filter { method ->
        method.implementation != null && listOf(REEL_TYPE, PHOTO_THUMBNAIL, VIDEO_THUMBNAIL).all { loadsString(method, it) } &&
            method.code().any { instruction -> instruction.madeType()?.let(::isViewerBuilder) == true }
    }
    val open = opens.singleOrNull()
        ?: refuse("${opens.size} methods load \"$REEL_TYPE\", \"$PHOTO_THUMBNAIL\" and \"$VIDEO_THUMBNAIL\" and make a Reels viewer's builder, not one")
    val where = "${open.definingClass}->${open.name}"
    val code = open.code()

    val makes = code.indices.filter { code[it].madeType()?.let(::isViewerBuilder) == true }
    val make = makes.singleOrNull() ?: refuse("$where makes ${makes.size} Reels viewer builders, not one")
    val builder = code[make].madeType()!!
    val builderRegister = (code[make] as OneRegisterInstruction).registerA
    val builderClass = classDefByOrNull(builder)!!
    if (!isPublic(builderClass.accessFlags)) refuse("$builder, the Reels viewer's builder, isn't public")

    val inits = code.indices.filter { at -> code[at].call()?.let { it.definingClass == builder && it.name == "<init>" } == true }
    val init = inits.singleOrNull() ?: refuse("$where constructs $builder ${inits.size} times, not once")
    val made = code[init].call()!!
    if (made.parameterTypes.map(Any::toString) != listOf(VIEWER_SOURCE, SESSION)) refuse("$where doesn't make $builder from a source and a session")
    val handed = code[init].arguments()
    if (handed.firstOrNull() != builderRegister || origin(code, init, builderRegister).first != make) {
        refuse("$where constructs another object than the builder it made")
    }
    if (!isPublic(builderClass.methods.single { it.name == "<init>" && it.parameterTypes.map(Any::toString) == listOf(VIEWER_SOURCE, SESSION) }.accessFlags)) {
        refuse("$builder's constructor from a source and a session isn't public")
    }
    val sources = classDefByOrNull(VIEWER_SOURCE) ?: refuse("$VIEWER_SOURCE isn't in this build")
    val sourceRead = origin(code, init, handed[1]).first.let { code.getOrNull(it) }?.takeIf { it.opcode == Opcode.SGET_OBJECT }?.field()
    if (sourceRead == null || sourceRead.definingClass != VIEWER_SOURCE || enumConstantName(sources, sourceRead) != LIKED_SOURCE) {
        refuse("$where doesn't open its reels as $LIKED_SOURCE")
    }

    val builds = code.indices.filter { at ->
        code[at].call()?.let { it.definingClass == builder && it.parameterTypes.isEmpty() && it.returnType == VIEWER_CONFIG } == true
    }
    val build = builds.singleOrNull() ?: refuse("$where builds its viewer ${builds.size} times, not once")
    if (build < init || code[build].arguments() != listOf(builderRegister) || origin(code, build, builderRegister).first != make) {
        refuse("$where doesn't build the builder it made")
    }
    if (open.jumpTargetsBetween(make + 1, build)) refuse("$where jumps into its builder's setup")
    if (open.buildsInsideTry(code, build)) refuse("$where builds its viewer inside a try block, where the hook's call could reach Instagram's handler")

    val config = code.getOrNull(build + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT }?.let { (it as OneRegisterInstruction).registerA }
        ?: refuse("$where doesn't keep the config it builds")
    val launch = code.getOrNull(build + 2)?.takeIf { it.opcode in STATIC_CALLS }
        ?: refuse("$where doesn't open the viewer with a static call right after building it")
    val launched = launch.arguments()
    if (launch.call()!!.parameterTypes.firstOrNull()?.toString() != ACTIVITY || config !in launched) {
        refuse("$where doesn't open the config it built over an activity")
    }
    val activity = launched.first()
    if (activity == config) refuse("$where opens the config over itself")
    val (activityAt, _) = origin(code, build, activity)
    val activityRead = code.getOrNull(activityAt - 1)?.takeIf { activityAt >= 1 && code[activityAt].opcode == Opcode.MOVE_RESULT_OBJECT }
    val readCall = activityRead?.call()
    if (activityRead == null || activityRead.opcode !in STATIC_CALLS || readCall == null || readCall.returnType != ACTIVITY ||
        activityRead.arguments().size != 1
    ) {
        refuse("$where doesn't read its activity from one parameter")
    }
    val bloks = activityRead.arguments().single()
    if (bloks < open.localRegisterCount() + if (isStatic(open.accessFlags)) 0 else 1) {
        refuse("$where reads its activity from a local, not a parameter")
    }
    if (code.any { it.writes(bloks) }) refuse("$where writes over the parameter it read its activity from")
    listOf(builderRegister, activity, bloks).forEach { if (it > 15) refuse("$where keeps v$it, past what the hook's call can name") }

    val copied = mutableListOf<String>()
    for (at in init + 1 until build) {
        val instruction = code[at]
        if (instruction.opcode in CALLS && builderRegister in instruction.arguments()) refuse("$where hands its builder to a call before building it")
        if (instruction.opcode in WIDE_WRITES && (instruction as TwoRegisterInstruction).registerB == builderRegister) {
            refuse("$where sets a wide field of its builder, which the list viewer doesn't copy")
        }
        if (instruction.opcode !in FIELD_COPIES || (instruction as TwoRegisterInstruction).registerB != builderRegister) continue
        val field = instruction.field()!!
        if (field.definingClass != builder) refuse("$where sets ${field.definingClass}->${field.name} through its builder")
        copied += "$field"
    }

    val reads = ConfigReads(this, builder, ::refuse)
    val mediaId = reads.builderField(MEDIA_ID_LABEL, TEXT)
    val mediaIds = reads.builderField(MEDIA_IDS_LABEL, IMMUTABLE_LIST)
    if (mediaId !in copied) refuse("$where doesn't set the reel it opens on, $mediaId")
    if (mediaIds in copied) refuse("$where already sets a list of reels, $mediaIds")
    val sessions = builderClass.fields.filter { it.type == SESSION && !isStatic(it.accessFlags) }
    val sessionField = sessions.singleOrNull() ?: refuse("$builder holds ${sessions.size} $SESSION fields, not one")
    if (!isPublic(sessionField.accessFlags)) refuse("$builder->${sessionField.name}, its session, isn't public")
    (copied + mediaIds).toSet().forEach { field ->
        val name = field.substringAfter("->").substringBefore(':')
        val type = field.substringAfter("->").substringAfter(':')
        val flags = builderClass.fields.single { it.name == name && it.type == type }.accessFlags
        if (!isPublic(flags) || AccessFlags.FINAL.isSet(flags)) refuse("$builder->$name isn't public, or is final, so the list viewer can't set it")
    }

    val lists = sources.fields.filter { isStatic(it.accessFlags) && it.type == VIEWER_SOURCE && enumConstantName(sources, it) == LIST_SOURCE }
    val list = lists.singleOrNull() ?: refuse("$VIEWER_SOURCE has ${lists.size} $LIST_SOURCE constants, not one")
    if (!isPublic(list.accessFlags)) refuse("$VIEWER_SOURCE->${list.name}, $LIST_SOURCE, isn't public")
    val copies = classDefByOrNull(IMMUTABLE_LIST)?.methods?.toList().orEmpty().filter {
        it.name == "copyOf" && it.parameterTypes.map(Any::toString) == listOf(COLLECTION) && it.returnType == IMMUTABLE_LIST &&
            isStatic(it.accessFlags) && isPublic(it.accessFlags)
    }
    if (copies.size != 1) refuse("$IMMUTABLE_LIST has ${copies.size} public copyOf(Collection) methods, not one")

    return LikedReelsOpen(
        open = open,
        build = build,
        builderRegister = builderRegister,
        activity = activity,
        bloks = bloks,
        builder = builder,
        session = "$builder->${sessionField.name}:$SESSION",
        mediaId = mediaId,
        mediaIds = mediaIds,
        copied = copied.distinct(),
        listSource = "$VIEWER_SOURCE->${list.name}:$VIEWER_SOURCE",
    )
}

/** Whether [type] is a Reels viewer's builder: made from a source and a session, it builds a [VIEWER_CONFIG]. */
private fun BytecodePatchContext.isViewerBuilder(type: String): Boolean {
    val kept = classDefByOrNull(type) ?: return false
    return kept.methods.any { it.name == "<init>" && it.parameterTypes.map(Any::toString) == listOf(VIEWER_SOURCE, SESSION) } &&
        kept.methods.any { it.parameterTypes.isEmpty() && it.returnType == VIEWER_CONFIG && !isStatic(it.accessFlags) && it.implementation != null }
}

/** Whether a branch, a switch or a try block's handler lands on an instruction from [from] to [to]. */
private fun Method.jumpTargetsBetween(from: Int, to: Int): Boolean =
    jumpTargets().any { it in from..to }

/** Whether instruction [at] of [code] sits inside one of the method's try blocks. */
private fun Method.buildsInsideTry(code: List<Instruction>, at: Int): Boolean {
    val tries = implementation?.tryBlocks.orEmpty()
    if (tries.isEmpty()) return false
    val address = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
    return tries.any { address[at] >= it.startCodeAddress && address[at] < it.startCodeAddress + it.codeUnitCount }
}

/**
 * Has [LIKED_REELS_OPENED] answer in place of the builder right before the open builds it, cast back
 * to the builder's class, so the open builds and opens whichever builder comes back. Then writes the
 * extension's bridges.
 */
internal fun BytecodePatchContext.hookLikedReelsOpen(found: LikedReelsOpen) {
    val open = mutableClassDefBy(found.open.definingClass).methods.single {
        it.name == found.open.name && it.returnType == found.open.returnType &&
            it.parameterTypes.map(Any::toString) == found.open.parameterTypes.map(Any::toString)
    }
    val builder = found.builderRegister
    open.addInstructionsAtControlFlowLabel(
        found.build,
        """
            invoke-static { v$builder, v${found.activity}, v${found.bloks} }, $LIKED_REELS_OPENED
            move-result-object v$builder
            check-cast v$builder, ${found.builder}
        """,
    )
    writeLikedReelsBridges(found)
}

/** Writes [LIKED_REELS]'s bridges reading the builder's reel and making the list viewer. */
private fun BytecodePatchContext.writeLikedReelsBridges(found: LikedReelsOpen) {
    val bridges = mutableClassDefBy(LIKED_REELS)
    fun stub(name: String, parameters: List<String>, returns: String) = bridges.methods.singleOrNull {
        it.name == name && it.parameterTypes.map(Any::toString) == parameters && it.returnType == returns &&
            isPublic(it.accessFlags) && isStatic(it.accessFlags)
    } ?: refuse("the extension has no public static $name bridge")

    rewriteStub(
        bridges, stub("viewerMediaId", listOf(OBJECT), TEXT), 0,
        """
            check-cast p0, ${found.builder}
            iget-object p0, p0, ${found.mediaId}
            return-object p0
        """,
    )
    val copies = found.copied.joinToString("\n") { field ->
        val (read, write) = copyOf(field)
        "$read v1, p0, $field\n            $write v1, v0, $field"
    }
    rewriteStub(
        bridges, stub("likedViewer", listOf(OBJECT, LIST), OBJECT), 3,
        """
            check-cast p0, ${found.builder}
            new-instance v0, ${found.builder}
            sget-object v1, ${found.listSource}
            iget-object v2, p0, ${found.session}
            invoke-direct { v0, v1, v2 }, ${found.builder}-><init>($VIEWER_SOURCE$SESSION)V
            $copies
            invoke-static { p1 }, $IMMUTABLE_LIST->copyOf($COLLECTION)$IMMUTABLE_LIST
            move-result-object v1
            iput-object v1, v0, ${found.mediaIds}
            return-object v0
        """,
    )
}

/** The read and the write that copy [field], a `class->name:type` reference, from one builder to another. */
private fun copyOf(field: String): Pair<String, String> {
    val type = field.substringAfter("->").substringAfter(':')
    val put = when (type) {
        "Z" -> Opcode.IPUT_BOOLEAN
        "B" -> Opcode.IPUT_BYTE
        "C" -> Opcode.IPUT_CHAR
        "S" -> Opcode.IPUT_SHORT
        "I", "F" -> Opcode.IPUT
        else -> if (type.startsWith("L") || type.startsWith("[")) Opcode.IPUT_OBJECT else refuse("$field has a type the list viewer can't copy")
    }
    return FIELD_COPIES.getValue(put)
}
