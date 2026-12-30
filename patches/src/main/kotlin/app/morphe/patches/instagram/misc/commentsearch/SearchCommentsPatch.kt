/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.commentsearch

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCreating
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.originalName
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.misc.theme.findCommentsScreens
import app.morphe.patches.instagram.misc.theme.hookReturns
import app.morphe.patches.instagram.misc.theme.isViewCreated
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction

internal const val COMMENT_SEARCH_STATUS = "commentSearch"

private const val PATCH = "Search comments"

/** Handed each comments sheet screen and its view as the screen finishes making the view. */
internal const val COMMENT_SEARCH_SHOWN = "$EXTENSION_PACKAGE/comment/CommentSearch;->contentShown(Ljava/lang/Object;Ljava/lang/Object;)V"

/** Handed Instagram's pick of the Compose comments sheet (non-zero) as a sheet is made; answers the pick to keep. */
internal const val COMMENT_SEARCH_COMPOSE = "$EXTENSION_PACKAGE/comment/CommentSearch;->composeSheet(I)I"

/** The names Instagram's build keeps for the comments sheet screen drawn in Compose and the one drawn with views. */
internal const val COMPOSE_COMMENTS_SCREEN = "CommentListBottomsheetComposeFragment"
internal const val VIEW_COMMENTS_SCREEN = "CommentListBottomsheetFragment"

/**
 * Search comments (#560). Instagram's comments sheet has no search, so on a post with thousands of
 * comments the only way to find one is to scroll. Each comments sheet screen's onViewCreated hands
 * the screen and its view to the extension before it returns, and the extension puts a search box
 * above the list: Enter or the arrows scroll the list to the next or previous comment holding the
 * words or name typed in, loading more as they go. Keep your place in comments (#895) rides on the
 * same call: the extension follows the list's scrolling and, when the same post's comments open
 * again, scrolls the new list back there.
 *
 * The call goes before each return rather than first, since Pure black dark mode's call is the
 * first instruction of the same methods, and by then the view the screen made is complete. The
 * screen and the view are read from `this` and the first parameter, so the patch refuses a screen
 * whose code writes over either before a return. Sort comments by likes (#994) rides along as an
 * optional part ([findCommentSort]): when the comment rows or the sheet's list of them don't match,
 * the patch goes in without it and settings leave its switch out. Giveaway odds (#1053) rides on
 * the sort's calls and this one ([findCommentOdds]): a line under the box says how many of the
 * comments loaded are yours and how many the post has. Without the sort, or when the comment's
 * writer, the screens' session or the posts cache don't match, it stays out the same way.
 *
 * On 460 Instagram may draw a comments sheet in Compose instead ([COMPOSE_COMMENTS_SCREEN], picked
 * per surface and account), where there's no list of views for the box to sit over, scroll or keep
 * the place of. Where the sheet is made, its pick goes through [COMMENT_SEARCH_COMPOSE] first
 * ([findComposeChoice]), and while the box needs the list the sheet opens the way it does where
 * Compose isn't picked. When that pick doesn't match, the patch goes in without it, and a sheet
 * drawn in Compose shows no box.
 */
@Suppress("unused")
val searchCommentsPatch = patch(
    name = "Search comments",
    description = "Adds a search box above a post's comments. Type a word or a name and the comments scroll to " +
        "the next one that has it, loading more as they go. The arrows step forward and back through the " +
        "matches. Toggles under the box read what you type as a regular expression, look only at who wrote " +
        "each comment, or match that name whole. Replies you haven't opened aren't searched. A second switch opens the same post's or reel's " +
        "comments where you left off, a third puts the comments already loaded in order of their likes, and a " +
        "fourth shows how many of the comments loaded are yours and how many the post has. All start off. Turn " +
        "them on in HushGram settings > Comments.",
    default = true,
) {
    category("Comments")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())
    execute {
        requireStatusMethod(COMMENT_SEARCH_STATUS)
        requireStatusMethod(COMMENT_SORT_STATUS)
        requireStatusMethod(COMMENT_ODDS_STATUS)
        val screens = findCommentsScreens(PATCH)
        val compose = findComposeChoiceOrWarn(screens)
        val sort = findCommentSortOrWarn()
        val odds = sort?.let { findCommentOddsOrWarn(it, screens) }
        addCommentSearch(screens)
        compose?.let { steerFromCompose(it) }
        sort?.let { applyCommentSort(it) }
        odds?.let { applyCommentOdds(it) }
        if (sort != null) enableStatus(COMMENT_SORT_STATUS)
        if (odds != null) enableStatus(COMMENT_ODDS_STATUS)
        enableStatus(COMMENT_SEARCH_STATUS)
    }
}

/** Before each return-void of each of [screens]' onViewCreated, hands the screen and its view to [COMMENT_SEARCH_SHOWN]. */
internal fun addCommentSearch(screens: List<String>) {
    val methods = screens.map { type -> mutableClassDefBy(type).methods.single { it.isViewCreated() } }
    for (method in methods) {
        val returns = method.implementation!!.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN_VOID }.map { it.index }
        method.requireThisIntact(PATCH, returns)
        method.requireParameterIntact(PATCH, 0, returns)
    }
    // The range form: the big screens keep p0 above v15, out of a plain invoke's reach.
    for (method in methods) method.hookReturns("invoke-static/range { p0 .. p1 }, $COMMENT_SEARCH_SHOWN", PATCH)
}

/**
 * Where [method] of [type] picks the Compose comments sheet: the if-eqz at [test] on [register],
 * which goes to the screen drawn with views when the register is 0 and on to the Compose screen
 * made right after it when it isn't.
 */
internal class ComposeChoice(val type: String, val method: Method, val test: Int, val register: Int)

private fun Instruction.makes(type: String) =
    opcode == Opcode.NEW_INSTANCE && (this as ReferenceInstruction).reference.toString() == type

/**
 * The one method making the Compose comments sheet screen among [screens], and in it the test right
 * before the screen is made, whose jump makes the screen drawn with views instead (`LX/0UeW;->A02`
 * on 386614099, its if-eqz picking between `CommentListBottomsheetComposeFragment` and `LX/0CoY;`).
 * Refuses a build without both screens, with more than one maker, or with any other test there,
 * and one where a jump lands on the test, since the call put in front of it would be skipped.
 */
internal fun findComposeChoice(screens: List<String>): ComposeChoice {
    fun screen(name: String) = screens.filter { classDefByOrNull(it)?.originalName() == name }.singleOrNull()
        ?: throw PatchException("$PATCH: no single comments sheet screen named $name")
    val compose = screen(COMPOSE_COMMENTS_SCREEN)
    val views = screen(VIEW_COMMENTS_SCREEN)
    val makers = classesCreating(compose).flatMap { holder ->
        holder.methods.filter { method -> method.implementation?.instructions?.any { it.makes(compose) } == true }
    }
    val maker = makers.singleOrNull() ?: throw PatchException("$PATCH: expected one method making $compose, found ${makers.size}")
    val code = maker.readOnly().implementation!!.instructions.toList()
    val made = code.indices.filter { code[it].makes(compose) }.singleOrNull()
        ?: throw PatchException("$PATCH: ${maker.definingClass}->${maker.name} makes $compose more than once")
    val test = made - 1
    val branch = code.getOrNull(test)
    if (branch?.opcode != Opcode.IF_EQZ) throw PatchException("$PATCH: no if-eqz right before ${maker.definingClass}->${maker.name} makes $compose")
    val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
    val target = addresses.indexOf(addresses[test] + (branch as OffsetInstruction).codeOffset)
    if (code.getOrNull(target)?.makes(views) != true) {
        throw PatchException("$PATCH: the if-eqz before ${maker.definingClass}->${maker.name} makes $compose doesn't go to $views")
    }
    if (test in maker.readOnly().jumpTargets()) throw PatchException("$PATCH: a jump lands on the if-eqz before $compose is made")
    val register = (branch as OneRegisterInstruction).registerA
    if (register > 255) throw PatchException("$PATCH: the pick of $compose is in v$register, past a move-result's reach")
    return ComposeChoice(maker.definingClass, maker, test, register)
}

/** [findComposeChoice], or null with a note, so the box goes in without keeping sheets out of Compose. */
internal fun findComposeChoiceOrWarn(screens: List<String>): ComposeChoice? = try {
    findComposeChoice(screens)
} catch (refusal: PatchException) {
    patchLog.info("${refusal.message}. $PATCH goes in, but a comments sheet drawn in Compose gets no box.")
    null
}

/** Hands the register [choice] tests to [COMMENT_SEARCH_COMPOSE] right before the test and tests its answer. */
internal fun steerFromCompose(choice: ComposeChoice) {
    val method = mutableClassDefBy(choice.type).methods.single {
        it.name == choice.method.name && it.returnType == choice.method.returnType &&
            it.parameterTypes.map(CharSequence::toString) == choice.method.parameterTypes.map(CharSequence::toString)
    }
    val register = "v${choice.register}"
    method.addInstructions(
        choice.test,
        """
            invoke-static/range { $register .. $register }, $COMMENT_SEARCH_COMPOSE
            move-result $register
        """,
    )
}
