/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.mentions

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.download.USER
import app.morphe.patches.instagram.download.accountBridges
import app.morphe.patches.instagram.download.pandoGetter
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.HELD_GETTER_PREFIX
import app.morphe.patches.instagram.misc.extension.classesCreating
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.heldField
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.modelUserCache
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.media.taptoplay.FRAGMENT_ACTIVITY
import app.morphe.patches.instagram.media.taptoplay.TOUCH as TAP_CLOCK
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.reels.profiletabbar.ACTIVITY
import app.morphe.patches.instagram.reels.profiletabbar.FRAGMENT
import app.morphe.patches.instagram.reels.profiletabbar.LAUNCH_CONFIG
import app.morphe.patches.instagram.reels.profiletabbar.SESSION
import app.morphe.patches.instagram.stories.autoadvance.STORY_VIEWER
import app.morphe.patches.instagram.stories.time.STORY_ITEM
import app.morphe.patches.instagram.stories.zoom.ViewerPlayback
import app.morphe.patches.instagram.stories.zoom.findViewerPlayback
import app.morphe.patches.instagram.stories.zoom.viewerInvoke
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.extendsClass
import app.morphe.util.readOnly
import app.morphe.util.superclassChain
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

internal const val PATCH = "See who a story mentions"
internal const val STORY_MENTIONS = "$EXTENSION_PACKAGE/stories/StoryMentions;"
internal const val BIND = "$STORY_MENTIONS->bind(Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val PILL_TOUCH = "$STORY_MENTIONS->touch(Landroid/app/Activity;Landroid/view/MotionEvent;)Z"

/**
 * The trace name of the step where the story viewer's item binder gives one of its pages the story
 * it shows. Both of 450's story viewers load it, the main one and the catch-up one.
 */
internal const val BIND_MEDIA = "ReelViewerItemBinder.bindMedia"

/** The view a story viewer's page shows its story's media in. Instagram keeps its name. */
internal const val REEL_VIEW_GROUP = "Lcom/instagram/reels/viewer/common/ReelViewGroup;"

/** The key of a story's list of the accounts it mentions, whose getter on Media holds its hash. */
internal const val REEL_MENTIONS = "reel_mentions"
internal const val FULL_NAME = "full_name"

/** The stubs in StoryMentions the patch writes. */
internal val STUBS = listOf("itemView", "media", "mentions", "mentionUser", "fullName")

/** Told first thing in the story viewer's onResume which viewer is on the screen. */
internal const val VIEWER_SHOWN = "$STORY_MENTIONS->viewerShown(Ljava/lang/Object;)V"

/** Asked first thing in the story viewer's resume whether a list holds the viewer's story. */
internal const val HOLDS_STORY = "$STORY_MENTIONS->holdsStory(Ljava/lang/Object;)Z"

/** The reason the viewer's pause is given when a list holds its story. */
internal const val HOLD_REASON = "hushgram_story_mentions_list"

/** The stubs that hold and play the story under a list, with how many Objects each takes. */
internal val HOLD_STUBS = mapOf("holdStory" to 2, "playStory" to 3)

private const val LIST = "Ljava/util/List;"
private const val OBJECT = "Ljava/lang/Object;"
private const val MOTION_EVENT = "Landroid/view/MotionEvent;"
private const val STRING = "Ljava/lang/String;"

/**
 * See who a story mentions (#44): a pill after the name in a story's header saying how many
 * accounts the story mentions, from the story's own list, and a list of them on a tap. In the
 * default selection with its switch off, since it adds to Instagram's own header. A tap on an
 * account opens the profile in the story's own screen, the way the story's tap on a mention
 * does (#403); a build whose route isn't found opens the profile's link instead.
 */
@Suppress("unused")
val storyMentionsPatch = bytecodePatch(
    name = "See who a story mentions",
    description = "Adds a small label in a story's header showing how many accounts it mentions. Tap it for a " +
        "list and tap an account to open their profile. Starts off. Turn it on in HushGram settings > Stories.",
) {
    category("Stories")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("storyMentions")
        val found = findStoryMentions()
        val touch = findPillTouch()
        val stubs = storyMentionStubs()
        val hold = findStoryHold()
        val holdStubs = storyHoldStubs()
        val pictures = accountBridges(PATCH)
        val profiles = mentionProfileRouteOrLink()
        stubs.fill(found)
        pictures()
        hookStoryBinds(found)
        hookPillTouch(touch)
        hookStoryHold(hold, holdStubs)
        profiles?.let { writeProfileOpen(it) }
        enableStatus("storyMentions")
    }
}

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * One of the story viewer's binders: in [type]'s method [name], the instruction at [index] puts
 * the story, in register [item], into the page, in register [page].
 */
internal class StoryBind(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val index: Int,
    val page: Int,
    val item: Int,
)

