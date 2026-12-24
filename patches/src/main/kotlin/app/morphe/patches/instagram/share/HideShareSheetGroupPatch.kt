/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.share

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCreating
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.classesReadingType
import app.morphe.patches.instagram.misc.extension.modelMedia
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.flags.FlagRead
import app.morphe.patches.instagram.misc.flags.answerFlagReads
import app.morphe.patches.instagram.misc.flags.findFlagReads
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Hide group buttons on the share sheet"
internal const val HIDE_GROUP_BUTTON = "$EXTENSION_PACKAGE/share/ShareSheet;->hideGroupButton()Z"
internal const val HIDE_GROUP_ACTION = "$EXTENSION_PACKAGE/share/ShareSheet;->hideGroupAction()Z"
internal const val HIDE_GROUP_SEND = "$EXTENSION_PACKAGE/share/ShareSheet;->hideGroupSend()Z"
internal const val FILTER_ACTIONS = "$EXTENSION_PACKAGE/share/ShareSheetActions;->filter(Ljava/util/List;)Ljava/util/List;"
internal const val HIDE_SEARCH_BOX = "$EXTENSION_PACKAGE/share/ShareSheet;->searchBox(Landroid/view/View;)V"
internal const val HIDE_PEOPLE = "$EXTENSION_PACKAGE/share/ShareSheet;->people(Landroid/view/View;Landroid/view/View;)V"
internal const val QUICK_SEND_PEOPLE = "$EXTENSION_PACKAGE/share/QuickSend;->people(I)I"
internal const val QUICK_SEND_INFLATE =
    "$EXTENSION_PACKAGE/share/QuickSend;->inflate(Landroid/view/LayoutInflater;ILandroid/view/ViewGroup;)Landroid/view/View;"
internal const val QUICK_SEND_SLOTS = "$EXTENSION_PACKAGE/share/QuickSend;->addSlots(Landroid/widget/PopupWindow;I)I"
internal const val QUICK_SEND_AVATAR = "$EXTENSION_PACKAGE/share/QuickSend;->avatarId(I)I"
internal const val QUICK_SEND_LABEL = "$EXTENSION_PACKAGE/share/QuickSend;->labelId(I)I"
internal const val QUICK_SEND_ON = "$EXTENSION_PACKAGE/share/QuickSend;->enabled(I)Z"
internal const val QUICK_SEND_KEPT = "$EXTENSION_PACKAGE/share/QuickSend;->keptRow(Landroid/widget/PopupWindow;)Landroid/widget/PopupWindow;"
internal const val QUICK_SEND_UPDATE = "$EXTENSION_PACKAGE/share/QuickSend;->updateDialog(I)I"
internal const val QUICK_SEND_AWAY = "$EXTENSION_PACKAGE/share/QuickSend;->pageAway(I)I"
internal const val QUICK_SEND_FETCHED = "$EXTENSION_PACKAGE/share/QuickSend;->fetched(I)Z"
internal const val QUICK_SEND_LAYOUT = "$EXTENSION_PACKAGE/share/QuickSend;->fetchedLayout(I)Z"
internal const val QUICK_SEND_STARTS = "$EXTENSION_PACKAGE/share/QuickSend;->startsAt(Landroid/widget/PopupWindow;I)I"
internal const val QUICK_SEND_TOP = "$EXTENSION_PACKAGE/share/QuickSend;->rowTop(Landroid/widget/PopupWindow;I)I"
private const val MOTION_EVENT = "Landroid/view/MotionEvent;"

/**
 * The server test the row's builder reads to pick where its faces come from (#889): yes fetches
 * people for the row after the hold, no takes the first buttons of the share sheet, which on 457 are
 * its apps. The extension answers yes in place of a no while either Hold Share switch is on, and
 * passes Instagram's answer on otherwise.
 */
// 460 moved it from 459's 0x810eb10000533a.
internal const val QUICK_SEND_FETCH_FLAG = 0x810e7a000052d2L

/**
 * The server test that gives an account the row of people a long press on Share opens (#889). On
 * 457 it's read six times, the same on every build: the long press on a post's Share button and the
 * drag over the row it opens, the reels Share button's setup, and the smaller gates around them.
 * The test's name is hashed in the app, so it's known only by this id. The long press is the read
 * the finder checks for: an `(Rect, ViewParent, Media, int)V` method.
 */
// 460 moved it from 459's 0x2081038f00000e56.
internal const val QUICK_SEND_FLAG = 0x2081038900000e13L
internal val BytecodePatchContext.QUICK_SEND_PRESS: List<String> get() = listOf("Landroid/graphics/Rect;", "Landroid/view/ViewParent;", modelMedia, "I")

/** The message the face for a rank throws with past the ranks it knows. Only that constructor loads it. */
internal const val QUICK_SEND_RANKS = "rank higher than MAX_AVATAR_COUNT"
private const val POPUP_WINDOW = "Landroid/widget/PopupWindow;"
private const val LAYOUT_INFLATER = "Landroid/view/LayoutInflater;"

/**
 * The name the share sheet's list gives its Add a note entry, which the row a long press on Share
 * opens leaves out before taking its first [QUICK_SEND_STOCK] people. Only that method loads it.
 */
internal const val QUICK_SEND_NOTE = "add_content_note"
internal const val QUICK_SEND_STOCK = 4

/**
 * Names the share sheet gives its round buttons that only the code naming its row holds: the row's
 * builder loads them all, and so does the class that picks the names. Kept strings.
 */
internal val ACTION_NAMES = listOf("add_to_your_story", "whatsapp_status", "screenshot_preview")
internal const val ACTION_PICKER_NAME = "copy_link"
private const val GEN_AI_PARAMS = "Lcom/instagram/direct/model/genai/GenAIParamsMetadata;"

/** The share sheet, and the fields it keeps its New group button and its search box in. All kept names. */
internal const val SHARE_SHEET = "Linstagram/features/direct/fragment/sharesheet/DirectShareSheetFragment;"
internal const val GROUP_BUTTON = "createGroupButton"
internal const val STICKY_SEARCH_BOX = "stickySearchBox"

/** The list of people on the share sheet, which a search fills with its answers too, and its type. Kept names. */
internal const val PEOPLE_LIST = "recyclerView"
internal const val PEOPLE_LIST_TYPE = "Landroidx/recyclerview/widget/RecyclerView;"

/** The search box, and its kept setters for the action it can show at its end. */
internal const val SEARCH_BOX = "Lcom/instagram/igds/components/search/IgdsInlineSearchBox;"
internal const val ACTION_VISIBLE = "setVisibilityOfCustomActionButton"
internal const val ACTION_ENABLED = "setCustomActionEnabled"

/** The sheet's own field for its search box, as an instruction names it. */
private const val STICKY_BOX = "$SHARE_SHEET->$STICKY_SEARCH_BOX:$SEARCH_BOX"

/**
 * The bar under the sheet once you pick people, and the button in it that sends to them as a group.
 * Kept names up to 457; 458's Redex renamed the bar (see [groupSendComposer]).
 */
internal const val COMPOSER = "Lcom/instagram/direct/fragment/sharesheet/view/DirectShareSheetFragmentMessageComposerViewBinder;"
internal const val GROUP_SEND_BUTTON = "Lcom/instagram/direct/fragment/sharesheet/groupsendbutton/shared/GroupSendButton;"
internal const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"

private const val VIEW = "Landroid/view/View;"
private const val CONTEXT = "Landroid/content/Context;"
private const val VIEW_STUB = "Landroid/view/ViewStub;"
private const val LAYOUT_PARAMS = "Landroid/view/ViewGroup\$LayoutParams;"

/**
 * Takes the group buttons off the share sheet. In the default selection with its switch off:
 * they're buttons some people use, and asked to go by others, so leaving them out is the user's pick.
 */
@Suppress("unused")
val hideShareSheetGroupPatch = bytecodePatch(
    name = "Hide group buttons on the share sheet",
    description = "Takes the New group button and the button that sends to several people as a group off the " +
        "share sheet, and lets you pick which of the round buttons under the people it shows and hide its search " +
        "bar, or the people until you search. It can also turn on the row of people a long press on Share opens, and fill it. You can still start a group from your " +
        "messages. All start off. Find them in HushGram settings > Sharing.",
) {
    category("Interaction")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("shareSheet")
        val sheet = findShareSheet()
        val send = findGroupSend()
        val actions = findActionListOrWarn()
        val search = findSearchBoxOrWarn()
        val quickSend = findQuickSendOrWarn()
        val quickSendTest = findQuickSendTestOrWarn()
        val quickSendKept = findQuickSendKeptOrWarn()
        val quickSendChecks = quickSendTest?.let { findQuickSendChecksOrWarn(it) }
        val quickSendFetch = findQuickSendFetchOrWarn()
        val quickSendTouch = findQuickSendTouchOrWarn()
        val heights = findSheetHeightsOrWarn()
        // The reveals first: where the build sits inside a method, they follow it there.
        guardGroupAction(sheet.reveals)
        guardGroupButton(sheet)
        guardGroupSend(send)
        actions?.let { filterActionList(it) }
        search?.let {
            // The people's hook goes in first, so the search box's lands between it and the write it follows.
            findPeopleOrWarn(it)?.let { people ->
                hookPeople(people)
                // The sheet fits the buttons only where the people go.
                heights?.let { found -> hookSheetHeights(found) }
            }
            hookSearchBox(it)
        }
        quickSend?.let { askQuickSendPeople(it) }
        // Each of these goes in above the ones before it in the same method, so their indexes hold.
        quickSendFetch?.let {
            answerFlagReads(listOf(it), QUICK_SEND_FETCHED)
            // Found again: the most faces went in above it.
            answerFlagReads(listOf(findQuickSendLayout(it)), QUICK_SEND_LAYOUT)
        }
        quickSendTouch?.let { placeQuickSendTouch(it) }
        quickSendTest?.let { answerFlagReads(it, QUICK_SEND_ON) }
        quickSendChecks?.let { tellQuickSendChecks(it) }
        quickSendKept?.let { askAboutKeptRow(it) }
        enableStatus("shareSheet")
    }
}

/** A method by its class, name and parameter types. */
internal class SheetMethod(val type: String, val name: String, val parameters: List<String>)

/**
 * A place the share sheet shows the search box's own New group action: the method, the index of
 * its [ACTION_VISIBLE] call on the box read from [STICKY_SEARCH_BOX], the register holding the box
 * there, and a local the guard after it may borrow.
 */
internal class RevealSite(val method: SheetMethod, val at: Int, val box: Int, val free: Int)

/**
 * Where 458 builds the New group button in the middle of [ShareSheetSites.build]: the index of the
 * stub's inflate, the register the button's keeper is in there, the keeper's search box field, and
 * the two locals the guard may borrow.
 */
internal class InlineBuild(val at: Int, val keeper: Int, val box: String, val free: List<Int>)

/**
 * Where the share sheet builds its New group button from a stub, and where it reveals the button.
 * Up to 457 the build is a method of its own; from 458 it's [inline], a part of [build].
 */
internal class ShareSheetSites(val build: SheetMethod, val reveals: List<RevealSite>, val inline: InlineBuild? = null)

/**
 * Finds the share sheet's New group build and reveals. Up to 457 the sheet keeps the button in its
 * own [GROUP_BUTTON] field. The build is the one method writing it: it inflates a stub it takes and
 * keeps what comes out. The reveals are where a method reading it shows, when there's no button, the
 * search box's action with [ACTION_VISIBLE] instead: on 450 one method of its own, which 451's
 * 385713073 copies into onActivityResult and onViewCreated. 458 has no such field (see
 * [findInlineBuild]). Checks the search box field and both setters the guard calls are there. Fails
 * when any of that isn't so, since that's an update this patch hasn't seen.
 */
internal fun BytecodePatchContext.findShareSheet(): ShareSheetSites {
    val sheet = classDefByOrNull(SHARE_SHEET) ?: refuse("$SHARE_SHEET isn't in this Instagram")
    if (sheet.fields.none { it.name == STICKY_SEARCH_BOX && it.type == SEARCH_BOX && !AccessFlags.STATIC.isSet(it.accessFlags) }) {
        refuse("$SHARE_SHEET keeps no $STICKY_SEARCH_BOX")
    }
    val box = classDefByOrNull(SEARCH_BOX) ?: refuse("$SEARCH_BOX isn't in this Instagram")
    for (setter in listOf(ACTION_VISIBLE, ACTION_ENABLED)) {
        box.methods.singleOrNull {
            it.name == setter && it.parameterTypes.map(CharSequence::toString) == listOf("Z") && it.returnType == "V" &&
                AccessFlags.PUBLIC.isSet(it.accessFlags) && !AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: refuse("$SEARCH_BOX has no public $setter(Z)V")
    }
    if (sheet.fields.none { it.name == GROUP_BUTTON && it.type == VIEW }) return findInlineBuild(sheet)

    val button = "$SHARE_SHEET->$GROUP_BUTTON:$VIEW"
    val builds = sheet.methods.filter { it.touchesGroupButton(Opcode.IPUT_OBJECT) }
    val build = builds.singleOrNull() ?: refuse("$SHARE_SHEET keeps its $GROUP_BUTTON in ${builds.size} methods, expected one")
    val buildAt = "$SHARE_SHEET->${build.name}"
    if (build.isStatic() || build.returnType != "V" || VIEW_STUB !in build.parameters() ||
        build.implementation!!.instructions.none { it.calls(VIEW_STUB, "inflate") }
    ) {
        refuse("$buildAt isn't a build of the button from a stub")
    }
    if (build.locals() < 3) refuse("$buildAt has fewer than three registers of its own")
    // this sits just past the locals, and the guard reads a field of it, which reaches v15 at most.
    if (build.locals() > 15) refuse("$buildAt keeps this past v15, out of reach of a field read")

    val reveals = sheet.methods.filter { it.testsForNull(button) }.flatMap { method -> revealsIn(method, setOf(STICKY_BOX)) }
    if (reveals.isEmpty()) refuse("expected a method of $SHARE_SHEET revealing its $GROUP_BUTTON or the search box's action, found none")

    return ShareSheetSites(build.site(SHARE_SHEET), reveals)
}

/**
 * 458's share sheet (386421780) has no [GROUP_BUTTON] field and no build method. The button lives in
 * a keeper of its own (LX/0JME; there), a class holding the button's view beside the one search box
 * it sits next to, and onViewCreated builds it in passing: it inflates the stub, keeps what comes out
 * in the keeper's view field and tests it for null. That test's jump is where the sheet carries on
 * with no button, and the one reveal follows it, showing the action of the keeper's search box.
 *
 * The build is the one place in the sheet's methods where a stub's inflated view goes straight into
 * a view field of another class that keeps exactly one [SEARCH_BOX]. Fails unless there is exactly
 * one, the null test follows it, nothing jumps into those four instructions, and the reveal comes
 * after it. The keep is a plain field write, so the keeper's register is one a field read reaches.
 */
private fun BytecodePatchContext.findInlineBuild(sheet: ClassDef): ShareSheetSites {
    class Found(val method: Method, val at: Int, val button: FieldReference, val box: String)

    val found = sheet.methods.flatMap { method ->
        val code = method.implementation?.instructions?.toList() ?: return@flatMap emptyList<Found>()
        code.indices.filter { code[it].calls(VIEW_STUB, "inflate") }.mapNotNull { at ->
            val result = code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction
                ?: return@mapNotNull null
            val kept = code.getOrNull(at + 2)?.takeIf { it.opcode == Opcode.IPUT_OBJECT } ?: return@mapNotNull null
            if ((kept as TwoRegisterInstruction).registerA != result.registerA) return@mapNotNull null
            val field = (kept as ReferenceInstruction).reference as FieldReference
            if (field.type != VIEW || field.definingClass == SHARE_SHEET) return@mapNotNull null
            val boxes = classDefByOrNull(field.definingClass)?.fields
                ?.filter { it.type == SEARCH_BOX && !AccessFlags.STATIC.isSet(it.accessFlags) } ?: return@mapNotNull null
            val box = boxes.singleOrNull() ?: return@mapNotNull null
            Found(method, at, field, "${field.definingClass}->${box.name}:$SEARCH_BOX")
        }
    }
    val build = found.singleOrNull() ?: refuse(
        "$SHARE_SHEET keeps no $GROUP_BUTTON view, and keeps a stub's view beside a search box in ${found.size} places, expected one",
    )
    val method = build.method
    val where = "$SHARE_SHEET->${method.name}"
    val code = method.implementation!!.instructions.toList()
    val at = build.at
    val button = (code[at + 1] as OneRegisterInstruction).registerA
    val keeper = (code[at + 2] as TwoRegisterInstruction).registerB
    val test = code.getOrNull(at + 3)
    if (test?.opcode != Opcode.IF_EQZ || (test as OneRegisterInstruction).registerA != button) {
        refuse("$where doesn't test the button it builds at instruction $at for null right after keeping it")
    }
    val targets = method.jumpTargets()
    if ((at..at + 3).any { it in targets }) refuse("$where is jumped into where it builds the button at instruction $at")
    val none = ControlFlow.of(method).normal[at + 3].filter { it != at + 4 }.singleOrNull()
        ?: refuse("$where goes one way from its test of the button at instruction ${at + 3}")
    val stub = (code[at] as FiveRegisterInstruction).registerC
    val free = method.freeLocalsAt(PATCH, at, 2, targets = listOf(none), except = listOf(keeper, stub))

    val boxes = setOf(STICKY_BOX, build.box)
    val reveals = sheet.methods.filter { it.testsForNull(build.button.toString()) }.flatMap { revealsIn(it, boxes) }
    if (reveals.isEmpty()) refuse("expected a method of $SHARE_SHEET showing the search box's action where ${build.button} is empty, found none")
    val site = method.site(SHARE_SHEET)
    reveals.filter { it.method.name == site.name && it.method.parameters == site.parameters && it.at <= at }.forEach {
        refuse("$where shows the search box's action at instruction ${it.at}, before it builds the button at $at")
    }
    return ShareSheetSites(site, reveals, InlineBuild(at, keeper, build.box, free))
}

/**
 * The calls in [method] showing the search box's action: each [ACTION_VISIBLE] on a register last
 * written by a read of one of [boxes], the fields the box is kept in, in a register an invoke can
 * name, with a local free after the call for the guard's answer.
 */
private fun revealsIn(method: Method, boxes: Set<String>): List<RevealSite> {
    val code = method.implementation!!.instructions.toList()
    return code.indices.filter { code[it].calls(SEARCH_BOX, ACTION_VISIBLE) }.mapNotNull { at ->
        val box = (code[at] as FiveRegisterInstruction).registerC
        val read = (at - 1 downTo 0).firstOrNull { code[it].writes(box) } ?: return@mapNotNull null
        val field = (code[read].takeIf { it.opcode == Opcode.IGET_OBJECT } as? ReferenceInstruction)?.reference as? FieldReference
        if (field == null || field.toString() !in boxes) return@mapNotNull null
        val where = "$SHARE_SHEET->${method.name}"
        if (box > 15) refuse("$where keeps the search box past v15 at instruction $at, out of reach of the guard's calls")
        val free = method.freeLocalsAt(PATCH, at + 1, 1, except = listOf(box)).single()
        RevealSite(method.site(SHARE_SHEET), at, box, free)
    }
}

/**
 * The button a show with no hide of its own puts up: [keeper], the bar's field holding its views,
 * [views], the class the show casts that field's value to, and [button], the views' field it reads.
 */
internal class ShownButton(val keeper: String, val views: String, val button: String)

/**
 * Where the bar under the sheet shows its send-as-group button, the session's parameter register
 * there, and where it hides the button: its [hide] method up to 457, or on 458, which has none,
 * the [shown] button the guard puts away itself.
 */
internal class GroupSendSites(val show: SheetMethod, val session: Int, val hide: SheetMethod?, val shown: ShownButton? = null)

/**
 * Finds [COMPOSER]'s two send-as-group methods. The show is the one method calling a method of
 * [GROUP_SEND_BUTTON], which sets the button up for the people picked and makes it visible; it
 * takes the session. The hide is the one other method taking just the session and reading a
 * [GROUP_SEND_BUTTON] field, which Instagram calls when the pick no longer gets the button. 458
 * (386421780) has no such method: its callers put the button away themselves (as
 * DirectShareSheetFragment.A0g does), so there the guard hides the one button the show reads (see
 * [shownButton]).
 */
internal fun BytecodePatchContext.findGroupSend(): GroupSendSites {
    val bar = groupSendComposer()
    val composer = classDefBy(bar)
    // 458 inlined the button's own setup into the show, which then only touches the button's fields.
    val calling = composer.methods.filter { method ->
        method.implementation?.instructions?.any {
            ((it as? ReferenceInstruction)?.reference as? MethodReference)?.definingClass == GROUP_SEND_BUTTON
        } == true
    }
    val shows = calling.ifEmpty { composer.methods.filter { it.reachesInto(GROUP_SEND_BUTTON) } }
    val show = shows.singleOrNull() ?: refuse("expected one method of $bar setting up its $GROUP_SEND_BUTTON, found ${shows.size}")
    val showAt = "$bar->${show.name}"
    if (show.isStatic() || show.returnType != "V" || show.parameters().count { it == USER_SESSION } != 1) {
        refuse("$showAt isn't an instance method taking the session once")
    }
    if (show.locals() < 2) refuse("$showAt has fewer than two registers of its own")
    // A parameter's p-register: this is p0, and each parameter before it takes one, or two for a long or a double.
    val session = 1 + show.parameters().takeWhile { it != USER_SESSION }.sumOf { if (it == "J" || it == "D") 2 else 1 }

    val hides = composer.methods.filter { method ->
        method.name != show.name && !method.isStatic() && method.returnType == "V" && method.parameters() == listOf(USER_SESSION) &&
            method.implementation?.instructions?.any {
                it.opcode == Opcode.IGET_OBJECT && ((it as ReferenceInstruction).reference as FieldReference).type == GROUP_SEND_BUTTON
            } == true
    }
    if (hides.size > 1) refuse("expected one method of $bar hiding its $GROUP_SEND_BUTTON, found ${hides.size}")
    val hide = hides.singleOrNull() ?: return GroupSendSites(show.site(bar), session, null, shownButton(bar, show))
    return GroupSendSites(show.site(bar), session, hide.site(bar))
}

/**
 * The one [GROUP_SEND_BUTTON] field a show with no hide reads, and how it reaches the views keeping
 * it: a field of the bar read and cast to the views' class right away (LX/0nuI;->A0A:LX/0kVy; cast
 * to LX/0iLZ;, whose A05 it reads, on 386421780), or a field of the bar already of that class. Fails
 * unless it reads one such button and reaches its views one way, since the guard can only put away
 * a button it knows how to reach.
 */
private fun shownButton(bar: String, show: Method): ShownButton {
    val showAt = "$bar->${show.name}"
    val code = show.implementation!!.instructions.toList()
    fun Instruction.field() = (this as? ReferenceInstruction)?.reference as? FieldReference
    val buttons = code.filter { it.opcode == Opcode.IGET_OBJECT }.mapNotNull { it.field() }.filter { it.type == GROUP_SEND_BUTTON }
    val button = buttons.distinctBy { it.toString() }.singleOrNull()
        ?: refuse("$bar has no method hiding its $GROUP_SEND_BUTTON, and $showAt reads ${buttons.distinctBy { it.toString() }.size} of them, expected one")
    val views = button.definingClass
    val keepers = code.indices.mapNotNull { at ->
        val read = code[at].takeIf { it.opcode == Opcode.IGET_OBJECT }?.field()?.takeIf { it.definingClass == bar } ?: return@mapNotNull null
        if (read.type == views) return@mapNotNull read.toString()
        val cast = code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.CHECK_CAST } ?: return@mapNotNull null
        val castTo = ((cast as ReferenceInstruction).reference as TypeReference).type
        read.toString().takeIf { castTo == views && (cast as OneRegisterInstruction).registerA == (code[at] as TwoRegisterInstruction).registerA }
    }.distinct()
    val keeper = keepers.singleOrNull() ?: refuse("$showAt reaches its $views through ${keepers.size} fields of $bar, expected one")
    return ShownButton(keeper, views, button.toString())
}

/**
 * [COMPOSER] where Instagram keeps the name (up to 457). 458's Redex renamed it (LX/0nuI; in
 * 386421780), so there it's the one class reading a [GROUP_SEND_BUTTON] field and reaching into the
 * button's own methods or fields. It keeps the button in a class of views of its own (LX/0iLZ;
 * there), which only holds it.
 */
internal fun BytecodePatchContext.groupSendComposer(): String {
    if (classDefByOrNull(COMPOSER) != null) return COMPOSER
    val bars = classesReadingType(GROUP_SEND_BUTTON).filter { classDef ->
        classDef.type != GROUP_SEND_BUTTON && classDef.methods.any { it.reachesInto(GROUP_SEND_BUTTON) }
    }
    return bars.singleOrNull()?.type
        ?: refuse("expected one class reading a $GROUP_SEND_BUTTON and setting it up, found ${bars.map { it.type }}")
}

/** Whether [this] calls a method of [type] or reads or writes one of its fields. */
private fun Method.reachesInto(type: String): Boolean = implementation?.instructions?.any {
    when (val reference = (it as? ReferenceInstruction)?.reference) {
        is MethodReference -> reference.definingClass == type
        is FieldReference -> reference.definingClass == type
        else -> false
    }
} == true

/**
 * Where the row of round buttons asks for its button names: the builder, and the index and register
 * of the move-result that takes the list of names.
 */
internal class ActionListSite(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val returnType: String,
    val moveResult: Int,
    val register: Int,
)

/**
 * Finds where the share sheet's row of round buttons (Add to story, Share to, WhatsApp, Copy link,
 * Download and the rest) gets its list of button names. One method builds the row: it loads the
 * [ACTION_NAMES] and asks a picker for the names, a call returning a list that takes the sheet's
 * Gen AI metadata, a sheet type, a string and three booleans, and it makes one button for each name it
 * knows. The picker's own class loads [ACTION_PICKER_NAME]. The two other places that ask the picker
 * only look up where a tapped button stood, for Instagram's logging, and load none of the names.
 * Fails unless exactly one call in the builder fits, with its result taken by a move-result-object.
 */
internal fun BytecodePatchContext.findActionList(): ActionListSite {
    val sites = mutableListOf<ActionListSite>()
    // 455's x86_64 builds ask a pool for whatsapp_status in the builder, so a class holding all three names misses it.
    val loading = ACTION_NAMES.map { name -> classesLoadingString(name) }
    val alsoLoading = loading.drop(1).map { classes -> classes.mapTo(HashSet()) { it.type } }
    loading.first().filter { classDef -> alsoLoading.all { classDef.type in it } }.forEach { classDef ->
        classDef.methods.forEach { method ->
            val code = method.implementation?.instructions?.toList() ?: return@forEach
            val asks = code.indices.filter { at -> code[at].isPickerCall() }
            if (asks.isEmpty() || !ACTION_NAMES.all { loadsString(method, it) }) return@forEach
            for (at in asks) {
                val take = code.getOrNull(at + 1)
                if (take?.opcode != Opcode.MOVE_RESULT_OBJECT) continue
                val picker = ((code[at] as ReferenceInstruction).reference as MethodReference).definingClass
                val pickerClass = classDefByOrNull(picker) ?: continue
                if (pickerClass.methods.none { loadsString(it, ACTION_PICKER_NAME) }) continue
                sites += ActionListSite(
                    classDef.type, method.name, method.parameters(), method.returnType, at + 1,
                    (take as OneRegisterInstruction).registerA,
                )
            }
        }
    }
    val site = sites.singleOrNull() ?: refuse("expected one call asking for the share sheet's button names, found ${sites.size}")
    val where = "${site.type}->${site.name}"
    if (site.register > 255) refuse("$where keeps the names past v255, out of reach of a move-result")
    val method = classDefByOrNull(site.type)!!.methods.single { it.name == site.name && it.parameters() == site.parameters }
    // The filter goes in right after the move-result, so no branch may enter between the two.
    if (site.moveResult + 1 in method.jumpTargets()) refuse("a branch enters $where right after it takes the button names")
    return site
}

/**
 * Whether this is the call that asks for the share sheet's button names. Up to 453 it takes the Gen
 * AI metadata, the sheet type, a string and three booleans; 454 dropped the metadata and the string
 * for a holder of its own, so there it's the holder, the sheet type and the booleans. 460 lost one
 * boolean (`LX/0mAn;->A03(LX/0kMd;LX/02He;ZZ)List` on 386614099 where 459 had `LX/0nUY;->A04` with three).
 */
private fun Instruction.isPickerCall(): Boolean {
    if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_VIRTUAL_RANGE) return false
    val call = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    val types = call.parameterTypes.map(CharSequence::toString)
    val withMetadata = types.size == 6 && types[0] == GEN_AI_PARAMS && types[2] == "Ljava/lang/String;"
    val withHolder = (types.size == 5 || types.size == 4) && types[0].startsWith("L") && types[1].startsWith("L")
    val booleans = if (withMetadata) types.takeLast(3) else types.drop(2)
    return call.returnType == "Ljava/util/List;" && (withMetadata || withHolder) && booleans.all { it == "Z" }
}

/** The row's list of button names, or null with a warning, so the group buttons still go in. */
internal fun BytecodePatchContext.findActionListOrWarn(): ActionListSite? = try {
    findActionList()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PATCH goes in without the share sheet button picker.")
    null
}

/**
 * Hands the list of button names to [FILTER_ACTIONS] the moment it comes back, and goes on with
 * what it answers: the same list, or a copy without the buttons the user hid. The builder makes
 * one button for each name left, so a hidden one takes no room.
 */
internal fun BytecodePatchContext.filterActionList(site: ActionListSite) {
    mutableMethod(SheetMethod(site.type, site.name, site.parameters)).addInstructions(
        site.moveResult + 1,
        """
            invoke-static/range { v${site.register} .. v${site.register} }, $FILTER_ACTIONS
            move-result-object v${site.register}
        """,
    )
}

/**
 * Where the share sheet keeps its search box: the method, the index of the write, the register
 * holding the box and the register holding the sheet.
 */
internal class SearchBoxSite(val method: SheetMethod, val at: Int, val box: Int, val sheet: Int)

/**
 * Finds where the share sheet keeps the search box it just found by its id: the one write of
 * [STICKY_SEARCH_BOX] in the sheet of a value cast to [SEARCH_BOX] by the instruction before, which
 * onViewCreated makes. The sheet shows the box again a few lines later, which the extension undoes
 * each time the box is laid out. Fails unless there's
 * exactly one, with no branch entering right after it, where the hook goes.
 */
internal fun BytecodePatchContext.findSearchBox(): SearchBoxSite {
    val sheet = classDefByOrNull(SHARE_SHEET) ?: refuse("$SHARE_SHEET isn't in this Instagram")
    val found = sheet.methods.flatMap { method ->
        val code = method.implementation?.instructions?.toList() ?: emptyList()
        code.indices.filter { at -> code[at].keepsSearchBox() && code.getOrNull(at - 1)?.castsToSearchBox((code[at] as TwoRegisterInstruction).registerA) == true }
            .map { at -> method to at }
    }
    val (method, at) = found.singleOrNull() ?: refuse("$SHARE_SHEET keeps a found $STICKY_SEARCH_BOX in ${found.size} places, expected one")
    if (at + 1 in method.jumpTargets()) refuse("a branch enters $SHARE_SHEET->${method.name} right after it keeps the search box")
    val keep = method.implementation!!.instructions.elementAt(at) as TwoRegisterInstruction
    return SearchBoxSite(method.site(SHARE_SHEET), at, keep.registerA, keep.registerB)
}

/** Where the sheet keeps its search box, or null with a warning, so the group buttons still go in. */
internal fun BytecodePatchContext.findSearchBoxOrWarn(): SearchBoxSite? = try {
    findSearchBox()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PATCH goes in without the switch hiding the search bar.")
    null
}

/**
 * Hands the search box to [HIDE_SEARCH_BOX] right after the sheet keeps it, which hides it while
 * the user wants it gone. A range call, so the box's register may sit anywhere.
 */
internal fun BytecodePatchContext.hookSearchBox(site: SearchBoxSite) {
    mutableMethod(site.method).addInstructions(
        site.at + 1,
        "invoke-static/range { v${site.box} .. v${site.box} }, $HIDE_SEARCH_BOX",
    )
}

/** Where the sheet keeps its search box ([search]) and a local [list] the people's hook may borrow there. */
internal class PeopleSite(val search: SearchBoxSite, val list: Int)

/**
 * Finds where the people's hook goes for Hide people until you search (#899): right after the sheet
 * keeps its search box, where onViewCreated has already kept its [PEOPLE_LIST]. Fails unless the
 * sheet keeps that list in a field of its own, the method writes it before the box, the box and the
 * sheet sit where a plain call and a field read reach them, and a local is free there for the list.
 */
internal fun BytecodePatchContext.findPeople(search: SearchBoxSite): PeopleSite {
    val sheet = classDefByOrNull(SHARE_SHEET) ?: refuse("$SHARE_SHEET isn't in this Instagram")
    if (sheet.fields.none { it.name == PEOPLE_LIST && it.type == PEOPLE_LIST_TYPE && !AccessFlags.STATIC.isSet(it.accessFlags) }) {
        refuse("$SHARE_SHEET keeps no $PEOPLE_LIST")
    }
    val method = sheet.methods.single { it.name == search.method.name && it.parameters() == search.method.parameters }
    val where = "$SHARE_SHEET->${method.name}"
    val code = method.implementation!!.instructions.toList()
    val kept = code.take(search.at).any { instruction ->
        instruction.opcode == Opcode.IPUT_OBJECT && ((instruction as ReferenceInstruction).reference as FieldReference).let { field ->
            field.definingClass == SHARE_SHEET && field.name == PEOPLE_LIST && field.type == PEOPLE_LIST_TYPE
        }
    }
    if (!kept) refuse("$where doesn't keep its $PEOPLE_LIST before its $STICKY_SEARCH_BOX")
    if (search.box > 15 || search.sheet > 15) refuse("$where keeps the search box or the sheet past v15 where it keeps the box")
    val list = method.freeLocalsAt(PATCH, search.at + 1, 1, except = listOf(search.box, search.sheet)).single()
    return PeopleSite(search, list)
}

/** Where the people's hook goes, or null with a warning, so the rest still goes in. */
internal fun BytecodePatchContext.findPeopleOrWarn(search: SearchBoxSite): PeopleSite? = try {
    findPeople(search)
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PATCH goes in without the switch hiding the people until you search.")
    null
}

/**
 * Hands [HIDE_PEOPLE] the sheet's [PEOPLE_LIST] and the search box right after the sheet keeps the
 * box, which keeps the people hidden while the box is empty and the user wants it so.
 */
internal fun BytecodePatchContext.hookPeople(site: PeopleSite) {
    val search = site.search
    mutableMethod(search.method).addInstructions(
        search.at + 1,
        """
            iget-object v${site.list}, v${search.sheet}, $SHARE_SHEET->$PEOPLE_LIST:$PEOPLE_LIST_TYPE
            invoke-static { v${site.list}, v${search.box} }, $HIDE_PEOPLE
        """,
    )
}

/**
 * Where the row a long press on Share opens settles on four people: the method filling the row,
 * the index of its `const/4 vN, 4` right before the take of the first four, and vN; and the row's
 * width clamp, the `(I)V` method it hands the row's size to, which keeps the size at four or less
 * with a `const/4 vM, 4` and a `const/4 p1, 4`, and vM there; and the clamp class's constructor,
 * the index of the `iput` keeping the most faces the row draws, and the register holding its four.
 * [slots] says where the faces past Instagram's go.
 */
internal class QuickSendSites(
    val fill: SheetMethod,
    val four: Int,
    val count: Int,
    val clamp: SheetMethod,
    val limit: Int,
    val size: Int,
    val build: SheetMethod,
    val cap: Int,
    val faces: Int,
    val slots: QuickSendSlots,
)

/**
 * Where the row gets room for more faces than its layout has. Instagram's layout holds four slots, an
 * avatar and its name each, and the class making a face for each rank finds its slot by a switch over
 * the ranks it knows, five, throwing past them. In the popup's constructor: [inflate], the index of
 * its one `LayoutInflater.inflate(int, ViewGroup)`, which [QUICK_SEND_INFLATE] takes over so the
 * layout is known; [end], its one `return-void`, where [QUICK_SEND_SLOTS] adds the slots and the
 * most faces is kept again as the count it made room for; and [kept], that field. In [slot], the
 * constructor of a face by rank: [ranks], the index of its `const-string` of [QUICK_SEND_RANKS]
 * that starts the throw; [tail], the index where every rank's branch meets to find the slot's name
 * with [find] on the content view in [content] and the id in [id]; the registers holding the rank
 * and the popup; [avatar], the field the slot's avatar is kept in; and [look], the call each known
 * rank finds its avatar with. The two lookups differ where Redex folded the name's cast to a text
 * view into [find] (armeabi-v7a), so the avatar, an image, never goes through it.
 */
internal class QuickSendSlots(
    val inflate: Int,
    val end: Int,
    val kept: String,
    val slot: SheetMethod,
    val ranks: Int,
    val tail: Int,
    val find: String,
    val content: Int,
    val id: Int,
    val rank: Int,
    val popup: Int,
    val avatar: String,
    val look: String,
)

/**
 * Finds the row a long press on Share opens. The one method loading [QUICK_SEND_NOTE] leaves the
 * note out of the share sheet's list and takes its first four with a static
 * `(Iterable, int)List` call right after `const/4 vN, 4`; a few lines on it hands the row's
 * `List.size()` to the clamp. The clamp opens `const/4 vM, 4`, `if-le p1, vM` past
 * `const/4 p1, 4`. Instagram's other way of filling the row (a ranked list it loads itself) goes
 * through the same clamp, and both draw no more faces than an int field of the clamp's class that
 * its constructor sets to four, which another of its methods reads. Fails unless each is there once.
 */
internal fun BytecodePatchContext.findQuickSend(): QuickSendSites {
    val takes = classesLoadingString(QUICK_SEND_NOTE).flatMap { classDef ->
        classDef.methods.filter { loadsString(it, QUICK_SEND_NOTE) }.flatMap { method ->
            val code = method.implementation?.instructions?.toList() ?: emptyList()
            code.indices.filter { at -> code[at].isTake() && code.getOrNull(at - 1)?.isFourInto((code[at] as FiveRegisterInstruction).registerD) == true }
                .map { at -> Triple(classDef.type, method, at - 1) }
        }
    }
    val (type, fill, four) = takes.singleOrNull() ?: refuse("expected one take of four people by the method loading $QUICK_SEND_NOTE, found ${takes.size}")
    val fillAt = "$type->${fill.name}"
    if (four + 1 in fill.jumpTargets()) refuse("a branch enters $fillAt between its four and its take")
    val code = fill.implementation!!.instructions.toList()
    val count = (code[four] as OneRegisterInstruction).registerA

    val clamps = (four + 2 until code.size).mapNotNull { at ->
        val call = (code[at] as? ReferenceInstruction)?.reference as? MethodReference ?: return@mapNotNull null
        val sized = code.getOrNull(at - 1)?.opcode == Opcode.MOVE_RESULT &&
            ((code.getOrNull(at - 2) as? ReferenceInstruction)?.reference as? MethodReference)?.let { it.name == "size" && it.returnType == "I" } == true
        if (!sized || code[at].opcode != Opcode.INVOKE_VIRTUAL || call.returnType != "V" || call.parameterTypes.map(CharSequence::toString) != listOf("I")) {
            return@mapNotNull null
        }
        call
    }
    val call = clamps.firstOrNull() ?: refuse("$fillAt hands the row's size to no (I)V method after its take")
    val clampClass = classDefByOrNull(call.definingClass) ?: refuse("${call.definingClass} isn't in this Instagram")
    val clamp = clampClass.methods.singleOrNull { it.name == call.name && it.parameters() == listOf("I") && it.returnType == "V" && !it.isStatic() }
        ?: refuse("${call.definingClass} defines no ${call.name}(I)V")
    val clampAt = "${call.definingClass}->${call.name}"
    val body = clamp.implementation!!.instructions.toList()
    val size = clamp.implementation!!.registerCount - 1
    val limit = (body.getOrNull(0) as? OneRegisterInstruction)?.registerA ?: refuse("$clampAt is empty")
    val keeps = body.size > 3 && body[0].isFourInto(limit) && body[1].opcode == Opcode.IF_LE &&
        (body[1] as TwoRegisterInstruction).let { it.registerA == size && it.registerB == limit } && body[2].isFourInto(size)
    if (!keeps) refuse("$clampAt doesn't open by keeping the size at four")
    val targets = clamp.jumpTargets()
    if (3 !in targets) refuse("$clampAt doesn't jump past its four when the size fits")
    if (1 in targets || 2 in targets) refuse("a branch enters $clampAt inside its clamp")
    // The answer goes back into the clamp's own registers with move and a plain invoke, which reach v15.
    if (size > 15 || limit > 15) refuse("$clampAt keeps the size past v15")

    val caps = clampClass.methods.filter { it.name == "<init>" }.flatMap { build ->
        val made = build.implementation?.instructions?.toList() ?: emptyList()
        val targets = build.jumpTargets()
        made.indices.mapNotNull { at -> made.fourKeptAt(at, call.definingClass, targets)?.let { (faces, field) -> Triple(build, at, faces) to field } }
    }.filter { (_, field) ->
        clampClass.methods.any { other -> other.name != "<init>" && other.readsIntField(call.definingClass, field) }
    }.map { it.first }
    val (build, cap, faces) = caps.singleOrNull() ?: refuse("expected one constructor of ${call.definingClass} keeping four faces, found ${caps.size}")
    if (cap in build.jumpTargets()) refuse("a branch enters ${call.definingClass}'s constructor at its four faces")
    val kept = ((build.implementation!!.instructions.elementAt(cap) as ReferenceInstruction).reference as FieldReference).toString()
    val slots = findQuickSendSlots(call.definingClass, build, kept)
    return QuickSendSites(fill.site(type), four, count, clamp.site(call.definingClass), limit, size, build.site(call.definingClass), cap, faces, slots)
}

/**
 * Finds where the row gets room for more faces ([QuickSendSlots]): in the popup's constructor
 * [build] its one inflate and its one `return-void`, and the one constructor loading
 * [QUICK_SEND_RANKS], which takes the popup and a rank, and in it the throw, the one call finding
 * the slot's name every rank's branch meets at, the popup's register and the avatar's field. Fails
 * unless each is there once and in reach of the plain invokes and field writes the patch adds.
 */
private fun BytecodePatchContext.findQuickSendSlots(popup: String, build: Method, kept: String): QuickSendSlots {
    val made = build.implementation!!.instructions.toList()
    val inflates = made.indices.filter { at ->
        val call = (made[at] as? ReferenceInstruction)?.reference as? MethodReference
        made[at].opcode == Opcode.INVOKE_VIRTUAL && call != null && call.definingClass == LAYOUT_INFLATER && call.name == "inflate" &&
            call.parameterTypes.map(CharSequence::toString) == listOf("I", "Landroid/view/ViewGroup;") && call.returnType == VIEW
    }
    val inflate = inflates.singleOrNull() ?: refuse("$popup's constructor inflates ${inflates.size} layouts, expected one")
    val ends = made.indices.filter { made[it].opcode == Opcode.RETURN_VOID }
    val end = ends.singleOrNull() ?: refuse("$popup's constructor returns in ${ends.size} places, expected one")
    // The slots go in with the popup in p0 and the count in v0, both plain invoke registers.
    if (build.locals() > 15) refuse("$popup's constructor keeps this past v15")

    val makers = classesLoadingString(QUICK_SEND_RANKS).flatMap { classDef ->
        classDef.methods.filter { it.name == "<init>" && loadsString(it, QUICK_SEND_RANKS) }.map { classDef.type to it }
    }
    val (type, slot) = makers.singleOrNull() ?: refuse("expected one constructor loading \"$QUICK_SEND_RANKS\", found ${makers.size}")
    val at = "$type's constructor"
    if (slot.parameters() != listOf(popup, "I")) refuse("$at doesn't take the popup and a rank")
    val code = slot.implementation!!.instructions.toList()
    val ranks = code.indices.singleOrNull { (code[it] as? ReferenceInstruction)?.reference?.toString() == QUICK_SEND_RANKS }
        ?: refuse("$at loads \"$QUICK_SEND_RANKS\" more than once")
    if (code.drop(ranks + 1).take(3).none { it.opcode == Opcode.THROW }) refuse("$at doesn't throw past the ranks it knows")
    val targets = slot.jumpTargets()
    if (ranks in targets) refuse("a branch enters $at at its throw")
    val compared = code.take(ranks).filter { it.opcode == Opcode.IF_EQ }.map { (it as TwoRegisterInstruction).registerA }.toSet()
    val rank = compared.singleOrNull() ?: refuse("$at tests ${compared.size} registers against the ranks, expected one")

    val meets = code.indices.filter { it in targets && code[it].findsView() }
    val tail = meets.singleOrNull() ?: refuse("expected one call finding a view where $at's ranks meet, found ${meets.size}")
    val find = code[tail] as FiveRegisterInstruction
    val shown = code.filter { it.opcode == Opcode.INVOKE_VIRTUAL && it.calls(POPUP_WINDOW, "getContentView") }
        .map { (it as FiveRegisterInstruction).registerC }.toSet()
    val window = shown.singleOrNull() ?: refuse("$at reads the popup's content view from ${shown.size} registers, expected one")
    val avatars = code.filter { it.opcode == Opcode.IPUT_OBJECT }.map { (it as ReferenceInstruction).reference as FieldReference }
        .filter { it.definingClass == type && it.type == VIEW }.map(FieldReference::toString).toSet()
    val avatar = avatars.singleOrNull() ?: refuse("$at keeps ${avatars.size} views of its own, expected the avatar alone")
    // Each known rank keeps the view its lookup answered: the call two before each write of the avatar.
    val looks = code.indices.filter { (code[it] as? ReferenceInstruction)?.reference?.toString() == avatar && code[it].opcode == Opcode.IPUT_OBJECT }
        .map { put -> code.getOrNull(put - 2)?.takeIf { it.findsView() && code[put - 1].opcode == Opcode.MOVE_RESULT_OBJECT } }
    if (looks.isEmpty() || looks.any { it == null }) refuse("$at keeps an avatar it didn't find with a view lookup")
    val look = looks.map { (it as ReferenceInstruction).reference }
        .filter { (it as MethodReference).returnType == VIEW }.map(Any::toString).toSet().singleOrNull()
        ?: refuse("$at finds its avatars with other than one lookup answering a view")
    val registers = listOf(find.registerC, find.registerD, rank, window)
    if (registers.toSet().size != 4) refuse("$at shares a register between the rank, the popup and the slot's lookup")
    if (registers.any { it > 15 } || slot.locals() > 15) refuse("$at keeps a register the patch writes past v15")
    return QuickSendSlots(
        inflate, end, kept, slot.site(type), ranks, tail, (find as ReferenceInstruction).reference.toString(),
        find.registerC, find.registerD, rank, window, avatar, look,
    )
}

/**
 * Whether this is a static `(View, int)` call with two registers answering a view, Instagram's view
 * lookup that never answers null. Where Redex folded a cast into it, it answers the view's own class.
 */
private fun Instruction.findsView(): Boolean {
    if (opcode != Opcode.INVOKE_STATIC) return false
    val call = (this as ReferenceInstruction).reference as? MethodReference ?: return false
    return call.returnType.startsWith("L") && call.parameterTypes.map(CharSequence::toString) == listOf(VIEW, "I") &&
        (this as FiveRegisterInstruction).registerCount == 2
}

/**
 * The register this `iput` of an int field of [type] stores and the field's name, when the last
 * write to the register before it is `const/4` four with no branch landing in between; null otherwise.
 */
private fun List<Instruction>.fourKeptAt(at: Int, type: String, targets: Set<Int>): Pair<Int, String>? {
    val put = this[at]
    if (put.opcode != Opcode.IPUT) return null
    val field = (put as ReferenceInstruction).reference as? FieldReference ?: return null
    if (field.definingClass != type || field.type != "I") return null
    val register = (put as TwoRegisterInstruction).registerA
    for (back in at - 1 downTo 0) {
        if (back + 1 in targets) return null
        val earlier = this[back]
        if (!earlier.opcode.setsRegister() || earlier !is OneRegisterInstruction) continue
        val written = earlier.registerA
        if (written == register || (earlier.opcode.setsWideRegister() && written + 1 == register)) {
            return if (earlier.isFourInto(register)) register to field.name else null
        }
    }
    return null
}

/** Whether this method reads the int field [name] of [type]. */
private fun Method.readsIntField(type: String, name: String) = implementation?.instructions?.any { instruction ->
    if (instruction.opcode != Opcode.IGET) return@any false
    val field = (instruction as ReferenceInstruction).reference as? FieldReference ?: return@any false
    field.definingClass == type && field.name == name && field.type == "I"
} == true

/** The row a long press on Share opens, or null with a warning, so the rest still goes in. */
internal fun BytecodePatchContext.findQuickSendOrWarn(): QuickSendSites? = try {
    findQuickSend()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PATCH goes in without the switch filling the row a long press on Share opens.")
    null
}

/**
 * Every read of [QUICK_SEND_FLAG], one of them in the long press on a post's Share button
 * ([QUICK_SEND_PRESS]). Fails before anything changes when that isn't so, since that's an update
 * this patch hasn't seen.
 */
internal fun BytecodePatchContext.findQuickSendTest(): List<FlagRead> {
    val reads = findFlagReads(PATCH, listOf(QUICK_SEND_FLAG))
    val presses = reads.filter { it.returnType == "V" && it.parameters == QUICK_SEND_PRESS }
    if (presses.size != 1) {
        refuse(
            "expected one read of ${QUICK_SEND_FLAG.toString(16)} in a (Rect, ViewParent, Media, int)V long press, found " +
                "${presses.size} among ${reads.map { "${it.type}->${it.name}" }}",
        )
    }
    return reads
}

internal fun BytecodePatchContext.findQuickSendTestOrWarn(): List<FlagRead>? = try {
    findQuickSendTest()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PATCH goes in without the switch turning on the row a long press on Share opens.")
    null
}

/**
 * The method building the row a long press on Share opens, and its class: the one loading
 * [QUICK_SEND_NOTE] that reads the row it kept. 460's arm64 build moved the row's filling, the note
 * with it, into the row's own class (`LX/0ID5;->A08` on 386614099), so where no loader reads a kept
 * row it's the one method making a class that loads the note and reading the row it kept
 * (`LX/0QZt;->A00` there). Fails unless there's exactly one.
 */
private fun BytecodePatchContext.findRowBuilder(): Pair<String, Method> {
    val loaders = classesLoadingString(QUICK_SEND_NOTE).flatMap { classDef ->
        classDef.methods.filter { loadsString(it, QUICK_SEND_NOTE) }.map { classDef.type to it }
    }
    fun Method.readsKept(type: String) = implementation?.instructions?.any { it.readsKeptRow(type) } == true
    val own = loaders.filter { (type, method) -> method.readsKept(type) }
    val builders = own.ifEmpty {
        loaders.map { it.first }.distinct().flatMap { row ->
            classesCreating(row).flatMap { classDef -> classDef.methods.filter { it.makes(row) && it.readsKept(classDef.type) }.map { classDef.type to it } }
        }
    }
    return builders.singleOrNull() ?: refuse("expected one method loading $QUICK_SEND_NOTE, or making the row that does, that reads the row it kept, found ${builders.size}")
}

private fun Method.makes(type: String) = implementation?.instructions?.any {
    it.opcode == Opcode.NEW_INSTANCE && (it as ReferenceInstruction).reference.toString() == type
} == true

/**
 * Where the row a long press on Share opens starts (#889). Its builder ([findRowBuilder])
 * builds the row for posts, reels and stories alike, and first reads the row it kept from the last
 * hold out of a PopupWindow field of its own class, building nothing while there is one. Only
 * closing the row empties that field, so a row Instagram had nobody for, which never opens, keeps
 * every later hold from doing anything until Instagram restarts. [read] is that `iget-object`'s
 * index, right before the `if-nez` on it that jumps to a `return-void`; [row] and [holder] are its
 * registers and [field] the field.
 */
internal class QuickSendKept(val method: SheetMethod, val read: Int, val row: Int, val holder: Int, val field: String)

internal fun BytecodePatchContext.findQuickSendKept(): QuickSendKept {
    val (type, method) = findRowBuilder()
    val where = "$type->${method.name}"
    val code = method.implementation!!.instructions.toList()
    val at = code.indexOfFirst { it.readsKeptRow(type) }
    if (code.any { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.toString() == QUICK_SEND_KEPT }) {
        refuse("$where already calls $QUICK_SEND_KEPT")
    }
    val read = code[at] as TwoRegisterInstruction
    val check = code.getOrNull(at + 1)
    if (check?.opcode != Opcode.IF_NEZ || (check as OneRegisterInstruction).registerA != read.registerA) {
        refuse("$where doesn't check the row it kept right after reading it")
    }
    // A branch's target comes first among where it goes next.
    val landing = ControlFlow.of(method).normal[at + 1].first()
    if (code[landing].opcode != Opcode.RETURN_VOID) refuse("$where goes on to build a row when it kept one")
    if (at + 1 in method.jumpTargets()) refuse("a branch enters $where between the row it kept and the check")
    // The call and the write go in with a plain invoke and iput, which reach v15.
    if (read.registerA > 15 || read.registerB > 15) refuse("$where keeps its row past v15")
    val field = (code[at] as ReferenceInstruction).reference.toString()
    return QuickSendKept(method.site(type), at, read.registerA, read.registerB, field)
}

internal fun BytecodePatchContext.findQuickSendKeptOrWarn(): QuickSendKept? = try {
    findQuickSendKept()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PATCH goes in without the switch retrying a hold whose row never opened.")
    null
}

/**
 * Hands the row the method kept to [QUICK_SEND_KEPT] right after reading it, and keeps the answer
 * in the field and the register the check reads: the same row, or none when it never opened and
 * the switch is on, so this hold builds a new one.
 */
internal fun BytecodePatchContext.askAboutKeptRow(kept: QuickSendKept) {
    mutableMethod(kept.method).addInstructions(
        kept.read + 1,
        """
            invoke-static { v${kept.row} }, $QUICK_SEND_KEPT
            move-result-object v${kept.row}
            iput-object v${kept.row}, v${kept.holder}, ${kept.field}
        """,
    )
}

private fun Instruction.readsKeptRow(type: String) = opcode == Opcode.IGET_OBJECT &&
    ((this as ReferenceInstruction).reference as FieldReference).let { it.definingClass == type && it.type == POPUP_WINDOW }

/**
 * The two checks a long press on a post's Share button makes before it reads [QUICK_SEND_FLAG]
 * (#889), told to the extension so a report says which one ended a hold: whether Instagram shows its
 * prompt to update the app instead, a `()Z` call on an object made in the method from the session and
 * a context, and the feed's own flag that turns a hold away, the one `iget-boolean`. Each answer's
 * `move-result` or read is at [update] and [away], in registers [updateRegister] and [awayRegister],
 * right before the branch on it.
 */
internal class QuickSendChecks(
    val method: SheetMethod,
    val update: Int,
    val updateRegister: Int,
    val away: Int,
    val awayRegister: Int,
)

internal fun BytecodePatchContext.findQuickSendChecks(reads: List<FlagRead>): QuickSendChecks {
    val press = reads.single { it.returnType == "V" && it.parameters == QUICK_SEND_PRESS }
    val type = press.type
    val method = classDefBy(type).methods.single {
        it.name == press.name && it.returnType == "V" && it.parameters() == QUICK_SEND_PRESS
    }
    val where = "$type->${method.name}"
    val code = method.implementation!!.instructions.toList()
    // The flag's own load, a few instructions before its answer.
    val load = code.indices.lastOrNull { it < press.moveResult && code[it].opcode == Opcode.CONST_WIDE }
        ?: refuse("$where reads ${QUICK_SEND_FLAG.toString(16)} without loading it")
    val before = code.subList(0, load)
    val told = before.mapNotNull { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.toString() }
    if (QUICK_SEND_UPDATE in told || QUICK_SEND_AWAY in told) refuse("$where already tells $QUICK_SEND_UPDATE")
    val made = before.indices.filter { before[it].opcode == Opcode.INVOKE_DIRECT }.mapNotNull { at ->
        val call = (before[at] as ReferenceInstruction).reference as MethodReference
        if (call.name != "<init>" || call.parameterTypes.map(CharSequence::toString) != listOf(USER_SESSION, CONTEXT)) return@mapNotNull null
        call.definingClass to (before[at] as FiveRegisterInstruction).registerC
    }
    val asks = before.indices.filter { at ->
        val ask = before[at]
        if (ask.opcode != Opcode.INVOKE_VIRTUAL) return@filter false
        val call = (ask as ReferenceInstruction).reference as MethodReference
        call.returnType == "Z" && call.parameterTypes.isEmpty() &&
            made.any { (madeType, register) -> madeType == call.definingClass && register == (ask as FiveRegisterInstruction).registerC }
    }
    val ask = asks.singleOrNull() ?: refuse("$where asks ${asks.size} objects it made from the session and a context a yes or no, expected one")
    val update = ask + 1
    if (code[update].opcode != Opcode.MOVE_RESULT) refuse("$where drops the answer about the update prompt")
    val updateRegister = (code[update] as OneRegisterInstruction).registerA
    if (code[update + 1].opcode != Opcode.IF_EQZ || (code[update + 1] as OneRegisterInstruction).registerA != updateRegister) {
        refuse("$where doesn't branch on the answer about the update prompt")
    }
    val reads = before.indices.filter { before[it].opcode == Opcode.IGET_BOOLEAN }
    val away = reads.singleOrNull() ?: refuse("$where reads ${reads.size} flags before $QUICK_SEND_FLAG, expected one")
    val awayRegister = (code[away] as TwoRegisterInstruction).registerA
    if (code[away + 1].opcode != Opcode.IF_NEZ || (code[away + 1] as OneRegisterInstruction).registerA != awayRegister) {
        refuse("$where doesn't branch on the feed's flag right after reading it")
    }
    if (away < update) refuse("$where reads the feed's flag before asking about the update prompt")
    val targets = method.jumpTargets()
    if (update + 1 in targets || away + 1 in targets) refuse("a branch enters $where between a check and its branch")
    return QuickSendChecks(method.site(type), update, updateRegister, away, awayRegister)
}

internal fun BytecodePatchContext.findQuickSendChecksOrWarn(reads: List<FlagRead>): QuickSendChecks? = try {
    findQuickSendChecks(reads)
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PATCH goes in without Diagnostics saying what stopped a hold on a post's Share.")
    null
}

/** Hands each check's answer to the extension right before its branch, the later one first so the earlier's index holds. */
internal fun BytecodePatchContext.tellQuickSendChecks(checks: QuickSendChecks) {
    val method = mutableMethod(checks.method)
    listOf(
        Triple(checks.away, checks.awayRegister, QUICK_SEND_AWAY),
        Triple(checks.update, checks.updateRegister, QUICK_SEND_UPDATE),
    ).forEach { (at, register, hook) ->
        method.addInstructions(
            at + 1,
            """
                invoke-static/range { v$register .. v$register }, $hook
                move-result v$register
            """,
        )
    }
}

/**
 * Where the row's builder ([findRowBuilder]) reads [QUICK_SEND_FETCH_FLAG] (#889). Its answer picks where the row's faces come from, people fetched
 * after the hold or the share sheet's app buttons, so the extension answers it. The row's constructor
 * reads the same test again for its layout ([findQuickSendLayout]), and has to get the same answer.
 */
internal fun BytecodePatchContext.findQuickSendFetch(): FlagRead {
    val (type, method) = findRowBuilder()
    val where = "$type->${method.name}"
    val code = method.implementation!!.instructions.toList()
    val loads = code.indices.filter {
        code[it].opcode == Opcode.CONST_WIDE && (code[it] as WideLiteralInstruction).wideLiteral == QUICK_SEND_FETCH_FLAG
    }
    val load = loads.singleOrNull() ?: refuse("$where loads ${QUICK_SEND_FETCH_FLAG.toString(16)} ${loads.size} times, expected once")
    val id = (code[load] as OneRegisterInstruction).registerA
    val callAt = (load + 1..minOf(load + 3, code.lastIndex)).firstOrNull {
        (code[it] as? ReferenceInstruction)?.reference is MethodReference
    } ?: refuse("$where loads ${QUICK_SEND_FETCH_FLAG.toString(16)} with no call after it")
    val call = (code[callAt] as ReferenceInstruction).reference as MethodReference
    val passed = when (val invoke = code[callAt]) {
        is FiveRegisterInstruction -> listOf(invoke.registerC, invoke.registerD, invoke.registerE, invoke.registerF, invoke.registerG)
            .take(invoke.registerCount)
        is RegisterRangeInstruction -> (invoke.startRegister until invoke.startRegister + invoke.registerCount).toList()
        else -> emptyList()
    }
    if (call.returnType != "Z" || call.parameterTypes.lastOrNull()?.toString() != "J" || passed.takeLast(2) != listOf(id, id + 1)) {
        refuse("$where loads ${QUICK_SEND_FETCH_FLAG.toString(16)} and doesn't read it as a yes or no")
    }
    val result = code.getOrNull(callAt + 1)
    if (result?.opcode != Opcode.MOVE_RESULT) refuse("$where drops the answer of ${QUICK_SEND_FETCH_FLAG.toString(16)}")
    if (callAt + 2 in method.jumpTargets()) refuse("a branch enters $where right after the answer of ${QUICK_SEND_FETCH_FLAG.toString(16)}")
    if (code.any { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.toString() == QUICK_SEND_FETCHED }) {
        refuse("$where already tells $QUICK_SEND_FETCHED")
    }
    return FlagRead(
        QUICK_SEND_FETCH_FLAG, type, method.name, method.parameters(), method.returnType, callAt + 1,
        (result as OneRegisterInstruction).registerA,
    )
}

/**
 * Where the row's constructor reads [QUICK_SEND_FETCH_FLAG] to pick its layout (`LX/0M7Z;-><init>` on
 * 386614099): `quick_send_v2` for people on a yes, `quick_send_external` for app buttons on a no. The
 * builder makes a row of people or one of apps from its own read ([findQuickSendFetch], given as
 * [fetch]), and a row of people casts each face to `GradientSpinnerAvatarView`, which only the people's
 * layout has. So with only the builder answered, holding Share crashed Instagram on an account whose
 * test says no (#889). Fails unless the constructor's is the one read left besides the builder's.
 */
internal fun BytecodePatchContext.findQuickSendLayout(fetch: FlagRead): FlagRead {
    val others = findFlagReads(PATCH, listOf(QUICK_SEND_FETCH_FLAG))
        .filterNot { it.type == fetch.type && it.name == fetch.name && it.parameters == fetch.parameters }
    val read = others.singleOrNull()?.takeIf { it.name == "<init>" } ?: refuse(
        "expected the row's constructor to hold the one other read of ${QUICK_SEND_FETCH_FLAG.toString(16)}, found ${others.map { "${it.type}->${it.name}" }}",
    )
    if (classDefBy(read.type).methods.none { it.inflatesALayout() }) refuse("${read.type} reads ${QUICK_SEND_FETCH_FLAG.toString(16)} and inflates no layout")
    return read
}

private fun Method.inflatesALayout() = name == "<init>" && implementation?.instructions?.any { it.calls(LAYOUT_INFLATER, "inflate") || it.calls("$EXTENSION_PACKAGE/share/QuickSend;", "inflate") } == true

/** Both reads of the test or neither: one without the other mixes a row of one kind with the other's layout. */
internal fun BytecodePatchContext.findQuickSendFetchOrWarn(): FlagRead? = try {
    findQuickSendFetch().also { findQuickSendLayout(it) }
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PATCH goes in without filling the row a long press on Share opens with people.")
    null
}

/**
 * Where a finger over the row is matched to a face (#1181, #1231). The builder's class has one
 * `(MotionEvent, String)V` method, which follows the finger and sends on release. It takes [field], the
 * status bar's height the row's constructor kept, off the finger's height on the screen and compares
 * that with where the face sits in the popup's window, so it only fits while the popup starts right
 * under the status bar. [read] is that field's read, into [top] from the row in [row]. [build] is the
 * row's constructor, which places the row on the screen with the same field.
 */
internal class QuickSendTouch(val touch: SheetMethod, val read: Int, val top: Int, val row: Int, val field: String, val build: SheetMethod)

internal fun BytecodePatchContext.findQuickSendTouch(): QuickSendTouch {
    val (type, _) = findRowBuilder()
    val touches = classDefBy(type).methods.filter { it.parameters() == listOf(MOTION_EVENT, "Ljava/lang/String;") && it.returnType == "V" }
    val touch = touches.singleOrNull() ?: refuse("expected one method of $type following the finger, found ${touches.size}")
    val where = "$type->${touch.name}"
    val code = touch.implementation!!.instructions.toList()
    if (code.any { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.toString() == QUICK_SEND_TOP }) refuse("$where already asks $QUICK_SEND_TOP")
    val height = code.indices.filter { code[it].calls(MOTION_EVENT, "getRawY") }.singleOrNull() ?: refuse("$where doesn't read the finger's height once")
    val read = (height + 1..minOf(height + 3, code.lastIndex)).firstOrNull { code[it].opcode == Opcode.IGET }
        ?: refuse("$where takes nothing off the finger's height")
    val pair = code[read] as TwoRegisterInstruction
    val next = code.getOrNull(read + 1)
    if (next?.opcode != Opcode.INT_TO_FLOAT || (next as TwoRegisterInstruction).registerB != pair.registerA) refuse("$where doesn't take a height in pixels off the finger's")
    if (read + 1 in touch.jumpTargets()) refuse("a branch enters $where right after the height it takes off")
    if (pair.registerA > 15 || pair.registerB > 15) refuse("$where keeps the row past v15")
    val field = (code[read] as ReferenceInstruction).reference as FieldReference
    val builds = classDefBy(field.definingClass).methods.filter { method ->
        method.name == "<init>" && method.implementation?.instructions?.any {
            it.opcode == Opcode.IPUT && (it as ReferenceInstruction).reference.toString() == field.toString()
        } == true
    }
    val build = builds.singleOrNull() ?: refuse("expected one constructor of ${field.definingClass} keeping $field, found ${builds.size}")
    if (build.implementation!!.instructions.count { it.opcode == Opcode.RETURN_VOID } != 1) refuse("${field.definingClass}'s constructor returns in more than one place")
    if (build.locals() !in 1..15) refuse("${field.definingClass}'s constructor keeps this out of reach")
    return QuickSendTouch(touch.site(type), read, pair.registerA, pair.registerB, field.toString(), build.site(field.definingClass))
}

internal fun BytecodePatchContext.findQuickSendTouchOrWarn(): QuickSendTouch? = try {
    findQuickSendTouch()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PATCH goes in without lining the hold row up with your finger while the status bar is hidden.")
    null
}

/** Places the row where its popup will really start, at the end of its constructor, and matches the finger from where it did. */
internal fun BytecodePatchContext.placeQuickSendTouch(site: QuickSendTouch) {
    mutableMethod(site.touch).addInstructions(
        site.read + 1,
        """
            invoke-static { v${site.row}, v${site.top} }, $QUICK_SEND_TOP
            move-result v${site.top}
        """,
    )
    val build = mutableMethod(site.build)
    val end = build.implementation!!.instructions.indexOfFirst { it.opcode == Opcode.RETURN_VOID }
    build.addInstructionsAtControlFlowLabel(
        end,
        """
            iget v0, p0, ${site.field}
            invoke-static { p0, v0 }, $QUICK_SEND_STARTS
            move-result v0
            iput v0, p0, ${site.field}
        """,
    )
}

/**
 * Hands all three fours to [QUICK_SEND_PEOPLE] and goes on with its answer: right after the take's
 * `const/4`, where the loop over the list ends, so that label stays on the stock four; in the
 * clamp right after its own four, where the `const/4 p1, 4` that cut the size becomes a move of
 * the answer; and in the constructor right before the most faces is kept. With the switch off the
 * answer is four, so the row stays as Instagram makes it.
 */
internal fun BytecodePatchContext.askQuickSendPeople(sites: QuickSendSites) {
    mutableMethod(sites.fill).addInstructions(
        sites.four + 1,
        """
            invoke-static/range { v${sites.count} .. v${sites.count} }, $QUICK_SEND_PEOPLE
            move-result v${sites.count}
        """,
    )
    val clamp = mutableMethod(sites.clamp)
    clamp.addInstructions(
        1,
        """
            invoke-static { v${sites.limit} }, $QUICK_SEND_PEOPLE
            move-result v${sites.limit}
        """,
    )
    clamp.replaceInstruction(4, "move v${sites.size}, v${sites.limit}")
    val slots = sites.slots
    val build = mutableMethod(sites.build)
    // Last first, so the earlier sites keep their indices: the slots before the return, which a
    // branch onto it runs too; the inflate, in place; then the most faces.
    build.addInstructionsAtControlFlowLabel(
        slots.end,
        """
            iget v0, p0, ${slots.kept}
            invoke-static { p0, v0 }, $QUICK_SEND_SLOTS
            move-result v0
            iput v0, p0, ${slots.kept}
        """,
    )
    val inflate = build.getInstruction<FiveRegisterInstruction>(slots.inflate)
    build.replaceInstruction(
        slots.inflate,
        "invoke-static { v${inflate.registerC}, v${inflate.registerD}, v${inflate.registerE} }, $QUICK_SEND_INFLATE",
    )
    build.addInstructions(
        sites.cap,
        """
            invoke-static/range { v${sites.faces} .. v${sites.faces} }, $QUICK_SEND_PEOPLE
            move-result v${sites.faces}
        """,
    )
    askQuickSendRanks(slots)
}

/**
 * Gives the face for a rank past the ones Instagram knows the slot [QUICK_SEND_SLOTS] made for it:
 * right before the throw, [QUICK_SEND_AVATAR] answers the avatar's id for the rank, or zero for a
 * rank with no slot, which goes on to the throw. With an id, the avatar is found and kept as a
 * known rank's is, the name's id comes from [QUICK_SEND_LABEL], and it goes on where the known
 * ranks meet to find the name.
 */
private fun BytecodePatchContext.askQuickSendRanks(slots: QuickSendSlots) {
    val slot = mutableMethod(slots.slot)
    val content = "v${slots.content}"
    val id = "v${slots.id}"
    val rank = "v${slots.rank}"
    val popup = "v${slots.popup}"
    slot.addInstructionsWithLabels(
        slots.ranks,
        """
            invoke-static { $rank }, $QUICK_SEND_AVATAR
            move-result $id
            if-eqz $id, :ranks
            invoke-virtual { $popup }, $POPUP_WINDOW->getContentView()$VIEW
            move-result-object $content
            invoke-static { $content, $id }, ${slots.look}
            move-result-object $content
            iput-object $content, p0, ${slots.avatar}
            invoke-virtual { $popup }, $POPUP_WINDOW->getContentView()$VIEW
            move-result-object $content
            invoke-static { $rank }, $QUICK_SEND_LABEL
            move-result $id
            goto :meet
            :ranks
            nop
        """,
        ExternalLabel("meet", slot.getInstruction(slots.tail)),
    )
}

/** Whether this is a static `(Iterable, int)List` call, the take of a list's first few. */
private fun Instruction.isTake(): Boolean {
    if (opcode != Opcode.INVOKE_STATIC) return false
    val call = (this as ReferenceInstruction).reference as? MethodReference ?: return false
    return call.returnType == "Ljava/util/List;" && call.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Iterable;", "I") &&
        (this as FiveRegisterInstruction).registerCount == 2
}

/** Whether this is `const/4 v[register], 4`. */
private fun Instruction.isFourInto(register: Int) = opcode == Opcode.CONST_4 &&
    (this as OneRegisterInstruction).registerA == register && (this as NarrowLiteralInstruction).narrowLiteral == QUICK_SEND_STOCK

/**
 * Asks [HIDE_GROUP_BUTTON] first thing in the build, and on a yes returns before the stub is
 * inflated, so it takes no room. Beside a button of its own the search box is a small square, so it
 * gets the full width first, as Instagram gives it where New group sits inside the box instead.
 *
 * Where the build sits inside a method (458), the guard goes in front of the stub's inflate and a
 * yes jumps to where that method carries on with no button, the target of its own null test three
 * instructions on. It reads the search box off the button's keeper, twice, so two borrowed locals
 * do: the answer's register takes the box, then the width, then the box again.
 */
internal fun BytecodePatchContext.guardGroupButton(sheet: ShareSheetSites) {
    val method = mutableMethod(sheet.build)
    val inline = sheet.inline
    if (inline != null) {
        val (answer, layout) = inline.free
        val none = method.getInstruction<BuilderOffsetInstruction>(inline.at + 3).target.location.instruction
            ?: refuse("${sheet.build.type}->${sheet.build.name} tests the button it builds against the method's end")
        method.addInstructionsWithLabels(
            inline.at,
            """
                invoke-static { }, $HIDE_GROUP_BUTTON
                move-result v$answer
                if-eqz v$answer, :build
                iget-object v$answer, v${inline.keeper}, ${inline.box}
                if-eqz v$answer, :none
                invoke-virtual { v$answer }, $VIEW->getLayoutParams()$LAYOUT_PARAMS
                move-result-object v$layout
                if-eqz v$layout, :none
                const/4 v$answer, -0x1
                iput v$answer, v$layout, $LAYOUT_PARAMS->width:I
                iget-object v$answer, v${inline.keeper}, ${inline.box}
                invoke-virtual { v$answer, v$layout }, $VIEW->setLayoutParams($LAYOUT_PARAMS)V
                goto/16 :none
                :build
                nop
            """,
            ExternalLabel("none", none),
        )
        return
    }
    method.addInstructions(
        0,
        """
            invoke-static { }, $HIDE_GROUP_BUTTON
            move-result v0
            if-eqz v0, :build
            iget-object v0, p0, $SHARE_SHEET->$STICKY_SEARCH_BOX:$SEARCH_BOX
            if-eqz v0, :hidden
            invoke-virtual { v0 }, $VIEW->getLayoutParams()$LAYOUT_PARAMS
            move-result-object v1
            if-eqz v1, :hidden
            const/4 v2, -0x1
            iput v2, v1, $LAYOUT_PARAMS->width:I
            invoke-virtual { v0, v1 }, $VIEW->setLayoutParams($LAYOUT_PARAMS)V
            :hidden
            return-void
            :build
            nop
        """,
    )
}

/**
 * Asks [HIDE_GROUP_ACTION] right after each reveal shows the search box's action, and on a yes
 * hides and turns off that action again. Where the sheet put New group in the search box, it gave
 * the box that action before the reveal runs, and the box shows its action again whenever it
 * refreshes while the action is on, so hiding it alone isn't enough. A jump to the instruction
 * after the call didn't come through it and skips the guard, as it should. Later sites of one
 * method go first, so writing one doesn't move another. The guard sits mid-method, so its own
 * label goes through addInstructionsWithLabels: plain addInstructions leaves it pointing into the
 * compiled snippet, and the dex then branches to the snippet's offset from the method's start.
 */
internal fun BytecodePatchContext.guardGroupAction(reveals: List<RevealSite>) {
    reveals.sortedByDescending { it.at }.forEach { site ->
        val answer = site.free
        mutableMethod(site.method).addInstructionsWithLabels(
            site.at + 1,
            """
                invoke-static { }, $HIDE_GROUP_ACTION
                move-result v$answer
                if-eqz v$answer, :shown
                const/4 v$answer, 0x0
                invoke-virtual { v${site.box}, v$answer }, $SEARCH_BOX->$ACTION_VISIBLE(Z)V
                invoke-virtual { v${site.box}, v$answer }, $SEARCH_BOX->$ACTION_ENABLED(Z)V
                :shown
                nop
            """,
        )
    }
}

/**
 * Asks [HIDE_GROUP_SEND] first thing in the show, and on a yes calls the hide with the same session
 * and returns, so the button is put away rather than left as it was. On 458 it reads the button
 * through the bar's views and sets it gone instead. The registers are moved low first, since the
 * show's parameters sit past v15 where a plain invoke can't reach them.
 */
internal fun BytecodePatchContext.guardGroupSend(send: GroupSendSites) {
    val hide = send.hide
    // With no hide to call (458), a yes puts away the one button the show would put up, as its callers do.
    val putAway = if (hide != null) {
        """
            move-object/from16 v1, p${send.session}
            invoke-virtual { v0, v1 }, ${hide.type}->${hide.name}($USER_SESSION)V
        """
    } else {
        val shown = send.shown ?: refuse("${send.show.type}->${send.show.name} has no hide and no button to put away")
        """
            iget-object v0, v0, ${shown.keeper}
            check-cast v0, ${shown.views}
            iget-object v0, v0, ${shown.button}
            const/16 v1, 0x8
            invoke-virtual { v0, v1 }, Landroid/view/View;->setVisibility(I)V
        """
    }
    mutableMethod(send.show).addInstructions(
        0,
        """
            invoke-static { }, $HIDE_GROUP_SEND
            move-result v0
            if-eqz v0, :show
            move-object/from16 v0, p0
            $putAway
            return-void
            :show
            nop
        """,
    )
}

private fun BytecodePatchContext.mutableMethod(site: SheetMethod) = mutableClassDefBy(site.type).methods.single {
    it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters
}

private fun Method.site(type: String) = SheetMethod(type, name, parameters())

private fun Method.parameters() = parameterTypes.map(CharSequence::toString)

private fun Method.isStatic() = AccessFlags.STATIC.isSet(accessFlags)

/** The registers a method has besides its parameters and `this`. */
private fun Method.locals(): Int {
    val parameters = parameterTypes.sumOf { if (it == "J" || it == "D") 2 else 1 } + if (isStatic()) 0 else 1
    return (implementation?.registerCount ?: 0) - parameters
}

private fun Method.touchesGroupButton(opcode: Opcode) = implementation?.instructions?.any {
    it.opcode == opcode && ((it as ReferenceInstruction).reference as FieldReference).let { field ->
        field.definingClass == SHARE_SHEET && field.name == GROUP_BUTTON && field.type == VIEW
    }
} == true

/** Whether the method reads [button], the field the New group button is kept in, and tests it for null right away, as a reveal does. */
private fun Method.testsForNull(button: String): Boolean {
    val code = implementation?.instructions?.toList() ?: return false
    return code.indices.any { at ->
        code[at].opcode == Opcode.IGET_OBJECT && (code[at] as ReferenceInstruction).reference.toString() == button &&
            code.getOrNull(at + 1)?.let {
            (it.opcode == Opcode.IF_EQZ || it.opcode == Opcode.IF_NEZ) &&
                (it as OneRegisterInstruction).registerA == (code[at] as TwoRegisterInstruction).registerA
        } == true
    }
}

private fun Instruction.keepsSearchBox() = opcode == Opcode.IPUT_OBJECT &&
    ((this as ReferenceInstruction).reference as FieldReference).let { field ->
        field.definingClass == SHARE_SHEET && field.name == STICKY_SEARCH_BOX && field.type == SEARCH_BOX
    }

private fun Instruction.castsToSearchBox(register: Int) = opcode == Opcode.CHECK_CAST &&
    (this as OneRegisterInstruction).registerA == register && (this as ReferenceInstruction).reference.toString() == SEARCH_BOX

private fun Instruction.writes(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val written = (this as? OneRegisterInstruction)?.registerA ?: return false
    return written == register || (opcode.setsWideRegister() && written + 1 == register)
}

private fun Instruction.calls(type: String, name: String) =
    ((this as? ReferenceInstruction)?.reference as? MethodReference)?.let { it.definingClass == type && it.name == name } == true

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")
