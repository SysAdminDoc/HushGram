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
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.reels.savedswipe.ConfigReads
import app.morphe.patches.instagram.reels.savedswipe.MEDIA_ID_LABEL
import app.morphe.patches.instagram.reels.savedswipe.origin
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Swipe through liked reels"

/** The extension's side of Swipe through liked reels (#1143). */
internal const val LIKED_REELS = "$EXTENSION_PACKAGE/reels/LikedReels;"
internal const val LIKED_REELS_OPENED =
    "$LIKED_REELS->opened(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"

/**
 * What the Likes grid's Bloks open loads: the type a reel's tile hands it, and the entry points of the
 * single post a photo's or a video's tile opens. Only that open loads all three.
 */
internal const val REEL_TYPE = "clips"
internal const val PHOTO_THUMBNAIL = "photo_thumbnail"
internal const val VIDEO_THUMBNAIL = "video_thumbnail"

/**
 * What Your activity's own open of a reel logs when the reel it fetched came back empty. Its callback
 * is the one method loading it, and it opens the reel when the fetch has it.
 */
internal const val ACTIVITY_CENTER_EMPTY = "openActivityCenterMediaReel got empty items for mediaId="

/** The viewer sources the two opens make their viewer with, and the one Instagram pages a fixed list of reels with. */
internal const val LIKED_SOURCE = "FEED_LIKED"
internal const val ACTIVITY_CENTER_SOURCE = "ACTIVITY_CENTER"
internal const val LIST_SOURCE = "TAGGED_MEDIA_VIEWER"

/** What the Reels viewer config's toString prints in front of the list of reels a fixed list viewer pages through. */
internal const val MEDIA_IDS_LABEL = ", sourceMediaIds="

/** What it prints in front of the Your activity screen a reel was opened from, and that screen's constant for Likes. */
internal const val SCREEN_LABEL = ", activityCenterScreen="
internal const val LIKES_SCREEN = "LIKES"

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
private val CONSTANTS = setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST, Opcode.CONST_HIGH16)
private val FIELD_WRITES = setOf(
    Opcode.IPUT, Opcode.IPUT_WIDE, Opcode.IPUT_OBJECT, Opcode.IPUT_BOOLEAN, Opcode.IPUT_BYTE, Opcode.IPUT_CHAR, Opcode.IPUT_SHORT,
)

/**
 * Swipe through liked reels (#1143). A tap on a reel in Your activity > Likes opens the Reels viewer
 * with only that reel's id, so every swipe after it is a reel Instagram picks. With the switch on, the
 * extension reads the reels the grid has loaded, in order, and the viewer is built instead as the one
 * Instagram pages a fixed list of reels with (TAGGED_MEDIA_VIEWER, a tagged ad's reels), on the tapped
 * reel, with the reels from it on, so the swipes go through them and stop at the last. Photos, videos
 * and carousels open as before.
 *
 * Instagram opens a liked reel one of two ways, and the patch hooks both. The Likes grid's Bloks open
 * builds a liked viewer (FEED_LIKED) right away. Your activity's own open, which the Likes grid on 458
 * runs, fetches the reel first and builds an activity center viewer (ACTIVITY_CENTER) in the fetch's
 * callback, on the screen the tap came from, Likes among them. Each builds its viewer's builder right
 * before opening it over the activity, so the patch hands the extension the builder there, with the
 * activity and the Bloks context, and builds what it answers. The builder's source is final, so the list
 * viewer is a new builder, made with the list source, the old one's session and reel, and the reels.
 * A reel opened from another Your activity screen, and anything the extension can't read in order,
 * keeps Instagram's own builder. In the default selection with its switch off: it changes where a swipe
 * in Reels goes, so it's the user's pick.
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
        val opens = listOf(findLikedReelsOpen(), findActivityLikesOpen())
        val viewer = opens.first().viewer
        if (opens.any { it.viewer != viewer }) refuse("the two Likes opens build different viewers: ${opens.map { it.viewer }}")
        opens.forEach { hookLikedReelsOpen(it) }
        writeLikedReelsBridges(viewer)
        enableStatus("likedReelsSwipe")
    }
}

private fun refuse(why: String): Nothing = throw PatchException("$PATCH: $why")

/**
 * The Reels viewer both opens build, as the bridges read and remake it. Its [builder] keeps its
 * session in [session], the reel it opens on in [mediaId], the reels a list viewer pages through in
 * [mediaIds] and the Your activity screen it opens from in [screen], [likes] when that's Likes.
 * [listSource] is the list viewer's source. Each field is a `class->name:type` reference.
 */
internal data class LikedViewer(
    val builder: String,
    val session: String,
    val mediaId: String,
    val mediaIds: String,
    val screen: String,
    val likes: String,
    val listSource: String,
)

/**
 * Where an [open] hands the extension its [viewer]'s builder: in register [builderRegister], right
 * before instruction [build] builds it (or hands it to a static building it) and the open shows it over
 * the activity in register [activity].
 * The Bloks context the activity was read from is in register [context]: a parameter the open never
 * writes when [contextField] is null, or else a free local the hook first reads [contextField], one of
 * the open's own fields, into, from `this` in register [self].
 */
internal class LikedReelsOpen(
    val open: Method,
    val build: Int,
    val builderRegister: Int,
    val activity: Int,
    val context: Int,
    val contextField: String?,
    val self: Int,
    val viewer: LikedViewer,
)

private fun isPublic(flags: Int) = AccessFlags.PUBLIC.isSet(flags)
private fun isStatic(flags: Int) = AccessFlags.STATIC.isSet(flags)

private fun Instruction.madeType(): String? =
    if (opcode == Opcode.NEW_INSTANCE) ((this as ReferenceInstruction).reference as? TypeReference)?.type else null

/**
 * Finds the Likes grid's Bloks open: the one method loading [REEL_TYPE], [PHOTO_THUMBNAIL] and
 * [VIDEO_THUMBNAIL] that makes a Reels viewer's builder, from [LIKED_SOURCE]. See [likedOpen].
 */
internal fun BytecodePatchContext.findLikedReelsOpen(): LikedReelsOpen {
    val opens = classesLoadingString(PHOTO_THUMBNAIL).flatMap { it.methods }.filter { method ->
        method.implementation != null && listOf(REEL_TYPE, PHOTO_THUMBNAIL, VIDEO_THUMBNAIL).all { loadsString(method, it) } &&
            method.code().any { builderMade(it) != null }
    }
    val open = opens.singleOrNull()
        ?: refuse("${opens.size} methods load \"$REEL_TYPE\", \"$PHOTO_THUMBNAIL\" and \"$VIDEO_THUMBNAIL\" and make a Reels viewer's builder, not one")
    return likedOpen(open, LIKED_SOURCE)
}

/**
 * Finds Your activity's own open of a reel: the one method loading [ACTIVITY_CENTER_EMPTY] that makes
 * a Reels viewer's builder, from [ACTIVITY_CENTER_SOURCE]. See [likedOpen].
 */
internal fun BytecodePatchContext.findActivityLikesOpen(): LikedReelsOpen {
    val opens = classesLoadingString(ACTIVITY_CENTER_EMPTY).flatMap { it.methods }.filter { method ->
        method.implementation != null && loadsString(method, ACTIVITY_CENTER_EMPTY) &&
            method.code().any { builderMade(it) != null }
    }
    val open = opens.singleOrNull()
        ?: refuse("${opens.size} methods load \"$ACTIVITY_CENTER_EMPTY\" and make a Reels viewer's builder, not one")
    return likedOpen(open, ACTIVITY_CENTER_SOURCE)
}

/**
 * Reads [LikedReelsOpen] off [open] before anything changes. The open makes a Reels viewer's builder
 * once, from a [source] constant and a session, and builds it once, with nothing outside the code in
 * between going to it, then keeps the config and hands it, past constants only, to a static open
 * taking the activity first. Redex may move the make into a static doing only that, and the build and
 * the open into a static taking the activity first and the builder, which then stands in for the
 * build (459's armeabi-v7a and x86). That activity comes from a static read of the Bloks context: a parameter
 * the method never writes, or a field of its own read from an intact `this`. Between the two it sets
 * the reel and not the list of reels, and hands the builder to no call. The builder fields the
 * bridges read and write are the ones its build hands the config for the fields the config's toString
 * prints after [MEDIA_ID_LABEL], [MEDIA_IDS_LABEL] and [SCREEN_LABEL]. Everything the extension's
 * bridges touch is public, and every register the hook names fits four bits. Fails when any of it
 * isn't so.
 */
private fun BytecodePatchContext.likedOpen(open: Method, source: String): LikedReelsOpen {
    val where = "${open.definingClass}->${open.name}"
    val code = open.code()

    val makes = code.indices.filter { builderMade(code[it]) != null }
    val made = makes.singleOrNull() ?: refuse("$where makes ${makes.size} Reels viewer builders, not one")
    val builder = builderMade(code[made])!!
    val builderClass = classDefByOrNull(builder)!!
    if (!isPublic(builderClass.accessFlags)) refuse("$builder, the Reels viewer's builder, isn't public")
    if (!isPublic(builderClass.methods.single { it.name == "<init>" && it.parameterTypes.map(Any::toString) == listOf(VIEWER_SOURCE, SESSION) }.accessFlags)) {
        refuse("$builder's constructor from a source and a session isn't public")
    }

    // Where the builder lands in its register, the call handing over the source and the session, and the source's register.
    val make: Int
    val init: Int
    val builderRegister: Int
    val sourceRegister: Int
    if (code[made].opcode == Opcode.NEW_INSTANCE) {
        make = made
        builderRegister = (code[make] as OneRegisterInstruction).registerA
        val inits = code.indices.filter { at -> code[at].call()?.let { it.definingClass == builder && it.name == "<init>" } == true }
        init = inits.singleOrNull() ?: refuse("$where constructs $builder ${inits.size} times, not once")
        if (code[init].call()!!.parameterTypes.map(Any::toString) != listOf(VIEWER_SOURCE, SESSION)) refuse("$where doesn't make $builder from a source and a session")
        val handed = code[init].arguments()
        if (handed.firstOrNull() != builderRegister || origin(code, init, builderRegister).first != make) {
            refuse("$where constructs another object than the builder it made")
        }
        sourceRegister = handed[1]
    } else {
        // 459's armeabi-v7a makes it in a static of its own (LX/0AxC;->A0F on 386513438).
        init = made
        val maker = code[init].call()!!
        if (!makesBuilder(maker, builder)) refuse("$where asks $maker for its $builder, which doesn't just make one from its source and session")
        make = init + 1
        builderRegister = code.getOrNull(make)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT }?.let { (it as OneRegisterInstruction).registerA }
            ?: refuse("$where doesn't keep the $builder $maker makes")
        sourceRegister = code[init].arguments().first()
    }
    val sources = classDefByOrNull(VIEWER_SOURCE) ?: refuse("$VIEWER_SOURCE isn't in this build")
    val sourceRead = origin(code, init, sourceRegister).first.let { code.getOrNull(it) }?.takeIf { it.opcode == Opcode.SGET_OBJECT }?.field()
    if (sourceRead == null || sourceRead.definingClass != VIEWER_SOURCE || enumConstantName(sources, sourceRead) != source) {
        refuse("$where doesn't open its reels as $source")
    }

    val builds = code.indices.filter { at ->
        code[at].call()?.let { it.definingClass == builder && it.parameterTypes.isEmpty() && it.returnType == VIEWER_CONFIG } == true
    }
    // 459's armeabi-v7a and x86 build it and open it in a static taking the activity first and the builder
    // (LX/0252;->A13 on 386513440).
    val opens = code.indices.filter { at ->
        code[at].opcode in STATIC_CALLS && code[at].call()?.let { call ->
            call.returnType == "V" && call.parameterTypes.firstOrNull()?.toString() == ACTIVITY && call.parameterTypes.any { it.toString() == builder }
        } == true
    }
    if (builds.size + opens.size != 1) {
        refuse("$where builds its viewer ${builds.size} times and hands it to ${opens.size} statics opening it over an activity, not one of them once")
    }
    val build = builds.singleOrNull() ?: opens.single()
    val outlined = builds.isEmpty()
    val builtFrom = if (outlined) code[build].call()!!.parameterTypes.indexOfFirst { it.toString() == builder } else 0
    if (build < init || code[build].arguments().getOrNull(builtFrom) != builderRegister || origin(code, build, builderRegister).first != make ||
        !outlined && code[build].arguments().size != 1
    ) {
        refuse("$where doesn't build the builder it made")
    }
    if (open.enteredBetween(make, build)) refuse("$where goes into its builder's setup from somewhere else")
    if (open.buildsInsideTry(code, build)) refuse("$where builds its viewer inside a try block, where the hook's call could reach Instagram's handler")

    val activity: Int
    if (outlined) {
        val opener = code[build].call()!!
        if (!buildsAndOpens(opener, builtFrom)) refuse("$where hands its builder to $opener, which doesn't build it and open the config over the activity it's handed")
        activity = code[build].arguments().first()
        if (activity == builderRegister) refuse("$where doesn't open the config over an activity")
    } else {
        val config = code.getOrNull(build + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT }?.let { (it as OneRegisterInstruction).registerA }
            ?: refuse("$where doesn't keep the config it builds")
        val launchAt = (build + 2 until code.size).firstOrNull { code[it].opcode !in CONSTANTS }
            ?.takeIf { code[it].opcode in STATIC_CALLS }
            ?: refuse("$where doesn't open the viewer with a static call right after building it")
        if (open.jumpTargets().any { it in build + 1..launchAt }) refuse("$where jumps between building its viewer and opening it")
        val launched = code[launchAt].arguments()
        if (code[launchAt].call()!!.parameterTypes.firstOrNull()?.toString() != ACTIVITY || config !in launched) {
            refuse("$where doesn't open the config it built over an activity")
        }
        activity = launched.first()
        if (activity == config || (build + 1 until launchAt).any { code[it].writes(activity) }) {
            refuse("$where doesn't open the config over the activity it held when building it")
        }
    }
    val (activityAt, _) = origin(code, build, activity)
    val activityRead = code.getOrNull(activityAt - 1)?.takeIf { activityAt >= 1 && code[activityAt].opcode == Opcode.MOVE_RESULT_OBJECT }
    val readCall = activityRead?.call()
    if (activityRead == null || activityRead.opcode !in STATIC_CALLS || readCall == null || readCall.returnType != ACTIVITY ||
        activityRead.arguments().size != 1
    ) {
        refuse("$where doesn't read its activity from one Bloks context")
    }
    val read = activityRead.arguments().single()
    val self = open.localRegisterCount()
    val instance = !isStatic(open.accessFlags)
    val context: Int
    val contextField: String?
    if (read >= self + if (instance) 1 else 0) {
        if (code.any { it.writes(read) }) refuse("$where writes over the parameter it read its activity from")
        context = read
        contextField = null
    } else {
        val (fieldAt, _) = origin(code, activityAt - 1, read)
        val fieldRead = code.getOrNull(fieldAt)?.takeIf { it.opcode == Opcode.IGET_OBJECT }
        val field = fieldRead?.field()
        if (!instance || field == null || field.definingClass != open.definingClass || (fieldRead as TwoRegisterInstruction).registerB != self) {
            refuse("$where reads its activity from a local it didn't read from one of its own fields")
        }
        open.requireThisIntact(PATCH, listOf(build))
        context = open.freeLocalsAt(PATCH, build, 1, except = listOf(builderRegister, activity)).single()
        contextField = "$field"
    }
    listOf(builderRegister, activity, context).forEach { if (it > 15) refuse("$where keeps v$it, past what the hook's call can name") }
    if (contextField != null && self > 15) refuse("$where keeps this in v$self, past what the hook's read can name")

    val puts = mutableListOf<String>()
    for (at in init + 1 until build) {
        val instruction = code[at]
        if (instruction.opcode in CALLS && builderRegister in instruction.arguments()) refuse("$where hands its builder to a call before building it")
        if (instruction.opcode !in FIELD_WRITES || (instruction as TwoRegisterInstruction).registerB != builderRegister) continue
        val field = instruction.field()!!
        if (field.definingClass != builder) refuse("$where sets ${field.definingClass}->${field.name} through its builder")
        puts += "$field"
    }

    val reads = ConfigReads(this, builder, ::refuse)
    val mediaId = reads.builderField(MEDIA_ID_LABEL, TEXT)
    val mediaIds = reads.builderField(MEDIA_IDS_LABEL, IMMUTABLE_LIST)
    if (mediaId !in puts) refuse("$where doesn't set the reel it opens on, $mediaId")
    if (mediaIds in puts) refuse("$where already sets a list of reels, $mediaIds")
    val sessions = builderClass.fields.filter { it.type == SESSION && !isStatic(it.accessFlags) }
    val sessionField = sessions.singleOrNull() ?: refuse("$builder holds ${sessions.size} $SESSION fields, not one")
    if (!isPublic(sessionField.accessFlags)) refuse("$builder->${sessionField.name}, its session, isn't public")
    listOf(mediaId, mediaIds).forEach { field ->
        val name = field.substringAfter("->").substringBefore(':')
        val type = field.substringAfter("->").substringAfter(':')
        val flags = builderClass.fields.single { it.name == name && it.type == type }.accessFlags
        if (!isPublic(flags) || AccessFlags.FINAL.isSet(flags)) refuse("$builder->$name isn't public, or is final, so the list viewer can't set it")
    }

    val screens = builderClass.fields.filter { !isStatic(it.accessFlags) && classDefByOrNull(it.type)?.let(::likesConstant) != null }
    val screenField = screens.singleOrNull() ?: refuse("$builder holds ${screens.size} fields of an enum with a $LIKES_SCREEN constant, not one")
    val screen = reads.builderField(SCREEN_LABEL, screenField.type)
    if (screen != "$builder->${screenField.name}:${screenField.type}") refuse("$builder->${screenField.name} isn't the screen its config prints")
    val screenType = classDefByOrNull(screenField.type)!!
    val likes = likesConstant(screenType)!!
    if (!isPublic(screenField.accessFlags) || !isPublic(screenType.accessFlags) || !isPublic(likes.accessFlags)) {
        refuse("$screen or ${screenField.type}->${likes.name}, $LIKES_SCREEN, isn't public")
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
        context = context,
        contextField = contextField,
        self = self,
        viewer = LikedViewer(
            builder = builder,
            session = "$builder->${sessionField.name}:$SESSION",
            mediaId = mediaId,
            mediaIds = mediaIds,
            screen = screen,
            likes = "${screenType.type}->${likes.name}:${screenType.type}",
            listSource = "$VIEWER_SOURCE->${list.name}:$VIEWER_SOURCE",
        ),
    )
}

/** [enum]'s constant named [LIKES_SCREEN], when it's an enum with one. */
private fun likesConstant(enum: ClassDef) = if (!AccessFlags.ENUM.isSet(enum.accessFlags)) null else enum.fields.filter {
    isStatic(it.accessFlags) && it.type == enum.type && enumConstantName(enum, it) == LIKES_SCREEN
}.singleOrNull()

/**
 * The Reels viewer's builder [instruction] makes: a new-instance of one, or a static call taking a source
 * and a session and answering one, as 459's armeabi-v7a makes it (LX/0AxC;->A0F on 386513438).
 */
private fun BytecodePatchContext.builderMade(instruction: Instruction): String? {
    instruction.madeType()?.let { return it.takeIf(::isViewerBuilder) }
    if (instruction.opcode !in STATIC_CALLS) return null
    val call = instruction.call() ?: return null
    if (call.parameterTypes.map(Any::toString) != listOf(VIEWER_SOURCE, SESSION)) return null
    return call.returnType.takeIf(::isViewerBuilder)
}

/** The static method [call] names, when the app has it. */
private fun BytecodePatchContext.staticMethod(call: MethodReference): Method? = classDefByOrNull(call.definingClass)?.methods?.singleOrNull {
    it.name == call.name && it.returnType == call.returnType && it.parameterTypes.map(Any::toString) == call.parameterTypes.map(Any::toString)
}?.takeIf { isStatic(it.accessFlags) && it.implementation != null }

/**
 * Whether the static [call] makes a [builder] from its source and its session, in that order, and
 * answers it, with nothing else going to it: a new-instance, the constructor and the return.
 */
private fun BytecodePatchContext.makesBuilder(call: MethodReference, builder: String): Boolean {
    val method = staticMethod(call) ?: return false
    val body = method.code()
    val parameters = method.implementation!!.registerCount - 2
    if (body.size != 3 || body[0].madeType() != builder) return false
    val made = (body[0] as OneRegisterInstruction).registerA
    val init = body[1].call()
    return body[1].opcode == Opcode.INVOKE_DIRECT && init?.definingClass == builder && init.name == "<init>" &&
        body[1].arguments() == listOf(made, parameters, parameters + 1) &&
        body[2].opcode == Opcode.RETURN_OBJECT && (body[2] as OneRegisterInstruction).registerA == made
}

/**
 * Whether the static [call] builds the builder it takes at [builtFrom] and opens the config over the
 * activity it takes first: it calls the builder's build on that parameter, keeps the config and hands
 * it, past constants only and with no jump in between, to a static open taking that activity first.
 */
private fun BytecodePatchContext.buildsAndOpens(call: MethodReference, builtFrom: Int): Boolean {
    val method = staticMethod(call) ?: return false
    val body = method.code()
    val builder = call.parameterTypes[builtFrom].toString()
    val builderParameter = method.parameterRegisterNumber(builtFrom)
    val activityParameter = method.parameterRegisterNumber(0)
    if (body.any { it.writes(builderParameter) || it.writes(activityParameter) }) return false
    val builds = body.indices.filter { at ->
        body[at].call()?.let { it.definingClass == builder && it.parameterTypes.isEmpty() && it.returnType == VIEWER_CONFIG } == true
    }
    val build = builds.singleOrNull() ?: return false
    if (body[build].arguments() != listOf(builderParameter)) return false
    val config = body.getOrNull(build + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT }?.let { (it as OneRegisterInstruction).registerA } ?: return false
    val launchAt = (build + 2 until body.size).firstOrNull { body[it].opcode !in CONSTANTS }?.takeIf { body[it].opcode in STATIC_CALLS } ?: return false
    if (method.jumpTargets().any { it in build + 1..launchAt }) return false
    val launched = body[launchAt].arguments()
    return body[launchAt].call()!!.parameterTypes.firstOrNull()?.toString() == ACTIVITY && launched.firstOrNull() == activityParameter &&
        config in launched
}

/** Whether [type] is a Reels viewer's builder: made from a source and a session, it builds a [VIEWER_CONFIG]. */
private fun BytecodePatchContext.isViewerBuilder(type: String): Boolean {
    val kept = classDefByOrNull(type) ?: return false
    return kept.methods.any { it.name == "<init>" && it.parameterTypes.map(Any::toString) == listOf(VIEWER_SOURCE, SESSION) } &&
        kept.methods.any { it.parameterTypes.isEmpty() && it.returnType == VIEWER_CONFIG && !isStatic(it.accessFlags) && it.implementation != null }
}

/**
 * Whether an instruction before [from] or from [to] on can go to one after [from] up to [to]: by a
 * branch, a switch, falling through or a try block's handler. Branches between the two are the
 * open's own, and leave the builder [from] made where it is.
 */
private fun Method.enteredBetween(from: Int, to: Int): Boolean {
    val flow = try {
        ControlFlow.of(this)
    } catch (failure: IllegalArgumentException) {
        refuse("$definingClass->$name has control flow the patch can't read: ${failure.message}")
    }
    return flow.instructions.indices.any { at ->
        (at < from || at >= to) && (flow.normal[at] + flow.exceptional[at]).any { it in from + 1..to }
    }
}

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
 * to the builder's class, so the open builds and opens whichever builder comes back. An open that read
 * its Bloks context from a field of its own has it read again into a free local first.
 */