/**
 * What the patch found: the binders, the page's type and its field holding its [REEL_VIEW_GROUP],
 * the story item's field holding its Media, Media's getter of [REEL_MENTIONS], the public interface
 * every mention implements and its getter of the account, and the account's getter of [FULL_NAME]. All of them
 * public, since the stubs reach them from the extension's package.
 */
internal class StoryMentionSites(
    val binds: List<StoryBind>,
    val page: String,
    val view: String,
    val media: String,
    val mentions: String,
    val mention: String,
    val mentionUser: String,
    val fullName: String,
)

/**
 * The story viewer's binders and its page, which Speed button on stories hooks too: each binder's
 * put of the story into the page, the page's type, the name of its public [REEL_VIEW_GROUP] field,
 * and the name of the story item's public field holding the Media the binders read.
 */
internal class StoryPages(
    val binds: List<StoryBind>,
    val page: String,
    val view: String,
    val media: String,
)

/**
 * Finds every method that loads [BIND_MEDIA] and, after it, puts a story item into a field of
 * exactly one type, the viewer's page. The page keeps its media view in one public field, and the
 * binders, or from 458 the story item's own getters, read the story's Media out of one public field
 * of the story item. Fails naming [patch] before anything changes when any of it isn't there exactly once.
 */
internal fun BytecodePatchContext.findStoryPages(patch: String = PATCH): StoryPages {
    fun stop(detail: String): Nothing = throw PatchException("$patch: $detail")
    // 452's 385810270 catch-up binder asks Redex's string pool for the name, and the pool holds it.
    val binders = classesLoadingString(BIND_MEDIA).flatMap { classDef ->
        classDef.methods.filter { method -> !method.isStringPool() && bindMediaAt(method) >= 0 }.map { classDef.type to it }
    }
    if (binders.isEmpty()) stop("no method loads $BIND_MEDIA")

    val binds = binders.map { (type, method) ->
        val code = method.code()
        val named = bindMediaAt(method)
        val puts = (named + 1 until code.size).filter { index ->
            code[index].opcode == Opcode.IPUT_OBJECT && code[index].fieldReference()?.type == STORY_ITEM
        }
        val put = puts.singleOrNull()
            ?: stop("expected $type->${method.name} to put one story item into its page after $BIND_MEDIA, found ${puts.size}")
        val registers = code[put] as TwoRegisterInstruction
        StoryBind(type, method.name, method.parameterTypes.map(CharSequence::toString), put, registers.registerB, registers.registerA) to
            code[put].fieldReference()!!.definingClass
    }
    val pages = binds.map { it.second }.distinct()
    val page = pages.singleOrNull() ?: stop("the binders put the story into more than one type of page: ${pages.joinToString()}")

    val pageClass = classDefBy(page)
    val views = pageClass.fields.filter { it.type == REEL_VIEW_GROUP && !AccessFlags.STATIC.isSet(it.accessFlags) }
    val view = views.singleOrNull() ?: stop("expected one $REEL_VIEW_GROUP field on $page, found ${views.size}")
    if (!AccessFlags.PUBLIC.isSet(pageClass.accessFlags) || !AccessFlags.PUBLIC.isSet(view.accessFlags)) {
        stop("$page or its field ${view.name} isn't public")
    }

    fun mediaRead(methods: List<Method>) = methods.flatMap { method ->
        method.code().filter { it.opcode == Opcode.IGET_OBJECT }.mapNotNull { it.fieldReference() }
            .filter { it.definingClass == STORY_ITEM && it.type == MEDIA }.map { it.name }
    }.distinct()
    // 458's one binder leaves the story's Media to the calls it makes. The story item keeps a second
    // Media of another kind, so there the field is the one its own getters of its Media answer.
    val reads = mediaRead(binders.map { it.second }).ifEmpty {
        mediaRead(classDefBy(STORY_ITEM).methods.filter {
            it.parameterTypes.isEmpty() && it.returnType == MEDIA && !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null
        })
    }
    val media = reads.singleOrNull()
        ?: stop("expected the binders, or the story item's own getters, to read one Media field of $STORY_ITEM, found ${reads.size}")
    if (classDefBy(STORY_ITEM).fields.none { it.name == media && it.type == MEDIA && AccessFlags.PUBLIC.isSet(it.accessFlags) }) {
        stop("$STORY_ITEM->$media isn't a public field")
    }
    return StoryPages(binds.map { it.first }, page, view.name, media)
}

/**
 * Finds the viewer's binders and page with [findStoryPages]. Media's getter of [REEL_MENTIONS] names
 * the type of each mention with a const-class, and that type implements one public interface with
 * one abstract getter answering the account. Fails before anything changes when any of it isn't
 * there exactly once, since that's an Instagram this patch hasn't seen.
 */
