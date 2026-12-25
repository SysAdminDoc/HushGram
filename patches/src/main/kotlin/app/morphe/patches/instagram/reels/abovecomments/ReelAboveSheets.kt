/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.abovecomments

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.reel.rewriteStub
import app.morphe.patches.instagram.media.taptoplay.reelsPlayerPause
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.classesReadingType
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.util.ControlFlow
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

internal const val REEL_ABOVE_SHEETS = "$EXTENSION_PACKAGE/reels/ReelAboveSheets;"
internal const val CHROME_HIDING = "$REEL_ABOVE_SHEETS->chromeHiding(Ljava/lang/Object;)V"
internal const val LIKES_OPENING = "$REEL_ABOVE_SHEETS->likesOpening(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val MORE_OPENING = "$REEL_ABOVE_SHEETS->moreOpening(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val MORE_SHEET_TOP = "$REEL_ABOVE_SHEETS->moreSheetTop(Ljava/lang/Object;I)I"
internal const val MORE_GROWING = "$REEL_ABOVE_SHEETS->moreGrowing(Ljava/lang/Object;D)D"
internal const val MORE_PAUSING = "$REEL_ABOVE_SHEETS->morePausing(Ljava/lang/String;)Z"
internal const val SHARE_STARTING = "$REEL_ABOVE_SHEETS->shareStarting(Ljava/lang/Object;)V"
internal const val SHARE_ROUTE = "$REEL_ABOVE_SHEETS->shareRoute(I)I"
internal const val SHARE_OPENING = "$REEL_ABOVE_SHEETS->shareOpening(Ljava/lang/Object;Ljava/lang/Object;)V"

/** The switch, for warnings. */
internal const val SHEETS_SWITCH = "Keep the reel above other sheets"

/** The argument the Likes and plays list is opened with. The clips viewer's openers of the list load it. */
internal const val LIKES_ARGUMENT = "LikesListFragment.SHOW_SECONDARY_CTA"

/** The argument the media-pinned Share sheet is opened with. The Reels share opener loads it in its media-pinned block. */
internal const val SHARE_ARGUMENT = "DirectShareSheetConstants.sync_carousel_index_with_media_state"

/** The long press menu's tag. The clips viewer's More helper, which shows the reel's More menus, loads it, or the lambda it makes for the long press does. */
internal const val LONG_PRESS_MENU = "ClipsLongPressOverflowBottomSheet"

/** The comments sheet's factory's name. Its class builds the comments sheet, media-pinned over a reel. */
internal const val COMMENTS_FACTORY = "CommentsFragmentFactoryImpl"

private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val VIEW = "Landroid/view/View;"
private const val CONTEXT = "Landroid/content/Context;"
private const val ACTIVITY = "Landroid/app/Activity;"
private const val FRAGMENT = "Landroidx/fragment/app/Fragment;"
private const val FUNCTION0_INVOKE = "Lkotlin/jvm/functions/Function0;->invoke()Ljava/lang/Object;"
private const val MATH_MAX = "Ljava/lang/Math;->max(FF)F"
private const val BOOLEAN = "Ljava/lang/Boolean;"

/** A float 1, the whole height, as a const/high16 loads it. */
private const val WHOLE = 0x3f800000

/** The clips viewer's sheet presenter: the view tapped, the sheet's fragment, its title, a tag, its buttons, a callback, a flag. */
private val PRESENTER = listOf(VIEW, FRAGMENT, "Ljava/lang/CharSequence;", STRING, "Ljava/util/List;", "Lkotlin/jvm/functions/Function0;", "Z")

private val BRANCHES = setOf(
    Opcode.IF_EQ, Opcode.IF_NE, Opcode.IF_LT, Opcode.IF_GE, Opcode.IF_GT, Opcode.IF_LE,
    Opcode.IF_EQZ, Opcode.IF_NEZ, Opcode.IF_LTZ, Opcode.IF_GEZ, Opcode.IF_GTZ, Opcode.IF_LEZ,
)

private val VIRTUAL = setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE)

private val GOTOS = setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)

/** A call the patch puts a hook right in front of, handed the call's own registers. [called] is the call, checked again before the hook goes in. */
internal class SheetCall(val method: Method, val at: Int, val registers: String, val range: Boolean, val called: String)

/** What the stubs reach: the comments builder's media-pinned fields and the clips viewer's listener and tap handler. */
internal class SheetPins(
    /** The bottom sheet builder, and the fields the comments builder sets for its media-pinned mode. */
    val builder: String,
    val tapField: FieldReference,
    val listenerField: FieldReference,
    val dimField: FieldReference,
    val modeField: FieldReference,
    val mode: Int,
    val heightField: FieldReference,
    val pinnedField: FieldReference,
    /** The built sheet, and its field holding the builder. */
    val sheet: String,
    val sheetBuilder: FieldReference,
    /** The static call giving an activity's sheet container, and the container's call adding a sheet listener. */
    val containerOf: MethodReference,
    val addListener: MethodReference,
    /** The clips viewer's buttons and captions, their call hiding them and their field holding the viewer. */
    val chrome: String,
    val hide: MethodReference,
    val chromeViewer: FieldReference,
    /** The viewer's static call giving its media-pinned helper, and the helper's listener and tap handler. */
    val pinnerOf: MethodReference,
    val listener: MethodReference,
    val tap: MethodReference,
    /** The presenter's two calls the Likes and plays hooks go in front of. */
    val presenterHide: SheetCall,
    val presenterShow: SheetCall,
)

/** The Likes and plays list's hooks, in the presenter, and the list's fragment. */
internal class LikesSites(val hide: SheetCall, val show: SheetCall, val fragment: String)

/**
 * The Share sheet's hooks in the Reels share opener: [openerRegister], the opener's parameter of its
 * own class, handed over first thing; the move-result of the check choosing the bottom sheet route
 * at [route], answered by [routeCall]; and the route's show. [openerChrome] is the opener's field
 * keeping the viewer's buttons.
 */
internal class ShareSites(
    val opener: Method,
    val openerRegister: Int,
    val route: Int,
    val routeCall: String,
    val show: SheetCall,
    val openerChrome: FieldReference,
)

/**
 * The builder's fields the bottom sheet fragment sizes a sheet by: [sizedField], set for a sheet as
 * tall as its rows, [halfField], the Boolean for a half sheet, and [maxField], the highest share of the
 * screen a half sheet goes to.
 */
internal class SheetCap(val sizedField: FieldReference, val halfField: FieldReference, val maxField: FieldReference)

/**
 * The More menu's sheet listener's check that pauses the reel while the sheet's top is high: the hook
 * goes in front of it in [check], handed the helper the listener keeps and the sheet's top, register
 * [top], which the hook's answer takes the place of.
 */
internal class MorePause(val check: SheetCall, val top: Int)

/**
 * A sheet container's call moving the More menu's sheet to a share of the screen: the hook goes in
 * front of it in [call], handed the menu and the share, held in [share] and the register after it,
 * which the hook's answer takes the place of.
 */
internal class MoreGrowth(val call: SheetCall, val share: Int)

/**
 * The More menu's hook, in front of the clips viewer's More helper's show of a menu, handed the menu,
 * the context and the helper. The helper keeps the viewer's buttons in [helperChrome], and the menu
 * its builder in [menuBuilder]. [cap] is what the menu's sheet is sized by, [pause] the menu's
 * listener's pause, null where it doesn't fit, [growth] the calls moving the menu's sheet to fit
 * its rows, empty where they don't, and [player] the Reels player's pause, where a sheet's pause
 * under the menu goes through the extension first (#1060), null where it doesn't fit.
 */
internal class MoreSites(
    val show: SheetCall,
    val helper: String,
    val helperChrome: FieldReference,
    val menu: String,
    val menuBuilder: FieldReference,
    val cap: SheetCap,
    val pause: MorePause?,
    val growth: List<MoreGrowth>,
    val player: Method?,
)

/** Every place Keep the reel above other sheets goes in, each sheet's null where it doesn't fit. */
internal class ReelAboveSheetsSites(
    val pins: SheetPins?,
    val likes: LikesSites?,
    val share: ShareSites?,
    val more: MoreSites?,
)

/**
 * Keep the reel above other sheets (#939), found before anything changes. Each sheet that doesn't
 * fit stays out with a warning naming it, and the rest of Control the reel above comments goes in.
 *
 * The Reels share opener is the one static void method taking the button's View first that loads
 * [SHARE_ARGUMENT] (a string pool and a merged lambda asking it for the string load it too). Its
 * media-pinned block asks two Function0s for the clips viewer's sheet listener and tap handler, checks
 * each isn't null and runs a row of checks, each branching past the block when it fails, then puts the
 * listener on the sheet container. Those are the types and the call the stubs reach.
 *
 * The opener opens the Share sheet one of two ways. A static check's answer picks the first, the
 * Share sheet as a bottom sheet of its own, built and shown with the built sheet's one (Activity,
 * Fragment) call, the way Likes and plays opens; when it's false the branch goes past that show and
 * the goto after it, to the second, which pushes the sheet onto the sheet container. The opener hands
 * the extension its parameter of its own class first, the check's answer goes through the extension,
 * which takes the bottom sheet while the switch is on, and the built sheet and the activity go to the
 * extension right before the show. The opener keeps the viewer's buttons in its one field of their
 * type.
 *
 * The clips viewer's More helper is the one class loading [LONG_PRESS_MENU] up to 457. On 458 the
 * tag is loaded by a lambda the helper makes for the long press, and the helper is the one class
 * that lambda calls which keeps the viewer's buttons and shows a menu it answers. Every More menu of a
 * reel, the "..." button's, the long press's and the reduced one, goes through the one method of the
 * helper answering a menu that keeps a bottom sheet builder in one field, which shows it with the
 * menu's (Context)V call, building and showing the menu's sheet. (The helper's other sheets are shown
 * the same way from methods answering something else.) The
 * menu, the context and the helper, the method's `this` or its one parameter of the helper's type,
 * which nothing in the method writes, go to the extension right before it. The helper keeps the
 * viewer's buttons in its one field of their type.
 *
 * The menu's sheet is sized by the bottom sheet fragment the built sheet keeps, which keeps the
 * builder. The fragment's one instance call answering the sheet's highest share answers the whole
 * height when a builder flag is set (the sheet as tall as its rows), else asks the fragment's one
 * static (fragment)Z check whether it's a half sheet, which reads the builder's one Boolean there, and
 * answers a builder share other than the one the sheet opens to. The extension clears the flag, sets
 * the Boolean and puts the whole screen in that share, so the menu opens part way and drags up to all
 * of it: its rows don't scroll inside a sheet stopped lower (#1060).
 *
 * After it shows, the menu moves its sheet with the sheet container's one virtual (D)V call: up to
 * fit its rows once they're laid out, and back to that share after it swaps its rows and puts them
 * back. On 458 the menu is a class extending the one the helper's method calls the show on, which
 * that method gets from a call answering it, and those moves are in that class and in a runnable
 * keeping it in a field. Each container (D)V call in the classes extending the menu that way and in
 * the classes reading a field of one gets the menu and the share's register pair, and the extension's
 * answer takes the share's place, the opening height at most for a menu that opened under the reel.
 * The menu there is the method's `this` or parameter of that class, which nothing on the way to the
 * call writes, or a register every way into the call last loads from a field of that class. Where a
 * call doesn't fit, the menu still opens part way and grows as Instagram has it.
 *
 * The helper's method calling the menu's show also makes the menu's sheet listener, the one type it
 * puts on the sheet container that keeps the helper in a field. The listener's class, or Redex's
 * merge of it with others, answers the sheet's moves in one instance (II)V method, the sheet's top
 * first. In the listener's part of it, the helper read from that field and the top go to one static
 * (Context, *, *, I)V check right before it returns, which pauses the reel while the top is in the top
 * fifth of the screen. The helper and the top go to the extension right before the check, and its
 * answer takes the top's place. Where the listener doesn't fit, the menu still opens under the reel.
 *
 * The menu also gets the clips viewer's own sheet listener, which pauses the reel once a sheet is all
 * the way open, and a short menu, as tall as its rows, is that as it shows (#1060). The Reels player's
 * pauseCurrentPlayer, the one method loading its trace, hands the extension the pause's reason first
 * thing, and returns at once when the extension answers true: a sheet's pause right after a menu
 * opened under the reel. Where it doesn't fit, the reel pauses under the menu as Instagram has it.
 *
 * The comments sheet's factory class builds the comments sheet's builder in its static method
 * answering the builder, and sets it up for its media-pinned mode right after a Math.max of the
 * height: no dimming, a mode number, the height and the media-pinned flag, the builder's fields of
 * those types in that order. The builder keeps the tap handler and the sheet listener in its one
 * field of each type, the types the share opener casts the Function0s' answers to.
 *
 * The clips viewer's sheet presenter is the one method of [PRESENTER]'s shape the Likes and plays
 * openers call, the ones loading [LIKES_ARGUMENT]. It builds the sheet, hides the viewer's buttons and
 * captions with the one no-argument call between that and the show, and shows the sheet with the
 * built sheet's (Activity, Fragment) call. The list's fragment is the one type the openers hand the
 * presenter, made there or answered by a factory. The viewer's buttons hold the viewer in their one field, and the
 * viewer's one static call taking itself and answering a type with one public no-argument call
 * answering each of the listener's and the tap handler's types gives its media-pinned helper.
 */
internal fun BytecodePatchContext.findReelAboveSheets(): ReelAboveSheetsSites {
    val none = ReelAboveSheetsSites(null, null, null, null)
    val opener = soft("any sheet") { shareOpener() } ?: return none
    val pins = soft("any sheet") { sheetPins(opener) } ?: return none
    val likes = soft("the Likes and plays list") { likesSites(pins) }
    val share = soft("the Share sheet") { shareSites(opener, pins) }
    val more = soft("the More menu") { moreSites(pins) }
    return ReelAboveSheetsSites(pins.takeIf { likes != null || share != null || more != null }, likes, share, more)
}

/** Puts in every hook [findReelAboveSheets] found, and fills the stubs the sheets it found need. */
internal fun BytecodePatchContext.reelAboveSheets(sites: ReelAboveSheetsSites) {
    val pins = sites.pins ?: return
    // Each site is checked again first: a site something moved since it was found is left out with a
    // warning, and a hook missing its partner does nothing (a sheet hook with no hide before it, a
    // Share sheet show with no opener handed over).
    sites.share?.let { shareHooks(it) }
    val hooks = buildList {
        sites.likes?.let { add(it.hide to CHROME_HIDING); add(it.show to LIKES_OPENING) }
        sites.more?.let { add(it.show to MORE_OPENING) }
    }
    hooks.groupBy { it.first.method.text() }.forEach { (_, inOwner) ->
        val owner = inOwner.first().first.method
        val method = mutable(owner)
        val code = method.code()
        inOwner.sortedByDescending { it.first.at }.forEach { (call, hook) ->
            if (code.getOrNull(call.at)?.methodReference()?.text() != call.called) {
                return@forEach patchLog.warning("$SHEETS_SWITCH: ${call.called} moved in ${owner.text()}, so no hook goes in front of it")
            }
            val invoke = if (call.range) "invoke-static/range" else "invoke-static"
            method.addInstructionsAtControlFlowLabel(call.at, "$invoke ${call.registers}, $hook")
        }
    }
    sites.more?.pause?.let { morePauseHook(it) }
    sites.more?.growth?.let { moreGrowthHooks(it) }
    sites.more?.player?.let { morePlayerHook(it) }
    fillSheetStubs(pins, sites.likes?.fragment, sites.share, sites.more)
}

/** The menu and the share through the extension right before each call moving the More menu's sheet, the share taking the answer. */
private fun BytecodePatchContext.moreGrowthHooks(growth: List<MoreGrowth>) {
    growth.groupBy { it.call.method.text() }.forEach { (_, inMethod) ->
        val owner = inMethod.first().call.method
        val method = mutable(owner)
        inMethod.sortedByDescending { it.call.at }.forEach { site ->
            val call = site.call
            if (method.code().getOrNull(call.at)?.methodReference()?.text() != call.called) {
                return@forEach patchLog.warning("$SHEETS_SWITCH: ${call.called} moved in ${owner.text()}, so the More menu grows there as Instagram has it")
            }
            val invoke = if (call.range) "invoke-static/range" else "invoke-static"
            method.addInstructionsAtControlFlowLabel(
                call.at,
                """
                    $invoke ${call.registers}, $MORE_GROWING
                    move-result-wide v${site.share}
                """,
            )
        }
    }
}

/** The sheet's top through the extension right before the More listener's pause check, which takes its answer. */
private fun BytecodePatchContext.morePauseHook(pause: MorePause) {
    val check = pause.check
    val method = mutable(check.method)
    if (method.code().getOrNull(check.at)?.methodReference()?.text() != check.called) {
        return patchLog.warning("$SHEETS_SWITCH: ${check.called} moved in ${check.method.text()}, so the More menu pauses the reel as Instagram has it")
    }
    val invoke = if (check.range) "invoke-static/range" else "invoke-static"
    method.addInstructionsAtControlFlowLabel(
        check.at,
        """
            $invoke ${check.registers}, $MORE_SHEET_TOP
            move-result v${pause.top}
        """,
    )
}

/**
 * The pause's reason through the extension first thing in the Reels player's pause, read before anything
 * writes it, and a true answer returns at once, so the reel keeps playing. At the top no local is live yet,
 * so v0 takes the answer.
 */
private fun BytecodePatchContext.morePlayerHook(player: Method) {
    val method = mutable(player)
    if (0 in method.jumpTargets()) {
        return patchLog.warning("$SHEETS_SWITCH: something jumps back to the start of ${player.text()}, so a More menu's sheet pauses the reel as Instagram has it")
    }
    method.addInstructionsWithLabels(
        0,
        """
            invoke-static/range { p1 .. p1 }, $MORE_PAUSING
            move-result v0
            if-eqz v0, :pause
            return-void
        """,
        ExternalLabel("pause", method.getInstruction(0)),
    )
}

/** The share opener's three hooks, all or none: the show's, the route's and the first, in that order so each index still holds. */
private fun BytecodePatchContext.shareHooks(share: ShareSites) {
    val method = mutable(share.opener)
    val code = method.code()
    val routed = code.getOrNull(share.route)?.opcode == Opcode.MOVE_RESULT && code[share.route - 1].methodReference()?.text() == share.routeCall
    if (!routed || code.getOrNull(share.show.at)?.methodReference()?.text() != share.show.called) {
        return patchLog.warning("$SHEETS_SWITCH: the Share sheet's route moved in ${share.opener.text()}, so it stays as Instagram has it")
    }
    val invoke = if (share.show.range) "invoke-static/range" else "invoke-static"
    method.addInstructionsAtControlFlowLabel(share.show.at, "$invoke ${share.show.registers}, $SHARE_OPENING")
    val answer = (code[share.route] as OneRegisterInstruction).registerA
    method.addInstructions(
        share.route + 1,
        """
            invoke-static/range { v$answer .. v$answer }, $SHARE_ROUTE
            move-result v$answer
        """,
    )
    method.addInstructionsAtControlFlowLabel(0, "invoke-static/range { v${share.openerRegister} .. v${share.openerRegister} }, $SHARE_STARTING")
}

private fun <T> soft(what: String, find: () -> T): T? = try {
    find()
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. Control the reel above comments goes in without $SHEETS_SWITCH for $what.")
    null
}

private fun stop(detail: String): Nothing = throw PatchException("$SHEETS_SWITCH: $detail")

// ---------------------------------------------------------------------------------------- the Share sheet

private fun BytecodePatchContext.shareOpener(): Method {
    val found = classesLoadingString(SHARE_ARGUMENT).flatMap { it.methods }
        .filter { it.implementation != null && loadsString(it, SHARE_ARGUMENT) }
        // The string pool and the lambdas asking it for the string answer something; the opener takes the button.
        .filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.parameterTypes.firstOrNull()?.toString() == VIEW }
    return found.singleOrNull() ?: stop("expected one method loading \"$SHARE_ARGUMENT\", the Reels share opener, found ${found.size}: ${found.joinToString { it.text() }}")
}

/** The share opener's media-pinned block: the two Function0 answers' casts and null checks, all onto [past]. */
private class PinnedBlock(
    val first: Pair<Int, String>,
    val second: Pair<Int, String>,
    val past: Int,
    val checked: Int,
)

private fun Method.pinnedBlock(): PinnedBlock {
    val code = code()
    val targets = targets(code)
    // Each ask: the register its answer is cast in, the cast's type and the null check's index.
    val asks = code.indices.filter { code[it].methodReference()?.text() == FUNCTION0_INVOKE }.mapNotNull { at ->
        val moved = code.getOrNull(at + 1)
        val cast = code.getOrNull(at + 2)
        if (moved?.opcode != Opcode.MOVE_RESULT_OBJECT || cast?.opcode != Opcode.CHECK_CAST) return@mapNotNull null
        val register = (moved as OneRegisterInstruction).registerA
        if ((cast as OneRegisterInstruction).registerA != register) return@mapNotNull null
        val check = (at + 3..minOf(at + 4, code.size - 1)).firstOrNull { code[it].opcode == Opcode.IF_EQZ } ?: return@mapNotNull null
        if ((code[check] as OneRegisterInstruction).registerA != register) return@mapNotNull null
        Triple(register, ((cast as ReferenceInstruction).reference as TypeReference).type, check)
    }
    val blocks = asks.zipWithNext().filter { (one, two) ->
        val past = targets[one.third]
        past != null && past == targets[two.third] && two.third - one.third <= 8
    }
    val (one, two) = blocks.singleOrNull()
        ?: stop("expected ${text()} to ask two Function0s for the viewer's sheet listener and tap handler once, found ${blocks.size}")
    return PinnedBlock(one.first to one.second, two.first to two.second, targets.getValue(one.third), two.third)
}

/** The share opener's call putting the listener on the sheet container, and which of the block's answers is the listener. */
private class ListenerAdd(val at: Int, val listener: String, val tap: String)

/** The first call past the checks answering nothing and taking one of the block's answers, its only argument. */
private fun Method.listenerAdd(block: PinnedBlock): ListenerAdd {
    val code = code()
    for (index in block.checked + 1 until code.size) {
        val reference = code[index].methodReference() ?: continue
        if (reference.returnType != "V" || reference.parameterTypes.size != 1) continue
        val argument = code[index].registers().lastOrNull()
        val type = reference.parameterTypes.single().toString()
        val (listener, tap) = when {
            argument == block.first.first && type == block.first.second -> block.first to block.second
            argument == block.second.first && type == block.second.second -> block.second to block.first
            else -> continue
        }
        if (code[index].opcode != Opcode.INVOKE_VIRTUAL) stop("${text()} puts the sheet listener on its container with ${code[index].opcode}, not an invoke-virtual")
        return ListenerAdd(index, listener.second, tap.second)
    }
    stop("${text()} puts the viewer's sheet listener on no sheet container")
}