internal fun BytecodePatchContext.hookLikedReelsOpen(found: LikedReelsOpen) {
    val open = mutableClassDefBy(found.open.definingClass).methods.single {
        it.name == found.open.name && it.returnType == found.open.returnType &&
            it.parameterTypes.map(Any::toString) == found.open.parameterTypes.map(Any::toString)
    }
    val builder = found.builderRegister
    val context = found.contextField?.let { "iget-object v${found.context}, v${found.self}, $it" }.orEmpty()
    open.addInstructionsAtControlFlowLabel(
        found.build,
        """
            $context
            invoke-static { v$builder, v${found.activity}, v${found.context} }, $LIKED_REELS_OPENED
            move-result-object v$builder
            check-cast v$builder, ${found.viewer.builder}
        """,
    )
}

/** Writes [LIKED_REELS]'s bridges reading the builder's reel and screen and making the list viewer. */
internal fun BytecodePatchContext.writeLikedReelsBridges(viewer: LikedViewer) {
    val bridges = mutableClassDefBy(LIKED_REELS)
    fun stub(name: String, parameters: List<String>, returns: String) = bridges.methods.singleOrNull {
        it.name == name && it.parameterTypes.map(Any::toString) == parameters && it.returnType == returns &&
            isPublic(it.accessFlags) && isStatic(it.accessFlags)
    } ?: refuse("the extension has no public static $name bridge")

    rewriteStub(
        bridges, stub("viewerMediaId", listOf(OBJECT), TEXT), 0,
        """
            check-cast p0, ${viewer.builder}
            iget-object p0, p0, ${viewer.mediaId}
            return-object p0
        """,
    )
    rewriteStub(
        bridges, stub("otherScreen", listOf(OBJECT), "I"), 2,
        """
            check-cast p0, ${viewer.builder}
            iget-object v0, p0, ${viewer.screen}
            if-eqz v0, :likes
            sget-object v1, ${viewer.likes}
            if-eq v0, v1, :likes
            const/4 v0, 0x1
            return v0
            :likes
            const/4 v0, 0x0
            return v0
        """,
    )
    rewriteStub(
        bridges, stub("likedViewer", listOf(OBJECT, LIST), OBJECT), 3,
        """
            check-cast p0, ${viewer.builder}
            new-instance v0, ${viewer.builder}
            sget-object v1, ${viewer.listSource}
            iget-object v2, p0, ${viewer.session}
            invoke-direct { v0, v1, v2 }, ${viewer.builder}-><init>($VIEWER_SOURCE$SESSION)V
            iget-object v1, p0, ${viewer.mediaId}
            iput-object v1, v0, ${viewer.mediaId}
            invoke-static { p1 }, $IMMUTABLE_LIST->copyOf($COLLECTION)$IMMUTABLE_LIST
            move-result-object v1
            iput-object v1, v0, ${viewer.mediaIds}
            return-object v0
        """,
    )
}
