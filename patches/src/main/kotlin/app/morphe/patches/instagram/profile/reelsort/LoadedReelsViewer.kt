/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.reelsort

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.coexist.arguments
import app.morphe.patches.instagram.coexist.writes
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.instagram.reels.partnership.isStaticStub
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
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference

internal const val VIEWER_REELS = "$LOADED_POSTS->viewerReels(Ljava/lang/Object;Ljava/lang/String;Ljava/util/List;)Ljava/util/List;"
internal const val MAY_VIEWER_PAGE = "$LOADED_POSTS->mayViewerPage(Ljava/lang/Object;)I"
internal const val MAY_GRID_SYNC = "$LOADED_POSTS->mayGridSync(Ljava/lang/String;)I"
internal const val VIEWER_KEPT = "$LOADED_POSTS->viewerKept(Ljava/lang/Object;Ljava/util/List;)Ljava/util/List;"
internal const val VIEWER_MORE = "$LOADED_POSTS->viewerMore(Ljava/util/List;I)I"
internal const val MAY_GRID_WRITE = "$LOADED_POSTS->mayGridWrite(Ljava/lang/String;Ljava/util/List;)I"

/** What Instagram's full screen viewer logs as it starts from a grid's reels, kept in Instagram's builds. */
internal const val VIEWER_SYNC = "ClipsViewerFragmentController.syncWithGridStore"

/** What the full screen viewer's fetcher logs as it fetches a page, kept in Instagram's builds. */
internal const val VIEWER_FETCH = "AbstractPaginatingClipsItemsFetcher.maybeFetchInternal"

/** What the full screen viewer's list logs as it takes reels to show, kept in Instagram's builds. */
internal const val VIEWER_ADD = "ClipsViewerAdapter.addClipsItems"

private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val LIST = "Ljava/util/List;"

/**
 * Where the full screen viewer keeps the order a Most viewed tab shows (#1263). [seed] takes a grid's
 * reels to start from with the call at [read], the grid's key in register [key] and the reels moved
 * into [reels] right after it, the viewer's controller in [self]. The controller keeps its fetcher in
 * [pager], whose [fetch] every page goes through. [sync] writes each page the fetcher gets into the
 * grid's store under the key in [syncKey]. Later in [seed], the call at [trim] drops the reels after
 * the one tapped that count as seen and the rest are moved into [kept]. The store writes a grid's
 * whole list in [write], and the viewer's list takes the reels to show in [add].
 */
internal class ReelsViewerSites(
    val seed: Method,
    val read: Int,
    val key: Int,
    val reels: Int,
    val self: Int,
    val pager: FieldReference,
    val fetch: Method,
    val sync: Method,
    val syncKey: FieldReference,
    val trim: Int,
    val kept: Int,
    val write: Method,
    val add: Method,
)

private fun refuse(why: String): Nothing = throw PatchException("$LOADED_ORDER_PATCH: $why")

/**
 * The viewer's sites, or null with the reason logged: the order still goes in on the grid, and the
 * viewer keeps Instagram's order and paging.
 */
internal fun reelsViewerOrNull(): ReelsViewerSites? = try {
    findReelsViewer()
} catch (unknown: PatchException) {
    patchLog.info("${unknown.message}. The full screen reels opened from Most viewed keep Instagram's order.")
    null
}

/**
 * Instagram's full screen viewer opened from a profile's Reels tab runs without its repository: the
 * viewer's controller (0Acy on 460) only makes one for a few other sources, never a profile's. So it
 * starts from the grid's reels in the one instance method logging [VIEWER_SYNC] (A1o): it hands its
 * fetcher, which it keeps in a field (A1V, an 0AV2), a new listener made with the grid's store and
 * key (0KcC), and reads the reels from the store with the one (String, Z)List call there, the String
 * being the grid's key, and moves them into a register. The fetcher then pages on without the sort
 * through its one method logging [VIEWER_FETCH] (0KBg.A0D), which every page goes through, and the
 * listener writes each page into the grid's store in its one method calling the store.
 *
 * Further on, the start hands the reels to the one (String, List, I, Z, Z)List call there (0ARs.A01),
 * which drops every reel after the tapped one when the tapped one is the list's first and a later
 * one counts as seen, and moves what's left into a register. It writes that list back into the grid's
 * store with the store's one (String, List, Z, Z)V method (04jY.A0F), which the viewer also calls as
 * it closes, and hands it to the viewer's list with the store's flag for more to come. The list's one
 * (List, Z)V method logging [VIEWER_ADD] (0CbZ.A0X) puts a loading reel after the last one when the
 * flag is set, which only a page from the fetcher takes away.
 *
 * The start's hooks go right after the reels are moved, in an invoke-static of the controller, the
 * key and the reels, so all three must be in reach of a 4-bit register: the controller's own register
 * is the one the method copies its `this` to before anything can jump, which nothing else writes. The
 * fetch's, the listener's, the store's and the list's hooks go first thing, borrowing a local.
 */
internal fun findReelsViewer(): ReelsViewerSites {
    val extension = classDefByOrNull(LOADED_POSTS) ?: refuse("the extension has no $LOADED_POSTS")
    for (hook in listOf(VIEWER_REELS, MAY_VIEWER_PAGE, MAY_GRID_SYNC, VIEWER_KEPT, VIEWER_MORE, MAY_GRID_WRITE)) {
        if (extension.methods.none { it.signature() == hook && AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }) {
            refuse("the extension has no public static $hook")
        }
    }
    if (extension.methods.none { it.isStaticStub("viewerPager", listOf(OBJECT), OBJECT) }) refuse("the extension has no static viewerPager(Object)Object to fill")

    val seeds = classesLoadingString(VIEWER_SYNC).flatMap { it.methods }
        .filter { !AccessFlags.STATIC.isSet(it.accessFlags) && loadsString(it, VIEWER_SYNC) }
    val seed = seeds.singleOrNull() ?: refuse("expected one method logging $VIEWER_SYNC, found ${seeds.size}")
    val controller = classDefByOrNull(seed.definingClass) ?: refuse("this build has no ${seed.definingClass}")
    val code = seed.code()
    val reads = code.indices.filter { at ->
        val call = code[at].methodRef()
        code[at].opcode == Opcode.INVOKE_VIRTUAL && call != null && call.returnType == LIST &&
            call.parameterTypes.map(Any::toString) == listOf(STRING, "Z") && code.getOrNull(at + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT
    }
    val read = reads.singleOrNull() ?: refuse("expected the viewer's start to read a grid's reels with one (String, Z)List call, found ${reads.size}")
    val store = code[read].methodRef()!!.definingClass
    val key = (code[read] as FiveRegisterInstruction).registerD
    val reels = (code[read + 1] as OneRegisterInstruction).registerA
    val self = selfRegister(seed, code, read)
    if (reels > 15 || reels == key || reels == self || key == self) refuse("the viewer's controller, the grid's key or its reels are out of reach of the viewer's start hook")
    val targets = seed.jumpTargets()
    if (read + 2 >= code.size || read + 2 in targets) refuse("something in the viewer's start jumps to right past its read of a grid's reels")
    val trims = code.indices.filter { at ->
        val call = code[at].methodRef()
        at > read + 1 && call != null && call.returnType == LIST &&
            call.parameterTypes.map(Any::toString) == listOf(STRING, LIST, "I", "Z", "Z") && code.getOrNull(at + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT
    }
    val trim = trims.singleOrNull() ?: refuse("expected the viewer's start to drop seen reels with one (String, List, I, Z, Z)List call after its read, found ${trims.size}")
    val kept = (code[trim + 1] as OneRegisterInstruction).registerA
    if (kept > 15 || kept == self) refuse("the reels the viewer's start keeps past seen ones are out of reach of its hook")
    if (trim + 2 >= code.size || trim + 2 in targets) refuse("something in the viewer's start jumps to right past its drop of seen reels")

    val storeClass = classDefByOrNull(store) ?: refuse("this build has no $store")
    val wholeWrites = storeClass.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(STRING, LIST, "Z", "Z")
    }
    val write = wholeWrites.singleOrNull() ?: refuse("expected the grid's store $store to write a whole list in one (String, List, Z, Z) method, found ${wholeWrites.size}")
    if (write.localRegisterCount() < 1) refuse("the grid's store write has no local register to borrow")
    if (0 in write.jumpTargets()) refuse("something in the grid's store write jumps back to its start")

    val adds = classesLoadingString(VIEWER_ADD).flatMap { it.methods }.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(LIST, "Z") && loadsString(it, VIEWER_ADD)
    }
    val add = adds.singleOrNull() ?: refuse("expected one (List, Z) method logging $VIEWER_ADD, found ${adds.size}")
    if (add.localRegisterCount() < 1) refuse("the viewer's list has no local register to borrow")
    if (0 in add.jumpTargets()) refuse("something in the viewer's list jumps back to its start")

    val fetches = classesLoadingString(VIEWER_FETCH).flatMap { it.methods }
        .filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && loadsString(it, VIEWER_FETCH) }
    val fetch = fetches.singleOrNull() ?: refuse("expected one method logging $VIEWER_FETCH, found ${fetches.size}")
    if (fetch.localRegisterCount() < 1) refuse("the viewer's fetch has no local register to borrow")
    if (0 in fetch.jumpTargets()) refuse("something in the viewer's fetch jumps back to its start")

    val (listener, pager) = listenerAndPager(seed, code, store, self, fetch.definingClass)
    val pagerField = controller.fields.singleOrNull { it.name == pager.name && it.type == pager.type && !AccessFlags.STATIC.isSet(it.accessFlags) }
        ?: refuse("${seed.definingClass} has no field ${pager.name}")
    if (!AccessFlags.PUBLIC.isSet(controller.accessFlags) || !AccessFlags.PUBLIC.isSet(pagerField.accessFlags)) {
        refuse("${seed.definingClass}->${pager.name} isn't a public field of a public class, so the extension can't read it")
    }

    val listenerClass = classDefByOrNull(listener) ?: refuse("this build has no $listener")
    val keys = listenerClass.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == STRING }
    val syncKey = keys.singleOrNull() ?: refuse("expected the viewer's store listener $listener to keep one key, found ${keys.size}")
    val syncs = listenerClass.methods.filter { method ->
        method.name != "<init>" && !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
            method.code().any { it.methodRef()?.definingClass == store }
    }
    val sync = syncs.singleOrNull() ?: refuse("expected the viewer's store listener $listener to write the store in one method, found ${syncs.size}")
    val syncLocals = sync.localRegisterCount()
    if (syncLocals < 1 || syncLocals > 15) refuse("the viewer's store listener has no local to borrow or its own register out of reach")
    if (0 in sync.jumpTargets()) refuse("something in the viewer's store listener jumps back to its start")
    return ReelsViewerSites(seed, read, key, reels, self, pager, fetch, sync, ImmutableFieldReference.of(syncKey), trim, kept, write, add)
}