private fun BytecodePatchContext.shareSites(opener: Method, pins: SheetPins): ShareSites {
    val code = opener.code()
    val shows = code.indices.filter { at ->
        val called = code[at].methodReference()
        called != null && called.definingClass == pins.sheet && code[at].opcode in VIRTUAL &&
            called.parameterTypes.map(Any::toString) == listOf(ACTIVITY, FRAGMENT)
    }
    val show = shows.singleOrNull() ?: stop("expected ${opener.text()} to show the Share sheet as a bottom sheet once, found ${shows.size}")
    val sheet = code[show].registers().first()
    if (madeType(code, show, sheet) != pins.sheet) stop("${opener.text()} shows a bottom sheet it didn't build")
    if (code.getOrNull(show + 1)?.let { it.opcode in GOTOS } != true) stop("${opener.text()} doesn't go on past the other route after the bottom sheet's show")
    // The check: a static call answering Z, its move-result, and a branch past the show and its goto when it's false.
    val targets = targets(code)
    val routes = (1 until show).filter { at ->
        val branch = code[at + 1]
        val called = code[at - 1].methodReference()
        code[at].opcode == Opcode.MOVE_RESULT && branch.opcode == Opcode.IF_EQZ && targets[at + 1] == show + 2 &&
            (branch as OneRegisterInstruction).registerA == (code[at] as OneRegisterInstruction).registerA &&
            code[at - 1].opcode in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE) && called?.returnType == "Z"
    }
    val route = routes.singleOrNull() ?: stop("expected one check choosing ${opener.text()}'s bottom sheet route, found ${routes.size}")
    if (route + 1 in opener.jumpTargets()) stop("something in ${opener.text()} jumps onto the bottom sheet route's branch")
    val register = opener.parameterRegister(opener.definingClass)
    val chrome = keeps(opener.definingClass, pins.chrome) ?: stop("expected the share opener's class to keep the viewer's buttons ${pins.chrome} in one field")
    if (classDefByOrNull(opener.definingClass)?.let { AccessFlags.PUBLIC.isSet(it.accessFlags) } != true) {
        stop("the share opener's class ${opener.definingClass} isn't public, so the extension can't reach it")
    }
    return ShareSites(opener, register, route, code[route - 1].methodReference()!!.text(), opener.hookCall(show, listOf(sheet, code[show].registers()[1])), chrome)
}

// ---------------------------------------------------------------------------------------- what the stubs reach

private fun BytecodePatchContext.sheetPins(opener: Method): SheetPins {
    val block = opener.pinnedBlock()
    val found = opener.listenerAdd(block)
    val add = opener.code()[found.at].methodReference()!!
    val container = add.definingClass
    val containerClass = classDefByOrNull(container) ?: stop("the sheet container $container isn't in the app")
    val containerOf = containerClass.methods.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == container && it.parameterTypes.map(Any::toString) == listOf(ACTIVITY)
    }.singleOrNull() ?: stop("expected the sheet container $container to have one static (Activity) call giving one")

    val recipe = commentsRecipe()
    val builder = recipe.builder
    val builderClass = classDefByOrNull(builder) ?: stop("the bottom sheet builder $builder isn't in the app")
    fun field(type: String, what: String): FieldReference {
        val fields = builderClass.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == type }
        return fields.singleOrNull() ?: stop("expected the builder $builder to keep one $what of $type, found ${fields.size}")
    }
    val tapField = field(found.tap, "tap handler")
    val listenerField = field(found.listener, "sheet listener")

    val presenter = presenter()
    val viewer = presenter.viewerCalls(builder)
    val sheetClass = classDefByOrNull(viewer.sheet) ?: stop("the built sheet ${viewer.sheet} isn't in the app")
    val sheetBuilder = sheetClass.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == builder }.singleOrNull()
        ?: stop("expected the built sheet ${viewer.sheet} to keep its builder in one field")

    val chromeClass = classDefByOrNull(viewer.hide.definingClass) ?: stop("the viewer's buttons ${viewer.hide.definingClass} aren't in the app")
    val chromeViewer = chromeClass.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.singleOrNull()
        ?: stop("expected the viewer's buttons ${chromeClass.type} to keep one field, the viewer")
    val viewerClass = classDefByOrNull(chromeViewer.type) ?: stop("the clips viewer ${chromeViewer.type} isn't in the app")
    val helpers = viewerClass.methods.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(Any::toString) == listOf(viewerClass.type) && it.returnType.startsWith("L")
    }.mapNotNull { getter ->
        val helper = classDefByOrNull(getter.returnType) ?: return@mapNotNull null
        fun answering(type: String) = helper.methods.filter {
            !AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags) && it.parameterTypes.isEmpty() && it.returnType == type
        }
        val listener = answering(found.listener).singleOrNull() ?: return@mapNotNull null
        val tap = answering(found.tap).singleOrNull() ?: return@mapNotNull null
        Triple(getter, listener, tap)
    }
    val helper = helpers.singleOrNull()
        ?: stop("expected the clips viewer ${viewerClass.type} to have one static call giving its media-pinned helper, found ${helpers.size}")
    for (type in listOf(builder, viewer.sheet, container, chromeClass.type, viewerClass.type, helper.first.returnType, found.listener, found.tap)) {
        val classDef = classDefByOrNull(type)
        if (classDef == null || !AccessFlags.PUBLIC.isSet(classDef.accessFlags)) stop("$type isn't public, so the extension can't reach it")
    }
    return SheetPins(
        builder, tapField, listenerField, recipe.dim, recipe.mode, recipe.modeValue, recipe.height, recipe.pinned,
        viewer.sheet, sheetBuilder, containerOf, add, chromeClass.type, viewer.hide, chromeViewer,
        helper.first, helper.second, helper.third, viewer.hideCall, viewer.showCall,
    )
}

private class CommentsRecipe(
    val builder: String,
    val dim: FieldReference,
    val mode: FieldReference,
    val modeValue: Int,
    val height: FieldReference,
    val pinned: FieldReference,
)

/** The comments builder's media-pinned set up, right after its Math.max of the height. */
private fun BytecodePatchContext.commentsRecipe(): CommentsRecipe {
    val recipes = classesLoadingString(COMMENTS_FACTORY).filter { classDef -> classDef.methods.any { loadsString(it, COMMENTS_FACTORY) } }
        .flatMap { it.methods }
        .filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType.startsWith("L") && it.implementation != null }
        .mapNotNull { it.recipe() }
    return recipes.singleOrNull() ?: stop("expected the comments factory to set up one builder for its media-pinned mode, found ${recipes.size}")
}

private fun Method.recipe(): CommentsRecipe? {
    val code = code()
    val builder = returnType
    val found = code.indices.filter { code[it].methodReference()?.text() == MATH_MAX }.mapNotNull { max ->
        val result = code.getOrNull(max + 1)
        if (result?.opcode != Opcode.MOVE_RESULT) return@mapNotNull null
        val constants = mutableMapOf<Int, Int>()
        val writes = mutableListOf<Pair<FieldReference, Int>>()
        for (instruction in code.drop(max + 2)) {
            if (writes.size == 4) break
            when (instruction.opcode) {
                Opcode.CONST_4, Opcode.CONST_16 ->
                    constants[(instruction as OneRegisterInstruction).registerA] = (instruction as NarrowLiteralInstruction).narrowLiteral
                Opcode.IPUT, Opcode.IPUT_BOOLEAN -> {
                    val field = instruction.fieldReference() ?: return@mapNotNull null
                    if (field.definingClass != builder) return@mapNotNull null
                    writes += field to (instruction as TwoRegisterInstruction).registerA
                }
                else -> return@mapNotNull null
            }
        }
        if (writes.size != 4 || writes.map { it.first.type } != listOf("Z", "I", "F", "Z")) return@mapNotNull null
        val (dim, mode, height, pinned) = writes
        // 457 keeps a 1 it set up near the top in the flag's register, so a flag read before the max counts too.
        fun value(register: Int) = constants[register] ?: constantBefore(code, max, register)
        if (value(dim.second) != 0 || value(pinned.second) != 1) return@mapNotNull null
        if (height.second != (result as OneRegisterInstruction).registerA) return@mapNotNull null
        val modeValue = constants[mode.second] ?: return@mapNotNull null
        CommentsRecipe(builder, dim.first, mode.first, modeValue, height.first, pinned.first)
    }
    return found.singleOrNull()
}

