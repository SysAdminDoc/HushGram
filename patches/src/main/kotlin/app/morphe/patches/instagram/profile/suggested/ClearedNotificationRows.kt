/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.suggested

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.direct.seen.AccountIdBridge
import app.morphe.patches.instagram.direct.seen.findAccountId
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.parameterRegister
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.theme.hookReturns
import app.morphe.patches.instagram.misc.theme.isViewCreated
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method

private const val CLEARING_PATCH = "Hide suggested people on profiles"

/** The extension's side of Clear all on the Notifications page (#1291). */
internal const val CLEARED_NOTIFICATIONS = "$EXTENSION_PACKAGE/profile/ClearedNotifications;"
internal const val SKIPS_CLEARED_ROW = "$CLEARED_NOTIFICATIONS->skipsClearedRow(Ljava/lang/Object;)Z"
internal const val BUILDING_NOTIFICATIONS = "$CLEARED_NOTIFICATIONS->building(Ljava/lang/Object;)V"
internal const val NOTIFICATIONS_PAGE_SHOWN = "$CLEARED_NOTIFICATIONS->pageShown(Ljava/lang/Object;Ljava/lang/Object;)V"

/** The Notifications page, a Compose screen in a fragment. Instagram keeps its name. */
internal const val NOTIFICATIONS_PAGE = "Lcom/instagram/newsfeed/fragment/NewsfeedYouComposeFragment;"

/** The session class the list builder takes. Instagram keeps its name. */
private const val SESSION = "Lcom/instagram/common/session/UserSession;"

/**
 * Where Clear all goes: the list builder's Featured test ([rows], which [findFeaturedRowSkip] found), the
 * builder's session parameter, and the Notifications page's onViewCreated.
 */
internal class ClearSites(val rows: FeaturedRowSite, val session: Int, val page: Method)

/**
 * Finds what Clear all on the Notifications page needs (#1291), before anything changes:
 * - the list builder, through its Featured test, whose loop's next row comes before the test, so the Featured
 *   skip's own index stays where it is after this one goes in;
 * - the builder's one [SESSION] parameter, read first thing, where nothing jumps (LX/0BUg.A00's p2 on 386614099,
 *   and on every other 460 build);
 * - [NOTIFICATIONS_PAGE]'s onViewCreated(View, Bundle), with the page and its view still in their registers at
 *   each return-void.
 */
internal fun findClearSites(rows: FeaturedRowSite): ClearSites {
    fun refuse(why: String): Nothing = throw PatchException("$CLEARING_PATCH: $why")
    if (rows.next >= rows.at) refuse("the list builder's next row comes after its Featured test")
    val sessions = rows.method.parameterTypes.withIndex().filter { it.value.toString() == SESSION }.map { it.index }
    val session = sessions.singleOrNull() ?: refuse("expected one session the list builder takes, found ${sessions.size}")
    if (0 in rows.method.jumpTargets()) refuse("something in the list builder jumps to its first instruction")
    val page = classDefByOrNull(NOTIFICATIONS_PAGE) ?: refuse("can't find $NOTIFICATIONS_PAGE")
    val shown = page.methods.singleOrNull { it.isViewCreated() } ?: refuse("$NOTIFICATIONS_PAGE has no onViewCreated(View, Bundle)")
    val returns = shown.implementation?.instructions?.withIndex()?.filter { it.value.opcode == Opcode.RETURN_VOID }?.map { it.index }
        ?: emptyList()
    if (returns.isEmpty()) refuse("$NOTIFICATIONS_PAGE.onViewCreated returns nowhere")
    shown.requireThisIntact(CLEARING_PATCH, returns)
    shown.requireParameterIntact(CLEARING_PATCH, 0, returns)
    return ClearSites(rows, session, shown)
}

/** The sites, or null with a note, so the rest of the patch still goes in without Clear all. */
internal fun findClearSitesOrWarn(rows: FeaturedRowSite?): ClearSites? {
    if (rows == null) {
        patchLog.info("$CLEARING_PATCH goes in without Clear all on the Notifications page, as the list builder wasn't found.")
        return null
    }
    return try {
        findClearSites(rows)
    } catch (refusal: PatchException) {
        patchLog.info("${refusal.message}. $CLEARING_PATCH goes in without Clear all on the Notifications page.")
        null
    }
}

/**
 * The bridge for a session's account id, so each account keeps its own line, or null with a note: the
 * extension then reads every account as one.
 */
internal fun findAccountIdOrWarn(): AccountIdBridge? = try {
    findAccountId(CLEARING_PATCH)
} catch (refusal: PatchException) {
    patchLog.info("${refusal.message}. Clear all on the Notifications page keeps one line for every account.")
    null
}

private fun FeaturedRowSite.builder(): MutableMethod =
    mutableClassDefBy(type).methods.single { it.name == method.name && it.parameterTypes == method.parameterTypes }

/**
 * Asks [SKIPS_CLEARED_ROW] about each row right where the builder tests its section and, on a yes, goes to the
 * loop's next row before the row is drawn, as the Featured skip does. The tag's register is free there (the
 * builder's read writes it right after). Goes in before [skipFeaturedRows], which then goes in front of it on
 * the same label.
 */
internal fun skipClearedRows(sites: ClearSites) {
    val rows = sites.rows
    val method = rows.builder()
    method.addInstructionsAtControlFlowLabel(
        rows.at,
        """
            invoke-static/range { v${rows.row} .. v${rows.row} }, $SKIPS_CLEARED_ROW
            move-result v${rows.tag}
            if-nez v${rows.tag}, :next
        """,
        ExternalLabel("next", method.getInstruction(rows.next)),
    )
}

/**
 * First thing in the list builder, hands its session to [BUILDING_NOTIFICATIONS], so the rows of that pass are
 * checked against that account's line. Goes in after the two skips, since it moves every index by one.
 */
internal fun noteNotificationsBuilder(sites: ClearSites) {
    val method = sites.rows.builder()
    val session = method.parameterRegister(sites.session)
    method.addInstructions(0, "invoke-static/range { $session .. $session }, $BUILDING_NOTIFICATIONS")
}

/** Before each return of the Notifications page's onViewCreated, hands the page and its view to [NOTIFICATIONS_PAGE_SHOWN]. */
internal fun showClearAllButton(sites: ClearSites) {
    val page = sites.page
    val method = mutableClassDefBy(page.definingClass).methods.single { it.name == page.name && it.parameterTypes == page.parameterTypes }
    // The range form, so the call still reaches the page if a build gives the method more than sixteen registers.
    method.hookReturns("invoke-static/range { p0 .. p1 }, $NOTIFICATIONS_PAGE_SHOWN", CLEARING_PATCH)
}
