/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.util.ControlFlow
import app.morphe.util.readOnly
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
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

internal const val SEARCH_TABS = "$EXTENSION_PACKAGE/explore/SearchTabs;"
internal const val START_TAB = "$SEARCH_TABS->startTab(ILjava/lang/Object;)I"
internal const val SEARCH_TAB_READER = "$EXTENSION_PACKAGE/explore/SearchTabReader;"

/** The argument the search results screen reads the tab it opens on from. */
internal const val STARTING_TAB = "composite_starting_tab_index"

/** The Accounts tab's name in Instagram's enum of search result tabs, which Redex keeps. */
internal const val ACCOUNTS_TAB = "USERS"

private const val LIST = "Ljava/util/List;"
private const val OBJECT = "Ljava/lang/Object;"
private const val VIEW_PAGER = "Landroidx/viewpager/widget/ViewPager;"

/** The pager's own read of the page it shows, a name Redex keeps since the support library's callers use it. */
private const val CURRENT_ITEM = "$VIEW_PAGER->getCurrentItem()I"

/**
 * Where the screen has just read the tab to start on from its arguments: [index] is the instruction
 * right after the read's move-result (the read of the tab controller off its holder), and the tab's
 * and the holder's registers there.
 */
internal class StartTabSite(val index: Int, val tabRegister: Int, val holderRegister: Int)

/**
 * The search results screen's set-up method, each place in it that has just read the tab to start
 * on from its arguments, the holder's list of tab kinds and its method turning a kind into a tab's
 * number, and the holder's tab controller with the call showing a tab (a tap on the tab bar makes
 * it) and its read of the pager.
 */
internal class SearchTabSites(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val sites: List<StartTabSite>,
    val kinds: FieldReference,
    val index: MethodReference,
    val controller: FieldReference,
    val select: MethodReference,
    val pager: MethodReference,
)

/**
 * Finds the one method reading [STARTING_TAB] from its arguments and, right after each read, the
 * tab controller read off a holder's field and then handed that number: an instance method taking
 * an int and answering nothing. The holder's class has one method turning a tab kind (an enum
 * naming [ACCOUNTS_TAB]) into a number through a list it keeps. 457's CompositeSerpTabbedFragment
 * sets up through two branches, so it reads the argument twice and calls twice. Each read sits on
 * the branch Instagram takes for a screen opened fresh; the screen coming back to the tab you left
 * it on jumps past the read straight onto the controller's, so a hook between the two only sees the
 * arguments' number. Fails when the build has none of that or some other shape of it.
 */
internal fun BytecodePatchContext.findSearchTabs(): SearchTabSites {
    val reading = classesLoadingString(STARTING_TAB).flatMap { classDef ->
        classDef.methods.filter { loadsString(it, STARTING_TAB) }
    }.mapNotNull { method -> startTabReads(method).takeIf { it.isNotEmpty() }?.let { method to it } }
    val (method, reads) = reading.singleOrNull()
        ?: refuseTabs("expected one method reading $STARTING_TAB from its arguments, found ${reading.size}")
    val code = method.tabCode()
    val where = "${method.definingClass}->${method.name}"

    val calls = reads.map { (get, tab) ->
        val at = get + 2
        val read = code.getOrNull(at)?.takeIf { it.opcode == Opcode.IGET_OBJECT }
            ?: refuseTabs("$where doesn't read its tab controller right after the tab it read at $get")
        val controller = (read as TwoRegisterInstruction).registerA
        val holder = read.registerB
        val field = (read as ReferenceInstruction).reference as FieldReference
        if (controller == tab || holder == tab) refuseTabs("$where reads its tab controller over the tab it read at $get")
        val call = (at + 1 until minOf(code.size, at + 12)).firstOrNull { next -> code[next].handsTab(controller, tab) }
            ?: lateinitHandOff(method, code, at, controller, tab)
            ?: refuseTabs("$where hands the tab it read at $get to no tab controller")
        val target = code[call].tabCall()!!
        if (field.type != target.definingClass) refuseTabs("$where reads its tab controller off ${field.type}, not ${target.definingClass}")
        if (tab > 15 || holder > 15) refuseTabs("$where keeps the tab or its holder in v$tab or v$holder, past v15")
        Triple(StartTabSite(at, tab, holder), field, target)
    }
    val holder = calls.map { it.second.definingClass }.distinct().singleOrNull() ?: refuseTabs("$where reads its tabs off more than one holder")
    val controller = calls.map { it.second }.distinctBy { it.toString() }.singleOrNull() ?: refuseTabs("$where reads more than one tab controller")
    val select = calls.map { it.third }.distinctBy { it.toString() }.singleOrNull() ?: refuseTabs("$where starts its tabs through more than one call")
    val holderClass = classDefByOrNull(holder) ?: refuseTabs("this build has no $holder")
    if (!AccessFlags.PUBLIC.isSet(holderClass.accessFlags)) refuseTabs("the tab holder $holder isn't public")
    val controllerField = holderClass.fields.singleOrNull { it.name == controller.name && it.type == controller.type }
    if (controllerField == null || !AccessFlags.PUBLIC.isSet(controllerField.accessFlags)) refuseTabs("the tab controller ${controller.name} of $holder isn't public")
    val pager = tabPager(select)

    val counters = holderClass.methods.filter { candidate ->
        !AccessFlags.STATIC.isSet(candidate.accessFlags) && AccessFlags.PUBLIC.isSet(candidate.accessFlags) &&
            candidate.returnType == "I" && candidate.parameterTypes.size == 1 &&
            isTabKind(candidate.parameterTypes[0].toString()) &&
            candidate.tabCode().any { it.tabCall()?.let { call -> call.definingClass == LIST && call.name == "indexOf" } == true }
    }
    val counter = counters.singleOrNull() ?: refuseTabs("expected one public method of $holder turning a tab kind into a number, found ${counters.size}")
    val lists = counter.tabCode().mapNotNull { instruction ->
        val field = (instruction as? ReferenceInstruction)?.reference as? FieldReference
        field?.takeIf { instruction.opcode == Opcode.IGET_OBJECT && it.definingClass == holder && it.type == LIST }
    }.distinctBy { it.name }
    val kinds = lists.singleOrNull() ?: refuseTabs("${counter.name} of $holder reads ${lists.size} lists of tabs")
    val kindsField = holderClass.fields.singleOrNull { it.name == kinds.name && it.type == LIST }
    if (kindsField == null || !AccessFlags.PUBLIC.isSet(kindsField.accessFlags)) refuseTabs("the tab list ${kinds.name} of $holder isn't public")
    return SearchTabSites(
        method.definingClass, method.name, method.parameterTypes.map(Any::toString), calls.map { it.first }, kinds,
        ImmutableMethodReference(counter.definingClass, counter.name, counter.parameterTypes, counter.returnType),
        controller, select, pager,
    )
}

/** Whether [instruction] hands the tab in register [tab] to the controller in [controller]: an instance call taking an int and answering nothing. */
private fun Instruction.handsTab(controller: Int, tab: Int): Boolean {
    val target = tabCall() ?: return false
    val invoke = this as? FiveRegisterInstruction ?: return false
    return opcode == Opcode.INVOKE_VIRTUAL && target.returnType == "V" &&
        target.parameterTypes.map(Any::toString) == listOf("I") && invoke.registerCount == 2 &&
        invoke.registerC == controller && invoke.registerD == tab
}

/**
 * 459 checks the controller it read at [at] is set before handing it the tab, as Kotlin does for a
 * lateinit field (`LX/0I8u;->A03` on 386513489): the field's name loaded, an if-nez on the controller
 * jumping to the hand-off, and a fall-through that throws. The hand-off's index, or null without
 * that shape or when the name's load writes over the controller or the tab.
 */
private fun lateinitHandOff(method: Method, code: List<Instruction>, at: Int, controller: Int, tab: Int): Int? {
    var check = at + 1
    while (check < minOf(code.size, at + 3) && code[check].opcode in NAME_LOADS) {
        if ((code[check] as OneRegisterInstruction).registerA in setOf(controller, tab)) return null
        check++
    }
    if (check >= code.size || code[check].opcode != Opcode.IF_NEZ || (code[check] as OneRegisterInstruction).registerA != controller) return null
    val throws = (check + 1 until minOf(code.size, check + 6)).firstOrNull { code[it].opcode == Opcode.THROW } ?: return null
    if ((check + 1 until throws).any { code[it] is OffsetInstruction || code[it].opcode in TAB_ENDS }) return null
    val handOff = ControlFlow.of(method.readOnly()).normal[check].singleOrNull { it != check + 1 } ?: return null
    return handOff.takeIf { code[it].handsTab(controller, tab) }
}

private val NAME_LOADS = setOf(Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO)
private val TAB_ENDS = setOf(Opcode.RETURN, Opcode.RETURN_VOID, Opcode.RETURN_OBJECT, Opcode.RETURN_WIDE)

/**
 * The tab controller's read of its pager: the one method without parameters answering a ViewPager
 * that [select], the controller's call showing a tab, reads it through. 457's HTt and 458's HSb both
 * read it through A0L before setting the pager's item. Both have to be public for the reader to call.
 */
private fun BytecodePatchContext.tabPager(select: MethodReference): MethodReference {
    val owner = classDefByOrNull(select.definingClass) ?: refuseTabs("this build has no ${select.definingClass}")
    if (!AccessFlags.PUBLIC.isSet(owner.accessFlags)) refuseTabs("the tab controller ${owner.type} isn't public")
    val shows = owner.methods.singleOrNull {
        it.name == select.name && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("I")
    } ?: refuseTabs("${owner.type} doesn't declare ${select.name}")
    if (!AccessFlags.PUBLIC.isSet(shows.accessFlags) || AccessFlags.STATIC.isSet(shows.accessFlags)) {
        refuseTabs("${owner.type}->${select.name} isn't a public instance method")
    }
    val reads = shows.tabCode().mapNotNull { instruction ->
        instruction.tabCall()?.takeIf {
            instruction.opcode == Opcode.INVOKE_VIRTUAL && it.parameterTypes.isEmpty() && it.returnType == VIEW_PAGER
        }
    }.distinctBy { it.toString() }
    val read = reads.singleOrNull() ?: refuseTabs("${owner.type}->${select.name} reads ${reads.size} pagers")
    val readOwner = classDefByOrNull(read.definingClass) ?: refuseTabs("this build has no ${read.definingClass}")
    val getter = readOwner.methods.singleOrNull { it.name == read.name && it.parameterTypes.isEmpty() && it.returnType == VIEW_PAGER }
    if (getter == null || !AccessFlags.PUBLIC.isSet(getter.accessFlags) || !AccessFlags.PUBLIC.isSet(readOwner.accessFlags)) {
        refuseTabs("${read.definingClass}->${read.name} isn't public")
    }
    val pagerClass = classDefByOrNull(VIEW_PAGER) ?: refuseTabs("this build has no $VIEW_PAGER")
    val current = pagerClass.methods.singleOrNull { it.name == "getCurrentItem" && it.parameterTypes.isEmpty() && it.returnType == "I" }
    if (current == null || !AccessFlags.PUBLIC.isSet(current.accessFlags)) refuseTabs("$VIEW_PAGER has no public getCurrentItem")
    return ImmutableMethodReference(read.definingClass, read.name, emptyList(), VIEW_PAGER)
}

/**
 * Hands the tab each read starts the search results on to [START_TAB] with the tab's holder, right
 * after the read, and starts on the tab it answers. Instagram's branches onto the controller's read
 * (the tab you left the screen on, or no arguments) still land past the hook. Fills the reader's
 * stubs with the holder's list of tab kinds and its own kind-to-number method, the controller's
 * pager, and its call showing a tab. The extension shows Accounts through that call once the pager
 * has laid out its pages: started on it, 458 told the screen it was on a tab whose page didn't exist
 * yet and crashed (#1079).
 */
internal fun BytecodePatchContext.openAccountsFirst(found: SearchTabSites) {
    val method = mutableClassDefBy(found.type).methods.single {
        it.name == found.name && it.parameterTypes.map(Any::toString) == found.parameters
    }
    // From the last site back, so each index still points where it did.
    for (site in found.sites.sortedByDescending { it.index }) {
        method.addInstructions(
            site.index,
            """
                invoke-static { v${site.tabRegister}, v${site.holderRegister} }, $START_TAB
                move-result v${site.tabRegister}
            """,
        )
    }
    val reader = mutableClassDefBy(SEARCH_TAB_READER).methods
    fun stub(name: String, returns: String, vararg parameters: String) = reader.singleOrNull {
        it.name == name && it.returnType == returns && AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(Any::toString) == parameters.toList()
    } ?: refuseTabs("$SEARCH_TAB_READER has no static $name")
    val kindType = found.index.parameterTypes[0].toString()
    stub("kinds", LIST, OBJECT).addInstructions(
        0,
        """
            check-cast p0, ${found.kinds.definingClass}
            iget-object p0, p0, ${found.kinds.definingClass}->${found.kinds.name}:${found.kinds.type}
            return-object p0
        """,
    )
    stub("index", "I", OBJECT, OBJECT).addInstructions(
        0,
        """
            check-cast p0, ${found.index.definingClass}
            check-cast p1, $kindType
            invoke-virtual { p0, p1 }, ${found.index}
            move-result p0
            return p0
        """,
    )
    val holder = found.controller.definingClass
    stub("pager", OBJECT, OBJECT).addInstructions(
        0,
        """
            check-cast p0, $holder
            iget-object p0, p0, $holder->${found.controller.name}:${found.controller.type}
            invoke-virtual { p0 }, ${found.pager}
            move-result-object p0
            return-object p0
        """,
    )
    stub("current", "I", OBJECT).addInstructions(
        0,
        """
            check-cast p0, $holder
            iget-object p0, p0, $holder->${found.controller.name}:${found.controller.type}
            invoke-virtual { p0 }, ${found.pager}
            move-result-object p0
            invoke-virtual { p0 }, $CURRENT_ITEM
            move-result p0
            return p0
        """,
    )
    stub("select", "V", OBJECT, "I").addInstructions(
        0,
        """
            check-cast p0, $holder
            iget-object p0, p0, $holder->${found.controller.name}:${found.controller.type}
            invoke-virtual { p0, p1 }, ${found.select}
            return-void
        """,
    )
}

/**
 * Finds the search tab sites and answers the step that hooks them, or null after the patch log says
 * why when this build can't be read. Open Accounts first in search results then does nothing, and the
 * rest of the patch goes in as before.
 */
internal fun BytecodePatchContext.searchTabsStep(): (() -> Unit)? = try {
    val found = findSearchTabs()
    val step: () -> Unit = { openAccountsFirst(found) }
    step
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. Open Accounts first in search results stays off on this build.")
    null
}

/** Each read of [STARTING_TAB] from a Bundle in [method]: the getInt's index and the register its number lands in. */
private fun BytecodePatchContext.startTabReads(method: Method): List<Pair<Int, Int>> {
    val code = method.tabCode()
    return code.indices.filter { stringLoadedAt(code, it) == STARTING_TAB }.mapNotNull { key ->
        val get = (key + 1..minOf(code.size - 1, key + 3)).firstOrNull { at ->
            val call = code[at].tabCall()
            call != null && call.name == "getInt" && call.returnType == "I" &&
                call.parameterTypes.map(Any::toString) == listOf("Ljava/lang/String;") &&
                (call.definingClass == "Landroid/os/BaseBundle;" || call.definingClass == "Landroid/os/Bundle;")
        } ?: return@mapNotNull null
        val result = code.getOrNull(get + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT } ?: return@mapNotNull null
        get to (result as OneRegisterInstruction).registerA
    }
}

/** Whether [type] is a public enum class whose values include [ACCOUNTS_TAB]. */
private fun BytecodePatchContext.isTabKind(type: String): Boolean {
    val kind = classDefByOrNull(type) ?: return false
    if (kind.superclass != "Ljava/lang/Enum;" || !AccessFlags.PUBLIC.isSet(kind.accessFlags)) return false
    return kind.methods.any { it.name == "<clinit>" && loadsString(it, ACCOUNTS_TAB) }
}

private fun refuseTabs(detail: String): Nothing = throw PatchException("Hide the Explore grid: $detail")
private fun Method.tabCode(): List<Instruction> = readOnly().implementation?.instructions?.toList() ?: emptyList()
private fun Instruction.tabCall(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
