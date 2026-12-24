/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.origin

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.download.activeTrialBridge
import app.morphe.patches.instagram.download.mediaIdGetter
import app.morphe.patches.instagram.download.mediaTypeBridge
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.reels.profiletabbar.OPEN_PROFILE_PAGE
import app.morphe.patches.instagram.reels.profiletabbar.SHORT_DRAMA_PROFILE
import app.morphe.patches.instagram.reels.profiletabbar.authorProfileOpeners
import app.morphe.util.RegisterLiveness
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import app.morphe.patches.instagram.misc.extension.modelMedia

internal const val REEL_ORIGIN = "$EXTENSION_PACKAGE/reels/ReelOrigin;"
internal const val OPENING = "$REEL_ORIGIN->opening(Ljava/lang/Object;)V"
internal const val TAB_RESUMED = "$REEL_ORIGIN->reelsTabResumed(Ljava/lang/Object;)V"
internal const val GRID_RESUMED = "$REEL_ORIGIN->postsGridResumed(Ljava/lang/Object;)V"
internal const val TILE_BOUND = "$REEL_ORIGIN->postsTileBound(Ljava/lang/Object;Ljava/lang/Object;)V"

internal val BytecodePatchContext.MEDIA: String get() = modelMedia
internal const val FRAGMENT = "Landroidx/fragment/app/Fragment;"
internal const val FRAGMENT_ACTIVITY = "Landroidx/fragment/app/FragmentActivity;"
internal const val BUNDLE = "Landroid/os/Bundle;"
internal const val RECYCLER_VIEW = "Landroidx/recyclerview/widget/RecyclerView;"
internal const val TRANSITION_NAME = "Landroid/view/View;->getTransitionName()Ljava/lang/String;"

/**
 * The Reels tab's argument the extension reads to know whose profile it is. 456 dropped the purge
 * markers the tab was found by, so the tab is the class whose onCreate reads this, and the opener the
 * Reels viewer's author row calls is Keep the tab bar on a reel's profile's [authorProfileOpeners].
 */
internal const val USER_KEY = "ClipsProfileTabFragment.ARGS_PROFILE_USER_ID"

/**
 * A profile's posts grid, which keeps its name and holds no marker, and the argument the extension
 * reads to tell its main grid from its tagged one. A photo reel's tile sits there (#225).
 */
internal const val POSTS_GRID = "Lcom/instagram/profile/fragment/ProfileMediaTabFragment;"
internal const val GRID_KEY = "ProfileMediaTabFragment.profile_tab_identifier"

/**
 * What the posts grid's tile binder names a tile's picture by, its place in the grid after it. 454
 * names the tile by nothing the search can match, so the binder hands the extension the tile and its
 * media instead (#689).
 */
internal const val POSTS_TILE = "profile_grid_item_"

/**
 * What the patch writes into: the profile opener and the reel's media field it reads, the Reels
 * tab's onResume, for photo reels the posts grid's, and the step that writes the trial reel bridge,
 * each of the last two when it can be told. Up to 457 the opener's argument holds the media itself.
 * 458's holds the reel's item, [item], and [media] is that item's field.
 */
internal class ReelOriginTargets(
    val openProfile: Method,
    val media: Field,
    val tabResume: Method,
    val photoReels: PhotoReelTargets?,
    val writeTrial: (() -> Unit)?,
    val item: Field? = null,
)

/**
 * The posts grid's onResume, its tile binder, and the step that writes the media type bridge the
 * extension reads.
 */
internal class PhotoReelTargets(val gridResume: Method, val tileBind: TileBind, val writeMediaType: () -> Unit)

/** The posts grid's tile binder, the p register of the grid item it binds, and that item's Media field. */
internal class TileBind(val method: Method, val item: Int, val media: FieldReference)

private fun refuse(why: String): Nothing = throw PatchException("$REEL_ORIGIN_PATCH: $why")

/**
 * Resolve both hook sites and prove what the extension relies on, before any edit. The profile
 * opener is the one method loading both of its strings, an instance method of one object, whose
 * class has one Media field it reads; nothing jumps to its first instruction, and v0 is a local it
 * writes before any read, so the hook can borrow it. Media has a public id getter. The Reels tab is
 * the one class whose onCreate(Bundle) reads the user id key; its onResume is the framework's own
 * ()V, entered only at its first instruction, in a Fragment whose getActivity, getArguments and
 * isResumed are public. The same class looks a tile up by its transition name and keeps its grid in
 * one public RecyclerView field. The extension has both methods.
 */
internal fun BytecodePatchContext.findReelOriginTargets(): ReelOriginTargets {
    val openers = authorProfileOpeners()
    val open = openers.singleOrNull() ?: refuse(
        "expected one method loading both $OPEN_PROFILE_PAGE and $SHORT_DRAMA_PROFILE, found " + named(openers),
    )
    val opener = "${open.definingClass}->${open.name}"
    if (AccessFlags.STATIC.isSet(open.accessFlags)) refuse("$opener is static")
    val destination = open.parameterTypes.singleOrNull()?.toString()?.takeIf { it.startsWith("L") }
        ?: refuse("$opener doesn't take one object")
    if (open.implementation?.instructions?.firstOrNull() == null) refuse("$opener has no body")
    if (0 in open.jumpTargets()) refuse("a jump or exception handler enters $opener at its first instruction")
    if (open.localRegisterCount() < 1) refuse("$opener has no local register for the hook")
    if (0 in RegisterLiveness.of(open).liveInto(0)) refuse("$opener reads v0 before writing it")
    val held = classDefByOrNull(destination)?.fields?.filter { !AccessFlags.STATIC.isSet(it.accessFlags) } ?: emptyList()
    val own = held.filter { it.type == MEDIA }
    // 458's argument holds the reel's item in place of its media, and the item holds the media
    // (0Oba.A01 is the item 0050, whose A0g is the Media, on 386421780).
    val through = if (own.isEmpty()) held.mapNotNull { item -> onlyMediaOf(item.type)?.let { item to it } } else emptyList()
    val (item, media) = when {
        own.size == 1 -> null to own.single()
        through.size == 1 -> through.single()
        else -> refuse("$destination doesn't hold exactly one $MEDIA")
    }
    val read = item ?: media
    if (open.implementation!!.instructions.none { instruction ->
            instruction.opcode == Opcode.IGET_OBJECT &&
                ((instruction as ReferenceInstruction).reference as FieldReference).let {
                    it.definingClass == destination && it.name == read.name && it.type == read.type
                }
        }) refuse("$opener doesn't read $destination->${read.name}")
    // The opener reads its argument's own field, so it can. The item's media it doesn't read itself.
    if (item != null && (!AccessFlags.PUBLIC.isSet(media.accessFlags) || classDefByOrNull(item.type)?.let { AccessFlags.PUBLIC.isSet(it.accessFlags) } != true)) {
        refuse("${item.type}->${media.name} isn't a public field of a public class, so the opener can't read it")
    }
    mediaIdGetter() ?: refuse("$MEDIA has no public id getter answering a String")

    val creates = classesLoadingString(USER_KEY).flatMap { it.methods }.filter {
        it.name == "onCreate" && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(BUNDLE) &&
            !AccessFlags.STATIC.isSet(it.accessFlags) && loadsString(it, USER_KEY)
    }
    val create = creates.singleOrNull() ?: refuse("expected one onCreate(Bundle) reading $USER_KEY, found " + named(creates))
    val tab = classDefByOrNull(create.definingClass) ?: refuse("no Reels tab class")
    val resume = tab.methods.singleOrNull {
        it.name == "onResume" && it.returnType == "V" && it.parameterTypes.isEmpty() && !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("the Reels tab ${tab.type} has no instance onResume()V")
    if (resume.implementation?.instructions?.firstOrNull() == null) refuse("the Reels tab's onResume has no body")
    if (0 in resume.jumpTargets()) refuse("a jump or exception handler enters the Reels tab's onResume at its first instruction")
    if (tab.methods.none { method -> method.calls().any { it == TRANSITION_NAME } }) {
        refuse("the Reels tab doesn't look its tiles up by transition name")
    }
    val grids = tab.fields.filter { it.type == RECYCLER_VIEW && !AccessFlags.STATIC.isSet(it.accessFlags) }
    if (grids.size != 1) refuse("the Reels tab has ${grids.size} RecyclerView fields, not one")
    if (!AccessFlags.PUBLIC.isSet(grids.single().accessFlags)) refuse("the Reels tab's grid ${grids.single().name} isn't public")

    val fragment = superclasses(tab).firstOrNull { it.type == FRAGMENT } ?: refuse("the Reels tab isn't a $FRAGMENT")
    for ((name, returns) in listOf("getActivity" to FRAGMENT_ACTIVITY, "getArguments" to BUNDLE, "isResumed" to "Z")) {
        fragment.methods.singleOrNull {
            it.name == name && it.returnType == returns && it.parameterTypes.isEmpty() &&
                AccessFlags.PUBLIC.isSet(it.accessFlags) && !AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: refuse("$FRAGMENT has no public $name()$returns")
    }

    val extension = classDefByOrNull(REEL_ORIGIN)
    for (name in listOf("opening", "reelsTabResumed")) {
        extension?.methods?.singleOrNull {
            it.name == name && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;") &&
                AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: refuse("extension has no public static $name(Ljava/lang/Object;)V")
    }
    return ReelOriginTargets(open, media, resume, findPhotoReelTargets(), findTrialBridge(), item)
}

/** The one instance Media field [type] declares, or null when it's not in the app or holds none or several. */
private fun BytecodePatchContext.onlyMediaOf(type: String): Field? =
    classDefByOrNull(type)?.fields?.filter { it.type == MEDIA && !AccessFlags.STATIC.isSet(it.accessFlags) }?.singleOrNull()

/**
 * Media's one getter of `is_active_trial`, which the extension reads to skip a trial reel, one that
 * isn't on its poster's profile (#225). Only that skip needs it, so a build where it can't be told
 * answers null, after the patch log says why, and every reel is looked for.
 */
private fun BytecodePatchContext.findTrialBridge(): (() -> Unit)? = try {
    activeTrialBridge(REEL_ORIGIN_PATCH)
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. $REEL_ORIGIN_PATCH goes in looking for trial reels too.")
    null
}

/**
 * The posts grid's hook site and the media type bridge, proved the same way: the grid's own
 * onResume()V, still holding itself just past its one super.onResume(), in a Fragment that creates it
 * reading [GRID_KEY] and keeps its grid in one public RecyclerView field; the extension's
 * postsGridResumed; the grid's tile binder ([findTileBind]); and Media's one getter of `media_type`.
 * Photo reels alone need them, so a build where any can't be told answers null, after the patch log
 * says why, and the patch goes in finding video reels alone.
 */
private fun BytecodePatchContext.findPhotoReelTargets(): PhotoReelTargets? = try {
    val grid = classDefByOrNull(POSTS_GRID) ?: refuse("no $POSTS_GRID")
    val resume = grid.methods.singleOrNull {
        it.name == "onResume" && it.returnType == "V" && it.parameterTypes.isEmpty() && !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("the posts grid has no instance onResume()V")
    resume.requireThisIntact(REEL_ORIGIN_PATCH, listOf(resume.afterSuperResume()))
    val create = grid.methods.singleOrNull { it.name == "onCreate" && it.parameterTypes.map(Any::toString) == listOf(BUNDLE) }
    if (create == null || GRID_KEY !in create.strings()) refuse("the posts grid's onCreate doesn't read $GRID_KEY")
    val grids = grid.fields.filter { it.type == RECYCLER_VIEW && !AccessFlags.STATIC.isSet(it.accessFlags) }
    if (grids.size != 1) refuse("the posts grid has ${grids.size} RecyclerView fields, not one")
    if (!AccessFlags.PUBLIC.isSet(grids.single().accessFlags)) refuse("the posts grid's ${grids.single().name} isn't public")
    if (superclasses(grid).none { it.type == FRAGMENT }) refuse("the posts grid isn't a $FRAGMENT")
    classDefByOrNull(REEL_ORIGIN)?.methods?.singleOrNull {
        it.name == "postsGridResumed" && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;") &&
            AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("extension has no public static postsGridResumed(Ljava/lang/Object;)V")
    PhotoReelTargets(resume, findTileBind(), mediaTypeBridge(REEL_ORIGIN_PATCH))
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. $REEL_ORIGIN_PATCH goes in finding video reels alone.")
    null
}

/**
 * The posts grid's tile binder: the one method loading [POSTS_TILE], an instance method returning
 * void, which reads one Media field of the grid item it binds, the one parameter of that field's
 * class. Nothing jumps to its first instruction, and it has two locals for the hook to borrow there.
 * The extension's [owner] has the public static [hook] taking the tile and the media. Mark what
 * you've saved hooks the same binder from Download any video ([patch]) for its dot (#1097).
 */
internal fun BytecodePatchContext.findTileBind(
    patch: String = REEL_ORIGIN_PATCH,
    owner: String = REEL_ORIGIN,
    hook: String = "postsTileBound",
): TileBind {
    fun refuse(why: String): Nothing = throw PatchException("$patch: $why")
    val binders = classesLoadingString(POSTS_TILE).flatMap { it.methods }.filter { loadsString(it, POSTS_TILE) }
    val bind = binders.singleOrNull() ?: refuse(
        "expected one method loading $POSTS_TILE, found " +
            if (binders.isEmpty()) "none" else binders.joinToString { "${it.definingClass}->${it.name}" },
    )
    val binder = "${bind.definingClass}->${bind.name}"
    if (AccessFlags.STATIC.isSet(bind.accessFlags) || bind.returnType != "V") refuse("$binder isn't an instance method returning void")
    val code = bind.implementation?.instructions?.toList() ?: refuse("$binder has no body")
    val parameters = bind.parameterTypes.map(Any::toString)
    val reads = code.filter { it.opcode == Opcode.IGET_OBJECT }
        .map { (it as ReferenceInstruction).reference as FieldReference }
        .filter { it.type == MEDIA && parameters.count(it.definingClass::equals) == 1 }
        .distinctBy { it.toString() }
    val media = reads.singleOrNull()
        ?: refuse("$binder doesn't read one $MEDIA of an item it binds, found ${reads.size}")
    classDefByOrNull(media.definingClass)?.fields?.singleOrNull {
        it.name == media.name && it.type == MEDIA && !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("${media.definingClass} doesn't declare ${media.name}")
    if (0 in bind.jumpTargets()) refuse("a jump or exception handler enters $binder at its first instruction")
    if (bind.localRegisterCount() < 2) refuse("$binder has fewer than two local registers for the hook")
    classDefByOrNull(owner)?.methods?.singleOrNull {
        it.name == hook && it.returnType == "V" &&
            it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;", "Ljava/lang/Object;") &&
            AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("extension has no public static $hook(Ljava/lang/Object;Ljava/lang/Object;)V")
    val before = parameters.subList(0, parameters.indexOf(media.definingClass))
    return TileBind(bind, 1 + before.sumOf { if (it == "J" || it == "D") 2 else 1 }, media)
}

/**
 * Where the posts grid's hook goes: just past the grid onResume's one super.onResume(), which nothing
 * jumps to. Not its first instruction, which Profile posts as a list takes. Read again on the method
 * being written, where that patch's call may already sit in front.
 */
internal fun Method.afterSuperResume(): Int {
    val code = implementation?.instructions?.toList() ?: refuse("the posts grid's onResume has no body")
    val supers = code.indices.filter { at ->
        val called = (code[at] as? ReferenceInstruction)?.reference as? MethodReference
        code[at].opcode == Opcode.INVOKE_SUPER && called?.name == "onResume" && called.returnType == "V" &&
            called.parameterTypes.isEmpty()
    }
    val index = (supers.singleOrNull() ?: refuse("the posts grid's onResume doesn't call super.onResume once, found ${supers.size}")) + 1
    if (index !in code.indices) refuse("the posts grid's onResume ends on its super call")
    if (index in jumpTargets()) refuse("something in the posts grid's onResume jumps to just past its super call")
    return index
}

private fun named(methods: List<Method>): String =
    if (methods.isEmpty()) "none" else methods.joinToString { "${it.definingClass}->${it.name}" }

/** [tab]'s superclasses as far as this APK defines them, nearest first. */
private fun BytecodePatchContext.superclasses(tab: ClassDef): List<ClassDef> {
    val found = mutableListOf<ClassDef>()
    var next = tab.superclass
    while (next != null && found.size < 16) {
        val superclass = classDefByOrNull(next) ?: break
        found += superclass
        next = superclass.superclass
    }
    return found
}

private fun Method.strings(): Set<String> = readOnly().implementation?.instructions
    ?.mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }?.toSet().orEmpty()

private fun Method.calls(): List<String> = readOnly().implementation?.instructions
    ?.mapNotNull { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.toString() }.orEmpty()
