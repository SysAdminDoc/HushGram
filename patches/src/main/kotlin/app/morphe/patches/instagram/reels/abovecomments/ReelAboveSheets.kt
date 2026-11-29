/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.abovecomments

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.download.reel.rewriteStub
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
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
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

internal const val REEL_ABOVE_SHEETS = "$EXTENSION_PACKAGE/reels/ReelAboveSheets;"
internal const val CHROME_HIDING = "$REEL_ABOVE_SHEETS->chromeHiding(Ljava/lang/Object;)V"
internal const val LIKES_OPENING = "$REEL_ABOVE_SHEETS->likesOpening(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val OPTIONS_OPENING = "$REEL_ABOVE_SHEETS->optionsOpening(Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val SHARE_GATE = "$REEL_ABOVE_SHEETS->shareGate(I)I"

/** The switch, for warnings. */
internal const val SHEETS_SWITCH = "Keep the reel above other sheets"

/** The argument the Likes and plays list is opened with. The clips viewer's openers of the list load it. */
internal const val LIKES_ARGUMENT = "LikesListFragment.SHOW_SECONDARY_CTA"

/** The argument the media-pinned Share sheet is opened with. The Reels share opener loads it in its media-pinned block. */
internal const val SHARE_ARGUMENT = "DirectShareSheetConstants.sync_carousel_index_with_media_state"

/** The More menu's tag. No method of Instagram's but the reel's More button handler loads it. */
internal const val MORE_MENU = "ReducedOptionsOverflowBottomSheet"

/** The comments sheet's factory's name. Its class builds the comments sheet, media-pinned over a reel. */
internal const val COMMENTS_FACTORY = "CommentsFragmentFactoryImpl"

private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val VIEW = "Landroid/view/View;"
private const val ACTIVITY = "Landroid/app/Activity;"
private const val FRAGMENT = "Landroidx/fragment/app/Fragment;"
private const val SESSION = "Lcom/instagram/common/session/UserSession;"
private const val FUNCTION0_INVOKE = "Lkotlin/jvm/functions/Function0;->invoke()Ljava/lang/Object;"
private const val MOBILE_CONFIG = "Lcom/facebook/mobileconfig/factory/MobileConfigUnsafeContext;"
private const val MATH_MAX = "Ljava/lang/Math;->max(FF)F"

/** The clips viewer's sheet presenter: the view tapped, the sheet's fragment, its title, a tag, its buttons, a callback, a flag. */
private val PRESENTER = listOf(VIEW, FRAGMENT, "Ljava/lang/CharSequence;", STRING, "Ljava/util/List;", "Lkotlin/jvm/functions/Function0;", "Z")

private val BRANCHES = setOf(
    Opcode.IF_EQ, Opcode.IF_NE, Opcode.IF_LT, Opcode.IF_GE, Opcode.IF_GT, Opcode.IF_LE,
    Opcode.IF_EQZ, Opcode.IF_NEZ, Opcode.IF_LTZ, Opcode.IF_GEZ, Opcode.IF_GTZ, Opcode.IF_LEZ,
)

private val VIRTUAL = setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE)

/** A call the patch puts a hook right in front of, handed the call's own registers. [called] is the call, checked again before the hook goes in. */
internal class SheetCall(val method: Method, val at: Int, val registers: String, val range: Boolean, val called: String)

/** The two checks of the Share opener's media-pinned block that are the Share sheet's own: each answer's move-result, and the call answering. */
internal class ShareGates(val method: Method, val answers: List<Int>, val calls: List<String>)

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

/** The More menu's hooks, in its opener, and the menu's type and its field keeping its built sheet. */
internal class MenuSites(val hide: SheetCall, val show: SheetCall, val menu: String, val menuSheet: FieldReference)

/** Every place Keep the reel above other sheets goes in, each sheet's null where it doesn't fit. */
internal class ReelAboveSheetsSites(
    val share: ShareGates?,
    val pins: SheetPins?,
    val likes: LikesSites?,
    val menu: MenuSites?,
)

/**
 * Keep the reel above other sheets (#939), found before anything changes. Each sheet that doesn't
 * fit stays out with a warning naming it, and the rest of Control the reel above comments goes in.
 *
 * The Reels share opener is the one static void method taking the button's View first that loads
 * [SHARE_ARGUMENT] (a string pool and a merged lambda asking it for the string load it too). Its
 * media-pinned block asks two Function0s for the clips viewer's sheet listener and tap handler, checks
 * each isn't null and runs a row of checks, each branching past the block when it fails, then puts the
 * listener on the sheet container. Two of those checks are the Share sheet's own: the one call taking
 * the opener's third parameter and the session, and the first MobileConfig flag. Each answer goes
 * through the extension.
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
 *
 * The More menu's opener is the one method loading [MORE_MENU]. It hides the viewer's buttons with the
 * same call, once, and shows the menu with the one (Activity)V call on a type keeping a built sheet.
 */
internal fun BytecodePatchContext.findReelAboveSheets(): ReelAboveSheetsSites {
    val opener = soft("any sheet") { shareOpener() } ?: return ReelAboveSheetsSites(null, null, null, null)
    val share = soft("the Share sheet") { shareGates(opener) }
    val pins = soft("the Likes and plays list and the More menu") { sheetPins(opener) }
    val likes = pins?.let { soft("the Likes and plays list") { likesSites(it) } }
    val menu = pins?.let { soft("the More menu") { menuSites(it) } }
    return ReelAboveSheetsSites(share, pins.takeIf { likes != null || menu != null }, likes, menu)
}

/** Puts in every hook [findReelAboveSheets] found, and fills the stubs the sheets it found need. */
internal fun BytecodePatchContext.reelAboveSheets(sites: ReelAboveSheetsSites) {
    // Each site is checked again first: a site something moved since it was found is left out with a
    // warning, and a hook missing its partner does nothing (a sheet hook with no hide before it, a
    // Share check forced with the other one failing).
    sites.share?.let { gates ->
        val method = mutable(gates.method)
        val code = method.code()
        gates.answers.zip(gates.calls).sortedByDescending { it.first }.forEach { (at, call) ->
            if (code.getOrNull(at)?.opcode != Opcode.MOVE_RESULT || code[at - 1].methodReference()?.text() != call) {
                return@forEach patchLog.warning("$SHEETS_SWITCH: the Share sheet's check $call moved, so it stays as Instagram has it")
            }
            val answer = (code[at] as OneRegisterInstruction).registerA
            method.addInstructions(
                at + 1,
                """
                    invoke-static/range { v$answer .. v$answer }, $SHARE_GATE
                    move-result v$answer
                """,
            )
        }
    }
    val hooks = buildList {
        sites.likes?.let { add(it.hide to CHROME_HIDING); add(it.show to LIKES_OPENING) }
        sites.menu?.let { add(it.hide to CHROME_HIDING); add(it.show to OPTIONS_OPENING) }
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
    val pins = sites.pins ?: return
    fillSheetStubs(pins, sites.likes?.fragment, sites.menu)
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

private fun shareGates(opener: Method): ShareGates {
    val code = opener.code()
    val block = opener.pinnedBlock()
    val add = opener.listenerAdd(block).at
    val targets = targets(code)
    val jumps = opener.jumpTargets()
    val reel = opener.parameterTypes.getOrNull(2)?.toString() ?: stop("${opener.text()} takes fewer than three parameters")
    // Each check: a call answering Z, its move-result, and a branch past the block when it's false.
    val checks = (block.checked + 1 until add).filter { at ->
        val check = code.getOrNull(at + 1)
        code[at].opcode == Opcode.MOVE_RESULT && check?.opcode == Opcode.IF_EQZ && targets[at + 1] == block.past &&
            (check as OneRegisterInstruction).registerA == (code[at] as OneRegisterInstruction).registerA &&
            code[at - 1].methodReference()?.returnType == "Z"
    }
    val reelChecks = checks.filter { at -> code[at - 1].methodReference()?.parameterTypes?.map(Any::toString) == listOf(reel, SESSION) }
    val flag = checks.firstOrNull { at ->
        val called = code[at - 1].methodReference()
        code[at - 1].opcode == Opcode.INVOKE_INTERFACE && called?.definingClass == MOBILE_CONFIG &&
            called.parameterTypes.map(Any::toString) == listOf("J")
    }
    if (reelChecks.size != 1) stop("expected one check of the reel and the session in ${opener.text()}'s media-pinned block, found ${reelChecks.size}")
    if (flag == null) stop("${opener.text()}'s media-pinned block checks no MobileConfig flag")
    val answers = listOf(reelChecks.single(), flag)
    answers.firstOrNull { it + 1 in jumps }?.let { stop("something in ${opener.text()} jumps onto the check after instruction $it") }
    return ShareGates(opener, answers, answers.map { code[it - 1].methodReference()!!.text() })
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

private fun BytecodePatchContext.menuSites(pins: SheetPins): MenuSites {
    val openers = classesLoadingString(MORE_MENU).flatMap { it.methods }.filter { it.implementation != null && loadsString(it, MORE_MENU) }
    val opener = openers.singleOrNull() ?: stop("expected one method loading \"$MORE_MENU\", the reel's More button handler, found ${openers.size}")
    val code = opener.code()
    val hides = code.indices.filter { code[it].methodReference()?.text() == pins.hide.text() }
    val hide = hides.singleOrNull() ?: stop("expected ${opener.text()} to hide the viewer's buttons once, found ${hides.size}")
    val shows = (hide + 1 until code.size).filter { at ->
        val called = code[at].methodReference()
        called != null && code[at].opcode in VIRTUAL && called.returnType == "V" &&
            called.parameterTypes.map(Any::toString) == listOf(ACTIVITY) && keepsSheet(called.definingClass, pins.sheet) != null
    }
    val show = shows.singleOrNull() ?: stop("expected ${opener.text()} to show one menu keeping a built sheet, found ${shows.size}")
    val menu = code[show].methodReference()!!.definingClass
    if (classDefByOrNull(menu)?.let { AccessFlags.PUBLIC.isSet(it.accessFlags) } != true) stop("the More menu $menu isn't public, so the extension can't reach it")
    return MenuSites(opener.call(hide, 1), opener.call(show, 2), menu, keepsSheet(menu, pins.sheet)!!)
}

/** The one instance field of [type]'s holding a [sheet], or null. */
private fun BytecodePatchContext.keepsSheet(type: String, sheet: String): FieldReference? =
    classDefByOrNull(type)?.fields?.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == sheet }?.singleOrNull()

// ---------------------------------------------------------------------------------------- the stubs

private fun BytecodePatchContext.fillSheetStubs(pins: SheetPins, likesFragment: String?, menu: MenuSites?) {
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
    val builtOf = stub("builtOf", listOf(OBJECT), OBJECT)
    val sheetListener = stub("sheetListener", listOf(OBJECT), OBJECT)
    val pinBuilder = stub("pinBuilder", listOf(OBJECT, OBJECT, OBJECT, "F"), "V")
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
    if (menu != null) read(extension, builtOf, menu.menu, menu.menuSheet)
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