/** The number the nearest instruction above [at] that writes [register] puts there, when it's a small constant. */
private fun constantBefore(code: List<Instruction>, at: Int, register: Int): Int? {
    for (index in at - 1 downTo 0) {
        val instruction = code[index]
        val written = (instruction as? OneRegisterInstruction)?.registerA ?: continue
        if (!instruction.opcode.setsRegister() || instruction is RegisterRangeInstruction) continue
        if (instruction.opcode.setsWideRegister() && written + 1 == register) return null
        if (written != register) continue
        if (instruction.opcode != Opcode.CONST_4 && instruction.opcode != Opcode.CONST_16) return null
        return (instruction as NarrowLiteralInstruction).narrowLiteral
    }
    return null
}

/** The clips viewer's sheet presenter: the one method of [PRESENTER]'s shape the Likes and plays openers call. */
private fun BytecodePatchContext.presenter(): Method {
    val called = likesOpeners().flatMap { opener ->
        opener.code().mapNotNull { it.methodReference() }.filter { it.returnType == "V" && it.parameterTypes.map(Any::toString) == PRESENTER }
    }.map { it.text() }.distinct()
    val reference = called.singleOrNull() ?: stop("expected the Likes and plays openers to call one sheet presenter, found ${called.size}")
    return classDefByOrNull(reference.substringBefore("->"))?.methods?.singleOrNull {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.text() == reference && it.implementation != null
    } ?: stop("the sheet presenter $reference isn't an instance method with a body")
}

private fun BytecodePatchContext.likesOpeners(): List<Method> =
    classesLoadingString(LIKES_ARGUMENT).flatMap { it.methods }.filter { method ->
        method.implementation != null && loadsString(method, LIKES_ARGUMENT) &&
            method.code().any { it.methodReference()?.parameterTypes?.map(Any::toString) == PRESENTER }
    }

/** The presenter's built sheet's type, the viewer's button hide, and the two calls the hooks go in front of. */
private class ViewerCalls(val sheet: String, val hide: MethodReference, val hideCall: SheetCall, val showCall: SheetCall)

private fun Method.viewerCalls(builder: String): ViewerCalls {
    val code = code()
    val builds = code.indices.filter { at ->
        val called = code[at].methodReference()
        called != null && called.definingClass == builder && called.parameterTypes.isEmpty() && called.returnType.startsWith("L")
    }
    val build = builds.singleOrNull() ?: stop("expected ${text()} to build one sheet with $builder, found ${builds.size}")
    val sheet = code[build].methodReference()!!.returnType
    val shows = (build + 1 until code.size).filter { at ->
        val called = code[at].methodReference()
        called != null && called.definingClass == sheet && code[at].opcode in VIRTUAL &&
            called.parameterTypes.map(Any::toString) == listOf(ACTIVITY, FRAGMENT)
    }
    val show = shows.singleOrNull() ?: stop("expected ${text()} to show the sheet with one (Activity, Fragment) call, found ${shows.size}")
    val hides = (build + 1 until show).filter { at ->
        val called = code[at].methodReference()
        called != null && code[at].opcode in VIRTUAL && called.parameterTypes.isEmpty() && called.returnType == "V"
    }
    val hide = hides.singleOrNull() ?: stop("expected ${text()} to hide the viewer's buttons with one call before the show, found ${hides.size}")
    return ViewerCalls(sheet, code[hide].methodReference()!!, call(hide, 1), call(show, 3))
}

/** The [count] registers the call at [at] is handed, written for a hook taking them all. */
private fun Method.call(at: Int, count: Int): SheetCall {
    val instruction = code()[at]
    val registers = instruction.registers()
    if (registers.size != count) stop("${text()} hands the call at $at ${registers.size} registers, not $count")
    val called = instruction.methodReference()?.text() ?: stop("${text()} has no call at $at")
    return if (instruction is RegisterRangeInstruction) {
        SheetCall(this, at, "{ v${registers.first()} .. v${registers.last()} }", true, called)
    } else {
        SheetCall(this, at, registers.joinToString(prefix = "{ ", postfix = " }") { "v$it" }, false, called)
    }
}

// ---------------------------------------------------------------------------------------- the Likes and plays list

private fun BytecodePatchContext.likesSites(pins: SheetPins): LikesSites {
    // The list each opener hands the presenter: a factory's answer on 386314341 and 386314286, made
    // in the opener itself on 386314340.
    val fragments = likesOpeners().flatMap { opener ->
        val code = opener.code()
        code.indices.filter { code[it].methodReference()?.parameterTypes?.map(Any::toString) == PRESENTER }
            .map { at -> madeType(code, at, code[at].registers()[2]) }
    }.distinct()
    val fragment = fragments.singleOrNull() ?: stop("expected the Likes and plays openers to make one type of list, found ${fragments.size}")
    if (classDefByOrNull(fragment)?.let { AccessFlags.PUBLIC.isSet(it.accessFlags) } != true) stop("the list $fragment isn't public, so the extension can't reach it")
    return LikesSites(pins.presenterHide, pins.presenterShow, fragment)
}

private val OBJECT_MOVES = setOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16)

/**
 * The type the object in [register] has at [at], from the nearest write above it, through copies
 * between registers: the class a new-instance makes, a cast's type or a call's declared answer, or
 * null for anything else.
 */
private fun madeType(code: List<Instruction>, at: Int, register: Int): String? {
    var wanted = register
    for (index in at - 1 downTo 0) {
        val instruction = code[index]
        if (!instruction.opcode.setsRegister() || instruction is RegisterRangeInstruction) continue
        val written = (instruction as? OneRegisterInstruction)?.registerA ?: continue
        if (instruction.opcode.setsWideRegister() && written + 1 == wanted) return null
        if (written != wanted) continue
        when (instruction.opcode) {
            Opcode.NEW_INSTANCE, Opcode.CHECK_CAST -> return ((instruction as ReferenceInstruction).reference as TypeReference).type
            Opcode.MOVE_RESULT_OBJECT -> return code.getOrNull(index - 1)?.methodReference()?.returnType
            in OBJECT_MOVES -> wanted = (instruction as TwoRegisterInstruction).registerB
            else -> return null
        }
    }
    return null
}

// ---------------------------------------------------------------------------------------- the More menu

private fun BytecodePatchContext.moreSites(pins: SheetPins): MoreSites {
    val loaders = classesLoadingString(LONG_PRESS_MENU).filter { classDef ->
        classDef.methods.any { it.implementation != null && loadsString(it, LONG_PRESS_MENU) }
    }
    val loader = loaders.singleOrNull() ?: stop("expected one class loading \"$LONG_PRESS_MENU\", the clips viewer's More helper, found ${loaders.size}")
    // Up to 457 the helper loads the tag itself. 458 moved its long press into a lambda it makes, which calls back into it.
    val helper = if (keeps(loader.type, pins.chrome) != null) loader else moreHelperCalledBy(loader, pins)
    val chrome = keeps(helper.type, pins.chrome) ?: stop("expected the More helper ${helper.type} to keep the viewer's buttons ${pins.chrome} in one field")
    val shows = menuShows(helper, pins)
    val (method, show) = shows.singleOrNull() ?: stop("expected the More helper ${helper.type} to show one menu it answers, keeping a builder, found ${shows.size}")
    val menu = method.code()[show].methodReference()!!.definingClass
    val register = method.parameterRegister(helper.type)
    if (method.writes(register)) stop("${method.text()} writes over the More helper's register")
    for (type in listOf(helper.type, menu)) {
        if (classDefByOrNull(type)?.let { AccessFlags.PUBLIC.isSet(it.accessFlags) } != true) stop("$type isn't public, so the extension can't reach it")
    }
    val cap = sheetCap(pins)
    val pause = soft("the More menu's playback") { morePause(pins, helper.type, method) }
    val growth = soft("the More menu's height") { moreGrowth(pins, menu, method) }.orEmpty()
    val player = soft("the More menu's sheet pauses") { morePlayer() }
    return MoreSites(method.hookCall(show, method.code()[show].registers() + register), helper.type, chrome, menu, keeps(menu, pins.builder)!!, cap, pause, growth, player)
}

/**
 * The Reels player's pauseCurrentPlayer (#1060): the one method loading its trace ([reelsPlayerPause]),
 * an instance (String, boolean, boolean) void method taking the pause's reason first, with a local for the
 * extension's answer and nothing jumping back to its start. Every pause of a reel goes through it, the one
 * the viewer's sheet listener makes when a sheet over the reel is all the way open (0Bia.Feb on 386614099,
 * "bottom_sheet") among them.
 */
private fun BytecodePatchContext.morePlayer(): Method {
    val pause = reelsPlayerPause { stop(it) }
    if (AccessFlags.STATIC.isSet(pause.accessFlags) || pause.returnType != "V" || pause.parameterTypes.map(Any::toString) != listOf(STRING, "Z", "Z")) {
        stop("${pause.text()}, the Reels player's pause, isn't an instance (String, boolean, boolean) void method")
    }
    val registers = pause.implementation?.registerCount ?: stop("${pause.text()} has no body")
    if (registers <= 4) stop("${pause.text()} has no local for the extension's answer")
    if (0 in pause.jumpTargets()) stop("something in ${pause.text()} jumps back to its start")
    return pause
}

/**
 * The calls moving the More menu's sheet: each virtual (D)V call on the sheet container in the
 * classes extending [menu] that [show] gets the menu from, and in the classes reading a field of one.
 */
private fun BytecodePatchContext.moreGrowth(pins: SheetPins, menu: String, show: Method): List<MoreGrowth> {
    val container = pins.containerOf.returnType
    val kinds = show.code().mapNotNull { it.methodReference()?.returnType }.distinct()
        .filter { type -> classDefByOrNull(type)?.superclass == menu }
    if (kinds.isEmpty()) stop("expected ${show.text()} to get the menu from a call answering a class extending $menu")
    val owners = kinds.flatMap { kind -> listOfNotNull(classDefByOrNull(kind)) + classesReadingType(kind) }.distinctBy { it.type }
    val growth = owners.flatMap { owner ->
        owner.methods.filter { it.implementation != null }.flatMap { method ->
            val code = method.code()
            code.indices.filter { at ->
                val called = code[at].methodReference()
                called != null && code[at].opcode in VIRTUAL && called.definingClass == container && called.returnType == "V" &&
                    called.parameterTypes.map(Any::toString) == listOf("D")
            }.map { at -> method.growthAt(at, kinds) }
        }
    }
    if (growth.isEmpty()) stop("expected the menu's ${kinds.joinToString()} to move its sheet with a (D)V call of the sheet container $container")
    return growth
}

/** The hook for the container's (D)V call at [at]: the menu, one of [kinds], and the share's register pair. */
private fun Method.growthAt(at: Int, kinds: List<String>): MoreGrowth {
    val registers = code()[at].registers()
    if (registers.size != 3 || registers[2] != registers[1] + 1) stop("expected ${text()} to hand the sheet container's (D)V call at $at a register pair, found $registers")
    val share = registers[1]
    val menus = menuRegisters(at, kinds)
    val menu = menus.singleOrNull() ?: stop("expected one register to hold the menu at the sheet container's (D)V call at $at in ${text()}, found $menus")
    return MoreGrowth(hookCall(at, listOf(menu, share, share + 1)), share)
}

/**
 * The registers holding a [kinds] at [at]: `this` or a parameter of one, which nothing on any way
 * into [at] writes, or a register every way into [at] last writes by reading a field of one or a
 * cast to one.
 */
private fun Method.menuRegisters(at: Int, kinds: List<String>): List<Int> {
    val static = AccessFlags.STATIC.isSet(accessFlags)
    val types = (if (static) emptyList() else listOf(definingClass)) + parameterTypes.map(Any::toString)
    val sizes = types.map { if (it == "J" || it == "D") 2 else 1 }
    val first = (implementation ?: return emptyList()).registerCount - sizes.sum()
    val parameters = types.indices.filter { types[it] in kinds }.map { first + sizes.take(it).sum() }
        .filter { !writtenOnTheWay(it, at) }
    val loaded = code().filter { it.loadsKind(kinds) }.map { (it as OneRegisterInstruction).registerA }.distinct()
        .filter { it !in parameters && loadedOnEveryWay(it, at, kinds) }
    return parameters + loaded
}

/** Whether this instruction puts a [kinds] in its register: an iget-object of a field of one, or a cast to one. */
private fun Instruction.loadsKind(kinds: List<String>): Boolean = when (opcode) {
    Opcode.IGET_OBJECT -> fieldReference()?.type in kinds
    Opcode.CHECK_CAST -> ((this as ReferenceInstruction).reference as TypeReference).type in kinds
    else -> false
}

/** Whether every way from the method's start into [at] last writes [register] with an instruction putting a [kinds] in it. */
private fun Method.loadedOnEveryWay(register: Int, at: Int, kinds: List<String>): Boolean {
    val flow = ControlFlow.of(this)
    val into = Array(flow.instructions.size) { mutableListOf<Int>() }
    flow.instructions.indices.forEach { from -> (flow.normal[from] + flow.exceptional[from]).forEach { into[it] += from } }
    if (into[at].isEmpty()) return false
    val seen = BooleanArray(flow.instructions.size)
    val queue = ArrayDeque(into[at])
    while (queue.isNotEmpty()) {
        val from = queue.removeFirst()
        if (seen[from]) continue
        seen[from] = true
        val instruction = flow.instructions[from]
        if (instruction.writesRegister(register)) {
            if (instruction.loadsKind(kinds) && (instruction as OneRegisterInstruction).registerA == register) continue
            return false
        }
        if (from == 0) return false
        queue.addAll(into[from])
    }
    return true
}

/**
 * Where [helper] shows a menu it answers: each virtual (Context)V call on its own method's return
 * type, a class keeping the bottom sheet builder. The helper shows other sheets the same way, but
 * only the More menu from the method answering it.
 */
private fun BytecodePatchContext.menuShows(helper: ClassDef, pins: SheetPins): List<Pair<Method, Int>> =
    helper.methods.filter { it.implementation != null }.flatMap { method ->
        val code = method.code()
        code.indices.filter { at ->
            val called = code[at].methodReference()
            called != null && code[at].opcode in VIRTUAL && called.returnType == "V" && called.definingClass == method.returnType &&
                called.parameterTypes.map(Any::toString) == listOf(CONTEXT) && keeps(called.definingClass, pins.builder) != null
        }.map { method to it }
    }

/**
 * The More helper behind [loader], a lambda's class loading the long press menu's tag: the one class
 * its methods loading the tag call that keeps the viewer's buttons in one field and shows a menu it
 * answers. The viewer keeps the buttons too and is called there, but shows no menu.
 */
private fun BytecodePatchContext.moreHelperCalledBy(loader: ClassDef, pins: SheetPins): ClassDef {
    val called = loader.methods.filter { it.implementation != null && loadsString(it, LONG_PRESS_MENU) }
        .flatMap { it.code() }.mapNotNull { it.methodReference()?.definingClass }.distinct()
        .filter { it != loader.type && keeps(it, pins.chrome) != null }
        .mapNotNull { classDefByOrNull(it) }
        .filter { menuShows(it, pins).isNotEmpty() }
    return called.singleOrNull()
        ?: stop("expected ${loader.type}, loading \"$LONG_PRESS_MENU\", to keep the viewer's buttons ${pins.chrome} in one field or to call one More helper that does, found ${called.size}")
}

/** The builder's fields the bottom sheet fragment the built sheet keeps sizes the sheet by. */
private fun BytecodePatchContext.sheetCap(pins: SheetPins): SheetCap {
    val sheetClass = classDefByOrNull(pins.sheet) ?: stop("the built sheet ${pins.sheet} isn't in the app")
    // The fragment keeps a builder in two fields, the one it was given and its own.
    val fragments = sheetClass.fields.filter { field ->
        !AccessFlags.STATIC.isSet(field.accessFlags) &&
            classDefByOrNull(field.type)?.fields?.any { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == pins.builder } == true
    }.map { it.type }.distinct()
    val fragment = fragments.singleOrNull()?.let { classDefByOrNull(it) }
        ?: stop("expected the built sheet ${pins.sheet} to keep one bottom sheet fragment keeping the builder, found ${fragments.size}")
    val caps = fragment.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null && it.returnType == "F" && it.parameterTypes.size == 1
    }.mapNotNull { highest -> highest.sheetCap(pins, fragment) }
    val cap = caps.singleOrNull() ?: stop("expected the bottom sheet fragment ${fragment.type} to answer a sheet's highest share once, found ${caps.size}")
    val builderClass = classDefByOrNull(pins.builder) ?: stop("the bottom sheet builder ${pins.builder} isn't in the app")
    for (field in listOf(cap.sizedField, cap.halfField, cap.maxField)) {
        val declared = builderClass.fields.singleOrNull { it.name == field.name && it.type == field.type }
        if (declared == null || !AccessFlags.PUBLIC.isSet(declared.accessFlags) || AccessFlags.FINAL.isSet(declared.accessFlags) || AccessFlags.STATIC.isSet(declared.accessFlags)) {
            stop("the builder's ${field.text()} isn't a public field the extension can set")
        }
    }
    return cap
}

/** This call's fields, when it's the [fragment]'s answer of a sheet's highest share: a whole height for the flag, else the half sheet's share. */
private fun Method.sheetCap(pins: SheetPins, fragment: ClassDef): SheetCap? {
    val code = code()
    val sized = code.indices.filter { at ->
        val whole = code.getOrNull(at + 2)
        code[at].opcode == Opcode.IGET_BOOLEAN && code[at].fieldReference()?.definingClass == pins.builder &&
            code.getOrNull(at + 1)?.opcode == Opcode.IF_EQZ && whole?.opcode == Opcode.CONST_HIGH16 &&
            (whole as NarrowLiteralInstruction).narrowLiteral == WHOLE && code.getOrNull(at + 3)?.opcode == Opcode.RETURN
    }.singleOrNull() ?: return null
    val shares = code.filter { it.opcode == Opcode.IGET }.mapNotNull { it.fieldReference() }
        .filter { it.definingClass == pins.builder && it.type == "F" }.distinctBy { it.text() }
    if (shares.none { it.text() == pins.heightField.text() }) return null
    val max = shares.singleOrNull { it.text() != pins.heightField.text() } ?: return null
    val checks = code.mapNotNull { it.methodReference() }
        .filter { it.definingClass == fragment.type && it.returnType == "Z" && it.parameterTypes.map(Any::toString) == listOf(fragment.type) }
        .map { it.text() }.distinct()
    val check = checks.singleOrNull()?.let { text -> fragment.methods.singleOrNull { AccessFlags.STATIC.isSet(it.accessFlags) && it.text() == text && it.implementation != null } }
        ?: return null
    val halves = check.code().mapNotNull { it.fieldReference() }.filter { it.definingClass == pins.builder && it.type == BOOLEAN }.distinctBy { it.text() }
    val half = halves.singleOrNull() ?: return null
    return SheetCap(code[sized].fieldReference()!!, half, max)
}

/** The More menu's sheet listener's pause check, made in the helper's method calling the menu's [show] method. */
private fun BytecodePatchContext.morePause(pins: SheetPins, helper: String, show: Method): MorePause {
    val helperClass = classDefByOrNull(helper) ?: stop("the More helper $helper isn't in the app")
    val made = helperClass.methods.filter { it.implementation != null }
        .filter { method -> method.code().any { it.methodReference()?.text() == show.text() } }
        .flatMap { method ->
            val code = method.code()
            code.indices.filter { code[it].methodReference()?.text() == pins.addListener.text() }
                .mapNotNull { at -> madeType(code, at, code[at].registers().last()) }
        }
        .filter { keeps(it, helper) != null }.distinct()
    val listener = made.singleOrNull()?.let { classDefByOrNull(it) }
        ?: stop("expected the More helper $helper to put one listener keeping it on the sheet container where it shows the menu, found ${made.size}")
    val kept = keeps(listener.type, helper)!!
    val owners = listOfNotNull(listener, listener.superclass?.let { classDefByOrNull(it) })
    val checks = owners.flatMap { it.methods }.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("I", "I")
    }.mapNotNull { moves -> moves.pauseCheck(listener.type, kept) }
    return checks.singleOrNull()
        ?: stop("expected the More menu's listener ${listener.type} to hand the sheet's top to one pause check, found ${checks.size}")
}

/**
 * The pause check in this (II)V method's part for [listener]: all of it in the listener's own class,
 * else from the instance-of of `this` against it to the next return-void. The check is the one static
 * (Context, *, *, I)V call right before that return, handed the method's first parameter, which nothing
 * on the way to it writes (another branch may); the helper is read from [kept] into a register nothing
 * writes or jumps past on the way.
 */
private fun Method.pauseCheck(listener: String, kept: FieldReference): MorePause? {
    val code = code()
    val self = (implementation ?: return null).registerCount - 3
    val top = self + 1
    val start = if (definingClass == listener) 0 else code.indices.singleOrNull { at ->
        val instruction = code[at]
        instruction.opcode == Opcode.INSTANCE_OF && ((instruction as ReferenceInstruction).reference as TypeReference).type == listener &&
            (instruction as TwoRegisterInstruction).registerB == self
    } ?: return null
    val end = (start until code.size).firstOrNull { code[it].opcode == Opcode.RETURN_VOID } ?: return null
    val at = end - 1
    val called = code.getOrNull(at)?.methodReference() ?: return null
    val types = called.parameterTypes.map(Any::toString)
    val checks = (start until end).count { index ->
        val reference = code[index].methodReference()
        code[index].opcode in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE) && reference != null && reference.returnType == "V" &&
            reference.parameterTypes.map(Any::toString).let { it.size == 4 && it[0] == CONTEXT && it[3] == "I" }
    }
    if (checks != 1 || code[at].opcode !in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE) || called.returnType != "V") return null
    if (types.size != 4 || types[0] != CONTEXT || !types[1].startsWith("L") || !types[2].startsWith("L") || types[3] != "I") return null
    if (code[at].registers().last() != top || writtenOnTheWay(top, at)) return null
    val read = (start until at).lastOrNull { code[it].opcode == Opcode.IGET_OBJECT && code[it].fieldReference()?.text() == kept.text() } ?: return null
    val held = (code[read] as TwoRegisterInstruction).registerA
    val jumps = jumpTargets()
    if ((read + 1..at).any { it in jumps || code[it].writesRegister(held) }) return null
    return MorePause(hookCall(at, listOf(held, top)), top)
}

/** Whether an instruction on any path from the method's start into [at] writes [register]. */
private fun Method.writtenOnTheWay(register: Int, at: Int): Boolean {
    val flow = ControlFlow.of(this)
    val into = Array(flow.instructions.size) { mutableListOf<Int>() }
    flow.instructions.indices.forEach { from -> (flow.normal[from] + flow.exceptional[from]).forEach { into[it] += from } }
    val seen = BooleanArray(flow.instructions.size)
    val queue = ArrayDeque(into[at])
    while (queue.isNotEmpty()) {
        val from = queue.removeFirst()
        if (seen[from]) continue
        seen[from] = true
        if (flow.instructions[from].writesRegister(register)) return true
        queue.addAll(into[from])
    }
    return false
}

/** Whether this instruction writes [register], or a wide value over it. */
private fun Instruction.writesRegister(register: Int): Boolean {
    if (!opcode.setsRegister() || this is RegisterRangeInstruction) return false
    val written = (this as? OneRegisterInstruction)?.registerA ?: return false
    return written == register || (opcode.setsWideRegister() && written + 1 == register)
}