/**
 * The register holding the viewer's controller at [read]: `this` itself when it's in reach of a 4-bit
 * register, else the one register the method copies `this` into before anything in it can jump,
 * which nothing else writes.
 */
private fun selfRegister(seed: Method, code: List<Instruction>, read: Int): Int {
    val p0 = seed.localRegisterCount()
    if (p0 <= 15 && code.none { it.writes(p0) }) return p0
    val targets = seed.jumpTargets()
    val copies = code.indices.filter { at ->
        val instruction = code[at]
        (instruction.opcode == Opcode.MOVE_OBJECT || instruction.opcode == Opcode.MOVE_OBJECT_FROM16) &&
            (instruction as TwoRegisterInstruction).registerB == p0 && instruction.registerA <= 15
    }
    for (at in copies) {
        val register = (code[at] as OneRegisterInstruction).registerA
        if (at >= read || targets.any { it <= at } || (0 until at).any { code[it] is OffsetInstruction }) continue
        if (code.indices.none { it != at && code[it].writes(register) }) return register
    }
    refuse("the viewer's start keeps its controller in no register in reach of its hook")
}

/**
 * The listener the viewer's start makes with the grid's store and key (a new instance of a class
 * built with (store, String)), and the controller's field holding the fetcher it hands that listener
 * to, read off the controller in [self] right before. The call handing it over is the fetcher's own,
 * of [pagerBase], the class whose fetch every page goes through, or of the field's own type.
 */
