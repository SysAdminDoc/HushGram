/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.tray

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.pandoGetter
import app.morphe.patches.instagram.feed.requireOneKindField
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.poolAsks
import app.morphe.patches.instagram.misc.extension.pooledString
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.flags.FlagLoad
import app.morphe.patches.instagram.misc.flags.answerFlagLoads
import app.morphe.patches.instagram.misc.flags.findFlagLoads
import app.morphe.patches.instagram.misc.settings.EXTENSION_ROOT
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.instagram.reels.partnership.isStaticStub
import app.morphe.patches.instagram.stories.seen.userIdGetter
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import app.morphe.patches.instagram.misc.extension.modelUser

private const val PATCH = "Hide suggested stories"
internal const val HIDE_TRAY = "$EXTENSION_PACKAGE/stories/StoriesTray;->hideTray()Z"
/**
 * Asked where Instagram floats the tray over the feed, with why: yes while the tray is hidden or kept in the feed
 * (#357), and on a return while Keep your place in Home is on (#1163).
 */
internal const val FLOAT_TRAY = "$EXTENSION_PACKAGE/stories/StoriesTray;->keepTrayOutOfOverlay(Ljava/lang/String;)Z"
internal const val TRAY_FILTER = "$EXTENSION_PACKAGE/stories/StoriesTray;->filter(Ljava/lang/Object;)Ljava/lang/Object;"
internal const val TRAY_REMAINING_FILTER = "$EXTENSION_PACKAGE/stories/StoriesTray;->remaining(Ljava/util/ArrayList;)Ljava/util/ArrayList;"
/** Each live broadcast the tray parser reads goes past it: null while Hide lives in the Stories tray is on (#886). */
internal const val TRAY_LIVE_FILTER = "$EXTENSION_PACKAGE/stories/StoriesTray;->live(Ljava/lang/Object;)Ljava/lang/Object;"
private const val ARRAY_LIST = "Ljava/util/ArrayList;"
internal const val MUSIC_CARD = "$EXTENSION_PACKAGE/stories/StoriesTray;->musicCard(I)Z"

/**
 * The server flag that lets Instagram's Music for you card into the stories viewer: the
 * `is_enabled` parameter of the `ig_stories_music_midcard` config. On 451's 385713073 it's read
 * once, by a static check of the session, and the check is asked by the code that adds the card to
 * the viewer's list, which casts to the music midcard repository first. 452 renumbered it from
 * 451's 0x810cc0000146f1; its one static session check there is still asked by the code that
 * casts to the repository right after. 453 renumbered it again to 0x810c9b0001461a, still the one
 * static session check asked by the path that casts to the repository. 454 moved it to
 * 0x810c6600014620, read by 01hH.A00, which the same six places ask. 455 moved it to
 * 0x810c56000145f8, read by 00bM.A00 on 386113969, and 456 to 0x810c3e000145aa, read by 018d.A00
 * on 386214574.
 */
// 460 moved it from 459's 0x810bec0001440a.
internal const val MUSIC_CARD_FLAG = 0x810bc90001439dL

/** The name only the music midcard repository's constructor holds, which it gives its base class. */
internal const val MUSIC_CARD_REPOSITORY = "MusicMidcardRepository"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"

/** The trace name only the method adding Home's story tray row holds. */
internal const val TRAY_ROWS = "MainFeedStoryTrayBinderGroup.buildRowViewTypes"

/**
 * The tag of the overlay the floating tray helper moves the tray into, and the reason it logs when
 * that overlay is missing. Only its show method holds both.
 */
internal const val FLOATING_TRAY = "floating_tray_overlay_container"
internal const val FLOATING_TRAY_FAILED = "show_tray_fail_reason"

/** The floating tray show's parameters: the screen, the tray, why it's shown and a number. */
private val FLOATING_TRAY_SHOW = listOf("Landroid/view/View;", "Landroid/view/View;", "Ljava/lang/String;", "I")

/** Keys only the stories tray response's parser holds together; [TRAY_ITEMS] is the list of tray items. */
internal const val TRAY_ITEMS = "tray"
internal const val TRAY_TOKEN = "story_ranking_token"
internal const val TRAY_REMAINING = "remaining_reel_ids_to_fetch"

/** The kept interface every stories tray item implements. */
internal const val TRAY_ITEM_INTF = "Lcom/instagram/model/reels/ReelResponseItemIntf;"

/** The kept class of a stories tray item, which the stored tray keeps one of in each entry. */
internal const val TRAY_ITEM = "Lcom/instagram/model/reels/ReelResponseItem;"

/**
 * Instagram's store of the last stories tray it showed, kept on the phone item by item, which a
 * cold start reads back and shows before the network answers (#991). Its read is the one method of
 * the class loading [TRAY_CACHE_READ], and [TRAY_CACHE_FILTER] takes the list it reads.
 */
internal const val TRAY_CACHE = "Lcom/instagram/reels/store/responsecache/ReelResponseCache;"
internal const val TRAY_CACHE_READ = "ReelResponseCache.get"
internal const val TRAY_CACHE_FILTER = "$EXTENSION_PACKAGE/stories/StoriesTray;->stored(Ljava/util/List;)Ljava/util/List;"
private const val TRAY_CACHE_LIST = "Ljava/util/List;"

/**
 * The tray response's key for the accounts live right now, a list the parser reads next to the
 * tray items, each a broadcast implementing [TRAY_BROADCAST_INTF].
 */
internal const val TRAY_BROADCASTS = "broadcasts"
internal const val TRAY_BROADCAST_INTF = "Lcom/instagram/api/schemas/BroadcastIntf;"

/** The reel types of suggested tray items, which StoriesTray drops: an account to follow, its story, and a creator's story. */
internal val SUGGESTED_REELS = listOf("SUGGESTED_USER", "SUGGESTED_USER_REEL", "SUGGESTED_CREATOR_REEL")

/**
 * The reel types of the cards Instagram makes for the tray, which StoriesTray drops on their own
 * switches: a rewind, then memories, your week, the year in review, follow anniversaries and
 * birthdays, and the empty story state's cards of accounts to follow.
 */
internal val MADE_REELS = listOf(
    "HIGHLIGHT_REWIND_REEL", "MEMORY_REEL", "MY_WEEK_REEL", "END_OF_YEAR", "FOLLOW_VERSARIES", "BIRTHDAY_HIGHLIGHTS",
    "EMPTY_STORY_STATE_REEL",
)

/**
 * Asks [FLOAT_TRAY] first thing in the floating tray's show. It has no switch of its own: Hide suggested stories
 * names it for its tray switches (#357), Keep Home's top bar names it because a kept header never slides the
 * floating tray away (#677), and Keep your place in Home names it because a kept feed is the one Instagram floats
 * the tray over on a return (#1163). Declared before the patches naming it, which read it as they're built.
 */
internal val floatingTrayGuardPatch = bytecodePatch {
    dependsOn(settingsPatch, instagramExtensionPatch)

    execute {
        guardFloatingTray(findFloatingTrayShow())
    }
}

@Suppress("unused")
val hideSuggestedStoriesPatch = bytecodePatch(
    name = "Hide suggested stories",
    description = "Removes stories from accounts you don't follow from the row at the top of Home. More switches " +
        "hide rewinds, memories and stories you've watched, keep only verified or unverified accounts, or hide " +
        "the whole row. Starts on. " +
        "Turn it off in HushGram settings > Stories.",
) {
    category("Stories")
    dependsOn(settingsPatch, instagramExtensionPatch, floatingTrayGuardPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("storiesTray")
        requireStatusMethod(TRAY_MUTED_STATUS)
        requireStatusMethod(TRAY_PAGES_STATUS)
        guardTray(findTrayRowBuild())
        val parse = findTrayItemParse()
        val netegoCheck = findStoryNetegoCheck()
        val midcards = findStoryMidcards()
        val owner = findTrayOwnerOrWarn()
        val live = findTrayLiveParseOrWarn(parse.site)
        val watched = findWatchedTrayOrWarn()
        val muted = watched?.let { findReelMutedOrWarn(it.tray) }
        val ownerType = watched?.let { findReelOwnerTypeOrWarn(it.tray) }
        val viewerNext = findViewerNextReelOrWarn()
        val stored = findTrayCacheReadOrWarn()
        hookTrayParser(parse, findTrayRemaining(parse.site), live)
        stored?.let { filterStoredTray(it) }
        viewerNext?.let { hookViewerNextReel(it) }
        owner?.let { fillTrayOwnerStubs(it) }
        hideMusicCard()
        hideStorySuggestions(netegoCheck)
        hideStoryMidcards(midcards)
        watched?.let { hideWatchedStories(it) }
        hookTrayAccounts(muted, ownerType)
        enableStatus("storiesTray")
    }
}

/** Finds the Music for you card's flag reads with [findMusicCardReads] and has the extension answer each through [MUSIC_CARD]. */
internal fun BytecodePatchContext.hideMusicCard() {
    answerFlagLoads(findMusicCardReads().map { it to MUSIC_CARD })
}

/** The Music for you card's own check, the first of [findMusicCardReads]. */
internal fun BytecodePatchContext.findMusicCard(): FlagLoad = findMusicCardReads().first()

/**
 * Finds the reads of [MUSIC_CARD_FLAG], the card's own check first. The check has to be the flag's
 * own read, in a check taking the session and answering a boolean, and something calling that
 * check has to cast to the class built with the name [MUSIC_CARD_REPOSITORY]
 * ([musicCardRepositories]), since that's the card's own data. Up to 455 that check was the flag's
 * one read. 456 also copies the check into the two places the stories viewer filters its list of
 * items (ReelViewerFragment.A1g and 0MbB.A04 on 386214574), each reading the flag itself, so when
 * there's more than one read, exactly one has to be the session check and every other one has to
 * be handed that list first and nothing after it but flags (459 keeps one copy, ReelViewerFragment.A1W
 * on 386513489, handed a boolean too). Fails before anything changes when any of it isn't so, since that's an
 * update this patch hasn't seen.
 */
internal fun BytecodePatchContext.findMusicCardReads(): List<FlagLoad> {
    val flag = MUSIC_CARD_FLAG.toString(16)
    val repositories = musicCardRepositories()
    if (repositories.isEmpty()) refuse("no class holds $MUSIC_CARD_REPOSITORY, so $flag isn't the Music for you card's flag")
    val reads = findFlagLoads(PATCH, MUSIC_CARD_FLAG, "Z")
    val read = reads.singleOrNull() ?: reads.filter { it.parameters == listOf(USER_SESSION) && it.returnType == "Z" }.singleOrNull()
        ?.takeIf { check -> reads.all { it === check || it.handedTheViewersList() } }
        ?: refuse("expected one read of the Music for you card flag $flag, found ${reads.size}")
    val where = "${read.type}->${read.name}"
    if (read.shared) refuse("the read of $flag in $where is shared with another flag")
    if (read.parameters != listOf(USER_SESSION) || read.returnType != "Z") {
        refuse("$flag is read in $where(${read.parameters.joinToString("")})${read.returnType}, not in a check of the session")
    }
    val casts = classesCalling(read.type, read.name).filterNot { it.type.startsWith(EXTENSION_ROOT) }.any { classDef ->
        classDef.methods.any { method ->
            method.implementation?.instructions?.any {
                it.opcode == Opcode.CHECK_CAST && ((it as ReferenceInstruction).reference as TypeReference).type in repositories
            } == true
        }
    }
    if (!casts) refuse("nothing that asks $where casts to the class holding $MUSIC_CARD_REPOSITORY")
    return listOf(read) + reads.filter { it !== read }
}

/** A copy of the check in the stories viewer's filter: handed its list of items first, then flags only (459 adds one). */
private fun FlagLoad.handedTheViewersList(): Boolean =
    parameters.firstOrNull() == "Ljava/util/List;" && parameters.drop(1).all { it.length == 1 }

/**
 * The classes built with the name [MUSIC_CARD_REPOSITORY], which the repository hands its base
 * class: the class whose constructor holds it, as on 450, or the one class a static factory
 * holding it makes and answers, as 451's 385713073 builds `08KQ` in `0QbN.A00`. 452's 385810270
 * inlines the repository's constructor into its factory (`08PT.A00` builds `08PV`), which then
 * also makes the repository's own java.util lists and set, so those don't count.
 */
private fun BytecodePatchContext.musicCardRepositories(): Set<String> =
    classesHolding(MUSIC_CARD_REPOSITORY).filterNot { it.type.startsWith(EXTENSION_ROOT) }.flatMapTo(HashSet()) { holder ->
        holder.methods.filter { MUSIC_CARD_REPOSITORY in it.strings() }.mapNotNull { method ->
            val made = method.implementation?.instructions?.toList().orEmpty().mapNotNull { instruction ->
                ((instruction as? ReferenceInstruction)?.reference as? TypeReference)?.type?.takeIf { instruction.opcode == Opcode.NEW_INSTANCE }
            }.filterNot { it.startsWith("Ljava/util/") }.toSet()
            when {
                method.name == "<init>" -> holder.type
                AccessFlags.STATIC.isSet(method.accessFlags) && made == setOf(method.returnType) -> method.returnType
                else -> null
            }
        }
    }

/** A method by its class, name and parameter types. */
internal class MethodSite(val type: String, val name: String, val parameters: List<String>)

/**
 * Finds the one method holding [TRAY_ROWS]: the story tray binder group's row build, which adds
 * the tray's row to Home's list through the row builder it takes first. Fails when there isn't
 * exactly one, or it adds no row that way, since that's an update the patch hasn't seen.
 */
internal fun BytecodePatchContext.findTrayRowBuild(): MethodSite {
    val found = mutableListOf<Pair<String, Method>>()
    val holders = classesHolding(TRAY_ROWS).mapTo(HashSet()) { it.type }
    classDefForEach { classDef ->
        if (classDef.type !in holders || classDef.type.startsWith(EXTENSION_ROOT)) return@classDefForEach
        classDef.methods.forEach { method -> if (TRAY_ROWS in method.strings()) found += classDef.type to method }
    }
    val (type, method) = found.singleOrNull() ?: refuse("expected one method holding $TRAY_ROWS, found ${found.size}")
    val where = "$type->${method.name}"
    val builder = method.parameterTypes.firstOrNull()?.toString()
    if (method.returnType != "V" || builder == null) refuse("$where isn't a row build taking a row builder")
    val adds = method.implementation!!.instructions.count {
        it.opcode == Opcode.INVOKE_INTERFACE && it.methodReference()?.let { call ->
            call.definingClass == builder && call.parameterTypes.map(CharSequence::toString) == listOf("I") && call.returnType == "V"
        } == true
    }
    if (adds == 0) refuse("$where adds no row through $builder")
    val parameterRegisters = method.parameterTypes.sumOf { if (it == "J" || it == "D") 2 else 1 } + 1
    if (method.implementation!!.registerCount <= parameterRegisters) refuse("$where has no register of its own")
    return MethodSite(type, method.name, method.parameterTypes.map(CharSequence::toString))
}

/**
 * Finds the one method holding [FLOATING_TRAY] and [FLOATING_TRAY_FAILED]: the floating tray
 * helper's show. Coming back to Home mid-feed (from a story opened in DMs, say) or scrolling up
 * quickly, Instagram moves the tray into an overlay above the feed until it scrolls away, without
 * building its row again (#88). Fails when there isn't exactly one, it isn't an instance method
 * taking two views, a reason and a number, or it has no register of its own.
 */
internal fun BytecodePatchContext.findFloatingTrayShow(): MethodSite {
    val found = mutableListOf<Pair<String, Method>>()
    // Some 454 builds pool both strings, so the show asks a pool for them by number.
    val failing = classesLoadingString(FLOATING_TRAY_FAILED).mapTo(HashSet()) { it.type }
    classesLoadingString(FLOATING_TRAY).filter { it.type in failing && !it.type.startsWith(EXTENSION_ROOT) }.forEach { classDef ->
        classDef.methods.forEach { method ->
            // 454's Redex string pools, static (int)String methods, hold both too.
            val pool = AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "Ljava/lang/String;" &&
                method.parameterTypes.map(CharSequence::toString) == listOf("I")
            if (!pool && loadsString(method, FLOATING_TRAY) && loadsString(method, FLOATING_TRAY_FAILED)) found += classDef.type to method
        }
    }
    val (type, method) = found.singleOrNull()
        ?: refuse("expected one method holding $FLOATING_TRAY and $FLOATING_TRAY_FAILED, found ${found.size}")
    val where = "$type->${method.name}"
    val parameters = method.parameterTypes.map(CharSequence::toString)
    if (AccessFlags.STATIC.isSet(method.accessFlags) || method.returnType != "V" || parameters != FLOATING_TRAY_SHOW) {
        refuse("$where isn't a floating tray show taking two views, a reason and a number")
    }
    if (method.implementation!!.registerCount <= parameters.size + 1) refuse("$where has no register of its own")
    return MethodSite(type, method.name, parameters)
}

/** Asks [HIDE_TRAY] first thing in the method at [site], and on a yes returns before it shows the tray. */
internal fun BytecodePatchContext.guardTray(site: MethodSite) {
    mutableMethod(site).addInstructions(
        0,
        """
            invoke-static { }, $HIDE_TRAY
            move-result v0
            if-eqz v0, :show
            return-void
            :show
            nop
        """,
    )
}

/**
 * Asks [FLOAT_TRAY] first thing in the floating tray's show at [site] ([findFloatingTrayShow]), handing it the
 * show's reason, its third parameter ("warm_start" as you come back to Instagram, "in_session" on a quick scroll
 * up), and on a yes returns before it moves the tray. The reason is read at the method's entry, by a range call
 * so its register's number doesn't matter.
 */
internal fun BytecodePatchContext.guardFloatingTray(site: MethodSite) {
    mutableMethod(site).addInstructions(
        0,
        """
            invoke-static/range { p3 .. p3 }, $FLOAT_TRAY
            move-result v0
            if-eqz v0, :show
            return-void
            :show
            nop
        """,
    )
}

/** Where the tray parser reads one item: the parser method, and the index and register of the item's move-result. */
internal class TrayItemParse(val site: MethodSite, val moveResult: Int, val register: Int)

/**
 * Finds the one `unsafeParseFromJson` holding [TRAY_ITEMS], [TRAY_TOKEN] and [TRAY_REMAINING], and in
 * it the one read of an item between the [TRAY_ITEMS] key and the next key: a `parseFromJsonParser`
 * call on a parser whose items implement [TRAY_ITEM_INTF], its move-result-object, and a null test of
 * it, so a null item is skipped. Checks the item's reel type is an enum field the extension can read,
 * naming every kind a switch takes out.
 */
internal fun BytecodePatchContext.findTrayItemParse(): TrayItemParse {
    val found = mutableListOf<Pair<String, Method>>()
    val holders = classesHolding(TRAY_ITEMS, TRAY_TOKEN, TRAY_REMAINING).mapTo(HashSet()) { it.type }
    classDefForEach { classDef ->
        if (classDef.type !in holders || classDef.type.startsWith(EXTENSION_ROOT)) return@classDefForEach
        classDef.methods.forEach { method ->
            if (method.name != "unsafeParseFromJson") return@forEach
            val strings = method.strings()
            if (TRAY_ITEMS in strings && TRAY_TOKEN in strings && TRAY_REMAINING in strings) found += classDef.type to method
        }
    }
    val (type, method) = found.singleOrNull()
        ?: refuse("expected one stories tray parser holding $TRAY_ITEMS, $TRAY_TOKEN and $TRAY_REMAINING, found ${found.size}")
    val site = MethodSite(type, method.name, method.parameterTypes.map(CharSequence::toString))
    val (parse, item) = readUnderKey(site, method, TRAY_ITEMS, "tray item", TRAY_ITEM_INTF)
    requireOneKindField(PATCH, item, SUGGESTED_REELS + MADE_REELS)
    return parse
}

/**
 * In the tray parser at [site], the one read of a live broadcast between the [TRAY_BROADCASTS] key
 * and the next key: a `parseFromJsonParser` call on a parser whose items implement
 * [TRAY_BROADCAST_INTF], its move-result-object, and a null test of it, so a null broadcast is
 * skipped the way a null tray item is (#886).
 */
internal fun BytecodePatchContext.findTrayLiveParse(site: MethodSite): TrayItemParse {
    val method = classDefBy(site.type).methods.single {
        it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters
    }
    return readUnderKey(site, method, TRAY_BROADCASTS, "live broadcast", TRAY_BROADCAST_INTF).first
}

/** [findTrayLiveParse], or null with a warning: the patch goes in, and Hide lives in the Stories tray keeps every live. */
internal fun BytecodePatchContext.findTrayLiveParseOrWarn(site: MethodSite): TrayItemParse? = try {
    findTrayLiveParse(site)
} catch (moved: PatchException) {
    patchLog.warning("${moved.message}. Hide suggested stories goes in without Hide lives in the Stories tray.")
    null
}

/**
 * In [method] at [site], the one read of a [what] between the [key] and the next key, its
 * move-result-object and a null test of it, read through a parser singleton whose
 * `parseFromJsonParser` casts to one class implementing [intf]. Answers the read and that class.
 */
private fun BytecodePatchContext.readUnderKey(
    site: MethodSite,
    method: Method,
    key: String,
    what: String,
    intf: String,
): Pair<TrayItemParse, String> {
    val code = method.implementation!!.instructions.toList()
    val where = "${site.type}->${site.name}"
    val at = code.indexOfFirst { it.string() == key }
    if (at < 0) refuse("$where doesn't hold $key")
    val nextKey = (at + 1 until code.size).firstOrNull { code[it].string() != null } ?: code.size
    val reads = (at + 1 until nextKey).filter { code[it].methodReference()?.name == "parseFromJsonParser" }
    val read = reads.singleOrNull() ?: refuse("$where reads each $what ${reads.size} times, expected once")
    val result = code.getOrNull(read + 1)
    if (result?.opcode != Opcode.MOVE_RESULT_OBJECT) refuse("$where drops the $what it reads")
    val register = (result as OneRegisterInstruction).registerA
    val test = code.getOrNull(read + 2)
    if (test?.opcode != Opcode.IF_EQZ || (test as OneRegisterInstruction).registerA != register) {
        refuse("$where doesn't skip a $what that didn't parse")
    }

    val parser = (read - 3 until read).reversed().firstNotNullOfOrNull { index ->
        code.getOrNull(index)?.takeIf { it.opcode == Opcode.SGET_OBJECT }?.let { ((it as ReferenceInstruction).reference as FieldReference).type }
    } ?: refuse("$where reads each $what with no parser before the call")
    val casts = classDefBy(parser).methods.filter { it.name == "parseFromJsonParser" }.flatMap { m ->
        m.implementation?.instructions?.filter { it.opcode == Opcode.CHECK_CAST }
            ?.map { ((it as ReferenceInstruction).reference as TypeReference).type }.orEmpty()
    }.distinct()
    val item = casts.singleOrNull { classDefByOrNull(it)?.interfaces?.contains(intf) == true }
        ?: refuse("expected $parser to read one class implementing $intf, found $casts")
    return TrayItemParse(site, read + 1, register) to item
}

/** Where the tray parser reads the ids of the reels it fetches after the tray: the index and register of that read's move-result. */
internal class TrayRemainingRead(val site: MethodSite, val moveResult: Int, val register: Int)

/**
 * In the tray parser at [site], the one read of [TRAY_REMAINING]'s value between that key and the
 * next: a call answering an ArrayList, and its move-result-object. Fails when there isn't exactly
 * one, since then Stop loading stories and highlights would leave those reels to load.
 */
internal fun BytecodePatchContext.findTrayRemaining(site: MethodSite): TrayRemainingRead {
    val method = classDefBy(site.type).methods.single {
        it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters
    }
    val code = method.implementation!!.instructions.toList()
    val where = "${site.type}->${site.name}"
    val key = code.indexOfFirst { it.string() == TRAY_REMAINING }
    if (key < 0) refuse("$where doesn't hold $TRAY_REMAINING")
    val nextKey = (key + 1 until code.size).firstOrNull { code[it].string() != null } ?: code.size
    val reads = (key + 1 until nextKey).filter { code[it].methodReference()?.returnType == ARRAY_LIST }
    val read = reads.singleOrNull() ?: refuse("$where reads $TRAY_REMAINING ${reads.size} times, expected once")
    val result = code.getOrNull(read + 1)
    if (result?.opcode != Opcode.MOVE_RESULT_OBJECT) refuse("$where drops the reel ids it reads")
    return TrayRemainingRead(site, read + 1, (result as OneRegisterInstruction).registerA)
}

/** Passes the ids of the reels left to fetch through [TRAY_REMAINING_FILTER] right after the parser reads them. */
internal fun BytecodePatchContext.trimTrayRemaining(read: TrayRemainingRead) {
    val ids = read.register
    mutableMethod(read.site).addInstructions(
        read.moveResult + 1,
        """
            invoke-static/range { v$ids .. v$ids }, $TRAY_REMAINING_FILTER
            move-result-object v$ids
        """,
    )
}

/**
 * Every tray parser hook, [live]'s too when it was found, the later one first, so writing one
 * doesn't move where another goes.
 */
internal fun BytecodePatchContext.hookTrayParser(parse: TrayItemParse, remaining: TrayRemainingRead, live: TrayItemParse? = null) {
    val hooks = listOfNotNull<Pair<Int, () -> Unit>>(
        remaining.moveResult to { trimTrayRemaining(remaining) },
        parse.moveResult to { filterTrayItems(parse) },
        live?.let { found -> found.moveResult to { filterTrayLive(found) } },
    )
    hooks.sortedByDescending { it.first }.forEach { it.second() }
}

/** Passes each tray item through [TRAY_FILTER] right after the parser reads it, ahead of its null test. */
internal fun BytecodePatchContext.filterTrayItems(parse: TrayItemParse) = passTrayRead(parse, TRAY_FILTER)

/** Passes each live broadcast through [TRAY_LIVE_FILTER] right after the parser reads it, ahead of its null test (#886). */
internal fun BytecodePatchContext.filterTrayLive(parse: TrayItemParse) = passTrayRead(parse, TRAY_LIVE_FILTER)

private fun BytecodePatchContext.passTrayRead(parse: TrayItemParse, hook: String) {
    val item = parse.register
    mutableMethod(parse.site).addInstructions(
        parse.moveResult + 1,
        """
            invoke-static/range { v$item .. v$item }, $hook
            move-result-object v$item
        """,
    )
}

/** Where the stored tray's read hands back what it read: the read, and the index and register of its one cast to a List. */
internal class TrayCacheRead(val site: MethodSite, val cast: Int, val register: Int)

/**
 * Finds the read of the stories tray Instagram stores on the phone: the one method of [TRAY_CACHE]
 * loading [TRAY_CACHE_READ], and in it the one cast of what it read to a List, which the read
 * reaches both when the store answers at once and when it resumes after waiting. Checks nothing
 * jumps in right after the cast, where the hook goes, and that the store keeps each item in an
 * entry built from the item and a time, with one field the extension reads it from. That field and
 * the entry's constructor are typed [TRAY_ITEM] up to 457 and [TRAY_ITEM_INTF] on 458 (LX/02r8;
 * there), and the extension's StoriesTray reads either.
 */
internal fun BytecodePatchContext.findTrayCacheRead(): TrayCacheRead {
    val cache = classDefByOrNull(TRAY_CACHE) ?: refuse("there's no $TRAY_CACHE")
    val reads = cache.methods.filter { loadsString(it, TRAY_CACHE_READ) }
    val method = reads.singleOrNull() ?: refuse("expected one method of $TRAY_CACHE loading $TRAY_CACHE_READ, found ${reads.size}")
    val where = "$TRAY_CACHE->${method.name}"
    val code = method.implementation!!.instructions.toList()
    if (code.any { it.methodReference()?.signature() == TRAY_CACHE_FILTER }) refuse("$where already calls $TRAY_CACHE_FILTER")
    val casts = code.indices.filter { at ->
        code[at].opcode == Opcode.CHECK_CAST && ((code[at] as ReferenceInstruction).reference as TypeReference).type == TRAY_CACHE_LIST
    }
    val cast = casts.singleOrNull() ?: refuse("$where casts what it read to a List ${casts.size} times, expected once")
    val flow = ControlFlow.of(method)
    if (code.indices.any { (it != cast && cast + 1 in flow.normal[it]) || cast + 1 in flow.exceptional[it] }) {
        refuse("$where jumps in right after its cast to a List")
    }

    val kept = setOf(TRAY_ITEM, TRAY_ITEM_INTF)
    val entries = cache.methods.flatMap { m ->
        m.implementation?.instructions?.mapNotNull { instruction ->
            instruction.methodReference()?.takeIf {
                val taken = it.parameterTypes.map(CharSequence::toString)
                it.name == "<init>" && taken.size == 2 && taken[0] in kept && taken[1] == "J"
            }?.definingClass
        } ?: emptyList()
    }.distinct()
    val entry = entries.singleOrNull() ?: refuse("$TRAY_CACHE stores its items in ${entries.size} kinds of entry, expected one")
    val items = classDefByOrNull(entry)?.fields?.count { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type in kept }
    if (items != 1) refuse("$entry holds ${items ?: "no"} fields of $TRAY_ITEM or $TRAY_ITEM_INTF, expected one")
    return TrayCacheRead(MethodSite(TRAY_CACHE, method.name, method.parameterTypes.map(CharSequence::toString)), cast, (code[cast] as OneRegisterInstruction).registerA)
}

/** [findTrayCacheRead], or null with a warning: the patch goes in, and a stored tray shows as Instagram kept it. */
internal fun BytecodePatchContext.findTrayCacheReadOrWarn(): TrayCacheRead? = try {
    findTrayCacheRead()
} catch (moved: PatchException) {
    patchLog.warning("${moved.message}. Hide suggested stories goes in without filtering the tray stored on the phone.")
    null
}

/** Passes the list the stored tray's read hands back through [TRAY_CACHE_FILTER] right after its cast to a List (#991). */
internal fun BytecodePatchContext.filterStoredTray(read: TrayCacheRead) {
    val list = read.register
    mutableMethod(read.site).addInstructions(
        read.cast + 1,
        """
            invoke-static/range { v$list .. v$list }, $TRAY_CACHE_FILTER
            move-result-object v$list
        """,
    )
}

private val BytecodePatchContext.TRAY_USER: String get() = modelUser
private const val STORIES_TRAY = "$EXTENSION_PACKAGE/stories/StoriesTray;"

/**
 * What Filter the Stories tray by verified accounts reads (#340): [owner], the tray item
 * interface's getter of the account whose story it is, and that User's [verified] getter (the
 * `is_verified` field) and [id] getter. All public, so the extension's stubs can call them.
 */
internal class TrayOwner(val owner: Method, val verified: Method, val id: Method)

/**
 * Finds [TrayOwner]: the one no-argument User getter [TRAY_ITEM_INTF] declares (452.1's Dy7, which
 * both tray item classes answer), User's Boolean getter of `is_verified`, and its id getter.
 */
internal fun BytecodePatchContext.findTrayOwner(): TrayOwner {
    val items = classDefByOrNull(TRAY_ITEM_INTF) ?: refuse("$TRAY_ITEM_INTF isn't present")
    if (!AccessFlags.PUBLIC.isSet(items.accessFlags)) refuse("$TRAY_ITEM_INTF isn't public")
    val owners = items.methods.filter { it.parameterTypes.isEmpty() && it.returnType == TRAY_USER }
    val owner = owners.singleOrNull() ?: refuse("expected $TRAY_ITEM_INTF to declare one User getter, found ${owners.size}")
    val user = classDefByOrNull(TRAY_USER) ?: refuse("the User model isn't present")
    val verified = pandoGetter(PATCH, TRAY_USER, "is_verified", "Ljava/lang/Boolean;")
    if (!AccessFlags.PUBLIC.isSet(user.accessFlags) || !AccessFlags.PUBLIC.isSet(verified.accessFlags)) {
        refuse("$TRAY_USER->${verified.name} isn't public, so the extension can't reach it")
    }
    return TrayOwner(owner, verified, userIdGetter(::refuse))
}

/** [findTrayOwner], or null with a warning: the patch goes in, and the verified filter keeps every story. */
internal fun BytecodePatchContext.findTrayOwnerOrWarn(): TrayOwner? = try {
    findTrayOwner()
} catch (moved: PatchException) {
    patchLog.warning("${moved.message}. Hide suggested stories goes in without Filter the Stories tray by verified accounts.")
    null
}

/** Writes StoriesTray's trayOwner, userVerified and userId stubs to call [found]'s getters. */
internal fun BytecodePatchContext.fillTrayOwnerStubs(found: TrayOwner) {
    val tray = mutableClassDefBy(STORIES_TRAY)
    val reads = listOf(
        Triple("trayOwner", TRAY_ITEM_INTF, found.owner),
        Triple("userVerified", TRAY_USER, found.verified),
        Triple("userId", TRAY_USER, found.id),
    )
    // Every stub is checked before any is written.
    val stubs = reads.map { (name, _, getter) ->
        tray.methods.singleOrNull {
            it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == getter.returnType.let { type ->
                if (type == TRAY_USER) "Ljava/lang/Object;" else type
            } && it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Object;")
        } ?: refuse("$STORIES_TRAY has no static $name(Object)")
    }
    for ((stub, read) in stubs.zip(reads)) {
        val (_, type, getter) = read
        val invoke = if (type == TRAY_ITEM_INTF) "invoke-interface" else "invoke-virtual"
        stub.addInstructions(
            0,
            """
                check-cast p0, $type
                $invoke { p0 }, $type->${getter.name}()${getter.returnType}
                move-result-object p0
                return-object p0
            """,
        )
    }
}

/** The mark the story viewer's next-page step logs where it closes on a reel with no stories (#991). */
internal const val VIEWER_SUGGESTED_STOP = "next_reel_suggested_user_forward"

/** Asked where the story viewer's next-page step gives up on the next reel: a later reel's index to go on to, or -1 (#991). */
internal const val VIEWER_NEXT_REEL = "$EXTENSION_PACKAGE/stories/StoriesTray;->nextReel(Ljava/lang/Object;I)I"

private const val VIEWER_OBJECT = "Ljava/lang/Object;"

/**
 * Where the story viewer's next-page step gives up on the next reel in its list (#991). In [site],
 * both of its checks of that reel jump to the close block at [close]: the reel is missing, or
 * [empty] on the reel's [model] says it's a suggested account's with no stories. They jump past
 * the step on to that reel at [advance]. [viewer] holds the viewer, [next] the next reel's index,
 * [reel] the reel, and [scratch] nothing either place reads. [list] is the viewer's list of reels,
 * which [count] and [reelAt] read, each called through [countCall] and [reelAtCall].
 */
internal class ViewerNextReel(
    val site: MethodSite,
    val close: Int,
    val advance: Int,
    val viewer: Int,
    val next: Int,
    val reel: Int,
    val scratch: Int,
    val list: FieldReference,
    val count: MethodReference,
    val countCall: String,
    val reelAt: MethodReference,
    val reelAtCall: String,
    val model: FieldReference,
    val empty: MethodReference,
    val emptyCall: String,
)

/**
 * Finds [ViewerNextReel] in the one instance (boolean)void method holding [VIEWER_SUGGESTED_STOP]:
 * ReelViewerFragment.F6Z, its nextPage, on 457. There it reads the reel after the one showing from
 * its list (A2G's DFR), and when that's null or a suggested account's reel with no stories
 * (01bQ.A0b's A1K), logs the mark and closes the viewer, reels after it or not. Fails when the
 * checks, the close or the registers aren't as on 457, or the extension can't reach what it reads.
 */
internal fun BytecodePatchContext.findViewerNextReel(): ViewerNextReel {
    val steps = classesLoadingString(VIEWER_SUGGESTED_STOP).filterNot { it.type.startsWith(EXTENSION_ROOT) }.flatMap { classDef ->
        classDef.methods.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.implementation != null && method.returnType == "V" &&
                method.parameterTypes.map(CharSequence::toString) == listOf("Z") && loadsString(method, VIEWER_SUGGESTED_STOP)
        }
    }
    val method = steps.singleOrNull() ?: refuse("expected one story viewer next-page step holding $VIEWER_SUGGESTED_STOP, found ${steps.size}")
    val where = "${method.definingClass}->${method.name}"
    val code = method.implementation!!.instructions.toList()
    if (code.any { it.methodReference()?.signature() == VIEWER_NEXT_REEL }) refuse("$where already calls $VIEWER_NEXT_REEL")
    val stop = code.indexOfFirst { it.string() == VIEWER_SUGGESTED_STOP }.takeIf { it >= 0 }
        ?: poolAsks(code).firstOrNull { (at, number) ->
            pooledString((code[at] as ReferenceInstruction).reference as MethodReference, number) == VIEWER_SUGGESTED_STOP
        }?.first
        ?: refuse("$where doesn't load $VIEWER_SUGGESTED_STOP")
    val flow = ControlFlow.of(method)
    fun branch(at: Int): Int? = if (code[at] is OffsetInstruction) flow.normal[at].firstOrNull() else null

    // The list's (int) read, the reel's null test, the reel's model, its (no stories) check, and a yes past the step.
    fun closeOf(at: Int): Int? {
        val read = code[at]
        val call = read.methodReference() ?: return null
        if (read.opcode != Opcode.INVOKE_INTERFACE && read.opcode != Opcode.INVOKE_VIRTUAL) return null
        if (call.parameterTypes.map(CharSequence::toString) != listOf("I") || !call.returnType.startsWith("L")) return null
        val reel = (code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction)?.registerA ?: return null
        val missing = code.getOrNull(at + 2)?.takeIf { it.opcode == Opcode.IF_EQZ } as? OneRegisterInstruction ?: return null
        val model = code.getOrNull(at + 3)?.takeIf { it.opcode == Opcode.IGET_OBJECT } as? TwoRegisterInstruction ?: return null
        val asked = code.getOrNull(at + 4)?.takeIf { it.opcode == Opcode.INVOKE_VIRTUAL || it.opcode == Opcode.INVOKE_INTERFACE } ?: return null
        val answer = code.getOrNull(at + 5)?.takeIf { it.opcode == Opcode.MOVE_RESULT } as? OneRegisterInstruction ?: return null
        val empty = code.getOrNull(at + 6)?.takeIf { it.opcode == Opcode.IF_NEZ } as? OneRegisterInstruction ?: return null
        val field = (model as ReferenceInstruction).reference as FieldReference
        val check = asked.methodReference() ?: return null
        if (missing.registerA != reel || model.registerB != reel || field.definingClass != call.returnType) return null
        if (check.definingClass != field.type || check.parameterTypes.isNotEmpty() || check.returnType != "Z") return null
        val checked = asked as FiveRegisterInstruction
        if (checked.registerCount != 1 || checked.registerC != model.registerA || answer.registerA != empty.registerA) return null
        val close = branch(at + 2) ?: return null
        return close.takeIf { branch(at + 6) == it }
    }
    val reads = (0 until stop).filter { closeOf(it) != null }
    val at = reads.singleOrNull() ?: refuse("expected $where to check its next reel once before $VIEWER_SUGGESTED_STOP, found ${reads.size}")
    val close = closeOf(at)!!
    val advance = at + 7
    if (close <= advance || close > stop) refuse("$where's checks of its next reel don't jump to the close holding $VIEWER_SUGGESTED_STOP")
    if (code[close - 1].opcode.canContinue()) refuse("$where runs on into its close from the instruction above it")
    if (code.indices.filter { close in flow.normal[it] } != listOf(at + 2, at + 6) || flow.exceptional.any { close in it }) {
        refuse("$where reaches its close from somewhere other than its two checks of the next reel")
    }

    // The viewer stays in this, which nothing writes over; the list is a field of it read into the call's first register.
    val read = code[at] as FiveRegisterInstruction
    if (read.registerCount != 2) refuse("$where reads its next reel with ${read.registerCount} registers")
    val viewer = method.implementation!!.registerCount - 2
    val writesViewer = code.any { instruction ->
        val first = (instruction as? OneRegisterInstruction)?.registerA
        instruction.opcode.setsRegister() && first != null && (first == viewer || (instruction.opcode.setsWideRegister() && first + 1 == viewer))
    }
    if (writesViewer) refuse("$where writes over the register holding the viewer")
    val next = read.registerD
    val reel = (code[at + 1] as OneRegisterInstruction).registerA
    val written = listOf(at + 3, at + 5).map { (code[it] as OneRegisterInstruction).registerA }
    if (next == reel || next in written || reel in written) refuse("$where reuses the next reel's index or the reel before going on to it")
    if (maxOf(viewer, next, reel) > 15) refuse("$where keeps the viewer, the next index or the reel above v15")
    val landings = code.indices.flatMap { from -> flow.normal[from].filter { it != from + 1 } }.toSet()
    val loadAt = (at - 1 downTo 0).firstOrNull { index ->
        code[index].opcode.setsRegister() && (code[index] as? OneRegisterInstruction)?.registerA == read.registerC
    }
    val load = loadAt?.let { code[it] } as? TwoRegisterInstruction
    if (loadAt == null || load == null || load.opcode != Opcode.IGET_OBJECT || load.registerB != viewer || (loadAt + 1..at).any { it in landings }) {
        refuse("$where doesn't read its next reel from a list the viewer holds")
    }
    val list = (load as ReferenceInstruction).reference as FieldReference
    val reelAt = code[at].methodReference()!!
    val counts = code.filter { it.opcode == Opcode.INVOKE_INTERFACE || it.opcode == Opcode.INVOKE_VIRTUAL }.mapNotNull { instruction ->
        instruction.methodReference()?.takeIf { it.definingClass == list.type && it.parameterTypes.isEmpty() && it.returnType == "I" }
            ?.let { instruction.opcode to it }
    }.distinctBy { it.second.signature() }
    val (countOpcode, count) = counts.singleOrNull() ?: refuse("expected $where to count its reels through one call on ${list.type}, found ${counts.size}")
    val model = (code[at + 3] as ReferenceInstruction).reference as FieldReference
    val empty = code[at + 4].methodReference()!!

    // The extension's stubs read the list, the reel's model and its check, so all of them have to be public.
    fun publicClass(type: String) = classDefByOrNull(type)?.let { AccessFlags.PUBLIC.isSet(it.accessFlags) } == true
    fun publicField(field: FieldReference) = classDefByOrNull(field.definingClass)?.fields?.any {
        it.name == field.name && it.type == field.type && AccessFlags.PUBLIC.isSet(it.accessFlags)
    } == true
    fun publicMethod(call: MethodReference) = classDefByOrNull(call.definingClass)?.methods?.any {
        it.name == call.name && it.returnType == call.returnType && AccessFlags.PUBLIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(CharSequence::toString) == call.parameterTypes.map(CharSequence::toString)
    } == true
    val unreachable = listOfNotNull(
        list.definingClass.takeUnless { publicClass(it) },
        "${list.definingClass}->${list.name}".takeUnless { publicField(list) },
        count.signature().takeUnless { publicClass(count.definingClass) && publicMethod(count) },
        reelAt.signature().takeUnless { publicClass(reelAt.definingClass) && publicMethod(reelAt) },
        model.definingClass.takeUnless { publicClass(it) },
        "${model.definingClass}->${model.name}".takeUnless { publicField(model) },
        empty.signature().takeUnless { publicClass(empty.definingClass) && publicMethod(empty) },
    )
    if (unreachable.isNotEmpty()) refuse("the extension can't reach ${unreachable.joinToString()}")
    val tray = classDefByOrNull(STORIES_TRAY) ?: refuse("the extension has no $STORIES_TRAY")
    val stubs = listOf(
        Triple("viewerReelCount", listOf(VIEWER_OBJECT), "I"),
        Triple("viewerReelAt", listOf(VIEWER_OBJECT, "I"), VIEWER_OBJECT),
        Triple("emptySuggestedReel", listOf(VIEWER_OBJECT), "Z"),
    )
    for ((name, parameters, returns) in stubs) {
        if (tray.methods.none { it.isStaticStub(name, parameters, returns) }) refuse("$STORIES_TRAY has no static $name")
    }
    if (tray.methods.none { it.isStaticStub("nextReel", listOf(VIEWER_OBJECT, "I"), "I") && AccessFlags.PUBLIC.isSet(it.accessFlags) }) {
        refuse("$STORIES_TRAY has no public static nextReel(Object, int)")
    }

    val scratch = method.freeLocalsAt(PATCH, close, 1, listOf(advance), except = listOf(viewer, next, reel)).single()
    return ViewerNextReel(
        MethodSite(method.definingClass, method.name, listOf("Z")), close, advance, viewer, next, reel, scratch,
        list, count, invokeOf(countOpcode), reelAt, invokeOf(code[at].opcode), model, empty, invokeOf(code[at + 4].opcode),
    )
}

/** [findViewerNextReel], or null with a warning: the patch goes in, and the story viewer closes on reels with no stories as Instagram has it. */
internal fun BytecodePatchContext.findViewerNextReelOrWarn(): ViewerNextReel? = try {
    findViewerNextReel()
} catch (moved: PatchException) {
    patchLog.warning("${moved.message}. Hide suggested stories goes in without going past reels with no stories in the story viewer.")
    null
}

/**
 * Fills StoriesTray's viewer stubs, then asks [VIEWER_NEXT_REEL] at the close [found] names, on its
 * own label, so both checks land on the ask. An index back reads that reel from the list into the
 * reel's register, the index into the next one's, and goes on to it through Instagram's own step;
 * -1, or no reel there, closes as before.
 */
internal fun BytecodePatchContext.hookViewerNextReel(found: ViewerNextReel) {
    fillViewerReelStubs(found)
    val method = mutableMethod(found.site)
    val list = found.list.text()
    method.addInstructionsAtControlFlowLabel(
        found.close,
        """
            invoke-static { v${found.viewer}, v${found.next} }, $VIEWER_NEXT_REEL
            move-result v${found.scratch}
            if-ltz v${found.scratch}, :stock
            move v${found.next}, v${found.scratch}
            iget-object v${found.scratch}, v${found.viewer}, $list
            if-eqz v${found.scratch}, :stock
            ${found.reelAtCall} { v${found.scratch}, v${found.next} }, ${found.reelAt.signature()}
            move-result-object v${found.reel}
            if-nez v${found.reel}, :advance
            :stock
            nop
        """,
        ExternalLabel("advance", method.getInstruction(found.advance)),
    )
}

/** Writes StoriesTray's viewerReelCount, viewerReelAt and emptySuggestedReel to read what [found] names. */
private fun BytecodePatchContext.fillViewerReelStubs(found: ViewerNextReel) {
    val viewer = found.list.definingClass
    val list = found.list.text()
    val reel = found.model.definingClass
    fillStub(
        STORIES_TRAY, "viewerReelCount", "I", 2,
        """
            instance-of v0, p0, $viewer
            if-eqz v0, :none
            check-cast p0, $viewer
            iget-object v0, p0, $list
            if-eqz v0, :none
            ${found.countCall} { v0 }, ${found.count.signature()}
            move-result v0
            return v0
            :none
            const/4 v0, 0x0
            return v0
        """,
    )
    fillStub(
        STORIES_TRAY, "viewerReelAt", VIEWER_OBJECT, 3,
        """
            instance-of v0, p0, $viewer
            if-eqz v0, :none
            check-cast p0, $viewer
            iget-object v0, p0, $list
            if-eqz v0, :none
            ${found.reelAtCall} { v0, p1 }, ${found.reelAt.signature()}
            move-result-object v0
            return-object v0
            :none
            const/4 v0, 0x0
            return-object v0
        """,
        listOf(VIEWER_OBJECT, "I"),
    )
    fillStub(
        STORIES_TRAY, "emptySuggestedReel", "Z", 2,
        """
            instance-of v0, p0, $reel
            if-eqz v0, :no
            check-cast p0, $reel
            iget-object v0, p0, ${found.model.text()}
            if-eqz v0, :no
            ${found.emptyCall} { v0 }, ${found.empty.signature()}
            move-result v0
            return v0
            :no
            const/4 v0, 0x0
            return v0
        """,
    )
}

private fun invokeOf(opcode: Opcode) = if (opcode == Opcode.INVOKE_INTERFACE) "invoke-interface" else "invoke-virtual"

private fun MethodReference.signature() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun FieldReference.text() = "$definingClass->$name:$type"

private fun BytecodePatchContext.mutableMethod(site: MethodSite) = mutableClassDefBy(site.type).methods.single {
    it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters
}

private fun Method.strings(): Set<String> = readOnly().implementation?.instructions?.mapNotNull { it.string() }?.toSet() ?: emptySet()

private fun Instruction.string(): String? = ((this as? ReferenceInstruction)?.reference as? StringReference)?.string

private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")