internal fun BytecodePatchContext.findStoryMentions(): StoryMentionSites {
    val pages = findStoryPages()
    val mentions = pandoGetter(PATCH, MEDIA, REEL_MENTIONS, LIST)
    // 458 keeps the list in Media's holder, so the getter is one the patch wrote, and the type is
    // named where Media's refresh asks the tree for the list (LX/0NMm; on 386421780).
    val held = heldField(MEDIA, REEL_MENTIONS)?.takeIf { mentions.name.startsWith(HELD_GETTER_PREFIX) }
    val naming = held?.let { it.refresh.code().subList(it.keyIndex, it.writeIndex) } ?: mentions.code()
    val types = naming.filter { it.opcode == Opcode.CONST_CLASS }
        .map { ((it as ReferenceInstruction).reference as TypeReference).type }.distinct()
    val mention = types.singleOrNull()
        ?: refuse("expected $MEDIA->${mentions.name} to name one type of mention, found ${types.size}")
    val mentionClass = classDefBy(mention)
    // Media's getter answers its cached list when one is set, and a story Instagram parsed from JSON
    // fills that list with a different class than the one named here. Both implement the same public
    // interface, whose one abstract getter answers the account, so the stubs read it through that.
    val holders = mentionClass.interfaces.mapNotNull { name ->
        val declared = classDefByOrNull(name) ?: return@mapNotNull null
        if (!AccessFlags.INTERFACE.isSet(declared.accessFlags)) return@mapNotNull null
        val getters = declared.methods.filter {
            it.parameterTypes.isEmpty() && it.returnType == USER && AccessFlags.ABSTRACT.isSet(it.accessFlags) &&
                !AccessFlags.STATIC.isSet(it.accessFlags)
        }
        getters.singleOrNull()?.let { declared to it }
    }
    val (shared, mentionUser) = holders.singleOrNull()
        ?: refuse("expected one interface of $mention with one getter of the account, found ${holders.size}: ${holders.joinToString { it.first.type }}")
    val mentionInterface = shared.type
    val fullName = pandoGetter(PATCH, USER, FULL_NAME, STRING)

    // The stubs cast to these and call these from the extension's package, so a private one would
    // throw IllegalAccessError on every bind.
    val closed = listOfNotNull(
        STORY_ITEM.takeUnless { AccessFlags.PUBLIC.isSet(classDefBy(STORY_ITEM).accessFlags) },
        MEDIA.takeUnless { AccessFlags.PUBLIC.isSet(classDefBy(MEDIA).accessFlags) },
        "$MEDIA->${mentions.name}".takeUnless { AccessFlags.PUBLIC.isSet(mentions.accessFlags) },
        mentionInterface.takeUnless { AccessFlags.PUBLIC.isSet(shared.accessFlags) },
        "$mentionInterface->${mentionUser.name}".takeUnless { AccessFlags.PUBLIC.isSet(mentionUser.accessFlags) },
        USER.takeUnless { AccessFlags.PUBLIC.isSet(classDefBy(USER).accessFlags) },
        "$USER->${fullName.name}".takeUnless { AccessFlags.PUBLIC.isSet(fullName.accessFlags) },
    )
    if (closed.isNotEmpty()) refuse("${closed.joinToString()} isn't public, so the extension can't reach it")

    return StoryMentionSites(
        pages.binds, pages.page, pages.view, pages.media, mentions.name, mentionInterface, mentionUser.name, fullName.name,
    )
}

/** StoryMentions' stubs, which the patch writes once everything is found. */
internal class StoryMentionStubs(private val stubs: Map<String, MutableMethod>, private val mediaType: String, private val userType: String) {
    fun fill(found: StoryMentionSites) {
        write("itemView", "check-cast p0, ${found.page}", "iget-object p0, p0, ${found.page}->${found.view}:$REEL_VIEW_GROUP")
        write("media", "check-cast p0, $STORY_ITEM", "iget-object p0, p0, $STORY_ITEM->${found.media}:$mediaType")
        write("mentions", "check-cast p0, $mediaType", "invoke-virtual { p0 }, $mediaType->${found.mentions}()$LIST", "move-result-object p0")
        write("mentionUser", "check-cast p0, ${found.mention}", "invoke-interface { p0 }, ${found.mention}->${found.mentionUser}()$userType", "move-result-object p0")
        write("fullName", "check-cast p0, $userType", "invoke-virtual { p0 }, $userType->${found.fullName}()$STRING", "move-result-object p0")
    }

    /** Puts [lines] and a return of p0 in front of the stub's own `return null`, which is then never reached. */
    private fun write(name: String, vararg lines: String) {
        stubs.getValue(name).addInstructions(0, (lines.toList() + "return-object p0").joinToString("\n"))
    }
}

/** Finds each of [STUBS] in StoryMentions: static, taking one Object. */
internal fun BytecodePatchContext.storyMentionStubs(): StoryMentionStubs {
    val methods = mutableClassDefBy(STORY_MENTIONS).methods
    return StoryMentionStubs(STUBS.associateWith { name ->
        methods.singleOrNull {
            it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Object;")
        } ?: refuse("$STORY_MENTIONS has no static $name(Object)")
    }, MEDIA, USER)
}

/**
 * Right after each binder puts the story into its page, hands both to [BIND]. The put is an
 * `iput-object`, whose two registers fit in four bits each, so the invoke names them as they are:
 * nothing is copied, no local is borrowed, and nothing here can refuse after [findStoryMentions] passes.
 */
internal fun BytecodePatchContext.hookStoryBinds(found: StoryMentionSites) {
    for (bind in found.binds) {
        val method = mutableClassDefBy(bind.type).methods.single {
            it.name == bind.name && it.parameterTypes.map(CharSequence::toString) == bind.parameters
        }
        method.addInstructions(bind.index + 1, "invoke-static { v${bind.page}, v${bind.item} }, $BIND")
    }
}

/**
 * IgFragmentActivity's own dispatchTouchEvent, which every touch on an Instagram screen passes
 * through before any of its views. The story viewer takes each touch on a story for its own taps
 * and swipes before the header sees it (#125), so a tap on the pill is caught here instead. The
 * hook's answer goes in the method's first local, which is written before it's read.
 */
internal fun BytecodePatchContext.findPillTouch(): MutableMethod {
    val activity = classDefByOrNull(FRAGMENT_ACTIVITY) ?: refuse("this build has no $FRAGMENT_ACTIVITY")
    val touches = activity.methods.filter {
        it.name == "dispatchTouchEvent" && it.returnType == "Z" && it.parameterTypes.map(CharSequence::toString) == listOf(MOTION_EVENT) &&
            it.implementation != null
    }
    val touch = touches.singleOrNull() ?: refuse("expected $FRAGMENT_ACTIVITY to have one dispatchTouchEvent of its own, found ${touches.size}")
    if (touch.localRegisterCount() < 1) refuse("$FRAGMENT_ACTIVITY->dispatchTouchEvent has no local register for the hook's answer")
    return mutableClassDefBy(FRAGMENT_ACTIVITY).methods.single {
        it.name == touch.name && it.parameterTypes.map(CharSequence::toString) == listOf(MOTION_EVENT)
    }
}

/**
 * First thing in [touch], hands the activity and the event to [PILL_TOUCH]. When it answers true
 * the touch was on the pill and is answered as handled. Otherwise the code after it runs as it was.
 * Tap to play reads every touch here too and is held first, so when its call is already in, this
 * one goes right after it. When Tap to play comes later, it goes in front of this one.
 */
internal fun hookPillTouch(touch: MutableMethod) {
    val first = (touch.getInstruction(0) as? ReferenceInstruction)?.reference as? MethodReference
    val at = if (first != null && "${first.definingClass}->${first.name}(${first.parameterTypes.joinToString("")})${first.returnType}" == TAP_CLOCK) 1 else 0
    touch.addInstructionsWithLabels(
        at,
        """
            invoke-static/range { p0 .. p1 }, $PILL_TOUCH
            move-result v0
            if-eqz v0, :instagram
            return v0
        """,
        ExternalLabel("instagram", touch.getInstruction(at)),
    )
}

/** The story viewer's pause and resume, which a list holds and plays its story with, and its own onResume. */
internal class StoryHold(val playback: ViewerPlayback, val shown: Method)

/**
 * What holds the story under a list (#403): the viewer's pause and resume ([findViewerPlayback])
 * and its own onResume. The resume's guard and the onResume's hook go in first thing, so nothing
 * may jump back to either's first instruction, and the guard's answer takes one of the resume's
 * locals. The stubs call the pause and resume from the extension's package, so the viewer and
 * both must be public. Fails before anything changes when any of it isn't so.
 */
internal fun BytecodePatchContext.findStoryHold(): StoryHold {
    val playback = findViewerPlayback(PATCH)
    val resume = playback.resume
    if (0 in resume.jumpTargets()) refuse("something in $STORY_VIEWER->${resume.name} jumps back to its first instruction")
    if (resume.localRegisterCount() < 1) refuse("$STORY_VIEWER->${resume.name} has no local register for the hold's answer")
    val viewer = classDefBy(STORY_VIEWER)
    val shown = viewer.methods.singleOrNull {
        it.name == "onResume" && it.returnType == "V" && it.parameterTypes.isEmpty() &&
            !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null
    } ?: refuse("$STORY_VIEWER has no onResume() of its own")
    if (0 in shown.jumpTargets()) refuse("something in $STORY_VIEWER->onResume jumps back to its first instruction")
    val closed = listOfNotNull(
        STORY_VIEWER.takeUnless { AccessFlags.PUBLIC.isSet(viewer.accessFlags) },
        "$STORY_VIEWER->${playback.pause.name}".takeUnless { AccessFlags.PUBLIC.isSet(playback.pause.accessFlags) },
        "$STORY_VIEWER->${resume.name}".takeUnless { AccessFlags.PUBLIC.isSet(resume.accessFlags) },
    )
    if (closed.isNotEmpty()) refuse("${closed.joinToString()} isn't public, so the extension can't reach it")
    return StoryHold(playback, shown)
}

/** Finds each of [HOLD_STUBS] in StoryMentions: static, void, taking its count of Objects. */
internal fun BytecodePatchContext.storyHoldStubs(): Map<String, MutableMethod> {
    val methods = mutableClassDefBy(STORY_MENTIONS).methods
    return HOLD_STUBS.mapValues { (name, count) ->
        methods.singleOrNull {
            it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
                it.parameterTypes.map(CharSequence::toString) == List(count) { OBJECT }
        } ?: refuse("$STORY_MENTIONS has no static void $name taking $count Objects")
    }
}

/**
 * Fills the stubs that hold and play the story: the hold pauses it through the viewer's own pause
 * with [HOLD_REASON], and the play plays it through the viewer's resume the way lifting a finger
 * does ("resume", true). Each stub's spare parameters are its registers. Then the viewer's
 * onResume tells [VIEWER_SHOWN] which viewer is on the screen, and its resume first asks
 * [HOLDS_STORY] and returns without playing while a list holds that viewer's story. Instagram's
 * own resumes all pass through it, the one onResume makes included.
 */
internal fun BytecodePatchContext.hookStoryHold(hold: StoryHold, stubs: Map<String, MutableMethod>) {
    stubs.getValue("holdStory").addInstructions(
        0,
        """
            check-cast p0, $STORY_VIEWER
            const-string p1, "$HOLD_REASON"
            ${hold.playback.pause.viewerInvoke()} { p0, p1 }, ${hold.playback.pause.call()}
            return-void
        """,
    )
    stubs.getValue("playStory").addInstructions(
        0,
        """
            check-cast p0, $STORY_VIEWER
            const-string p1, "resume"
            const/4 p2, 0x1
            ${hold.playback.resume.viewerInvoke()} { p0, p1, p2 }, ${hold.playback.resume.call()}
            return-void
        """,
    )
    val viewer = mutableClassDefBy(STORY_VIEWER)
    viewer.methods.single {
        it.name == hold.shown.name && it.parameterTypes.isEmpty() && it.returnType == "V" && !AccessFlags.STATIC.isSet(it.accessFlags)
    }.addInstructions(0, "invoke-static/range { p0 .. p0 }, $VIEWER_SHOWN")
    val resume = viewer.methods.single {
        it.name == hold.playback.resume.name &&
            AccessFlags.STATIC.isSet(it.accessFlags) == AccessFlags.STATIC.isSet(hold.playback.resume.accessFlags) &&
            it.parameterTypes.map(CharSequence::toString) == hold.playback.resume.parameterTypes.map(CharSequence::toString)
    }
    resume.addInstructionsWithLabels(
        0,
        """
            invoke-static/range { p0 .. p0 }, $HOLDS_STORY
            move-result v0
            if-eqz v0, :play
            return-void
        """,
        ExternalLabel("play", resume.getInstruction(0)),
    )
}

/**
 * The entry the story viewer names when its own tap on a mention opens that account's profile.
 * The tap's push of the profile is the one method of a class loading it that takes only the
 * profile's builder, and a profile the list opens names it too.
 */
internal const val STORY_ENTRY = "feed_story_header"

/** The stub that opens a profile over the story in the story's own screen (#403). Its last four are spares. */
internal const val OPEN_IN_APP =
    "$STORY_MENTIONS->openInApp(Ljava/lang/Object;Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Z"

private const val BUNDLE = "Landroid/os/Bundle;"

/** One step the story viewer's push takes on its navigator: [call], or setting [flag] to [value]. */
internal class NavigatorStep(val call: MethodReference?, val flag: FieldReference?, val value: Int)

/** What the story viewer's push hands the call that builds the profile, in its order. */
internal enum class ProfilePart { SESSION, FACTORY, BUILDER, CONFIG }

/**
 * How the story viewer opens a mentioned account's profile in its own screen (#403). [byName]
 * starts the profile's builder from the session, a username, the entry and the viewer's module,
 * [getter] answers the factory, and [fragment] builds the profile from the [parts] the push hands
 * it: on 386614099 the factory's own call taking the launch config [build] makes, on 386614098
 * and 386614100 a static call taking the factory and the builder. A navigator made by
 * [navigator] from the activity and the session takes the [steps]. [session] and [module] are
 * the viewer's own getters.
 */
internal class MentionProfileRoute(
    val session: String,
    val module: String,
    val byName: MethodReference,
    val build: MethodReference,
    val getter: MethodReference?,
    val fragment: MethodReference,
    val fragmentIsStatic: Boolean,
    val parts: List<ProfilePart>,
    val navigator: MethodReference,
    val steps: List<NavigatorStep>,
)

/**
 * Reads how the story viewer's own tap on a mention opens the profile (`0BW3->A0d` on 386614099):
 * the one builder making [LAUNCH_CONFIG] with no arguments, its one start taking the session and
 * three strings that asks the accounts cache about the first of them, the username, and the one
 * method of a class loading [STORY_ENTRY] that takes only the builder and makes a navigator from
 * the activity and the session. That method builds the profile from the session, the factory and
 * the builder or its launch config, and gives it to the navigator, with no branch. Every part the
 * stub calls must be public. Fails before anything changes when any of it isn't there once.
 */
internal fun BytecodePatchContext.findMentionProfileRoute(): MentionProfileRoute {
    val builds = classesCreating(LAUNCH_CONFIG).flatMap { it.methods }.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.isEmpty() && method.returnType == LAUNCH_CONFIG &&
            method.code().any { it.opcode == Opcode.NEW_INSTANCE && it.typeReference() == LAUNCH_CONFIG }
    }
    val build = builds.singleOrNull() ?: refuse("expected one builder making $LAUNCH_CONFIG, found ${builds.size}")
    val builder = build.definingClass
    val cache = modelUserCache
    val starts = classDefBy(builder).methods.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == builder &&
            method.parameterTypes.map(CharSequence::toString) == listOf(SESSION, STRING, STRING, STRING) && method.asksAbout(cache)
    }
    val byName = starts.singleOrNull() ?: refuse("expected one start of $builder from a username, found ${starts.size}")
    val pushes = classesLoadingString(STORY_ENTRY).flatMap { it.methods }.filter { method ->
        method.returnType == "V" && method.parameterTypes.map(CharSequence::toString) == listOf(builder) &&
            method.code().any { it.called()?.let { call -> call.name == "<init>" && call.parameterTypes.map(CharSequence::toString) == listOf(ACTIVITY, SESSION) } == true }
    }
    val push = pushes.singleOrNull() ?: refuse("expected one push of a profile from $builder in the story viewer, found ${pushes.size}")
    val code = push.code()
    if (code.any { it is OffsetInstruction }) refuse("the story viewer's push of a profile branches")

    val built = code.indices.filter { index ->
        code[index].called()?.let { SESSION in it.parameterTypes.map(CharSequence::toString) && extendsClass(it.returnType, FRAGMENT) } == true
    }
    val builtAt = built.singleOrNull() ?: refuse("expected the story viewer's push to build one profile, found ${built.size}")
    val fragment = code[builtAt].called()!!
    val fragmentIsStatic = when (code[builtAt].opcode) {
        Opcode.INVOKE_STATIC -> true
        Opcode.INVOKE_VIRTUAL -> false
        else -> refuse("the story viewer's push builds the profile in a ${code[builtAt].opcode.name}")
    }
    val profile = code.getOrNull(builtAt + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT }?.let { (it as OneRegisterInstruction).registerA }
        ?: refuse("the story viewer's push doesn't keep the profile it builds")
    // Where each value the push hands the profile's build came from: the session it holds, a getter
    // with no arguments (the factory), the builder it takes, or the launch config the builder makes.
    val builderAt = push.readOnly().implementation!!.registerCount - 1
    val sources = hashMapOf(builderAt to ProfilePart.BUILDER)
    val gotten = HashMap<Int, MethodReference>()
    for (index in 0 until builtAt) {
        val instruction = code[index]
        if (!instruction.opcode.setsRegister()) continue
        val written = (instruction as OneRegisterInstruction).registerA
        val before = if (index > 0) code[index - 1] else instruction
        val call = before.called()
        gotten.remove(written)
        val source = when {
            instruction.opcode == Opcode.IGET_OBJECT && instruction.fieldReference()?.type == SESSION -> ProfilePart.SESSION
            instruction.opcode != Opcode.MOVE_RESULT_OBJECT -> null
            call == null -> null
            before.opcode == Opcode.INVOKE_STATIC && call.parameterTypes.isEmpty() -> ProfilePart.FACTORY.also { gotten[written] = call }
            call.text() == build.text() && before.registers() == listOf(builderAt) -> ProfilePart.CONFIG
            else -> null
        }
        if (source == null) sources.remove(written) else sources[written] = source
    }
    val handedOn = code[builtAt].registers()
    val parts = handedOn.map { sources[it] ?: refuse("the story viewer's push builds the profile from a value it works out") }
    if (!fragmentIsStatic && parts.first() != ProfilePart.FACTORY) refuse("the story viewer's push builds the profile on something besides the factory")
    if (ProfilePart.BUILDER in parts && ProfilePart.CONFIG in parts) refuse("the story viewer's push builds the profile from both the builder and its launch config")
    val factories = handedOn.filter { sources[it] == ProfilePart.FACTORY }.mapNotNull { gotten[it] }.distinctBy { it.text() }
    if (factories.size > 1) refuse("the story viewer's push builds the profile from ${factories.size} factories")
    val getter = factories.singleOrNull()

    val made = code.indices.filter { code[it].opcode == Opcode.NEW_INSTANCE }
    val at = made.singleOrNull() ?: refuse("expected the story viewer's push to make one navigator, found ${made.size}")
    val type = code[at].typeReference()!!
    val navigator = code.getOrNull(at + 1)?.called()?.takeIf {
        it.name == "<init>" && it.definingClass == type && it.parameterTypes.map(CharSequence::toString) == listOf(ACTIVITY, SESSION)
    } ?: refuse("$type isn't made from an activity and a session")
    val held = (code[at] as OneRegisterInstruction).registerA
    // Each const the push loads, by register, so a flag it sets and a Bundle it leaves out are read as written.
    val literals = HashMap<Int, Int>()
    val steps = mutableListOf<NavigatorStep>()
    for ((index, instruction) in code.withIndex()) {
        val call = instruction.called()
        val used = instruction.registers()
        if (index > at + 1) when {
            instruction.opcode == Opcode.IPUT_BOOLEAN && (instruction as TwoRegisterInstruction).registerB == held -> {
                val flag = instruction.fieldReference()!!
                if (flag.definingClass != type) refuse("the story viewer's push sets ${flag.text()} on its navigator")
                steps += NavigatorStep(null, flag, literals[(instruction as TwoRegisterInstruction).registerA] ?: refuse("the story viewer's push sets ${flag.name} to a value it works out"))
            }
            call != null && held in used -> {
                val handed = used.drop(1)
                val fits = instruction.opcode == Opcode.INVOKE_VIRTUAL && call.definingClass == type && used.first() == held &&
                    call.returnType == "V" && when (call.parameterTypes.map(CharSequence::toString)) {
                        emptyList<String>() -> true
                        listOf(FRAGMENT) -> handed == listOf(profile)
                        listOf(BUNDLE, FRAGMENT) -> literals[handed[0]] == 0 && handed[1] == profile
                        else -> false
                    }
                if (!fits) refuse("the story viewer's push hands its navigator to ${call.text()}")
                steps += NavigatorStep(call, null, 0)
            }
            held in used -> refuse("the story viewer's push uses its navigator in a ${instruction.opcode.name}")
        }
        if (instruction.opcode.setsRegister()) {
            val written = (instruction as OneRegisterInstruction).registerA
            if (index > at && written == held) refuse("the story viewer's push overwrites its navigator")
            if (instruction is NarrowLiteralInstruction) literals[written] = instruction.narrowLiteral else literals.remove(written)
        }
    }
    val handing = steps.count { step -> step.call?.parameterTypes?.any { it.toString() == FRAGMENT } == true }
    if (handing != 1) refuse("the story viewer's push gives its navigator the profile $handing times")

    if (!extendsClass(STORY_VIEWER, FRAGMENT)) refuse("$STORY_VIEWER isn't a Fragment")
    val session = viewerGetter("getSession", SESSION)
    val module = viewerGetter("getModuleName", STRING)
    val called = listOfNotNull(byName, build.takeIf { ProfilePart.CONFIG in parts }, getter, fragment, navigator) + steps.mapNotNull { it.call }
    val closed = called.filterNot { isOpen(it) }.map { it.text() } + steps.mapNotNull { it.flag }.filterNot { isOpen(it) }.map { it.text() }
    if (closed.isNotEmpty()) refuse("${closed.joinToString()} isn't public, so the extension can't reach it")
    return MentionProfileRoute(session, module, byName, build, getter, fragment, fragmentIsStatic, parts, navigator, steps)
}