private fun listenerAndPager(
    seed: Method,
    code: List<Instruction>,
    store: String,
    self: Int,
    pagerBase: String,
): Pair<String, FieldReference> {
    val found = code.indices.mapNotNull { at ->
        if (code[at].opcode != Opcode.NEW_INSTANCE) return@mapNotNull null
        val made = (code[at] as OneRegisterInstruction).registerA
        val type = ((code[at] as ReferenceInstruction).reference as TypeReference).type
        val init = (at + 1 until code.size).firstOrNull { next ->
            val call = code[next].methodRef()
            code[next].opcode == Opcode.INVOKE_DIRECT && call?.name == "<init>" && arguments(code[next]).firstOrNull() == made
        } ?: return@mapNotNull null
        val built = code[init].methodRef()!!
        if (built.definingClass != type || built.parameterTypes.map(Any::toString) != listOf(store, STRING)) return@mapNotNull null
        val hand = (init + 1 until code.size).firstOrNull { next -> made in arguments(code[next]) } ?: return@mapNotNull null
        val call = code[hand].methodRef() ?: return@mapNotNull null
        val receiver = arguments(code[hand]).first()
        val load = (0 until hand).lastOrNull { code[it].writes(receiver) } ?: return@mapNotNull null
        val field = code[load].fieldRef()?.takeIf {
            code[load].opcode == Opcode.IGET_OBJECT && (code[load] as TwoRegisterInstruction).registerB == self && it.definingClass == seed.definingClass
        } ?: return@mapNotNull null
        val ownType = call.definingClass == field.type && classDefByOrNull(field.type)?.superclass == pagerBase
        if (call.definingClass != pagerBase && !ownType) return@mapNotNull null
        type to field
    }.distinctBy { it.first }
    return found.singleOrNull() ?: refuse("expected the viewer's start to hand its fetcher one listener of the grid's store, found ${found.size}")
}

/**
 * Only called once [findReelsViewer] found everything. The viewer's start hands its controller, the
 * grid's key and the reels it starts from to the extension, and starts from the list that comes
 * back. The fetcher's fetch asks the extension first thing, with the fetcher, and returns at once
 * when it answers 0, as it does with nothing to fetch. The store listener asks the extension with
 * the grid's key before it writes a page into the grid's store, and leaves the store as it is when
 * it answers 0. Past the drop of seen reels, the start hands the extension its controller and what
 * was kept, and goes on with the list that comes back. The store asks the extension with the key and
 * the list before writing a grid's whole list, and leaves it as it is when it answers 0. The viewer's
 * list asks with the reels and the flag for more to come first thing, and clears the flag when it
 * answers 0, so no loading reel goes after the last one. The stub reads the controller's fetcher.
 */
internal fun applyReelsViewer(sites: ReelsViewerSites) {
    val seed = mutableOf(sites.seed)
    // The later insert first, so the earlier one doesn't move it.
    seed.addInstructions(
        sites.trim + 2,
        """
            invoke-static { v${sites.self}, v${sites.kept} }, $VIEWER_KEPT
            move-result-object v${sites.kept}
        """,
    )
    seed.addInstructions(
        sites.read + 2,
        """
            invoke-static { v${sites.self}, v${sites.key}, v${sites.reels} }, $VIEWER_REELS
            move-result-object v${sites.reels}
        """,
    )
    val write = mutableOf(sites.write)
    write.addInstructions(
        0,
        """
            invoke-static/range { p1 .. p2 }, $MAY_GRID_WRITE
            move-result v0
            if-nez v0, :write
            return-void
        """,
        ExternalLabel("write", write.getInstruction(0)),
    )
    val add = mutableOf(sites.add)
    add.addInstructions(
        0,
        """
            invoke-static/range { p1 .. p2 }, $VIEWER_MORE
            move-result v0
            if-nez v0, :add
            const/16 p2, 0x0
        """,
        ExternalLabel("add", add.getInstruction(0)),
    )
    val fetch = mutableOf(sites.fetch)
    fetch.addInstructions(
        0,
        """
            invoke-static/range { p0 .. p0 }, $MAY_VIEWER_PAGE
            move-result v0
            if-nez v0, :fetch
            return-void
        """,
        ExternalLabel("fetch", fetch.getInstruction(0)),
    )
    val sync = mutableOf(sites.sync)
    val key = sites.syncKey
    sync.addInstructions(
        0,
        """
            iget-object v0, p0, ${key.definingClass}->${key.name}:${key.type}
            invoke-static { v0 }, $MAY_GRID_SYNC
            move-result v0
            if-nez v0, :sync
            return-void
        """,
        ExternalLabel("sync", sync.getInstruction(0)),
    )
    val controller = sites.seed.definingClass
    val pager = sites.pager
    fillStub(
        LOADED_POSTS, "viewerPager", OBJECT, 2,
        """
            instance-of v0, p0, $controller
            if-eqz v0, :none
            check-cast p0, $controller
            iget-object p0, p0, $controller->${pager.name}:${pager.type}
            return-object p0
            :none
            const/4 p0, 0x0
            return-object p0
        """,
    )
}

private fun mutableOf(method: Method): MutableMethod = mutableClassDefBy(method.definingClass).methods.single {
    it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
        it.returnType == method.returnType
}

private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

private fun Method.signature() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun Instruction.methodRef(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.fieldRef(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference
