/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.reelsort

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.altTextBridge
import app.morphe.patches.instagram.download.captionBridges
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.patches.instagram.reels.origin.BUNDLE
import app.morphe.patches.instagram.reels.origin.USER_KEY
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.instagram.reels.partnership.isStaticStub
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val LOADED_SEARCH_PATCH = "$REEL_SORT_PATCH, search loaded posts"
internal const val LOADED_SEARCH_STATUS = "profileLoadedSearch"
internal const val LOADED_SEARCH = "$EXTENSION_PACKAGE/profile/LoadedSearch;"
internal const val MAY_LOAD_MORE = "$LOADED_SEARCH->mayLoadMore(Ljava/lang/Object;)I"
internal const val MAY_FETCH_MORE = "$LOADED_SEARCH->mayFetchMore(Ljava/lang/Object;)I"

/** What a profile's screen logs as it loads the next page of one of its tabs, kept in Instagram's builds. */
internal const val PROFILE_LOAD_MORE = "UserDetailFragment.loadMore"

private const val OBJECT = "Ljava/lang/Object;"
private const val LIST = "Ljava/util/List;"

/** A reels fetcher's own fetch, which its next page goes through: (max id, cursor, items, three flags). */
private val FETCH = listOf("Ljava/lang/Long;", "Ljava/lang/String;", LIST, "Z", "Z", "Z")

/**
 * What the search hooks: both grids (as Order of loaded posts finds them), the profile's load more,
 * the reels fetcher's fetch of its next page, and the Reels grid's flag for the rows it keeps and its
 * method showing them again.
 */
internal class LoadedSearchSites(
    val posts: LoadedGrid,
    val reels: LoadedGrid,
    val loadMore: Method,
    val fetchMore: Method,
    val reelsKept: FieldReference,
    val reelsShow: Method,
)

private fun refuse(why: String): Nothing = throw PatchException("$LOADED_SEARCH_PATCH: $why")

/**
 * The search, ready to go in, or null after the patch log says why it can't (#1095). Found before
 * Order of loaded posts changes the grids, and put in only with it.
 */
internal fun BytecodePatchContext.loadedSearch(): (() -> Unit)? = try {
    val sites = findLoadedSearch()
    val caption = captionBridges(LOADED_SEARCH_PATCH, "$REEL_SORT_PATCH goes in without Search loaded posts")
        ?: refuse("can't read a post's caption in this Instagram build")
    val altText = try {
        altTextBridge(LOADED_SEARCH_PATCH)
    } catch (unknown: PatchException) {
        patchLog.warning("${unknown.message}. Search loaded posts goes in without alt text.")
        null
    }
    val write: () -> Unit = {
        applyLoadedSearch(sites)
        caption()
        altText?.invoke()
    }
    write
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. $REEL_SORT_PATCH goes in without Search loaded posts.")
    null
}

/**
 * Finds what the search hooks, and proves the extension has its hooks and stubs, before anything
 * changes.
 *
 * The profile's load more is the one instance method logging [PROFILE_LOAD_MORE], taking the tab and
 * answering nothing, on every tab. The Reels tab (the class whose onCreate reads [USER_KEY]) pages
 * through its fetcher's own (List) method, which hands the fetch on with no cursor: the one such
 * method the tab calls. The Reels grid keeps the rows it built behind a flag its build reads first and
 * shows them through its one ()V method calling the build. Nothing may jump to where a guard goes.
 */
internal fun BytecodePatchContext.findLoadedSearch(): LoadedSearchSites {
    val extension = classDefByOrNull(LOADED_SEARCH) ?: refuse("the extension has no $LOADED_SEARCH")
    for (hook in listOf(MAY_LOAD_MORE, MAY_FETCH_MORE)) {
        if (extension.methods.none { it.signature() == hook && AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }) {
            refuse("the extension has no public static $hook")
        }
    }
    for (stub in listOf("rebuildPosts", "rebuildReels")) {
        if (extension.methods.none { it.isStaticStub(stub, listOf(OBJECT), "V") }) refuse("the extension has no static $stub(Object)V to fill")
    }
    val grids = try {
        findLoadedPosts()
    } catch (unknown: PatchException) {
        refuse(unknown.message ?: "a profile grid didn't match")
    }
    val loadMore = profileLoadMore()
    val fetchMore = reelsFetchMore()
    val (kept, show) = reelsShow(grids.reels)
    val posts = grids.posts
    val postsClass = classDefByOrNull(posts.owner) ?: refuse("this build has no ${posts.owner}")
    if (!AccessFlags.PUBLIC.isSet(postsClass.accessFlags) || !AccessFlags.PUBLIC.isSet(posts.method.accessFlags)) {
        refuse("${posts.owner}->${posts.method.name} isn't public, so the extension can't rebuild the posts grid")
    }
    return LoadedSearchSites(posts, grids.reels, loadMore, fetchMore, kept, show)
}

/** The profile's load more: the one instance (tab)V method logging [PROFILE_LOAD_MORE]. */
internal fun BytecodePatchContext.profileLoadMore(): Method {
    val found = classesLoadingString(PROFILE_LOAD_MORE).flatMap { it.methods }.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.parameterTypes.size == 1 &&
            it.parameterTypes.single().startsWith("L") && loadsString(it, PROFILE_LOAD_MORE)
    }
    val method = found.singleOrNull() ?: refuse("expected one (tab)V method logging $PROFILE_LOAD_MORE, found ${found.size}")
    return guardable(method, "the profile's load more")
}

/** The class of a profile's Reels tab: the one whose onCreate(Bundle) reads [USER_KEY]. */
internal fun BytecodePatchContext.reelsTab(): ClassDef {
    val creates = classesLoadingString(USER_KEY).flatMap { it.methods }.filter {
        it.name == "onCreate" && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(BUNDLE) &&
            !AccessFlags.STATIC.isSet(it.accessFlags) && loadsString(it, USER_KEY)
    }
    val create = creates.singleOrNull() ?: refuse("expected one onCreate(Bundle) reading $USER_KEY, found ${creates.size}")
    return classDefByOrNull(create.definingClass) ?: refuse("no Reels tab class")
}

/**
 * The reels fetcher's fetch of its next page: the instance (List)V method the Reels tab calls whose
 * body hands the fetch on to its class's own (Long, String, List, Z, Z, Z)V fetch.
 */
internal fun BytecodePatchContext.reelsFetchMore(): Method {
    val tab = reelsTab()
    val found = tab.methods.flatMap { it.code() }.mapNotNull { instruction ->
        if (instruction.opcode != Opcode.INVOKE_VIRTUAL && instruction.opcode != Opcode.INVOKE_VIRTUAL_RANGE) return@mapNotNull null
        val call = instruction.methodRef() ?: return@mapNotNull null
        if (call.returnType != "V" || call.parameterTypes.map(Any::toString) != listOf(LIST)) return@mapNotNull null
        val owner = classDefByOrNull(call.definingClass) ?: return@mapNotNull null
        owner.methods.singleOrNull {
            it.name == call.name && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(LIST) &&
                !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null
        }?.takeIf { method ->
            method.code().any { inner ->
                val fetch = inner.methodRef()
                fetch != null && fetch.definingClass == owner.type && fetch.returnType == "V" && fetch.parameterTypes.map(Any::toString) == FETCH
            }
        }
    }.distinctBy { it.signature() }
    val method = found.singleOrNull() ?: refuse("expected the Reels tab to page through one fetcher method handing on its fetch, found ${found.size}")
    return guardable(method, "the Reels tab's fetch of its next page")
}

/**
 * The Reels grid's flag for the rows it keeps, the first boolean of its own its build reads off the
 * grid, and its one public ()V method calling the build, which shows the rows again.
 */
private fun BytecodePatchContext.reelsShow(reels: LoadedGrid): Pair<FieldReference, Method> {
    val code = reels.method.code()
    val grid = reels.method.implementation!!.registerCount - 1
    val kept = (0 until reels.read).map { code[it] }.firstOrNull {
        it.opcode == Opcode.IGET_BOOLEAN && (it as TwoRegisterInstruction).registerB == grid && it.fieldRef()?.definingClass == reels.owner
    }?.fieldRef() ?: refuse("the Reels grid's build reads no flag of its own before its loaded reels")
    val gridClass = classDefByOrNull(reels.owner) ?: refuse("this build has no ${reels.owner}")
    val field = gridClass.fields.singleOrNull { it.name == kept.name && it.type == kept.type }
        ?: refuse("${reels.owner} has no ${kept.name}")
    if (!AccessFlags.PUBLIC.isSet(gridClass.accessFlags) || !AccessFlags.PUBLIC.isSet(field.accessFlags) || AccessFlags.FINAL.isSet(field.accessFlags)) {
        refuse("${reels.owner}->${kept.name} isn't a public field the extension can clear")
    }
    val build = reels.method.signature()
    val shows = gridClass.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && AccessFlags.PUBLIC.isSet(method.accessFlags) &&
            method.returnType == "V" && method.parameterTypes.isEmpty() &&
            method.code().any { it.opcode == Opcode.INVOKE_STATIC && it.methodRef()?.text() == build }
    }
    val show = shows.singleOrNull() ?: refuse("expected one public ()V method of ${reels.owner} showing its rows, found ${shows.size}")
    return kept to show
}

/** [method] once it has a local to borrow and nothing jumps to its first instruction. */
private fun guardable(method: Method, what: String): Method {
    val locals = method.implementation?.let { it.registerCount - method.parameterTypes.size - 1 } ?: refuse("$what has no body")
    if (locals < 1) refuse("$what has no local register to borrow")
    if (0 in method.jumpTargets()) refuse("something in $what jumps back to its start")
    return method
}

/**
 * Only called once [findLoadedSearch] found everything. The profile's load more and the reels
 * fetcher's fetch each ask the extension first thing and return at once when it answers 0. The stubs
 * rebuild the posts grid through its own rebuild, and the Reels grid by clearing its kept rows and
 * showing them again.
 */
internal fun BytecodePatchContext.applyLoadedSearch(sites: LoadedSearchSites) {
    for ((target, hook) in listOf(sites.loadMore to MAY_LOAD_MORE, sites.fetchMore to MAY_FETCH_MORE)) {
        val method = mutableOf(target)
        method.requireLocals(LOADED_SEARCH_PATCH, 1)
        method.addInstructionsWithLabels(
            0,
            """
                invoke-static/range { p0 .. p0 }, $hook
                move-result v0
                if-nez v0, :load
                return-void
            """,
            ExternalLabel("load", method.getInstruction(0)),
        )
    }
    val posts = sites.posts
    fillStub(
        LOADED_SEARCH, "rebuildPosts", "V", 1,
        """
            check-cast p0, ${posts.owner}
            invoke-virtual { p0 }, ${posts.owner}->${posts.method.name}()V
            return-void
        """,
    )
    val grid = sites.reels.owner
    fillStub(
        LOADED_SEARCH, "rebuildReels", "V", 2,
        """
            check-cast p0, $grid
            const/4 v0, 0x0
            iput-boolean v0, p0, $grid->${sites.reelsKept.name}:Z
            invoke-virtual { p0 }, $grid->${sites.reelsShow.name}()V
            return-void
        """,
    )
}

private fun BytecodePatchContext.mutableOf(method: Method): MutableMethod = mutableClassDefBy(method.definingClass).methods.single {
    it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
        it.returnType == method.returnType
}

private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

private fun Method.signature() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun MethodReference.text() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun Instruction.methodRef(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.fieldRef(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference
