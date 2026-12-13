/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.savedswipe

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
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
import app.morphe.patches.instagram.misc.extension.poolAsks
import app.morphe.patches.instagram.misc.extension.pooledString
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val PATCH = "Swipe through saved reels"

/** The extension's side of Swipe through saved reels (#983). */
internal const val SAVED_REELS = "$EXTENSION_PACKAGE/reels/SavedReels;"
internal const val SAVED_REELS_OPENING = "$SAVED_REELS->opening(Ljava/lang/Object;)V"
internal const val SAVED_REELS_OPENED = "$SAVED_REELS->opened(Ljava/lang/Object;)Ljava/lang/Object;"

/**
 * A module name the factory building a feed post's Reels viewer loads (LX/0Mdx;->A00 on 386314341),
 * which only that factory, the source picker beside it and a few other pickers load.
 */
internal const val FACTORY_MODULE = "homecoming_friends"

/** The name of the viewer source the Saved reels tab opens its reels with. */
internal const val SAVED_TAB_SOURCE = "CLIPS_SAVED_TAB"

/** Where a contextual feed fragment's arguments hold the feed's network config. */
internal const val FEED_CONFIG_KEY = "contextual_feed_config"

/** The network config of the feed All posts and a collection's Saved posts open. Redex keeps the name. */
internal const val SAVED_FEED_CONFIG = "Lcom/instagram/save/contextualfeed/intf/SavedContextualFeedNetworkConfig;"

/** A saved collection, All posts included. Redex keeps the name. */
internal const val SAVED_COLLECTION = "Lcom/instagram/save/model/SavedCollection;"

/**
 * What the Reels viewer config's toString prints in front of the fields the saved viewer sets: the
 * reel it opens on, the collection it pages through, whether it pages through one, and pull to refresh.
 */
internal const val MEDIA_ID_LABEL = ", sourceMediaId="
internal const val ASSET_ID_LABEL = ", sourceAssetId="
internal const val ASSET_ENABLED_LABEL = ", sourceAssetEnabled="
internal const val PULL_TO_REFRESH_LABEL = ", pullToRefreshEnabled="

private const val FRAGMENT = "Landroidx/fragment/app/Fragment;"
private const val BUNDLE = "Landroid/os/Bundle;"
private const val SESSION = "Lcom/instagram/common/session/UserSession;"
private const val TEXT = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"
private const val BOXED_BOOLEAN = "Ljava/lang/Boolean;"

private val MOVES = setOf(
    Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16, Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16,
)
private val FIELD_READS = setOf(Opcode.IGET, Opcode.IGET_OBJECT, Opcode.IGET_BOOLEAN, Opcode.IGET_BYTE, Opcode.IGET_CHAR, Opcode.IGET_SHORT)
private val FIELD_WRITES = setOf(Opcode.IPUT, Opcode.IPUT_OBJECT, Opcode.IPUT_BOOLEAN, Opcode.IPUT_BYTE, Opcode.IPUT_CHAR, Opcode.IPUT_SHORT)

/**
 * Swipe through saved reels (#983). Saved > All posts and a collection's Saved posts open a feed of
 * the saved items, where a reel plays inline, and its Watch more reels, or a tap that opens it,
 * builds the Reels viewer like any feed post's: from SAVE_COLLECTION with the feed's ranking token, so
 * it starts on a reel Instagram picks and each swipe is another pick. With the switch on, that viewer
 * is built as the Saved reels tab's instead, on the reel that was tapped, paging through the
 * collection the feed shows and stopping at its last reel. A saved photo post already scrolls through
 * the collection's other saved items in that feed, so posts need nothing.
 *
 * Every feed post builds its viewer through one factory, which the patch hooks twice: at its start,
 * where the extension keeps the fragment it was handed (Redex reuses that register further on), and
 * where it answers the builder, which the extension can swap for a new one. The builder's source is
 * final, so the saved viewer is a new builder, made with the Saved reels tab's source, the old one's
 * session and reel, the collection's id, and pull to refresh off, as Instagram's Saved reels grid makes
 * it. In the default selection with its switch off: it changes where a swipe in Reels goes, so it's the
 * user's pick.
 */
@Suppress("unused")
val swipeSavedReelsPatch = bytecodePatch(
    name = "Swipe through saved reels",
    description = "A reel you open in Reels from your saved posts or a collection, with Watch more reels or a tap, " +
        "swipes through the reels you saved there instead of ones Instagram picks, and stops at the last one. " +
        "Starts off. Turn it on in HushGram settings > Reels.",
) {
    category("Interaction")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("savedReelsSwipe")
        val found = findSavedReelsOpen()
        hookSavedReelsOpen(found)
        enableStatus("savedReelsSwipe")
    }
}

private fun refuse(why: String): Nothing = throw PatchException("$PATCH: $why")

/**
 * What the patch reads and writes, each field a `class->name:type` reference. The feed's viewer
 * [factory] takes the fragment in register [fragment] and answers a [builder] at each of [returns].
 * The builder keeps where its viewer was opened in [source], the session in [session], the analytics
 * module in [module], the reel in [mediaId], the collection in [assetId], whether it pages through one
 * in [assetEnabled] and pull to refresh in [pullToRefresh]. [savedTab] is the Saved reels tab's
 * source. The fragment's arguments are read with [arguments], a field or a getter, and a saved feed
 * config's collection, [feedCollection], keeps its id in [collectionId] and its type in [collectionType].
 */
internal class SavedReelsOpen(
    val factory: Method,
    val fragment: Int,
    val returns: List<Int>,
    val builder: String,
    val source: String,
    val session: String,
    val module: String,
    val mediaId: String,
    val assetId: String,
    val assetEnabled: String,
    val pullToRefresh: String,
    val savedTab: String,
    val arguments: String,
    val argumentsGetter: Boolean,
    val feedCollection: String,
    val collectionId: String,
    val collectionType: String,
)

private fun isPublic(flags: Int) = AccessFlags.PUBLIC.isSet(flags)
private fun isStatic(flags: Int) = AccessFlags.STATIC.isSet(flags)

/**
 * Finds [SavedReelsOpen] before anything changes. The factory is the one method loading
 * [FACTORY_MODULE] that takes a fragment first and a [VIEWER_SOURCE], and answers a builder made from
 * a source and a session that builds the viewer's [VIEWER_CONFIG]. It's static up to 457 and a
 * method of a singleton from 458, where the fragment comes after `this`. The builder's fields the saved
 * viewer sets are the ones its build hands the config's constructor for the fields the config's
 * toString prints after [MEDIA_ID_LABEL], [ASSET_ID_LABEL], [ASSET_ENABLED_LABEL] and
 * [PULL_TO_REFRESH_LABEL]. Everything the extension's bridges touch is public. Fails when any of it
 * isn't so.
 */
internal fun BytecodePatchContext.findSavedReelsOpen(): SavedReelsOpen {
    val factories = classesLoadingString(FACTORY_MODULE).flatMap { it.methods }.filter { method ->
        method.implementation != null &&
            method.parameterTypes.firstOrNull()?.toString() == FRAGMENT &&
            method.parameterTypes.any { it.toString() == VIEWER_SOURCE } &&
            isViewerBuilder(method.returnType) && loadsString(method, FACTORY_MODULE)
    }
    val factory = factories.singleOrNull()
        ?: refuse("${factories.size} methods take a fragment first and a viewer source, load \"$FACTORY_MODULE\" and answer a Reels viewer's builder, not one")
    val where = "${factory.definingClass}->${factory.name}"
    val builder = factory.returnType
    val builderClass = classDefByOrNull(builder)!!
    if (!isPublic(builderClass.accessFlags)) refuse("$builder, the Reels viewer's builder, isn't public")
    val made = builderClass.methods.single { it.name == "<init>" && it.parameterTypes.map(Any::toString) == listOf(VIEWER_SOURCE, SESSION) }
    if (!isPublic(made.accessFlags)) refuse("$builder's constructor from a source and a session isn't public")

    fun builderField(type: String): String {
        val fields = builderClass.fields.filter { it.type == type && !isStatic(it.accessFlags) }
        val field = fields.singleOrNull() ?: refuse("$builder holds ${fields.size} $type fields, not one")
        if (!isPublic(field.accessFlags)) refuse("$builder->${field.name} isn't public")
        return "$builder->${field.name}:$type"
    }
    val source = builderField(VIEWER_SOURCE)
    val session = builderField(SESSION)

    val code = factory.code()
    val modules = code.indices.filter { at ->
        val asked = code[at].call()
        val kept = code.getOrNull(at + 2)?.field()
        asked != null && asked.name == "getModuleName" && asked.parameterTypes.isEmpty() && asked.returnType == TEXT &&
            code.getOrNull(at + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT && code[at + 2].opcode == Opcode.IPUT_OBJECT &&
            kept != null && kept.definingClass == builder && kept.type == TEXT &&
            (code[at + 2] as TwoRegisterInstruction).registerA == (code[at + 1] as OneRegisterInstruction).registerA
    }
    val module = modules.singleOrNull()?.let { code[it + 2].field()!! }
        ?: refuse("$where keeps a module's name in its builder ${modules.size} times, not once")
    if (!isPublic(builderClass.fields.single { it.name == module.name && it.type == module.type }.accessFlags)) {
        refuse("$builder->${module.name}, the viewer's module name, isn't public")
    }

    val reads = ConfigReads(this, builder)
    val mediaId = reads.builderField(MEDIA_ID_LABEL, TEXT)
    val assetId = reads.builderField(ASSET_ID_LABEL, TEXT)
    val assetEnabled = reads.builderField(ASSET_ENABLED_LABEL, BOXED_BOOLEAN)
    val pullToRefresh = reads.builderField(PULL_TO_REFRESH_LABEL, "Z")
    val set = listOf(mediaId, assetId, assetEnabled, pullToRefresh)
    if (set.toSet().size != set.size) refuse("the saved viewer's fields aren't four different fields of $builder: $set")
    set.forEach { field ->
        val name = field.substringAfter("->").substringBefore(':')
        val flags = builderClass.fields.single { it.name == name && it.type == field.substringAfter("->").substringAfter(':') }.accessFlags
        if (!isPublic(flags) || AccessFlags.FINAL.isSet(flags)) refuse("$builder->$name isn't public, or is final, so the saved viewer can't set it")
    }

    val sources = classDefByOrNull(VIEWER_SOURCE) ?: refuse("$VIEWER_SOURCE isn't in this build")
    val tabs = sources.fields.filter { isStatic(it.accessFlags) && it.type == VIEWER_SOURCE && enumConstantName(sources, it) == SAVED_TAB_SOURCE }
    val tab = tabs.singleOrNull() ?: refuse("$VIEWER_SOURCE has ${tabs.size} $SAVED_TAB_SOURCE constants, not one")
    if (!isPublic(tab.accessFlags)) refuse("$VIEWER_SOURCE->${tab.name}, $SAVED_TAB_SOURCE, isn't public")

    val fragmentClass = classDefByOrNull(FRAGMENT) ?: refuse("$FRAGMENT isn't in this build")
    val argumentsField = fragmentClass.fields.singleOrNull {
        it.name == "mArguments" && it.type == BUNDLE && !isStatic(it.accessFlags) && isPublic(it.accessFlags)
    }
    val getters = fragmentClass.methods.filter { method ->
        val body = method.code()
        method.parameterTypes.isEmpty() && method.returnType == BUNDLE && !isStatic(method.accessFlags) && isPublic(method.accessFlags) &&
            body.size == 2 && body[0].opcode == Opcode.IGET_OBJECT && "${body[0].field()}" == "$FRAGMENT->mArguments:$BUNDLE" &&
            body[1].opcode == Opcode.RETURN_OBJECT
    }
    val argumentsGetter = getters.singleOrNull() ?: getters.singleOrNull { it.name == "getArguments" }
    val arguments = when {
        argumentsField != null -> "$FRAGMENT->mArguments:$BUNDLE"
        argumentsGetter != null -> "$FRAGMENT->${argumentsGetter.name}()$BUNDLE"
        else -> refuse("$FRAGMENT has neither a public mArguments nor one public method answering it")
    }

    val feedClass = classDefByOrNull(SAVED_FEED_CONFIG) ?: refuse("$SAVED_FEED_CONFIG isn't in this build")
    val holders = feedClass.fields.filter { it.type == SAVED_COLLECTION && !isStatic(it.accessFlags) }
    val holder = holders.singleOrNull() ?: refuse("$SAVED_FEED_CONFIG holds ${holders.size} $SAVED_COLLECTION fields, not one")
    if (!isPublic(feedClass.accessFlags) || !isPublic(holder.accessFlags)) refuse("$SAVED_FEED_CONFIG or its ${holder.name} isn't public")
    val (collectionId, collectionType) = collectionFields()

    val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
    if (returns.isEmpty()) refuse("$where never answers its builder")
    returns.forEach { at ->
        if ((code[at] as OneRegisterInstruction).registerA > 255) refuse("$where answers from a register past v255")
    }
    if (0 in factory.jumpTargets()) refuse("$where jumps back to its first instruction")
    val tries = factory.implementation?.tryBlocks.orEmpty()
    if (tries.isNotEmpty()) {
        val address = IntArray(code.size + 1)
        code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
        returns.forEach { at ->
            if (tries.any { address[at] >= it.startCodeAddress && address[at] < it.startCodeAddress + it.codeUnitCount }) {
                refuse("$where answers its builder inside a try block, where the hook's call could reach Instagram's handler")
            }
        }
    }

    return SavedReelsOpen(
        factory = factory,
        fragment = factory.localRegisterCount() + if (isStatic(factory.accessFlags)) 0 else 1,
        returns = returns,
        builder = builder,
        source = source,
        session = session,
        module = "$module",
        mediaId = mediaId,
        assetId = assetId,
        assetEnabled = assetEnabled,
        pullToRefresh = pullToRefresh,
        savedTab = "$VIEWER_SOURCE->${tab.name}:$VIEWER_SOURCE",
        arguments = arguments,
        argumentsGetter = argumentsField == null,
        feedCollection = "$SAVED_FEED_CONFIG->${holder.name}:$SAVED_COLLECTION",
        collectionId = collectionId,
        collectionType = collectionType,
    )
}

/** Whether [type] is a Reels viewer's builder: made from a source and a session, it builds a [VIEWER_CONFIG]. */
private fun BytecodePatchContext.isViewerBuilder(type: String): Boolean {
    val kept = classDefByOrNull(type) ?: return false
    return kept.methods.any { it.name == "<init>" && it.parameterTypes.map(Any::toString) == listOf(VIEWER_SOURCE, SESSION) } &&
        kept.methods.any { it.parameterTypes.isEmpty() && it.returnType == VIEWER_CONFIG && !isStatic(it.accessFlags) && it.implementation != null }
}

/**
 * [SAVED_COLLECTION]'s id and type fields, as `class->name:type` references: the constructor taking
 * the type, an enum, and two texts keeps the first text as the id and the enum as the type (All posts
 * is made with ALL_MEDIA_AUTO_COLLECTION as both). Both public.
 */
private fun BytecodePatchContext.collectionFields(): Pair<String, String> {
    val collection = classDefByOrNull(SAVED_COLLECTION) ?: refuse("$SAVED_COLLECTION isn't in this build")
    if (!isPublic(collection.accessFlags)) refuse("$SAVED_COLLECTION isn't public")
    val makers = collection.methods.filter { method ->
        val parameters = method.parameterTypes.map(Any::toString)
        method.name == "<init>" && method.implementation != null && parameters.size == 3 && parameters[1] == TEXT && parameters[2] == TEXT &&
            classDefByOrNull(parameters[0])?.superclass == "Ljava/lang/Enum;"
    }
    val maker = makers.singleOrNull() ?: refuse("$SAVED_COLLECTION has ${makers.size} constructors from a type and two texts, not one")
    val code = maker.code()
    val self = maker.localRegisterCount()
    fun keeps(parameter: Int, what: String): String {
        val puts = code.indices.filter { at ->
            val put = code[at]
            put.opcode == Opcode.IPUT_OBJECT && put.field()?.definingClass == SAVED_COLLECTION &&
                origin(code, at, (put as TwoRegisterInstruction).registerA) == (-1 to self + parameter) &&
                origin(code, at, put.registerB) == (-1 to self)
        }
        val put = puts.singleOrNull() ?: refuse("$SAVED_COLLECTION's constructor keeps its $what ${puts.size} times, not once")
        val field = code[put].field()!!
        if (!isPublic(collection.fields.single { it.name == field.name && it.type == field.type }.accessFlags)) {
            refuse("$SAVED_COLLECTION->${field.name}, its $what, isn't public")
        }
        return "$field"
    }
    return keeps(2, "id") to keeps(1, "type")
}

/**
 * Where [register] at instruction [at] of [code] was last written, following copies back: the index
 * of that write and the register it wrote, or -1 and the register still holding it from the start
 * (a parameter). A straight walk back, which the callers check against the shape they expect.
 */
internal fun origin(code: List<Instruction>, at: Int, register: Int): Pair<Int, Int> {
    var held = register
    for (index in at - 1 downTo 0) {
        val instruction = code[index]
        if (!instruction.writes(held)) continue
        if (instruction.opcode in MOVES) {
            held = (instruction as TwoRegisterInstruction).registerB
            continue
        }
        return index to held
    }
    return -1 to held
}

/**
 * Reads which of [builder]'s fields becomes which field of the viewer's config: the builder's build
 * method hands every field to [VIEWER_CONFIG]'s constructor, which keeps each parameter in a field
 * its toString prints after a label. Anything not so goes to [fail], this patch's refusal unless a
 * caller names its own (Swipe through liked reels reads the same builder).
 */
internal class ConfigReads(
    private val context: BytecodePatchContext,
    private val builder: String,
    private val fail: (String) -> Nothing = ::refuse,
) {
    private val config = context.classDefByOrNull(VIEWER_CONFIG) ?: fail("$VIEWER_CONFIG isn't in this build")
    private val build = context.classDefByOrNull(builder)!!.methods.filter {
        it.parameterTypes.isEmpty() && it.returnType == VIEWER_CONFIG && !isStatic(it.accessFlags) && it.implementation != null
    }.singleOrNull() ?: fail("$builder doesn't have one method building a $VIEWER_CONFIG")
    private val buildCode = build.code()
    private val buildTargets by lazy { build.jumpTargets() }
    private val make = buildCode.indices.filter { at ->
        val made = buildCode[at].call()
        (buildCode[at].opcode == Opcode.INVOKE_DIRECT || buildCode[at].opcode == Opcode.INVOKE_DIRECT_RANGE) &&
            made?.definingClass == VIEWER_CONFIG && made.name == "<init>"
    }.singleOrNull() ?: fail("$builder->${build.name} doesn't make its $VIEWER_CONFIG once")
    private val constructor: Method = buildCode[make].call()!!.let { made ->
        config.methods.single { it.name == "<init>" && it.parameterTypes.map(Any::toString) == made.parameterTypes.map(Any::toString) }
    }
    private val constructorCode = constructor.code()
    private val self = constructor.localRegisterCount()
    private val text = config.methods.singleOrNull {
        it.name == "toString" && it.parameterTypes.isEmpty() && it.returnType == TEXT && !isStatic(it.accessFlags)
    } ?: fail("$VIEWER_CONFIG has no toString of its own")
    private val textCode = text.code()

    /** The builder field of [type] that becomes the config field printed after [label]. */
    fun builderField(label: String, type: String): String {
        val printed = printedField(label)
        val puts = constructorCode.indices.filter { constructorCode[it].opcode in FIELD_WRITES && "${constructorCode[it].field()}" == printed }
        val put = puts.singleOrNull() ?: fail("$VIEWER_CONFIG's constructor keeps $printed ${puts.size} times, not once")
        val (written, parameter) = origin(constructorCode, put, (constructorCode[put] as TwoRegisterInstruction).registerA)
        if (written >= 0 || parameter <= self) fail("$VIEWER_CONFIG keeps $printed from something other than a parameter")
        val handed = buildCode[make].arguments().getOrNull(parameter - self)
            ?: fail("$builder->${build.name} hands $VIEWER_CONFIG fewer arguments than its parameters")
        // Redex reuses a register for something else before filling it for the call (458's build hands
        // its reel list on through v25, an earlier boolean), so with more than one write the last
        // counts only when nothing jumps in between it and the call.
        val writes = (0 until make).filter { buildCode[it].writes(handed) }
        if (writes.isEmpty() || writes.size > 1 && buildTargets.any { it in writes.last() + 1..make }) {
            fail("$builder->${build.name} writes v$handed, which it hands on as $printed, ${writes.size} times, not once on the way to the call")
        }
        val (read, _) = origin(buildCode, make, handed)
        val field = buildCode.getOrNull(read)?.takeIf { it.opcode in FIELD_READS }?.field()
        if (field == null || field.definingClass != builder || field.type != type) {
            fail("$builder->${build.name} doesn't hand $VIEWER_CONFIG one of its own $type fields as $printed")
        }
        return "$field"
    }

    /** The config field its toString appends right after appending [label]. */
    private fun printedField(label: String): String {
        val pooled = poolAsks(textCode).filter { (at, number) ->
            context.pooledString((textCode[at] as ReferenceInstruction).reference as MethodReference, number) == label
        }.mapNotNull { (at, _) -> (at + 1).takeIf { textCode.getOrNull(it)?.opcode == Opcode.MOVE_RESULT_OBJECT } }
        val loads = textCode.indices.filter { ((textCode[it] as? ReferenceInstruction)?.reference as? StringReference)?.string == label } + pooled
        val load = loads.singleOrNull() ?: fail("$VIEWER_CONFIG->toString names \"$label\" ${loads.size} times, not once")
        val labelRegister = (textCode[load] as OneRegisterInstruction).registerA
        val appends = (load + 1 until textCode.size).filter { at ->
            textCode[at].opcode == Opcode.INVOKE_VIRTUAL && textCode[at].call()?.let { it.definingClass == "Ljava/lang/StringBuilder;" && it.name == "append" } == true
        }
        val labelAppend = appends.getOrNull(0)?.takeIf { (textCode[it] as FiveRegisterInstruction).registerD == labelRegister }
            ?: fail("$VIEWER_CONFIG->toString doesn't append \"$label\" right after loading it")
        val valueAppend = appends.getOrNull(1) ?: fail("$VIEWER_CONFIG->toString appends nothing after \"$label\"")
        if ((labelAppend + 1 until valueAppend).any { at -> textCode[at].opcode.let { it == Opcode.GOTO || it == Opcode.GOTO_16 || it == Opcode.GOTO_32 } }) {
            fail("$VIEWER_CONFIG->toString jumps between \"$label\" and its value")
        }
        val (read, _) = origin(textCode, valueAppend, (textCode[valueAppend] as FiveRegisterInstruction).registerD)
        val field = textCode.getOrNull(read)?.takeIf { it.opcode in FIELD_READS || it.opcode == Opcode.IGET_WIDE }?.field()
        if (field == null || field.definingClass != VIEWER_CONFIG) {
            fail("$VIEWER_CONFIG->toString doesn't print one of its own fields after \"$label\"")
        }
        return "$field"
    }
}

/**
 * Hands [SAVED_REELS_OPENING] the factory's fragment as it starts, and has [SAVED_REELS_OPENED] answer
 * in place of each builder it returns, cast back to the builder's class. Every jump onto a return lands
 * on the hook in front of it. Then writes the extension's bridges.
 */
internal fun BytecodePatchContext.hookSavedReelsOpen(found: SavedReelsOpen) {
    val factory = mutableClassDefBy(found.factory.definingClass).methods.single {
        it.name == found.factory.name && it.returnType == found.factory.returnType &&
            it.parameterTypes.map(Any::toString) == found.factory.parameterTypes.map(Any::toString)
    }
    val code = found.factory.code()
    for (at in found.returns.sortedDescending()) {
        val answer = (code[at] as OneRegisterInstruction).registerA
        factory.addInstructionsAtControlFlowLabel(
            at,
            """
                invoke-static/range { v$answer .. v$answer }, $SAVED_REELS_OPENED
                move-result-object v$answer
                check-cast v$answer, ${found.builder}
            """,
        )
    }
    factory.addInstructions(0, "invoke-static/range { v${found.fragment} .. v${found.fragment} }, $SAVED_REELS_OPENING")
    writeSavedReelsBridges(found)
}

/** Writes [SAVED_REELS]'s bridges reading the builder, the fragment's saved feed and building the saved viewer. */
private fun BytecodePatchContext.writeSavedReelsBridges(found: SavedReelsOpen) {
    val bridges = mutableClassDefBy(SAVED_REELS)
    fun stub(name: String, parameters: List<String>, returns: String) = bridges.methods.singleOrNull {
        it.name == name && it.parameterTypes.map(Any::toString) == parameters && it.returnType == returns &&
            isPublic(it.accessFlags) && isStatic(it.accessFlags)
    } ?: refuse("the extension has no public static $name bridge")
    val one = listOf(OBJECT)

    rewriteStub(
        bridges, stub("viewerSource", one, OBJECT), 0,
        """
            check-cast p0, ${found.builder}
            iget-object p0, p0, ${found.source}
            return-object p0
        """,
    )
    rewriteStub(
        bridges, stub("viewerModule", one, TEXT), 0,
        """
            check-cast p0, ${found.builder}
            iget-object p0, p0, ${found.module}
            return-object p0
        """,
    )
    val readArguments = if (found.argumentsGetter) {
        "invoke-virtual { p0 }, ${found.arguments}\n            move-result-object p0"
    } else {
        "iget-object p0, p0, ${found.arguments}"
    }
    // Answers an Object, so a fragment with no arguments and the argument read may meet at one return.
    rewriteStub(
        bridges, stub("feedConfig", one, OBJECT), 1,
        """
            check-cast p0, $FRAGMENT
            $readArguments
            if-eqz p0, :none
            const-string v0, "$FEED_CONFIG_KEY"
            invoke-virtual { p0, v0 }, Landroid/os/BaseBundle;->get(Ljava/lang/String;)Ljava/lang/Object;
            move-result-object p0
            :none
            return-object p0
        """,
    )
    fun collectionRead(name: String, returns: String, field: String) = rewriteStub(
        bridges, stub(name, one, returns), 1,
        """
            instance-of v0, p0, $SAVED_FEED_CONFIG
            if-eqz v0, :none
            check-cast p0, $SAVED_FEED_CONFIG
            iget-object p0, p0, ${found.feedCollection}
            if-eqz p0, :none
            iget-object p0, p0, $field
            return-object p0
            :none
            const/4 p0, 0x0
            return-object p0
        """,
    )
    collectionRead("collectionId", TEXT, found.collectionId)
    collectionRead("collectionType", OBJECT, found.collectionType)
    rewriteStub(
        bridges, stub("savedViewer", listOf(OBJECT, TEXT), OBJECT), 3,
        """
            check-cast p0, ${found.builder}
            new-instance v0, ${found.builder}
            sget-object v1, ${found.savedTab}
            iget-object v2, p0, ${found.session}
            invoke-direct { v0, v1, v2 }, ${found.builder}-><init>($VIEWER_SOURCE$SESSION)V
            iget-object v1, p0, ${found.mediaId}
            iput-object v1, v0, ${found.mediaId}
            iput-object p1, v0, ${found.assetId}
            sget-object v1, Ljava/lang/Boolean;->TRUE:Ljava/lang/Boolean;
            iput-object v1, v0, ${found.assetEnabled}
            const/4 v1, 0x0
            iput-boolean v1, v0, ${found.pullToRefresh}
            return-object v0
        """,
    )
}