/** [findMentionProfileRoute], or null after the patch log says why: the list then opens a profile by its link. */
internal fun BytecodePatchContext.mentionProfileRouteOrLink(): MentionProfileRoute? = try {
    findMentionProfileRoute()
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. $PATCH goes in with the list opening a profile by its link.")
    null
}

/**
 * Writes [OPEN_IN_APP]: it reads the viewer's activity, session and module, starts the profile's
 * builder from the username with [STORY_ENTRY], builds the profile from what the push hands its
 * build and gives it to a navigator the way the story viewer's push does, then answers true. A viewer with no
 * activity answers false, and the list opens the profile's link. The spares are its registers.
 */
internal fun BytecodePatchContext.writeProfileOpen(route: MentionProfileRoute) {
    val stub = mutableClassDefBy(STORY_MENTIONS).methods.single { it.call() == OPEN_IN_APP }
    val steps = route.steps.joinToString("\n") { step ->
        val call = step.call
        when {
            call == null -> "const/4 p5, ${step.value}\niput-boolean p5, p4, ${step.flag!!.text()}"
            call.parameterTypes.isEmpty() -> "invoke-virtual { p4 }, ${call.text()}"
            call.parameterTypes.size == 1 -> "invoke-virtual { p4, p1 }, ${call.text()}"
            else -> "const/4 p5, 0x0\ninvoke-virtual { p4, p5, p1 }, ${call.text()}"
        }
    }
    val config = if (ProfilePart.CONFIG in route.parts) "invoke-virtual { p1 }, ${route.build.text()}\nmove-result-object p1\n" else ""
    val factory = route.getter?.let { "invoke-static { }, ${it.text()}\nmove-result-object p5\n" }.orEmpty()
    val handed = route.parts.joinToString(", ") { part ->
        when (part) {
            ProfilePart.SESSION -> "p3"
            ProfilePart.FACTORY -> "p5"
            ProfilePart.BUILDER, ProfilePart.CONFIG -> "p1"
        }
    }
    val kind = if (route.fragmentIsStatic) "invoke-static" else "invoke-virtual"
    stub.addInstructionsWithLabels(
        0,
        """
            check-cast p0, $STORY_VIEWER
            invoke-virtual { p0 }, $FRAGMENT->getActivity()$ACTIVITY
            move-result-object p2
            if-eqz p2, :none
            invoke-virtual { p0 }, ${route.session}
            move-result-object p3
            if-eqz p3, :none
            invoke-virtual { p0 }, ${route.module}
            move-result-object p4
            const-string p5, "$STORY_ENTRY"
            invoke-static { p3, p1, p5, p4 }, ${route.byName.text()}
            move-result-object p1
        """.trimIndent() + "\n" + config + factory + """
            $kind { $handed }, ${route.fragment.text()}
            move-result-object p1
            new-instance p4, ${route.navigator.definingClass}
            invoke-direct { p4, p2, p3 }, ${route.navigator.text()}
        """.trimIndent() + "\n" + steps + "\n" + """
            const/4 p0, 0x1
            return p0
            :none
            const/4 p0, 0x0
            return p0
        """.trimIndent(),
    )
}

/** The story viewer's own getter [name] answering [returns], declared on it or a class it extends, as the stub calls it. */
private fun BytecodePatchContext.viewerGetter(name: String, returns: String): String {
    for (type in superclassChain(STORY_VIEWER)) {
        val owner = classDefByOrNull(type) ?: break
        val getter = owner.methods.firstOrNull {
            it.name == name && it.parameterTypes.isEmpty() && it.returnType == returns && !AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: continue
        if (!AccessFlags.PUBLIC.isSet(owner.accessFlags) || !AccessFlags.PUBLIC.isSet(getter.accessFlags)) refuse("$type->$name isn't public")
        return "$STORY_VIEWER->$name()$returns"
    }
    refuse("$STORY_VIEWER has no $name() answering $returns")
}

/** Whether this static method hands its second parameter, the username, to a call into [cache]. */
private fun Method.asksAbout(cache: String): Boolean {
    val implementation = readOnly().implementation ?: return false
    val name = implementation.registerCount - parameterTypes.size + 1
    return implementation.instructions.any { it.called()?.definingClass == cache && name in it.registers() }
}

private fun BytecodePatchContext.isOpen(call: MethodReference): Boolean {
    val owner = classDefByOrNull(call.definingClass) ?: return false
    val method = owner.methods.firstOrNull {
        it.name == call.name && it.returnType == call.returnType &&
            it.parameterTypes.map(CharSequence::toString) == call.parameterTypes.map(CharSequence::toString)
    } ?: return false
    return AccessFlags.PUBLIC.isSet(owner.accessFlags) && AccessFlags.PUBLIC.isSet(method.accessFlags)
}

private fun BytecodePatchContext.isOpen(field: FieldReference): Boolean {
    val owner = classDefByOrNull(field.definingClass) ?: return false
    val held = owner.fields.firstOrNull { it.name == field.name && it.type == field.type } ?: return false
    return AccessFlags.PUBLIC.isSet(owner.accessFlags) && AccessFlags.PUBLIC.isSet(held.accessFlags) && !AccessFlags.FINAL.isSet(held.accessFlags)
}

private fun MethodReference.text() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun FieldReference.text() = "$definingClass->$name:$type"

private fun Instruction.called(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.typeReference(): String? = ((this as? ReferenceInstruction)?.reference as? TypeReference)?.type

private fun Instruction.registers(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is ThreeRegisterInstruction -> listOf(registerA, registerB, registerC)
    is TwoRegisterInstruction -> listOf(registerA, registerB)
    is OneRegisterInstruction -> listOf(registerA)
    else -> emptyList()
}

private fun Method.call() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

/** Where this method first loads [BIND_MEDIA], held or asked of a string pool, or -1. */
private fun BytecodePatchContext.bindMediaAt(method: Method): Int {
    val code = method.code()
    return code.indices.firstOrNull { stringLoadedAt(code, it) == BIND_MEDIA } ?: -1
}

/** A static `(I)String` method: the shape of Redex's pools of shared strings. */
private fun Method.isStringPool() = AccessFlags.STATIC.isSet(accessFlags) && returnType == STRING &&
    parameterTypes.map(Any::toString) == listOf("I")

private fun Instruction.fieldReference(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference
