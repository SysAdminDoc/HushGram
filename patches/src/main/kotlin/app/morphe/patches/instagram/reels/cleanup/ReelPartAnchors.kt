/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.classesLoading
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.classesReadingObjects
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.markers
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.typesMarked
import app.morphe.util.ControlFlow
import app.morphe.util.namedRegisters
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Clean up Reels"

/*
 * Instagram 456 keeps only a few of the purge markers the parts used to be found by. A part whose
 * marker is gone is found by what its method still loads or does instead, which no other method of
 * its kind shares on any 456 build: a name string or a resource id its render loads, or the place the
 * part's builder has in a class found that way. A marker still held always wins.
 */

/** Parts whose render is the one loading a string of its own, by marker. */
internal val RENDER_STRINGS = mapOf(
    "ClipsBaselAttributionPillComponent_render" to "ClipsBaselAttributionPillComponent",
    "ClipsBaselCreativeToolAttributionPillComponent_render" to "ClipsBaselCreativeToolAttributionPillComponent",
    "ClipsBaselPlatformizedCreativeToolAttributionComponent_render" to "ClipsBaselPlatformizedCreativeToolAttributionPillComponent",
    "StoriesTemplatePillComponent_render" to "STORIES_TEMPLATE_PILL",
    "ClipsWearablesAttributionSemiTransparentPillComponent_render" to "ClipsWearablesAttributionSemiTransparentPillComponent",
    "ClipsContentDeepDiveComponent_render" to "content_deep_dive_icon",
    "ProductTagCTAComponent_render" to "product_tag_cta_component",
    "RelatedAdsPivotCTAComponent_render" to "Shop with Muse",
    "ShopLensCtaComponent_render" to "ShopLensCta",
    // 457 dropped the bar's render marker; its render still names the card it opens.
    "ShopLensBarCtaComponent_render" to "ShopNowCardCta",
    "ShopLensPausePillComponent_render" to "ShopLensPausePill",
    "ClipsFriendlyViewerComponent_render" to "clips_friendly_viewer_component",
    // 457 dropped the comment preview's render marker; its render still names its text component.
    "ClipsInlineCommentSocialContextComponent_render" to "clips_inline_comment_text_component",
)

/** Parts whose render is the one loading a resource id or a flag of its own, by marker. */
internal val RENDER_LITERALS = mapOf(
    // 460 moved it from 459's 0x811201000066d2.
    "ClipsFollowButtonComponent_render" to 0x8111c200006663L,
    // 460's drawable/background_clips_viewer_pill and plurals/voters_count (aapt2; 0x7f0802ae and
    // 0x7f110338 on 459, the pill the same
    // on 458, the count 0x7f11031a there; 0x7f0801de and 0x7f1102f5 on 457).
    "ClipsMetaAiPillComponent_render" to 0x7f0802f9L,
    "PollCTAComponent_render" to 0x7f11034cL,
)

private const val SUBSCRIPTION = "SubscriptionCtaButtonComponent_render"
private const val AFFILIATE = "MetaAffiliateCTAComponent_render"
private const val SHOPPING_CTA = "ShoppingCtaComponent_render"
private const val BUBBLES_CHECK = "ClipsInfoOverlayUseCase_shouldShowFloatingBubblesAboveUsername"

/** The author-info component, which alone builds the Subscribe button. */
internal const val AUTHOR_INFO = "clips_author_info_component"

/**
 * The affiliate pill's icon, which the product tag's render loads too; only the affiliate's reads the affiliate info.
 * 460's drawable/instagram_shopping_bag_filled_24 (aapt2; 0x7f08141d on 459, 0x7f08141b on 458, 0x7f08131f on 457).
 */
internal const val AFFILIATE_ICON = 0x7f08147eL
internal const val AFFILIATE_INFO = "Lcom/instagram/api/schemas/ProductAffiliateInformationDict;"

/** The dwell CTA's text, which two renders load: the shopping CTA's keeps four fields, the other many more. */
internal const val DWELL_CTA = "trans_key_dwell_cta"
private const val SHOPPING_CTA_FIELDS = 4

/** The reel's info overlay, whose render asks the floating bubbles check. */
internal const val INFO_OVERLAY = "clips_info_overlay_component"

/**
 * The clips UFI's render loads this id, right before it builds the share count (460's id/share_count, the same in
 * all three of its builds; 0x7f0b3b92 on 459, 0x7f0b3b9f on 458, 0x7f0b3b57 on 457).
 */
internal const val UFI_ID = 0x7f0b3b9aL
internal const val LIKE_BUTTON = "like_button"
internal const val COMMENT_BUTTON_NAME = "comment_button"
internal const val SAVE_BUTTON = "save_button"
internal const val SAVE_COUNT = "save_count"

internal const val PAUSE_ICON = "clips_pause_state_paused_icon_component"
internal const val PAUSE_SOUND = "clips_pause_state_audio_control_button_component"

/** The reel CTA component names its views with this; its product button's builder is in the same class. */
internal const val PAUSE_CTA = "ads_on_pause_cta_"

/** The floating bubbles use case's toString, up to 458; 459's Redex dropped the toString. */
internal const val BUBBLES_NAME = "FloatingBubblesUseCase(userSession="

/** What the floating bubbles use case keeps, the session alone, and what its state is worked out from, an enum beside them. */
internal const val BUBBLES_SESSION = "Lcom/instagram/common/session/UserSession;"
internal val BUBBLES_TAKES = listOf("Lcom/instagram/clips/intf/ClipsViewerConfig;", "Lkotlin/jvm/functions/Function0;")

/** What the comment bar controller's onViewCreated logs. */
internal const val COMMENT_BAR_LAYOUT = "Failed to find inner layout for unified bottom bar margin adjustment"

/** The name the direct reply bar controller's onViewCreated gives its bar. */
internal const val DIRECT_REPLY_BAR_NAME = "ReelsDirectReplyBar"

/**
 * The reply bar controllers' shared show and hide keep the Spotlight reply bar's markers on 456,
 * where the direct reply bar's are gone; they sit in the class the direct one extends.
 */
internal const val SPOTLIGHT_REPLY_BAR_SHOW = "ClipsViewerSpotlightReplyBarController_showReplyBar"
internal const val SPOTLIGHT_REPLY_BAR_HIDE = "ClipsViewerSpotlightReplyBarController_hideReplyBar"

/** Every string and literal an anchor looks for, so a test can slice a build by them. */
internal val ANCHOR_STRINGS = RENDER_STRINGS.values.toSet() + setOf(
    AUTHOR_INFO, DWELL_CTA, INFO_OVERLAY, LIKE_BUTTON, COMMENT_BUTTON_NAME, SAVE_BUTTON, SAVE_COUNT, PAUSE_ICON, PAUSE_SOUND,
    PAUSE_CTA, BUBBLES_NAME, COMMENT_BAR_LAYOUT, DIRECT_REPLY_BAR_NAME,
)
internal val ANCHOR_LITERALS = RENDER_LITERALS.values.toSet() + setOf(AFFILIATE_ICON, UFI_ID)

/**
 * Finds each part's method: the one holding its marker, or, with none holding it, the one its
 * anchor names. Holding a marker twice fails the patch, and so does an anchor naming no method or
 * more than one.
 */
internal class ReelPartFinder(private val context: BytecodePatchContext) {
    /** The methods holding each of [CLEANUP_MARKERS], by marker. */
    val found: Map<String, List<Method>>

    /** The markers whose part was found by its anchor. */
    val anchored = mutableSetOf<String>()

    init {
        val wanted = CLEANUP_MARKERS.toSet()
        val holders = mutableMapOf<String, MutableList<Method>>()
        val marked = context.typesMarked(*CLEANUP_MARKERS.toTypedArray())
        context.classDefForEach { classDef ->
            if (classDef.type !in marked) return@classDefForEach
            // A string pool loads the markers Redex shares, the social context's among them on 456, for
            // the methods asking it; it holds no part.
            classDef.methods.filter { !it.isStringPool() }.forEach { method ->
                method.markers().filter { it in wanted }.distinct().forEach { holders.getOrPut(it) { mutableListOf() } += method }
            }
        }
        found = holders
    }

    private val cache = mutableMapOf<String, Method>()

    fun holding(marker: String): Method = cache.getOrPut(marker) {
        val holders = found[marker].orEmpty()
        if (holders.size > 1) {
            throw PatchException("$PATCH: expected one method holding the $marker marker, found ${holders.joinToString { it.at() }}")
        }
        holders.singleOrNull() ?: run {
            val byAnchor = try {
                anchor(marker)
            } catch (failure: PatchException) {
                throw PatchException("$PATCH: expected one method holding the $marker marker, found none, nor by its anchor: ${failure.message}")
            }
            byAnchor.singleOrNull()?.also { anchored += marker } ?: throw PatchException(
                "$PATCH: expected one method holding the $marker marker, found none, and its anchor names " +
                    if (byAnchor.isEmpty()) "none" else byAnchor.joinToString { it.at() },
            )
        }
    }

    /** The scope a render takes and the type it answers, read off the renders that still hold their markers. */
    private val renderShape: Pair<String, String> by lazy {
        val shapes = REEL_PARTS.filter { !it.check }.flatMap { found[it.marker].orEmpty() }
            .filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.size == 1 }
            .map { it.parameterTypes.single().toString() to it.returnType }.toSet()
        shapes.singleOrNull() ?: throw PatchException("the renders still holding their markers don't share one shape: $shapes")
    }

    private fun Method.isRender(): Boolean = !AccessFlags.STATIC.isSet(accessFlags) && implementation != null &&
        parameterTypes.size == 1 && parameterTypes.single().toString() == renderShape.first && returnType == renderShape.second

    private fun methodsLoading(value: String): List<Method> = with(context) {
        classesLoadingString(value).flatMap { classDef -> classDef.methods.filter { loadsString(it, value) } }
    }

    private fun methodsLoading(value: Long): List<Method> =
        context.classesLoading(value).flatMap { classDef -> classDef.methods.filter { it.loadsLiteral(value) } }

    private fun rendersLoading(value: String) = methodsLoading(value).filter { it.isRender() }

    private fun rendersLoading(value: Long) = methodsLoading(value).filter { it.isRender() }

    /**
     * The renders calling a static of their own class that loads [value], where none loads it itself:
     * 460's x86 build asks for the poll's count twice and keeps that in a static of its own
     * (0Rab.A00, called by the render 0Rab.A0p on 386614100).
     */
    private fun rendersAskingFor(value: Long): List<Method> = methodsLoading(value).filter { AccessFlags.STATIC.isSet(it.accessFlags) }
        .flatMap { asked ->
            classOf(asked).methods.filter { render ->
                render.isRender() && render.code().any { instruction ->
                    val called = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                    called != null && called.definingClass == asked.definingClass && called.name == asked.name &&
                        called.returnType == asked.returnType &&
                        called.parameterTypes.map(Any::toString) == asked.parameterTypes.map(Any::toString)
                }
            }
        }.distinct()

    private fun classOf(method: Method): ClassDef = context.classDefBy(method.definingClass)

    private fun one(methods: List<Method>, what: String): Method = methods.singleOrNull()
        ?: throw PatchException("expected one $what, found ${if (methods.isEmpty()) "none" else methods.joinToString { it.at() }}")

    /** The clips UFI's render, the one loading [UFI_ID]. */
    private val ufiRender: Method by lazy { one(rendersLoading(UFI_ID), "render loading the clips UFI's id") }

    /** The clips UFI, the class of its render. */
    private val ufi: ClassDef by lazy { classOf(ufiRender) }

    /** The component whose render, the one loading [name], draws a button of the UFI. */
    private fun component(name: String): String = one(rendersLoading(name), "render loading \"$name\"").definingClass

    private fun anchor(marker: String): List<Method> {
        RENDER_STRINGS[marker]?.let { return rendersLoading(it) }
        RENDER_LITERALS[marker]?.let { value -> return rendersLoading(value).ifEmpty { rendersAskingFor(value) } }
        return when (marker) {
            SUBSCRIPTION -> subscription()
            AFFILIATE -> rendersLoading(AFFILIATE_ICON).filter { it.refersTo(AFFILIATE_INFO) }
            SHOPPING_CTA -> rendersLoading(DWELL_CTA).filter { render ->
                classOf(render).fields.count { !AccessFlags.STATIC.isSet(it.accessFlags) } == SHOPPING_CTA_FIELDS
            }
            BUBBLES_CHECK -> bubblesCheck()
            LIKE_PARTS[0].marker -> ufiBuilders().filter { it.returnType == component(LIKE_BUTTON) }
            LIKE_PARTS[1].marker -> ufiBuilders().filter {
                !it.isRender() && it.returnType == renderShape.second && context.loadsString(it, UFI_COUNT)
            }
            SAVE_PARTS[0].marker -> ufiBuilders().filter { it.returnType == component(SAVE_BUTTON) }
            SAVE_PARTS[1].marker -> ufiBuilders().filter { context.loadsString(it, SAVE_COUNT) }
            COMMENT_BUTTON_RENDER -> rendersLoading(COMMENT_BUTTON_NAME)
            SHARE_COUNT_MARKER -> listOf(ufiRender)
            PAUSE_PARTS[0].marker -> methodsLoading(PAUSE_ICON)
            PAUSE_PARTS[1].marker -> methodsLoading(PAUSE_SOUND)
            PRODUCT_CTA.marker -> context.classesLoadingString(PAUSE_CTA).filter { classDef -> classDef.methods.any { it.isRender() } }
                .flatMap { classDef ->
                    classDef.methods.filter {
                        !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null && it.parameterTypes.size == 2 &&
                            it.parameterTypes[1].toString() == "Ljava/lang/String;" && it.returnType.startsWith("L")
                    }.ifEmpty { classDef.methods.filter { it.isRender() && inlinedProductCta(it) != null } }
                }
            FLOATING_BUBBLES -> context.classesLoadingString(BUBBLES_NAME).ifEmpty { return unnamedBubbles() }.flatMap { classDef ->
                classDef.methods.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && noBubbleStates(it).size == 1 }
            }
            COMMENT_BAR_CREATED -> methodsLoading(COMMENT_BAR_LAYOUT).filter { it.name == "onViewCreated" }
            COMMENT_BAR_SHOW -> commentBarShow()
            COMMENT_BAR_HIDE -> commentBarHide()
            DIRECT_REPLY_BAR_CREATED -> methodsLoading(DIRECT_REPLY_BAR_NAME).filter { it.name == "onViewCreated" }
            DIRECT_REPLY_BAR_SHOW -> directReplyBarOverride(found[SPOTLIGHT_REPLY_BAR_SHOW].orEmpty())
            DIRECT_REPLY_BAR_HIDE -> directReplyBarOverride(found[SPOTLIGHT_REPLY_BAR_HIDE].orEmpty())
            else -> throw PatchException("it has none")
        }
    }

    /**
     * The floating bubbles use case's state, once no class names the use case (459 dropped its
     * toString): a final class keeping the session alone, whose instance method takes the viewer's
     * config and a Function0 with an enum right before it among its parameters, answers an object, reads
     * the config's source, and answers its no-bubbles state first (0BWN.A00 on 386614099, 0COP.A00 on
     * 386614098 and 0Bfu.A00 on 386614100; 459 kept the enum as an Integer, 0AQz.A00 on 386513489). The
     * classes reading the config's source are the ones read.
     */
    private fun unnamedBubbles(): List<Method> =
        context.classesReadingObjects(BUBBLES_TAKES.first(), CLIPS_VIEWER_SOURCE).filter { classDef ->
            AccessFlags.FINAL.isSet(classDef.accessFlags) &&
                classDef.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.map { it.type } == listOf(BUBBLES_SESSION)
        }.flatMap { classDef ->
            classDef.methods.filter { method ->
                !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType.startsWith("L") &&
                    method.takesBubbles() && noBubbleStates(method).size == 1
            }
        }

    private fun Method.takesBubbles(): Boolean {
        val types = parameterTypes.map(Any::toString)
        val before = types.getOrNull(types.indexOf(BUBBLES_TAKES.last()) - 1) ?: return false
        return types.containsAll(BUBBLES_TAKES) && context.classDefByOrNull(before)?.superclass == "Ljava/lang/Enum;"
    }

    /**
     * The direct reply bar's show or hide, when Redex purged its marker: the controller's own override
     * of the Spotlight reply bar's [spotlight] method when it has one (456.1's armeabi-v7a build), or
     * else the Spotlight's, which Redex merged with the direct one's into the class both extend. On
     * 458 the merge went the other way: the class both extend holds the direct one's, cast to the
     * direct controller, and the Spotlight controller overrides it with its own, marker and all. So
     * the direct one's is the first body of that name and shape from the controller up, as long as
     * the Spotlight's is that method or overrides it.
     */
    private fun directReplyBarOverride(spotlight: List<Method>): List<Method> {
        val controller = holding(DIRECT_REPLY_BAR_CREATED).definingClass
        fun chain(type: String) = generateSequence(context.classDefByOrNull(type)) { it.superclass?.let(context::classDefByOrNull) }
        return spotlight.map { merged ->
            val own = chain(controller).firstNotNullOfOrNull { owner ->
                owner.methods.firstOrNull {
                    it.name == merged.name && it.returnType == merged.returnType && it.implementation != null &&
                        !AccessFlags.STATIC.isSet(it.accessFlags) &&
                        it.parameterTypes.map(Any::toString) == merged.parameterTypes.map(Any::toString)
                }
            }
            own?.takeIf { found -> chain(merged.definingClass).any { it.type == found.definingClass } || found.definingClass == controller }
                ?: merged
        }
    }

    /** The UFI's instance builders other than its render. */
    private fun ufiBuilders(): List<Method> = ufi.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null && it != ufiRender
    }

    /**
     * The Subscribe button's render: the author-info component builds it, in a method of its own
     * making the button's component and answering it.
     */
    private fun subscription(): List<Method> {
        val author = one(rendersLoading(AUTHOR_INFO), "render loading \"$AUTHOR_INFO\"")
        return classOf(author).methods.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && !method.isRender() && method.returnType.startsWith("L") &&
                method.code().any { it.opcode == Opcode.NEW_INSTANCE && ((it as ReferenceInstruction).reference as TypeReference).type == method.returnType }
        }.map { it.returnType }.distinct().flatMap { type -> context.classDefByOrNull(type)?.methods?.filter { it.isRender() }.orEmpty() }
    }

    /**
     * The floating bubbles check: a static method the info overlay's render calls, taking three
     * objects and answering a boolean, that compares its first with a constant of that first one's type.
     */
    private fun bubblesCheck(): List<Method> = rendersLoading(INFO_OVERLAY).flatMap { render ->
        render.code().filter { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE }
            .map { (it as ReferenceInstruction).reference as MethodReference }
    }.distinctBy { it.toString() }.mapNotNull { called ->
        context.classDefByOrNull(called.definingClass)?.methods?.firstOrNull {
            it.name == called.name && it.returnType == called.returnType &&
                it.parameterTypes.map(Any::toString) == called.parameterTypes.map(Any::toString)
        }
    }.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "Z" && method.parameterTypes.size == 3 &&
            method.comparesFirstWithItsConstant()
    }

    private fun Method.comparesFirstWithItsConstant(): Boolean {
        val type = parameterTypes.first().toString()
        val first = parameterRegisterNumber(0)
        val code = code()
        val constants = code.filter { instruction ->
            instruction.opcode == Opcode.SGET_OBJECT && ((instruction as ReferenceInstruction).reference as FieldReference)
                .let { it.definingClass == type && it.type == type }
        }.map { (it as OneRegisterInstruction).registerA }.toSet()
        return code.any { instruction ->
            (instruction.opcode == Opcode.IF_EQ || instruction.opcode == Opcode.IF_NE) && (instruction as TwoRegisterInstruction)
                .let { (it.registerA == first && it.registerB in constants) || (it.registerB == first && it.registerA in constants) }
        }
    }

    /** The comment bar controller's instance methods taking nothing and answering nothing, the controller holding [created]. */
    private fun controllerMethods(created: Method): List<Method> = classOf(created).methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null && it.parameterTypes.isEmpty() && it.returnType == "V"
    }

    /**
     * The comment bar's show, the one method of the controller asking the static check its unVanish asks before
     * it puts the bar back (LX/0Tf8;->A1Q and LX/0MF0;->A01 both ask 0Tf8.A04 on 386614099, as 459's LX/0UG9;->A1P
     * and its unVanish ask 0UG9.A04).
     */
    private fun commentBarShow(): List<Method> {
        val controller = holding(COMMENT_BAR_CREATED)
        fun Method.checksAsked() = code().filter { it.opcode == Opcode.INVOKE_STATIC }
            .map { (it as ReferenceInstruction).reference as MethodReference }
            .filter { called ->
                called.definingClass == controller.definingClass && called.returnType == "Z" &&
                    called.parameterTypes.any { it.toString() == controller.definingClass }
            }
            .map(MethodReference::toString).toSet()
        val asked = holding(COMMENT_BAR_UNVANISH).checksAsked()
        return controllerMethods(controller).filter { method -> method.checksAsked().any { it in asked } }
    }

    /** The comment bar's hide, the one method of the controller its unVanish calls. */
    private fun commentBarHide(): List<Method> {
        val controller = holding(COMMENT_BAR_CREATED)
        val called = holding(COMMENT_BAR_UNVANISH).code().filter { it.opcode == Opcode.INVOKE_VIRTUAL }
            .map { (it as ReferenceInstruction).reference as MethodReference }
            .filter { it.definingClass == controller.definingClass && it.parameterTypes.isEmpty() && it.returnType == "V" }
            .map { it.name }.toSet()
        return controllerMethods(controller).filter { it.name in called }
    }

    private fun Method.refersTo(type: String) = code().any { instruction ->
        when (val reference = (instruction as? ReferenceInstruction)?.reference) {
            is TypeReference -> reference.type == type
            is FieldReference -> reference.definingClass == type || reference.type == type
            is MethodReference -> reference.definingClass == type || reference.returnType == type ||
                reference.parameterTypes.any { it.toString() == type }
            else -> false
        }
    }
}

/**
 * Where the reel CTA's [render] builds its product button itself, once Redex wrote the builder into
 * it (460's 0R45.A0p on 386614099; 459's 0D6I.A0o called 0D6I.A02 there): the first instruction of
 * the build, right after the render asked the reel for its product and its label and found neither
 * missing, all three checks skipping to the same place. From there on it goes straight, with the label handed to
 * the button's click, to answering what a static builder made. Null with none, or more than one.
 */
internal fun inlinedProductCta(render: Method): Int? {
    val code = render.code()
    val flow = ControlFlow.of(render.readOnly())
    fun call(at: Int) = (code.getOrNull(at) as? ReferenceInstruction)?.reference as? MethodReference
    fun skip(at: Int) = flow.normal[at].filter { it != at + 1 }.singleOrNull()
    return code.indices.filter { asked ->
        if (asked + 7 >= code.size || call(asked)?.let { it.parameterTypes.isEmpty() && it.returnType == PRODUCT_DETAILS } != true) return@filter false
        val checks = listOf(asked + 2, asked + 3, asked + 6)
        if (code[asked + 1].opcode != Opcode.MOVE_RESULT_OBJECT || code[asked + 5].opcode != Opcode.MOVE_RESULT ||
            checks.map { code[it].opcode } != listOf(Opcode.IF_EQZ, Opcode.IF_EQZ, Opcode.IF_LEZ) ||
            call(asked + 4)?.toString() != "Ljava/lang/String;->length()I" || checks.map(::skip).toSet().size != 1
        ) return@filter false
        val label = (code[asked + 3] as OneRegisterInstruction).registerA
        val start = asked + 7
        val end = (start until code.size).firstOrNull { code[it].opcode == Opcode.RETURN_OBJECT } ?: return@filter false
        code[end - 1].opcode == Opcode.MOVE_RESULT_OBJECT && call(end - 2)?.returnType?.startsWith("L") == true &&
            (code[end - 2].opcode == Opcode.INVOKE_STATIC || code[end - 2].opcode == Opcode.INVOKE_STATIC_RANGE) &&
            (code[end - 1] as OneRegisterInstruction).registerA == (code[end] as OneRegisterInstruction).registerA &&
            (start until end).all { flow.normal[it] == listOf(it + 1) } &&
            (start until end).any { call(it)?.name == "<init>" && label in code[it].namedRegisters() } &&
            code.indices.none { it != start - 1 && start in flow.normal[it] }
    }.singleOrNull()?.plus(7)
}

/** The product a reel is tagged with. */
private const val PRODUCT_DETAILS = "Lcom/instagram/user/model/ProductDetailsProductItemDictIntf;"

/** Where [this] method is, for a message. */
private fun Method.at() = "$definingClass->$name"

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

/** A static `(I)String` method: the shape of Redex's pools of shared strings. */
internal fun Method.isStringPool() = AccessFlags.STATIC.isSet(accessFlags) && returnType == "Ljava/lang/String;" &&
    parameterTypes.map(Any::toString) == listOf("I")

internal val LITERAL_LOADS = setOf(
    Opcode.CONST, Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST_HIGH16,
    Opcode.CONST_WIDE, Opcode.CONST_WIDE_16, Opcode.CONST_WIDE_32, Opcode.CONST_WIDE_HIGH16,
)

/** Whether [this] method loads [value] as a constant. */
internal fun Method.loadsLiteral(value: Long): Boolean = code().any { it.loadsLiteral(value) }

internal fun Instruction.loadsLiteral(value: Long): Boolean = opcode in LITERAL_LOADS && (this as WideLiteralInstruction).wideLiteral == value

/**
 * The states the floating bubbles use case [method] answers as they are: each a field it reads and
 * answers straight away, a single instance of its own class.
 */
internal fun noBubbleStates(method: Method): List<String> = method.code().zipWithNext().mapNotNull { (read, answer) ->
    val field = (read as? ReferenceInstruction)?.reference as? FieldReference ?: return@mapNotNull null
    val returned = read.opcode == Opcode.SGET_OBJECT && answer.opcode == Opcode.RETURN_OBJECT &&
        (read as OneRegisterInstruction).registerA == (answer as OneRegisterInstruction).registerA
    if (returned && field.type == field.definingClass) "${field.definingClass}->${field.name}:${field.type}" else null
}.distinct()
