/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.ailabel

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.direct.reels.chatViewerModulesPatch
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.feed.emptiedPageHeaderPatch
import app.morphe.patches.instagram.feed.filterParsedFeedItems
import app.morphe.patches.instagram.feed.findFeedItemHelper
import app.morphe.patches.instagram.feed.suggested.itemPost
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCreating
import app.morphe.patches.instagram.misc.extension.classesLoading
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.heldGetter
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.openedlink.openedLinkPatch
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.reels.cleanup.askForReelsPages
import app.morphe.patches.instagram.reels.live.ReelsItemInserts
import app.morphe.patches.instagram.reels.live.ReelsSingleInsert
import app.morphe.patches.instagram.reels.live.filterReelsItemInserts
import app.morphe.patches.instagram.reels.live.filterReelsSingleInserts
import app.morphe.patches.instagram.reels.live.findReelsItemInserts
import app.morphe.patches.instagram.reels.live.findReelsSingleInserts
import app.morphe.patches.instagram.reels.partnership.ReelsPageSites
import app.morphe.patches.instagram.reels.partnership.fillReelsItemMedia
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.instagram.reels.partnership.filterReelsPage
import app.morphe.patches.instagram.reels.partnership.findReelsPage
import app.morphe.patches.instagram.reels.partnership.isStaticStub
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
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Hide AI-labeled reels"
internal const val AI_LABELED_REELS = "$EXTENSION_PACKAGE/reels/AiLabeledReels;"
internal const val AI_PAGE_FILTER = "$AI_LABELED_REELS->page(Ljava/util/List;Ljava/lang/String;)Ljava/util/List;"
internal const val AI_ADDED_FILTER = "$AI_LABELED_REELS->added(Ljava/util/List;Ljava/lang/String;I)Ljava/util/List;"
internal const val AI_SINGLE_FILTER = "$AI_LABELED_REELS->single(Ljava/lang/Object;Ljava/lang/String;I)I"
internal const val AI_FEED_FILTER = "$AI_LABELED_REELS->feedItem(Ljava/lang/Object;)Ljava/lang/Object;"
internal const val AI_STORY_FILTER = "$AI_LABELED_REELS->story(Ljava/lang/Object;)I"

/** Instagram's story, one post of an account's stories as the tray and the viewer hold them. */
private const val STORY_ITEM = "Lcom/instagram/model/reels/ReelItem;"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"

/** The Media field holding a post's AI label, which Instagram's Reels subtitle and label type read. */
internal const val AI_LABEL_FIELD = "ai_label_info"

/** The label's flag saying to show its attribution label. Instagram shows the label only when it's TRUE. */
internal const val READS_LABEL_FIELD = "should_read_attribution_label"

/** The label's text. Instagram shows the label only when it isn't empty. */
internal const val LABEL_TEXT_FIELD = "attribution_label_text"

/** The type name Instagram's tree-backed AI label class answers. */
internal const val AI_LABEL_TYPE_NAME = "XDTAILabelInfo"

private const val OBJECT = "Ljava/lang/Object;"
private const val BOOLEAN = "Ljava/lang/Boolean;"
private const val STRING = "Ljava/lang/String;"
private const val LIST = "Ljava/util/List;"

/**
 * Leaves reels that carry Instagram's own AI label out of the Reels tab. Reels the user went to see
 * stay. In the default selection with its switch off: the label is Instagram's, and leaving those
 * reels out is the user's pick. Asked for in #174. Hide AI-labeled posts on Home, a switch under it,
 * takes the posts carrying the label out of Home and the posts Explore opens through the feed item
 * helper ([hideAiLabeledFeedPosts]), so the patch guards the header of a page that loses every post.
 * It also leaves the stories carrying the label out where Instagram builds an account's stories
 * ([hideAiLabeledStories]), and with Hide the Explore grid in the build, the grid's tiles carrying it.
 */
@Suppress("unused")
val hideAiLabeledReelsPatch = bytecodePatch(
    name = "Hide AI-labeled reels",
    description = "Leaves out reels that carry Instagram's own AI label. A reel without that label stays. " +
        "Starts off. Turn it on in HushGram settings > Reels.",
) {
    category("Reels")
    dependsOn(settingsPatch, instagramExtensionPatch, chatViewerModulesPatch, emptiedPageHeaderPatch, openedLinkPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("aiLabeledReels")
        val page = findReelsPage(PATCH)
        val label = findAiLabel()
        val inserts = findReelsItemInserts(PATCH, AI_LABELED_REELS)
        val singles = findReelsSingleInserts(inserts, PATCH, AI_LABELED_REELS)
        hideAiLabeledReels(page, label, inserts, singles)
        askForReelsPages(inserts, PATCH)
        hideAiLabeledFeedPosts()
        hideAiLabeledStories()
        enableStatus("aiLabeledReels")
    }
}

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * The post's AI label as the extension reads it: Media's [getter] for [AI_LABEL_FIELD], answering
 * the label interface [labelType], and the names [reads] and [text] that interface gives the
 * getters for [READS_LABEL_FIELD] and [LABEL_TEXT_FIELD].
 */
internal class AiLabelSites(val getter: Method, val labelType: String, val reads: String, val text: String)

/**
 * Finds how a post's AI label is read. Media keeps it in one getter, the one method taking nothing
 * that loads the Java hash of [AI_LABEL_FIELD], as Instagram's models read a field from the tree
 * the server sent. That getter answers an interface. Of the classes implementing it, the one whose
 * type name is [AI_LABEL_TYPE_NAME] reads the tree, and its getters for [READS_LABEL_FIELD] and
 * [LABEL_TEXT_FIELD] hold those fields' hashes. The interface declares both, so the extension
 * calls them through it and reads the label whichever class holds it.
 *
 * Fails before anything changes when any of it isn't there exactly once or isn't public.
 */
internal fun BytecodePatchContext.findAiLabel(): AiLabelSites {
    val media = classDefBy(MEDIA)
    val key = AI_LABEL_FIELD.hashCode()
    val getters = media.methods.filter { method ->
        method.parameterTypes.isEmpty() && !AccessFlags.STATIC.isSet(method.accessFlags) && method.loads(key)
    }
    // 458 keeps the label in Media's holder object (heldGetter writes the getter there).
    val getter = getters.singleOrNull() ?: heldGetter(MEDIA, AI_LABEL_FIELD).takeIf { getters.isEmpty() }
        ?: refuse("expected one getter on $MEDIA for $AI_LABEL_FIELD, found ${getters.map { it.name }}")
    if (!AccessFlags.PUBLIC.isSet(media.accessFlags) || !AccessFlags.PUBLIC.isSet(getter.accessFlags)) {
        refuse("$MEDIA->${getter.name} isn't public, so the extension can't reach it")
    }
    val labelType = getter.returnType
    val label = classDefByOrNull(labelType)
        ?: refuse("$MEDIA->${getter.name} answers $labelType, which isn't a class of the app")
    if (!AccessFlags.INTERFACE.isSet(label.accessFlags) || !AccessFlags.PUBLIC.isSet(label.accessFlags)) {
        refuse("$labelType, which $MEDIA->${getter.name} answers, isn't a public interface")
    }

    val named = classesLoadingString(AI_LABEL_TYPE_NAME).mapTo(HashSet()) { it.type }
    val trees = classesLoading(READS_LABEL_FIELD.hashCode().toLong())
        .filter { it.type in named && labelType in it.interfaces }
    val tree = trees.singleOrNull()
        ?: refuse("expected one $AI_LABEL_TYPE_NAME class implementing $labelType to read $READS_LABEL_FIELD, found ${trees.map { it.type }}")
    val reads = declaredGetter(tree, label, READS_LABEL_FIELD, BOOLEAN)
    val text = declaredGetter(tree, label, LABEL_TEXT_FIELD, STRING)

    val extension = classDefByOrNull(AI_LABELED_REELS) ?: refuse("the extension has no $AI_LABELED_REELS")
    if (extension.methods.none { it.isStaticStub("page", listOf(LIST, STRING), LIST) }) {
        refuse("the extension has no static page(List, String)List")
    }
    listOf("media" to OBJECT, "feedPost" to OBJECT, "labelInfo" to OBJECT, "readsLabel" to BOOLEAN, "labelText" to STRING)
        .filter { (stub, returns) -> extension.methods.none { it.isStaticStub(stub, listOf(OBJECT), returns) } }
        .forEach { (stub, returns) -> refuse("the extension has no static $stub(Object)$returns to fill") }

    return AiLabelSites(getter, labelType, reads, text)
}

/** The name of [tree]'s getter for [field] answering [returns], which the interface [label] has to declare. */
private fun declaredGetter(tree: ClassDef, label: ClassDef, field: String, returns: String): String {
    val key = field.hashCode()
    val getters = tree.methods.filter { method ->
        method.parameterTypes.isEmpty() && method.returnType == returns && !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.loads(key)
    }
    val getter = getters.singleOrNull()
        ?: refuse("expected one getter on ${tree.type} answering $returns for $field, found ${getters.map { it.name }}")
    if (label.methods.none { it.name == getter.name && it.parameterTypes.isEmpty() && it.returnType == returns }) {
        refuse("${label.type} doesn't declare ${getter.name}, the getter for $field")
    }
    return getter.name
}

/**
 * Fills the extension's four stubs, the item's post, the post's label and the label's two fields,
 * then hands each Reels page to [AI_PAGE_FILTER] where the page and its fallback meet, each list the
 * viewer's data source takes in to [AI_ADDED_FILTER] first thing, and each reel the Reels adapter
 * inserts on its own to [AI_SINGLE_FILTER]. The page filter keeps a page whole when every reel on it
 * would go, and the data source's filter takes those out once the viewer holds reels.
 */
internal fun BytecodePatchContext.hideAiLabeledReels(
    page: ReelsPageSites,
    label: AiLabelSites,
    inserts: ReelsItemInserts,
    singles: List<ReelsSingleInsert>,
) {
    fillAiLabelStubs(page, label)
    filterReelsPage(page, AI_PAGE_FILTER)
    filterReelsItemInserts(inserts, AI_ADDED_FILTER)
    filterReelsSingleInserts(inserts, singles, AI_SINGLE_FILTER)
}

/** Fills the extension's stubs that read a Reels item's post, the post's label and the label's two fields. */
internal fun BytecodePatchContext.fillAiLabelStubs(page: ReelsPageSites, label: AiLabelSites) {
    fillReelsItemMedia(AI_LABELED_REELS, page)
    fillStub(
        AI_LABELED_REELS, "labelInfo", OBJECT, 1,
        """
            check-cast p0, $MEDIA
            invoke-virtual { p0 }, $MEDIA->${label.getter.name}()${label.labelType}
            move-result-object p0
            return-object p0
        """,
    )
    fillStub(AI_LABELED_REELS, "readsLabel", BOOLEAN, 1, labelGetterBody(label.labelType, label.reads, BOOLEAN))
    fillStub(AI_LABELED_REELS, "labelText", STRING, 1, labelGetterBody(label.labelType, label.text, STRING))
}

/**
 * Fills the extension's feedPost stub to read a feed item's post, then passes each item Instagram's
 * feed item parse helper answers through [AI_FEED_FILTER], which answers null for a post carrying
 * the AI label while Hide AI-labeled posts on Home is on, by the label stubs [fillAiLabelStubs]
 * filled. The helper reads Home's pages, Home's store of the last run and the chain of posts Explore
 * opens, and every caller skips a null item. When the helper or its post field isn't there, the
 * Reels part stays and the build log says so.
 */
internal fun BytecodePatchContext.hideAiLabeledFeedPosts() {
    try {
        val (itemType, _) = findFeedItemHelper(PATCH, emptyList())
        val post = itemPost(itemType, PATCH)
        fillStub(
            AI_LABELED_REELS, "feedPost", OBJECT, 1,
            """
                check-cast p0, $itemType
                iget-object p0, p0, ${post.definingClass}->${post.name}:${post.type}
                return-object p0
            """,
        )
        filterParsedFeedItems(PATCH, AI_FEED_FILTER, emptyList())
    } catch (failure: PatchException) {
        patchLog.warning("${failure.message}. AI-labeled posts on Home and in Explore's posts stay.")
    }
}

/**
 * Where Instagram builds an account's stories from its posts: [method], the loop's cast of each post
 * to Media at [cast] into the register [media], and [leftOut], the first instruction of Instagram's
 * own block for a post it leaves out, which notes the post's time among the stories left out.
 */
internal class StoryLoop(val method: Method, val cast: Int, val media: Int, val leftOut: Int)

/**
 * Finds the loop where an account's stories are built from its posts: the one instance method
 * taking the session and answering a List, in a class making Instagram's story items, that casts
 * the post an iterator hands it to Media once, and adds a post's time, made a Long, to a list once.
 * That list is the stories left out, which Instagram reads after the loop so the ring's seen state
 * passes over them. Its block starts right after the goto ending the branch before it, reading the
 * post. 460 builds it in 04sp.A0j on 386614099.
 */
internal fun BytecodePatchContext.findStoryLoop(): StoryLoop {
    val media = MEDIA
    val found = classesCreating(STORY_ITEM).flatMap { it.methods }.mapNotNull { method ->
        if (AccessFlags.STATIC.isSet(method.accessFlags) || method.returnType != LIST) return@mapNotNull null
        if (method.parameterTypes.map(Any::toString) != listOf(USER_SESSION)) return@mapNotNull null
        storyLoopIn(method, media)
    }
    return found.singleOrNull()
        ?: refuse("expected one method building an account's stories from its posts, found ${found.map { "${it.method.definingClass}->${it.method.name}" }}")
}

/** [method]'s story loop over posts of type [media], or null when it has none, or two of a part. */
internal fun storyLoopIn(method: Method, media: String): StoryLoop? {
    val code = method.implementation?.instructions?.toList() ?: return null
    val casts = code.indices.filter { at ->
        at >= 2 && code[at].opcode == Opcode.CHECK_CAST && ((code[at] as ReferenceInstruction).reference as TypeReference).type == media &&
            code[at - 1].opcode == Opcode.MOVE_RESULT_OBJECT &&
            (code[at - 1] as OneRegisterInstruction).registerA == (code[at] as OneRegisterInstruction).registerA &&
            code[at - 2].calls("Ljava/util/Iterator;", "next", emptyList(), OBJECT)
    }
    val cast = casts.singleOrNull() ?: return null
    val post = (code[cast] as OneRegisterInstruction).registerA
    val times = code.indices.filter { at ->
        at + 2 < code.size && code[at].calls("Ljava/lang/Long;", "valueOf", listOf("J"), "Ljava/lang/Long;") &&
            code[at + 1].opcode == Opcode.MOVE_RESULT_OBJECT &&
            code[at + 2].calls(null, "add", listOf(OBJECT), "Z") &&
            (code[at + 2] as? FiveRegisterInstruction)?.let { it.registerCount == 2 && it.registerD == (code[at + 1] as OneRegisterInstruction).registerA } == true
    }
    val time = times.singleOrNull()?.takeIf { it > cast } ?: return null
    val goto = (time - 1 downTo cast + 1).firstOrNull { code[it].opcode in GOTOS } ?: return null
    if (post !in code[goto + 1].callRegisters()) return null
    return StoryLoop(method, cast, post, goto + 1)
}

/**
 * Hands each post the story loop [findStoryLoop] finds to [AI_STORY_FILTER] right after the loop
 * casts it, and on a yes jumps to Instagram's own block for a post it leaves out, so the story goes
 * the way one Instagram doesn't show goes and the ring's seen state stays right. The answer borrows a
 * register nothing reads after that point on either way. When the loop isn't there exactly, stories
 * stay and the build log says so.
 */
internal fun BytecodePatchContext.hideAiLabeledStories() {
    try {
        val story = AI_STORY_FILTER.substringAfter("->")
        if (classDefBy(AI_LABELED_REELS).methods.none { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == story }) {
            refuse("the extension has no static $story")
        }
        val method = mutable(findStoryLoop().method)
        val loop = storyLoopIn(method, MEDIA) ?: refuse("${method.definingClass}->${method.name} changed before the story hook went in")
        val at = loop.cast + 1
        if (at in method.jumpTargets()) refuse("${method.definingClass}->${method.name} jumps onto the step after its story cast")
        val answer = method.freeLocalsAt("$PATCH: story loop", at, 1, listOf(loop.leftOut), highest = 255).single()
        method.addInstructionsWithLabels(
            at,
            """
                invoke-static/range { v${loop.media} .. v${loop.media} }, $AI_STORY_FILTER
                move-result v$answer
                if-nez v$answer, :left
            """,
            ExternalLabel("left", method.getInstruction(loop.leftOut)),
        )
    } catch (failure: PatchException) {
        patchLog.warning("${failure.message}. AI-labeled stories stay.")
    }
}

private val GOTOS = setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)

/** Whether this invokes [name] on [owner] (any class for null) taking [parameters] and answering [returns]. */
private fun Instruction.calls(owner: String?, name: String, parameters: List<String>, returns: String): Boolean {
    // Only an invoke refers to a method; dexlib2's Opcode.name is the smali mnemonic.
    if (!opcode.name.startsWith("invoke")) return false
    val reference = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    return (owner == null || reference.definingClass == owner) && reference.name == name &&
        reference.parameterTypes.map(Any::toString) == parameters && reference.returnType == returns
}

/** The registers a call reads, in order. */
private fun Instruction.callRegisters(): List<Int> = when (this) {
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}

private fun BytecodePatchContext.mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
            it.returnType == method.returnType
    }

/** A stub's body that hands its argument, a label, to the interface's [getter] and answers what it reads. */
private fun labelGetterBody(labelType: String, getter: String, returns: String) = """
    check-cast p0, $labelType
    invoke-interface { p0 }, $labelType->$getter()$returns
    move-result-object p0
    return-object p0
"""

/** Whether this method loads [value] as a constant, as a model's getter loads its field's hash. */
private fun Method.loads(value: Int): Boolean = implementation?.instructions?.any {
    (it.opcode == Opcode.CONST || it.opcode == Opcode.CONST_16 || it.opcode == Opcode.CONST_HIGH16 || it.opcode == Opcode.CONST_4) &&
        (it as NarrowLiteralInstruction).narrowLiteral == value
} == true
