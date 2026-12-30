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
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val CLEARING_PATCH = "Hide suggested people on profiles"

/** The extension's side of Clear all on the Notifications page (#1291). */
internal const val CLEARED_NOTIFICATIONS = "$EXTENSION_PACKAGE/profile/ClearedNotifications;"
internal const val SKIPS_CLEARED_ROW = "$CLEARED_NOTIFICATIONS->skipsClearedRow(Ljava/lang/Object;)Z"
internal const val BUILDING_NOTIFICATIONS = "$CLEARED_NOTIFICATIONS->building(Ljava/lang/Object;)V"
internal const val NOTIFICATIONS_PAGE_SHOWN = "$CLEARED_NOTIFICATIONS->pageShown(Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val MORE_NOTIFICATION_PAGES = "$CLEARED_NOTIFICATIONS->morePages(I)Z"

/** The Notifications page, a Compose screen in a fragment. Instagram keeps its name. */
internal const val NOTIFICATIONS_PAGE = "Lcom/instagram/newsfeed/fragment/NewsfeedYouComposeFragment;"

/** The session class the list builder takes. Instagram keeps its name. */
private const val SESSION = "Lcom/instagram/common/session/UserSession;"

/**
 * Where Clear all goes: the list builder's Featured test ([rows], which [findFeaturedRowSkip] found), the
 * builder's session parameter, its read of whether Instagram has more pages ([pages]), and the Notifications
 * page's onViewCreated.
 */
internal class ClearSites(val rows: FeaturedRowSite, val session: Int, val page: Method, val pages: PagesRead)

/** The list builder's read of whether Instagram has more pages: its index and the register it reads into. */
internal class PagesRead(val at: Int, val register: Int)

/**
 * Finds what Clear all on the Notifications page needs (#1291), before anything changes:
 * - the list builder, through its Featured test, whose loop's next row comes before the test, so the Featured
 *   skip's own index stays where it is after this one goes in;
 * - the builder's one [SESSION] parameter, read first thing, where nothing jumps (LX/0BUg.A00's p2 on 386614099,
 *   and on every other 460 build);
 * - the builder's read of whether Instagram has more pages, after the rows ([findPagesRead]), where nothing jumps
 *   right after it;
 * - [NOTIFICATIONS_PAGE]'s onViewCreated(View, Bundle), with the page and its view still in their registers at
 *   each return-void.
 * Without the more-pages read Clear all stays out: a cleared list would end on a spinner asking for more pages.
 */
internal fun findClearSites(rows: FeaturedRowSite): ClearSites {
    fun refuse(why: String): Nothing = throw PatchException("$CLEARING_PATCH: $why")
    if (rows.next >= rows.at) refuse("the list builder's next row comes after its Featured test")
    val sessions = rows.method.parameterTypes.withIndex().filter { it.value.toString() == SESSION }.map { it.index }
    val session = sessions.singleOrNull() ?: refuse("expected one session the list builder takes, found ${sessions.size}")
    val jumps = rows.method.jumpTargets()
    if (0 in jumps) refuse("something in the list builder jumps to its first instruction")
    val pages = findPagesRead(rows.method, ::refuse)
    if (pages.at <= rows.at) refuse("the list builder reads whether there are more pages before its Featured test")
    if (pages.at + 1 in jumps) refuse("something in the list builder jumps right after its read of whether there are more pages")
    val page = classDefByOrNull(NOTIFICATIONS_PAGE) ?: refuse("can't find $NOTIFICATIONS_PAGE")
    val shown = page.methods.singleOrNull { it.isViewCreated() } ?: refuse("$NOTIFICATIONS_PAGE has no onViewCreated(View, Bundle)")
    val returns = shown.implementation?.instructions?.withIndex()?.filter { it.value.opcode == Opcode.RETURN_VOID }?.map { it.index }
        ?: emptyList()
    if (returns.isEmpty()) refuse("$NOTIFICATIONS_PAGE.onViewCreated returns nowhere")
    shown.requireThisIntact(CLEARING_PATCH, returns)
    shown.requireParameterIntact(CLEARING_PATCH, 0, returns)
    return ClearSites(rows, session, shown, pages)
}

/**
 * Where the list builder reads whether Instagram has more pages (#1291). After the rows, the builder adds its
 * loading row (LX/0BYg(ZI) on 386614099, the one class it builds from a boolean and an int) only while its paging
 * parameter (LX/0BT3) says there are more pages. The loading row's boolean is another flag of that parameter
 * (A06), and the more-pages flag (A03) is the last boolean the builder reads off it before that, tested right
 * after (index 891 on 386614099). That read is the one answered.
 */
internal fun findPagesRead(method: Method, refuse: (String) -> Nothing): PagesRead {
    val code = method.implementation?.instructions?.toList() ?: refuse("the list builder has no code")
    val loading = code.indices.filter { at ->
        val made = code[at].loadingReference() as? MethodReference
        code[at].opcode in LOADING_ROW_CALLS && made != null && made.name == "<init>" &&
            made.parameterTypes.map { it.toString() } == listOf("Z", "I") &&
            code.getOrNull(at - 1)?.opcode == Opcode.NEW_INSTANCE && (code[at - 1].loadingReference() as TypeReference).type == made.definingClass
    }
    val row = loading.singleOrNull() ?: refuse("expected one loading row the list builder makes from a boolean and an int, found ${loading.size}")
    val flag = when (val call = code[row]) {
        is FiveRegisterInstruction -> call.registerD
        is RegisterRangeInstruction -> call.startRegister + 1
        else -> refuse("the loading row's constructor names no registers")
    }
    val flagRead = (row - 1 downTo 0).firstOrNull { (code[it] as? OneRegisterInstruction)?.registerA == flag && code[it].opcode.setsRegister() }
        ?.takeIf { code[it].opcode == Opcode.IGET_BOOLEAN }
        ?: refuse("the loading row's boolean isn't read off a field right before it")
    val flagField = code[flagRead].loadingReference() as FieldReference
    val paging = flagField.definingClass
    if (method.parameterTypes.none { it.toString() == paging }) refuse("the loading row's flag isn't read off a parameter of the list builder")
    val read = (flagRead - 1 downTo 0).firstOrNull { at ->
        val field = code[at].loadingReference() as? FieldReference
        code[at].opcode == Opcode.IGET_BOOLEAN && field != null && field.definingClass == paging && field.name != flagField.name
    } ?: refuse("the list builder reads no other flag off its paging parameter before the loading row")
    val register = (code[read] as OneRegisterInstruction).registerA
    val test = code.getOrNull(read + 1)
    if ((test?.opcode != Opcode.IF_EQZ && test?.opcode != Opcode.IF_NEZ) || (test as OneRegisterInstruction).registerA != register) {
        refuse("the list builder doesn't test whether there are more pages right after reading it")
    }
    return PagesRead(read, register)
}

private val LOADING_ROW_CALLS = setOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE)

private fun Instruction.loadingReference() = (this as? ReferenceInstruction)?.reference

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
 * Right after the list builder reads whether Instagram has more pages, hands that answer to
 * [MORE_NOTIFICATION_PAGES] and leaves its answer in the same register for the builder's own test, so a list
 * whose last row was cleared gets no loading row and asks for no page past it (#1291). Goes in before the two
 * skips: it sits after the rows, so their indexes stay where they are.
 */
internal fun holdClearedPages(sites: ClearSites) {
    val method = sites.rows.builder()
    val read = sites.pages.register
    method.addInstructions(
        sites.pages.at + 1,
        """
            invoke-static/range { v$read .. v$read }, $MORE_NOTIFICATION_PAGES
            move-result v$read
        """,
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