/** The one instance field of [type]'s holding a [held], or null. */
private fun BytecodePatchContext.keeps(type: String, held: String): FieldReference? =
    classDefByOrNull(type)?.fields?.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == held }?.singleOrNull()

/** The register holding this method's `this` when it's an instance method of [type], else its one parameter of [type], as the method starts. */
private fun Method.parameterRegister(type: String): Int {
    val static = AccessFlags.STATIC.isSet(accessFlags)
    val types = parameterTypes.map(Any::toString)
    val sizes = types.map { if (it == "J" || it == "D") 2 else 1 }
    val first = (implementation ?: stop("${text()} has no body")).registerCount - sizes.sum() - (if (static) 0 else 1)
    if (!static && definingClass == type) return first
    val index = types.indices.singleOrNull { types[it] == type } ?: stop("expected ${text()} to take one $type")
    return first + (if (static) 0 else 1) + sizes.take(index).sum()
}

/** Whether any instruction of this method writes [register]. */
private fun Method.writes(register: Int): Boolean = code().any { instruction ->
    if (!instruction.opcode.setsRegister() || instruction is RegisterRangeInstruction) return@any false
    val written = (instruction as? OneRegisterInstruction)?.registerA ?: return@any false
    written == register || (instruction.opcode.setsWideRegister() && written + 1 == register)
}

/** A hook in front of the call at [at], handed [registers]: listed when they fit an invoke-static, else as a range. */
private fun Method.hookCall(at: Int, registers: List<Int>): SheetCall {
    val called = code()[at].methodReference()?.text() ?: stop("${text()} has no call at $at")
    return when {
        registers.size <= 5 && registers.all { it < 16 } ->
            SheetCall(this, at, registers.joinToString(prefix = "{ ", postfix = " }") { "v$it" }, false, called)
        registers.zipWithNext().all { (one, two) -> two == one + 1 } ->
            SheetCall(this, at, "{ v${registers.first()} .. v${registers.last()} }", true, called)
        else -> stop("${text()} hands registers $registers around the call at $at, which no hook call can take")
    }
}

// ---------------------------------------------------------------------------------------- the stubs

private fun BytecodePatchContext.fillSheetStubs(pins: SheetPins, likesFragment: String?, share: ShareSites?, more: MoreSites?) {
    val extension = mutableClassDefBy(REEL_ABOVE_SHEETS)
    fun stub(name: String, parameters: List<String>, returns: String): MutableMethod = extension.methods.singleOrNull {
        it.name == name && it.returnType == returns && AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(Any::toString) == parameters
    } ?: stop("$REEL_ABOVE_SHEETS has no static $returns $name(${parameters.joinToString("")})")
    // Every stub is found before any is rewritten.
    val viewerOf = stub("viewerOf", listOf(OBJECT), OBJECT)
    val pinnerOf = stub("pinnerOf", listOf(OBJECT), OBJECT)
    val listenerOf = stub("listenerOf", listOf(OBJECT), OBJECT)
    val tapOf = stub("tapOf", listOf(OBJECT), OBJECT)
    val builderOf = stub("builderOf", listOf(OBJECT), OBJECT)
    val moreChromeOf = stub("moreChromeOf", listOf(OBJECT), OBJECT)
    val moreBuilderOf = stub("moreBuilderOf", listOf(OBJECT), OBJECT)
    val shareChromeOf = stub("shareChromeOf", listOf(OBJECT), OBJECT)
    val sheetListener = stub("sheetListener", listOf(OBJECT), OBJECT)
    val pinBuilder = stub("pinBuilder", listOf(OBJECT, OBJECT, OBJECT, "F"), "V")
    val capBuilder = stub("capBuilder", listOf(OBJECT, "F"), "V")
    val addListener = stub("addListener", listOf(OBJECT, OBJECT), "V")
    val isLikes = stub("isLikes", listOf(OBJECT), "I")

    read(extension, viewerOf, pins.chrome, pins.chromeViewer)
    ask(extension, pinnerOf, pins.chromeViewer.type, "invoke-static", pins.pinnerOf)
    ask(extension, listenerOf, pins.pinnerOf.returnType, "invoke-virtual", pins.listener)
    ask(extension, tapOf, pins.pinnerOf.returnType, "invoke-virtual", pins.tap)
    read(extension, builderOf, pins.sheet, pins.sheetBuilder)
    read(extension, sheetListener, pins.builder, pins.listenerField)
    rewriteStub(
        extension, pinBuilder, 1,
        """
            check-cast p0, ${pins.builder}
            check-cast p1, ${pins.tapField.type}
            iput-object p1, p0, ${pins.tapField.text()}
            if-eqz p2, :kept
            check-cast p2, ${pins.listenerField.type}
            iput-object p2, p0, ${pins.listenerField.text()}
            :kept
            const/4 v0, 0x0
            iput-boolean v0, p0, ${pins.dimField.text()}
            const/16 v0, ${pins.mode}
            iput v0, p0, ${pins.modeField.text()}
            iput p3, p0, ${pins.heightField.text()}
            const/4 v0, 0x1
            iput-boolean v0, p0, ${pins.pinnedField.text()}
            return-void
        """,
    )
    rewriteStub(
        extension, addListener, 1,
        """
            check-cast p0, $ACTIVITY
            invoke-static { p0 }, ${pins.containerOf.text()}
            move-result-object v0
            if-eqz v0, :none
            check-cast p1, ${pins.listenerField.type}
            invoke-virtual { v0, p1 }, ${pins.addListener.text()}
            :none
            return-void
        """,
    )
    if (more != null) {
        read(extension, moreChromeOf, more.helper, more.helperChrome)
        read(extension, moreBuilderOf, more.menu, more.menuBuilder)
        rewriteStub(
            extension, capBuilder, 1,
            """
                check-cast p0, ${pins.builder}
                const/4 v0, 0x0
                iput-boolean v0, p0, ${more.cap.sizedField.text()}
                sget-object v0, $BOOLEAN->TRUE:$BOOLEAN
                iput-object v0, p0, ${more.cap.halfField.text()}
                iput p1, p0, ${more.cap.maxField.text()}
                return-void
            """,
        )
    }
    if (share != null) read(extension, shareChromeOf, share.opener.definingClass, share.openerChrome)
    if (likesFragment != null) {
        rewriteStub(
            extension, isLikes, 0,
            """
                instance-of p0, p0, $likesFragment
                return p0
            """,
        )
    }
}

/** A stub answering [field] of its argument, cast to [owner]. */
private fun read(extension: MutableClass, stub: MutableMethod, owner: String, field: FieldReference) = rewriteStub(
    extension, stub, 0,
    """
        check-cast p0, $owner
        iget-object p0, p0, ${field.text()}
        return-object p0
    """,
)

/** A stub answering [call] on its argument, cast to [owner]. */
private fun ask(extension: MutableClass, stub: MutableMethod, owner: String, invoke: String, call: MethodReference) = rewriteStub(
    extension, stub, 0,
    """
        check-cast p0, $owner
        $invoke { p0 }, ${call.text()}
        move-result-object p0
        return-object p0
    """,
)

// ---------------------------------------------------------------------------------------- shared

/** Each conditional branch's target, by the branch's index. */
private fun targets(code: List<Instruction>): Map<Int, Int> {
    val address = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
    val byAddress = address.withIndex().associate { (index, at) -> at to index }
    return code.indices.filter { code[it].opcode in BRANCHES }.mapNotNull { at ->
        byAddress[address[at] + (code[at] as OffsetInstruction).codeOffset]?.let { at to it }
    }.toMap()
}

private fun Instruction.registers(): List<Int> = when (this) {
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}

private fun BytecodePatchContext.mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
            it.returnType == method.returnType
    }

private fun Method.code(): List<Instruction> =
    readOnly().implementation?.instructions?.toList() ?: stop("${text()} has no body")

private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.fieldReference(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun MethodReference.text(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun FieldReference.text(): String = "$definingClass->$name:$type"
