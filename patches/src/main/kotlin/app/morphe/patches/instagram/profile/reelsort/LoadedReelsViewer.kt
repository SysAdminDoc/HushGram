/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.reelsort

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.coexist.writes
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val VIEWER_REELS = "$LOADED_POSTS->viewerReels(Ljava/lang/Object;Ljava/lang/String;Ljava/util/List;)Ljava/util/List;"
internal const val MAY_VIEWER_PAGE = "$LOADED_POSTS->mayViewerPage(Ljava/lang/Object;)I"

/** What Instagram's full screen viewer logs as it starts from a grid's reels, kept in Instagram's builds. */
internal const val VIEWER_SEED = "ClipsViewerRepository.fetchSourceItemsForGrid"

/** What the full screen viewer logs as it fetches its next page, kept in Instagram's builds. */
internal const val VIEWER_NEXT_PAGE = "ClipsViewerRepository.fetchNextPage"

private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val LIST = "Ljava/util/List;"

/**
 * Where the full screen viewer keeps the order a Most viewed tab shows (#1263). [seed] takes a grid's
 * reels to start from with the call at [read], the grid's key in register [key] and the reels moved
 * into [reels] right after it, the viewer itself in [self]. [page] is the viewer's static fetch of its
 * next page, which answers [unit] when it has nothing to fetch.
 */
internal class ReelsViewerSites(
    val seed: Method,
    val read: Int,
    val key: Int,
    val reels: Int,
    val self: Int,
    val page: Method,
    val unit: FieldReference,
)

private fun refuse(why: String): Nothing = throw PatchException("$LOADED_ORDER_PATCH: $why")

/**
 * The viewer's sites, or null with the reason logged: the order still goes in on the grid, and the
 * viewer keeps Instagram's order and paging.
 */
internal fun BytecodePatchContext.reelsViewerOrNull(): ReelsViewerSites? = try {
    findReelsViewer()
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. The full screen reels opened from Most viewed keep Instagram's order.")
    null
}

/**
 * Instagram's full screen viewer (ClipsViewerRepository, 0AYi on 460) starts from a grid's reels in the
 * one instance method logging [VIEWER_SEED] (A0Z): it reads them from the grid's items store with the
 * one (String, Z)List call there, the String being the grid's key, and moves them into a register. It
 * then pages on from the grid's last page through its own data source, which asks for the profile's
 * reels without the sort, in the one static (viewer, ...)Object method logging [VIEWER_NEXT_PAGE] (A03).
 * That method answers a singleton (Kotlin's Unit) when it has nothing to fetch.
 *
 * The start's hook goes right after the reels are moved, in an invoke-static of the viewer, the key and
 * the reels, so all three must be in reach of a 4-bit register, the viewer's own register must never be
 * written, and nothing may jump to where it goes. The fetch's hook goes first thing, borrowing a local.
 */
internal fun BytecodePatchContext.findReelsViewer(): ReelsViewerSites {
    val extension = classDefByOrNull(LOADED_POSTS) ?: refuse("the extension has no $LOADED_POSTS")
    for (hook in listOf(VIEWER_REELS, MAY_VIEWER_PAGE)) {
        if (extension.methods.none { it.signature() == hook && AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }) {
            refuse("the extension has no public static $hook")
        }
    }
    val viewers = classesLoadingString(VIEWER_SEED).filter { owner -> owner.methods.any { loadsString(it, VIEWER_SEED) } }.map { it.type }.distinct()
    val viewer = viewers.singleOrNull() ?: refuse("expected one class logging $VIEWER_SEED, found ${viewers.size}")
    val viewerClass = classDefByOrNull(viewer) ?: refuse("this build has no $viewer")

    val seeds = viewerClass.methods.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && loadsString(it, VIEWER_SEED) }
    val seed = seeds.singleOrNull() ?: refuse("expected one method of $viewer logging $VIEWER_SEED, found ${seeds.size}")
    val code = seed.code()
    val reads = code.indices.filter { at ->
        val call = code[at].methodRef()
        code[at].opcode == Opcode.INVOKE_VIRTUAL && call != null && call.returnType == LIST &&
            call.parameterTypes.map(Any::toString) == listOf(STRING, "Z") && code.getOrNull(at + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT
    }
    val read = reads.singleOrNull() ?: refuse("expected the viewer's start to read a grid's reels with one (String, Z)List call, found ${reads.size}")
    val key = (code[read] as FiveRegisterInstruction).registerD
    val reels = (code[read + 1] as OneRegisterInstruction).registerA
    val self = seed.localRegisterCount()
    if (self > 15 || reels > 15 || reels == key) refuse("the viewer, the grid's key or its reels are out of reach of the viewer's start hook")
    if (code.any { it.writes(self) }) refuse("the viewer's start writes over the register holding the viewer")
    if (read + 2 >= code.size || read + 2 in seed.jumpTargets()) refuse("something in the viewer's start jumps to right past its read of a grid's reels")

    val pages = viewerClass.methods.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == OBJECT && it.parameterTypes.firstOrNull()?.toString() == viewer &&
            loadsString(it, VIEWER_NEXT_PAGE)
    }
    val page = pages.singleOrNull() ?: refuse("expected one static method of $viewer logging $VIEWER_NEXT_PAGE, found ${pages.size}")
    if (page.localRegisterCount() < 1) refuse("the viewer's fetch of its next page has no local register to borrow")
    if (0 in page.jumpTargets()) refuse("something in the viewer's fetch of its next page jumps back to its start")
    val pageCode = page.code()
    val units = pageCode.indices.mapNotNull { at ->
        val field = pageCode[at].fieldRef()
        val next = pageCode.getOrNull(at + 1)
        field?.takeIf {
            pageCode[at].opcode == Opcode.SGET_OBJECT && it.type == it.definingClass && next?.opcode == Opcode.RETURN_OBJECT &&
                (next as OneRegisterInstruction).registerA == (pageCode[at] as OneRegisterInstruction).registerA
        }
    }.distinctBy { "${it.definingClass}->${it.name}" }
    val unit = units.singleOrNull() ?: refuse("expected the viewer's fetch of its next page to answer one singleton, found ${units.size}")
    return ReelsViewerSites(seed, read, key, reels, self, page, unit)
}

/**
 * Only called once [findReelsViewer] found everything. The viewer hands itself, the grid's key and the
 * reels it starts from to the extension, and starts from the list that comes back. Its fetch of its
 * next page asks the extension first thing and answers the singleton at once when it answers 0, as it
 * does with nothing to fetch.
 */
internal fun BytecodePatchContext.applyReelsViewer(sites: ReelsViewerSites) {
    mutableOf(sites.seed).addInstructions(
        sites.read + 2,
        """
            invoke-static { v${sites.self}, v${sites.key}, v${sites.reels} }, $VIEWER_REELS
            move-result-object v${sites.reels}
        """,
    )
    val page = mutableOf(sites.page)
    val unit = sites.unit
    page.addInstructionsWithLabels(
        0,
        """
            invoke-static/range { p0 .. p0 }, $MAY_VIEWER_PAGE
            move-result v0
            if-nez v0, :page
            sget-object v0, ${unit.definingClass}->${unit.name}:${unit.type}
            return-object v0
        """,
        ExternalLabel("page", page.getInstruction(0)),
    )
}

private fun BytecodePatchContext.mutableOf(method: Method): MutableMethod = mutableClassDefBy(method.definingClass).methods.single {
    it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
        it.returnType == method.returnType
}

private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

private fun Method.signature() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun Instruction.methodRef(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.fieldRef(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference
