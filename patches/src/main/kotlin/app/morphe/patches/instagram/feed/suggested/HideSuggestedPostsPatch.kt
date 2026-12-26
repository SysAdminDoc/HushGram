/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.suggested

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.download.USER
import app.morphe.patches.instagram.download.pandoGetter
import app.morphe.patches.instagram.download.throughInterface
import app.morphe.patches.instagram.feed.emptiedPageHeaderPatch
import app.morphe.patches.instagram.feed.filterParsedFeedItems
import app.morphe.patches.instagram.feed.home.HomeFeedReads
import app.morphe.patches.instagram.feed.home.findHomeFeedReads
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.heldGetter
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.openedlink.openedLinkPatch
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.profile.friendship.FRIENDSHIP_STATUS_KEY
import app.morphe.patches.instagram.profile.friendship.RELATIONSHIP
import app.morphe.patches.instagram.profile.friendship.holdsString
import app.morphe.patches.instagram.reels.lowviews.FOLLOWING_FIELD
import app.morphe.patches.instagram.reels.lowviews.PANDO_RELATIONSHIP
import app.morphe.patches.instagram.stories.seen.userIdGetter
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference

private const val PATCH = "Hide suggested posts"
internal const val SUGGESTIONS_FILTER =
    "$EXTENSION_PACKAGE/feed/FeedSuggestions;->filter(Ljava/lang/Object;)Ljava/lang/Object;"

/** The feed item kinds of suggested accounts, shops, hashtags and lists, which FeedSuggestions drops. */
internal val ACCOUNT_UNITS = listOf(
    "SUGGESTED_USERS", "SUGGESTED_TOP_ACCOUNTS", "SUGGESTED_PRODUCERS", "SUGGESTED_PRODUCERS_V2",
    "SUGGESTED_CLOSE_FRIENDS", "SUGGESTED_BUSINESSES", "SUGGESTED_SHOPS", "SUGGESTED_HASHTAGS",
    "SUGGESTED_SHAREABLE_LISTS", "FOLLOW_CHAIN_USERS", "TYA_SUGGESTIONS_IN_FEED_UNIT",
)

/** The kind of a single suggested post or reel ("explore_story" in the feed's JSON). */
internal const val SUGGESTED_POST = "EXPLORE_STORY"

/**
 * Threads' units: its posts, and the accounts, communities, live chats, game threads and topics it
 * suggests. The last two are new in Instagram 450.
 */
internal val THREADS_UNITS = listOf(
    "THREADS_IN_FEED_UNIT", "TIFU_IN_EXPLORE", "EOF_TIFU", "KICKSTART_FEED_UNIT",
    "COMMUNITIES_IN_FEED_UNIT", "SMSL_IN_FEED_UNIT", "LIVE_CHAT_IN_FEED_UNIT", "SPORT_GAME_IN_FEED_UNIT",
    "THREADS_IN_FEED_UNIT_MUSE", "VERTICALS_IN_FEED_UNIT",
)

/** The survey Instagram asks you to fill in between posts ("in_feed_survey" in the feed's JSON). */
internal val SURVEY_UNITS = listOf("FEED_SURVEY")

/** A row of story cards between posts, like Expiring Stories ("stories_netego" in the feed's JSON, #557). */
internal val STORY_UNITS = listOf("STORIES_NETEGO")

/** The shopping units: products to shop, product picks from a post, and live shopping. */
internal val SHOPPING_UNITS = listOf("SHOPPING_RECOMMENDATION_UNIT", "PRODUCT_PIVOTS", "LIVE_SHOPPING_NETEGO")

@Suppress("unused")
val hideSuggestedPostsPatch = bytecodePatch(
    name = "Hide suggested posts",
    description = "Removes posts from accounts you don't follow, suggested accounts, surveys and shopping rows " +
        "from Home. It also takes shop tiles out of Explore, the shopping bag, product labels and View shop bar off posts, " +
        "and the Shop button off profiles. " +
        "Posts from accounts you follow stay. Extra switches can also hide the 'Are you interested in this post?' " +
        "question on Home and Reels, the caught up card, the Join bar on channel posts, rows of stories about to expire, all videos, photos, carousels, posts " +
        "you've liked, posts from business and creator accounts or posts from accounts you pick. A post's menu has Hide posts from this account to add one " +
        "to that list, and those posts leave Home on the next refresh. On by default. Turn it off in HushGram " +
        "settings > Feed.",
) {
    category("Feed")
    dependsOn(settingsPatch)
    compatibleWith(*AppCompatibilities.instagram())
    dependsOn(instagramExtensionPatch, emptiedFeedEndPatch, emptiedPageHeaderPatch, openedLinkPatch)

    execute {
        requireStatusMethod(FEED_TYPES_STATUS)
        requireStatusMethod(FAVORITES_SOURCE_STATUS)
        requireStatusMethod(HOME_POST_AGE_STATUS)
        // Found before anything changes, so a build where Explore's sections or the products
        // indicator moved stops the patch with Home's filter not yet written.
        val exploreShops = findExploreShopSections()
        val productTags = findProductTagIndicators()
        // Where Home's row builder adds the "Are you interested in this post?" row, found with the rest.
        val interest = findInterestQuestion()
        // And where the feed item binder group adds the same row, which Home can be built with too (#131).
        val groupedInterest = findGroupedInterestQuestion(interest)
        // Reels ask the same question in their footer (#131). A build without it keeps Reels' row.
        val reelsInterest = reelsInterestControlOrWarn()
        // Asking for For you's next page after a page the switches left short (#52), found before the
        // show check changes. A build without it waits for the scroll as Instagram has it.
        val nextPage = homeNextPageOrWarn()
        // The Suggested for you header after Home's end of feed card (#104). A build without it keeps the title.
        val sectionHeader = suggestedSectionHeaderOrWarn()
        // On 451 the end of feed card shows that title itself, over the same section (#104).
        val caughtUpTitle = caughtUpCardTitleOrWarn(sectionHeader)
        // Hide the caught up card folds the same card's row (#307). A build without it keeps the card.
        val caughtUpCard = hideCaughtUpCardOrWarn()
        // Hide the Join bar on channel posts (#625). A build without it keeps the bar.
        val channelJoinBar = hideChannelJoinBarOrWarn()
        // What else Hide shopping takes away: the products a tap on a post shows, the View shop bar
        // under it and the Shop button on profiles. A build without one of them keeps that one.
        val productTagLists = productTagListsOrWarn()
        val shopBar = shopBarBranchOrWarn()
        val profileShop = profileButtonSplitOrWarn()
        filterSuggestedFeedItems()
        endFollowingAtItsCard()
        // The Older Posts page's loading row, a separate builder; a build without it keeps Instagram's row.
        endOlderPostsSpinnerOrWarn()
        nextPage?.write(this)
        val itemsFilled = sectionHeader?.write(this) == true
        caughtUpTitle?.write(this, itemsFilled)
        // After the title's hook, which checks the binder's code by index.
        caughtUpCard?.write(this)
        channelJoinBar?.write(this)
        exploreShops.write(this)
        productTags.forEach { it.write(this) }
        // Each reads its method again as it is now, so the writes above don't move it.
        productTagLists?.write(this)
        shopBar?.write(this)
        profileShop?.write(this)
        interest.write(this)
        groupedInterest.write(this)
        reelsInterest?.write(this)
        // The post type switches are found whole before their part changes anything, so a build
        // where Home's reads or a post's type moved gets the rest of the patch alone.
        homeFeedTypesOrWarn()?.let {
            // Found with the rest, before anything is written: the menu row reads the author stub it fills.
            val menuRow = hideAccountRowOrWarn()
            // Keep hidden accounts in Favorites reads which feed each request for a page of Home is for (#601).
            val requestSource = homeRequestSourceOrWarn()
            // Hide posts from business and creator accounts (#579) reads the author's account type.
            val professional = homeProfessionalOrWarn()
            // Only accounts you follow's post filter (#952) reads the author and coauthors the line above fills.
            val following = professional?.let { homeFollowingOrWarn() }
            // The marks of a suggestion on a post, which Following loses with the author unfollowed (#989).
            val marks = homeSuggestionMarksOrWarn()
            // Hide older posts (#1047) reads when each post was posted.
            val age = homePostAgeOrWarn()
            it.write()
            age?.write()
            professional?.write()
            following?.write()
            marks?.write()
            // Hidden accounts tells signed-in accounts apart when Home's cache source is found too.
            // Without it, one list counts for every account.
            homeAccountOrWarn()?.write()
            menuRow?.write()
            requestSource?.write()
            enableStatus(FEED_TYPES_STATUS)
            if (requestSource != null) enableStatus(FAVORITES_SOURCE_STATUS)
            if (professional != null) enableStatus(FEED_PROFESSIONAL_STATUS)
            if (age != null) enableStatus(HOME_POST_AGE_STATUS)
        }
        enableStatus("feedSuggestions")
    }
}

internal const val FEED_TYPES_STATUS = "feedTypes"
internal const val FAVORITES_SOURCE_STATUS = "favoritesSource"
internal const val FEED_PROFESSIONAL_STATUS = "feedProfessional"
internal const val HOME_POST_AGE_STATUS = "homePostAge"

/** Fills FeedSuggestions.takenAt with a post's taken_at, which Hide older posts reads (#1047). */
internal class HomePostAge(private val stub: MutableMethod, private val getter: Method) {
    fun write() {
        stub.addInstructions(
            0,
            """
                check-cast p0, ${getter.definingClass}
                invoke-virtual { p0 }, ${getter.definingClass}->${getter.name}()${getter.returnType}
                move-result-object p0
                return-object p0
            """,
        )
    }
}

/** Finds what Hide older posts needs, or answers null after the patch log says why, and Hide suggested posts goes in without it. */
internal fun BytecodePatchContext.homePostAgeOrWarn(): HomePostAge? = try {
    HomePostAge(staticStub(FEED_SUGGESTIONS, "takenAt", "Ljava/lang/Long;"), publicGetter(MEDIA, "taken_at", "Ljava/lang/Long;"))
} catch (moved: PatchException) {
    patchLog.info("${moved.message}. Hide suggested posts goes in without Hide older posts.")
    null
}
internal const val FEED_SUGGESTIONS = "$EXTENSION_PACKAGE/feed/FeedSuggestions;"
internal const val HOME_TYPES_FILTER = "$FEED_SUGGESTIONS->homeItem(Ljava/lang/Object;)Ljava/lang/Object;"

/** First thing in Home's feed response parser: a page of Home's own feed starts on this thread. */
internal const val HOME_PAGE_STARTS = "$FEED_SUGGESTIONS->homePageStarts()V"

/** Right before each return of Home's feed response parser: that page is parsed. */
internal const val HOME_PAGE_PARSED = "$FEED_SUGGESTIONS->homePageParsed()V"

/**
 * Hide videos, Hide photos, Hide carousels, Hide posts you've liked and Hidden accounts, found:
 * Home's reads, the feed item's post field, the suggested post unit's posts when the build has one
 * ([story]), the post's media_type, has_liked and user getters, the user's username getter and the
 * extension's stubs reading them. [write] passes each item Home reads through
 * FeedSuggestions.homeItem and fills the stubs. It also marks each page of Home's feed response, so
 * FeedSuggestions can tell a page of Home's own that the suggestion switches emptied from Home's
 * store and other feeds (#105, #28).
 */
internal class HomeFeedTypes(
    private val reads: HomeFeedReads,
    private val post: FieldReference,
    private val story: ExploreStoryPosts?,
    private val stubs: Map<String, MutableMethod>,
    private val mediaType: Method,
    private val hasLiked: Method,
    private val owner: Method,
    private val username: Method,
    private val postAuthorStub: MutableMethod,
) {
    fun write(): Int {
        fillFieldStub(stubs.getValue("itemPost"), reads.itemType, post)
        story?.let {
            fillFieldStub(stubs.getValue("exploreStory"), reads.itemType, it.story)
            fillFieldStub(stubs.getValue("storyPost"), it.story.type, it.mediaOrAd)
            fillFieldStub(stubs.getValue("storyMedia"), it.story.type, it.media)
        }
        fillIntStub(stubs.getValue("mediaType"), mediaType, "Ljava/lang/Integer;->intValue()I")
        fillIntStub(stubs.getValue("liked"), hasLiked, "Ljava/lang/Boolean;->booleanValue()Z")
        fillPostAuthorStub()
        val filtered = reads.filterWith(HOME_TYPES_FILTER)
        reads.markPages(HOME_PAGE_STARTS, HOME_PAGE_PARSED)
        return filtered
    }

    /** Fills [target], a static (Object)Object stub, to cast p0 to [type] and answer its [field]. */
    private fun fillFieldStub(target: MutableMethod, type: String, field: FieldReference) {
        target.addInstructions(
            0,
            """
                check-cast p0, $type
                iget-object p0, p0, ${field.definingClass}->${field.name}:${field.type}
                return-object p0
            """,
        )
    }

    /**
     * Fills [target], a static (Object)I stub taking a post, to answer [getter]'s boxed value through
     * [unbox], or 0 when the post doesn't say. Each way out returns on its own, so p0 never merges
     * an object and an int at one return.
     */
    private fun fillIntStub(target: MutableMethod, getter: Method, unbox: String) {
        target.addInstructionsWithLabels(
            0,
            """
                check-cast p0, ${getter.definingClass}
                invoke-virtual { p0 }, ${getter.definingClass}->${getter.name}()${getter.returnType}
                move-result-object p0
                if-nez p0, :boxed
                const/4 p0, 0x0
                return p0
                :boxed
                invoke-virtual { p0 }, $unbox
                move-result p0
                return p0
            """,
        )
    }

    /**
     * Fills HiddenAccounts.authorOfPost, a static (Object)String stub, to read a Media's user and that
     * user's username, or null when the post has no user. Hide posts from this account reads the
     * post a menu is open on with it. Each way out returns on its own.
     */
    private fun fillPostAuthorStub() {
        postAuthorStub.addInstructionsWithLabels(
            0,
            """
                check-cast p0, ${owner.definingClass}
                invoke-virtual { p0 }, ${owner.definingClass}->${owner.name}()${owner.returnType}
                move-result-object p0
                if-nez p0, :user
                const/4 p0, 0x0
                return-object p0
                :user
                invoke-virtual { p0 }, ${username.definingClass}->${username.name}()${username.returnType}
                move-result-object p0
                return-object p0
            """,
        )
    }

}

/**
 * Hide posts from business and creator accounts (#579), found: the post's user and coauthor_producers
 * getters, the user's is_professional_account and account_type getters, and the extension's stubs
 * reading them. Kept apart from [HomeFeedTypes], so a build where an account's type moved keeps the
 * other type switches.
 */
internal class HomeProfessional(
    private val postUserStub: MutableMethod,
    private val coauthorsStub: MutableMethod,
    private val professionalStub: MutableMethod,
    private val accountTypeStub: MutableMethod,
    private val owner: Method,
    private val coauthors: Method,
    private val professional: Method,
    private val accountType: Method,
) {
    fun write() {
        fillPostStub(postUserStub, owner)
        fillPostStub(coauthorsStub, coauthors)
        // FeedSuggestions.professional answers 2 for a professional account and 1 for a personal one.
        fillUserStub(professionalStub, professional, "Ljava/lang/Boolean;->booleanValue()Z", "add-int/lit8 p0, p0, 0x1")
        fillUserStub(accountTypeStub, accountType, "Ljava/lang/Integer;->intValue()I", "")
    }

    /** Fills [target], a static stub taking a post, to answer the post's [getter]. */
    private fun fillPostStub(target: MutableMethod, getter: Method) {
        target.addInstructions(
            0,
            """
                check-cast p0, ${getter.definingClass}
                invoke-virtual { p0 }, ${getter.definingClass}->${getter.name}()${getter.returnType}
                move-result-object p0
                return-object p0
            """,
        )
    }

    /**
     * Fills [target], a static (Object)I stub taking a user, to answer [getter]'s boxed value through
     * [unbox] and [then], or 0 when the user doesn't say. Each way out returns on its own, so p0
     * never merges an object and an int at one return.
     */
    private fun fillUserStub(target: MutableMethod, getter: Method, unbox: String, then: String) {
        target.addInstructionsWithLabels(
            0,
            """
                check-cast p0, ${getter.definingClass}
                invoke-virtual { p0 }, ${getter.definingClass}->${getter.name}()${getter.returnType}
                move-result-object p0
                if-nez p0, :boxed
                const/4 p0, 0x0
                return p0
                :boxed
                invoke-virtual { p0 }, $unbox
                move-result p0
                $then
                return p0
            """,
        )
    }
}

/**
 * Finds what Hide posts from business and creator accounts needs, or answers null after the patch
 * log says why, and Hide suggested posts goes in without that switch.
 */
internal fun BytecodePatchContext.homeProfessionalOrWarn(): HomeProfessional? = try {
    HomeProfessional(
        staticStub(FEED_SUGGESTIONS, "postUser", OBJECT),
        staticStub(FEED_SUGGESTIONS, "coauthors", LIST_TYPE),
        staticStub(FEED_SUGGESTIONS, "professional", "I"),
        staticStub(FEED_SUGGESTIONS, "accountType", "I"),
        publicGetter(MEDIA, "user", USER),
        publicGetter(MEDIA, "coauthor_producers", LIST_TYPE),
        publicGetter(USER, "is_professional_account", "Ljava/lang/Boolean;"),
        publicGetter(USER, "account_type", "Ljava/lang/Integer;"),
    )
} catch (moved: PatchException) {
    patchLog.info("${moved.message}. Hide suggested posts goes in without Hide posts from business and creator accounts.")
    null
}

/**
 * Only accounts you follow's post filter (#952), found: the user's friendship status getter and the
 * status's following answer, by the name the tree-backed status gives the interface method. [write]
 * fills FeedSuggestions.following, read through the post's user and coauthors [HomeProfessional] fills,
 * and FeedSuggestions.userId through the User id getter its hashCode reads, so your own posts stay.
 */
internal class HomeFollowing(
    private val stub: MutableMethod,
    private val friendship: Method,
    private val following: String,
    private val idStub: MutableMethod,
    private val id: Method,
) {
    fun write() {
        // The user's id, so the extension knows a post of your own, which no follow covers.
        idStub.addInstructions(
            0,
            """
                check-cast p0, ${id.definingClass}
                invoke-virtual { p0 }, ${id.definingClass}->${id.name}()$STRING
                move-result-object p0
                return-object p0
            """,
        )
        // 2 for an account you follow, 1 for one you don't, 0 with no status. Each way out returns on its own.
        stub.addInstructionsWithLabels(
            0,
            """
                check-cast p0, ${friendship.definingClass}
                invoke-virtual { p0 }, ${friendship.definingClass}->${friendship.name}()$RELATIONSHIP
                move-result-object p0
                if-eqz p0, :unsaid
                invoke-interface { p0 }, $RELATIONSHIP->$following()Ljava/lang/Boolean;
                move-result-object p0
                if-eqz p0, :unsaid
                invoke-virtual { p0 }, Ljava/lang/Boolean;->booleanValue()Z
                move-result p0
                add-int/lit8 p0, p0, 0x1
                return p0
                :unsaid
                const/4 p0, 0x0
                return p0
            """,
        )
    }
}

/**
 * Finds what Only accounts you follow's post filter needs, or answers null after the patch log says
 * why, and Hide suggested posts goes in without it: Home then keeps a post from an account you
 * don't follow, as Instagram sends it.
 */
internal fun BytecodePatchContext.homeFollowingOrWarn(): HomeFollowing? = try {
    val stub = staticStub(FEED_SUGGESTIONS, "following", "I")
    val user = classDefByOrNull(USER) ?: throw PatchException("$PATCH: $USER isn't in this build")
    val friendships = user.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.isEmpty() && it.returnType == RELATIONSHIP &&
            it.holdsString(FRIENDSHIP_STATUS_KEY)
    }
    // 458's User keeps the status in the object its tree is copied into, with no getter of its own.
    val friendship = friendships.singleOrNull() ?: (if (friendships.isEmpty()) heldGetter(USER, FRIENDSHIP_STATUS_KEY, RELATIONSHIP) else null)
        ?: throw PatchException(
            "$PATCH: expected one getter in $USER answering a $RELATIONSHIP and loading $FRIENDSHIP_STATUS_KEY, found ${friendships.size}",
        )
    if (!AccessFlags.PUBLIC.isSet(friendship.accessFlags)) throw PatchException("$PATCH: ${friendship.definingClass}->${friendship.name} isn't public")
    val relationship = classDefByOrNull(RELATIONSHIP) ?: throw PatchException("$PATCH: $RELATIONSHIP isn't in this build")
    if (!AccessFlags.PUBLIC.isSet(relationship.accessFlags)) throw PatchException("$PATCH: $RELATIONSHIP isn't public")
    val following = throughInterface(PATCH, RELATIONSHIP, PANDO_RELATIONSHIP, FOLLOWING_FIELD, "Ljava/lang/Boolean;")
        .substringAfter("->").substringBefore("()")
    val id = userIdGetter { throw PatchException("$PATCH: $it") }
    HomeFollowing(stub, friendship, following, staticStub(FEED_SUGGESTIONS, "userId", STRING), id)
} catch (moved: PatchException) {
    patchLog.info("${moved.message}. Hide suggested posts goes in without Only accounts you follow's post filter.")
    null
}

/**
 * The marks Instagram puts on a post it suggests (#989), found: the post's inventory_source getter,
 * its is_ayf_media getter when the build has one ([flag]), and the extension's stubs reading them.
 * [write] fills FeedSuggestions.inventorySource and FeedSuggestions.suggestedFlag, which Start Home on
 * Following and Hide suggested posts read to take such a post from an account you don't follow out
 * of Following.
 */
internal class HomeSuggestionMarks(
    private val sourceStub: MutableMethod,
    private val flagStub: MutableMethod,
    private val source: Method,
    private val flag: Method?,
) {
    fun write() {
        sourceStub.addInstructions(
            0,
            """
                check-cast p0, ${source.definingClass}
                invoke-virtual { p0 }, ${source.definingClass}->${source.name}()$STRING
                move-result-object p0
                return-object p0
            """,
        )
        val flag = flag ?: return
        // 1 when is_ayf_media says so, 0 when it says not or doesn't say. Each way out returns on its own.
        flagStub.addInstructionsWithLabels(
            0,
            """
                check-cast p0, ${flag.definingClass}
                invoke-virtual { p0 }, ${flag.definingClass}->${flag.name}()Ljava/lang/Boolean;
                move-result-object p0
                if-nez p0, :boxed
                const/4 p0, 0x0
                return p0
                :boxed
                invoke-virtual { p0 }, Ljava/lang/Boolean;->booleanValue()Z
                move-result p0
                return p0
            """,
        )
    }
}

/**
 * Finds what the marks of a suggestion need, or answers null after the patch log says why, and
 * Following keeps a marked post from an account you don't follow unless Only accounts you follow is
 * on. A build without is_ayf_media's getter reads the inventory source alone.
 */
internal fun BytecodePatchContext.homeSuggestionMarksOrWarn(): HomeSuggestionMarks? = try {
    val sourceStub = staticStub(FEED_SUGGESTIONS, "inventorySource", STRING)
    val flagStub = staticStub(FEED_SUGGESTIONS, "suggestedFlag", "I")
    classDefByOrNull(MEDIA) ?: throw PatchException("$PATCH: $MEDIA isn't in this build")
    val source = publicGetter(MEDIA, "inventory_source", STRING)
    val flag = try {
        publicGetter(MEDIA, "is_ayf_media", "Ljava/lang/Boolean;")
    } catch (moved: PatchException) {
        patchLog.info("${moved.message}. Following reads a post's inventory source alone for the mark of a suggestion.")
        null
    }
    HomeSuggestionMarks(sourceStub, flagStub, source, flag)
} catch (moved: PatchException) {
    patchLog.info(
        "${moved.message}. Hide suggested posts and Start Home on Following leave posts Instagram marks as suggestions in Following.",
    )
    null
}

/**
 * A feed item's suggested post unit ("explore_story", which Instagram 451 sends every suggested
 * post on Home as) and the unit's two post fields, its "media_or_ad" and its "media".
 */
internal class ExploreStoryPosts(val story: FieldReference, val mediaOrAd: FieldReference, val media: FieldReference)

/** The constructor of the suggested post unit names its GraphQL type with this string. */
private const val EXPLORE_STORY_TYPE = "XDTExploreStory"

/**
 * The field of [itemType] holding the suggested post unit, the one whose type's constructor names
 * [EXPLORE_STORY_TYPE], and the unit's post fields: the Media field read right before the unit's
 * own map of itself puts it under "media_or_ad", and the one under "media". All of them public, since
 * the extension reads them. A failure names [patch].
 */
internal fun BytecodePatchContext.exploreStoryPosts(itemType: String, patch: String = PATCH): ExploreStoryPosts {
    val fields = classDefBy(itemType).fields.filter { field ->
        !AccessFlags.STATIC.isSet(field.accessFlags) && classDefByOrNull(field.type)?.methods?.any { method ->
            method.name == "<init>" && method.implementation?.instructions?.any {
                ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == EXPLORE_STORY_TYPE
            } == true
        } == true
    }
    val field = fields.singleOrNull()
        ?: throw PatchException("$patch: expected one field of $itemType holding a suggested post unit, found ${fields.map { it.name }}")
    val unit = classDefBy(field.type)
    if (!AccessFlags.PUBLIC.isSet(field.accessFlags) || !AccessFlags.PUBLIC.isSet(unit.accessFlags)) {
        throw PatchException("$patch: the suggested post unit ${field.type} or its field ${field.name} isn't public")
    }
    fun postUnder(key: String): FieldReference {
        // 451 wrote the unit's map in the unit itself. 452 moves it into serializer classes that read the
        // unit's fields, so every class holding the key is read for reads off the unit.
        val found = (listOf(unit) + classesHolding(key)).distinctBy { it.type }.flatMap { it.methods }.flatMap { method ->
            val code = method.implementation?.instructions?.toList().orEmpty()
            code.indices.filter { ((code[it] as? ReferenceInstruction)?.reference as? StringReference)?.string == key }
                .mapNotNull { at ->
                    (at - 1 downTo maxOf(0, at - 4)).asSequence().map { code[it] }
                        .firstOrNull { it.opcode == Opcode.IGET_OBJECT }
                        ?.let { (it as ReferenceInstruction).reference as FieldReference }
                        ?.takeIf { it.definingClass == unit.type && it.type == MEDIA }
                }
        }.distinctBy { it.name }
        val post = found.singleOrNull()
            ?: throw PatchException("$patch: expected one post field of ${unit.type} under \"$key\", found ${found.map { it.name }}")
        val declared = unit.fields.singleOrNull { it.name == post.name && it.type == MEDIA }
        if (declared == null || !AccessFlags.PUBLIC.isSet(declared.accessFlags)) {
            throw PatchException("$patch: ${unit.type}'s post field ${post.name} isn't public")
        }
        return post
    }
    val mediaOrAd = postUnder("media_or_ad")
    val media = postUnder("media")
    if (mediaOrAd.name == media.name) throw PatchException("$patch: ${unit.type} keeps \"media_or_ad\" and \"media\" in one field")
    return ExploreStoryPosts(ImmutableFieldReference(itemType, field.name, field.type), mediaOrAd, media)
}

/**
 * Finds what the post type switches need, or answers null after the patch log says why, and the
 * patch goes in without them. They sit on Home's own reads, as Hide the home feed's filter does,
 * not on the feed item helper, so Explore's chain of posts and the shop and ad feeds keep theirs.
 */
internal fun BytecodePatchContext.homeFeedTypesOrWarn(): HomeFeedTypes? = try {
    val reads = findHomeFeedReads(PATCH)
    if (reads.pageReturns() == 0) throw PatchException("$PATCH: Home's feed response parser never returns")
    val stubs = listOf("itemPost", "exploreStory", "storyPost", "storyMedia").associateWith { staticStub(FEED_SUGGESTIONS, it, OBJECT) } +
        listOf("mediaType", "liked").associateWith { staticStub(FEED_SUGGESTIONS, it, "I") }
    val postAuthorStub = staticStub(HIDDEN_ACCOUNTS, "authorOfPost", STRING)
    val post = itemPost(reads.itemType)
    val mediaType = publicGetter(MEDIA, "media_type", "Ljava/lang/Integer;")
    val hasLiked = publicGetter(MEDIA, "has_liked", "Ljava/lang/Boolean;")
    val owner = publicGetter(MEDIA, "user", USER)
    val username = publicGetter(USER, "username", STRING)
    // Without the suggested post unit the switches still read posts from accounts you follow.
    val story = try {
        exploreStoryPosts(reads.itemType)
    } catch (moved: PatchException) {
        patchLog.info("${moved.message}. Hide videos, Hide photos, Hide carousels, Hide posts you've liked and Hidden accounts leave suggested posts on Home.")
        null
    }
    HomeFeedTypes(reads, post, story, stubs, mediaType, hasLiked, owner, username, postAuthorStub)
} catch (moved: PatchException) {
    patchLog.info(
        "${moved.message}. Hide suggested posts goes in without Hide videos, Hide photos, Hide carousels, " +
            "Hide posts you've liked and Hidden accounts.",
    )
    null
}

private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"
private const val LIST_TYPE = "Ljava/util/List;"

/** The extension's static (Object) stub [name] on [owner], answering [returns], which the patch fills. */
internal fun BytecodePatchContext.staticStub(owner: String, name: String, returns: String): MutableMethod =
    mutableClassDefBy(owner).methods.singleOrNull {
        it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == returns &&
            it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;")
    } ?: throw PatchException("$PATCH: $owner has no static $name(Object)$returns")

/** [type]'s getter for [field], which the extension calls, so it and [type] have to be public. */
private fun BytecodePatchContext.publicGetter(type: String, field: String, returns: String): Method {
    val getter = pandoGetter(PATCH, type, field, returns)
    if (!AccessFlags.PUBLIC.isSet(classDefBy(type).accessFlags) || !AccessFlags.PUBLIC.isSet(getter.accessFlags)) {
        throw PatchException("$PATCH: $type->${getter.name} isn't public, so the extension can't reach it")
    }
    return getter
}

/**
 * The field a feed item of [itemType] keeps its post in: the one post field the item's static
 * factory from a post (taking a Media and answering an item) writes. On 450 that's the field the
 * item's parser fills from "media_or_ad", where a post from an account you follow, a suggested
 * post and an ad all come. The item's other post fields hold other units' posts. It has to be a
 * public instance field of a public class, since the extension reads it. A failure names [patch].
 */
internal fun BytecodePatchContext.itemPost(itemType: String, patch: String = PATCH): FieldReference {
    val item = classDefBy(itemType)
    if (!AccessFlags.PUBLIC.isSet(item.accessFlags)) throw PatchException("$patch: $itemType isn't public, so the extension can't reach it")
    val factories = item.methods.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == itemType &&
            it.parameterTypes.map(Any::toString) == listOf(MEDIA)
    }
    val factory = factories.singleOrNull()
        ?: throw PatchException("$patch: expected one static method of $itemType making one from a post, found ${factories.size}")
    val writes = factory.implementation?.instructions?.toList().orEmpty()
        .filter { it.opcode == Opcode.IPUT_OBJECT }
        .map { (it as ReferenceInstruction).reference as FieldReference }
        .filter { it.definingClass == itemType && it.type == MEDIA }
        .distinctBy { it.name }
    val post = writes.singleOrNull()
        ?: throw PatchException("$patch: expected $itemType's factory from a post to keep it in one field, found ${writes.map { it.name }}")
    val field = item.fields.singleOrNull { it.name == post.name && it.type == MEDIA }
    if (field == null || !AccessFlags.PUBLIC.isSet(field.accessFlags) || AccessFlags.STATIC.isSet(field.accessFlags)) {
        throw PatchException("$patch: $itemType's post field ${post.name} isn't a public instance field")
    }
    return post
}

/**
 * Passes each feed item Instagram's static parse helper answers through FeedSuggestions. On 449
 * that helper reads the home feed's page loads and its cache of recommended posts, and not
 * Explore's grid.
 */
internal fun BytecodePatchContext.filterSuggestedFeedItems() =
    filterParsedFeedItems(PATCH, SUGGESTIONS_FILTER, ACCOUNT_UNITS + SUGGESTED_POST + THREADS_UNITS + SURVEY_UNITS + STORY_UNITS + SHOPPING_UNITS)
