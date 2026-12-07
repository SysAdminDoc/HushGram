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
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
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

/**
 * Where the screen has just read the tab to start on from its arguments: [index] is the instruction
 * right after the read's move-result (the read of the tab controller off its holder), and the tab's
 * and the holder's registers there.
 */
internal class StartTabSite(val index: Int, val tabRegister: Int, val holderRegister: Int)

/**
 * The search results screen's set-up method, each place in it that has just read the tab to start
 * on from its arguments, and the holder's list of tab kinds and its method turning a kind into a
 * tab's number.
 */
internal class SearchTabSites(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val sites: List<StartTabSite>,
    val kinds: FieldReference,
    val index: MethodReference,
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
        val call = (at + 1 until minOf(code.size, at + 12)).firstOrNull { next ->
            val target = code[next].tabCall() ?: return@firstOrNull false
            val invoke = code[next] as? FiveRegisterInstruction ?: return@firstOrNull false
            code[next].opcode == Opcode.INVOKE_VIRTUAL && target.returnType == "V" &&
                target.parameterTypes.map(Any::toString) == listOf("I") && invoke.registerCount == 2 &&
                invoke.registerC == controller && invoke.registerD == tab
        } ?: refuseTabs("$where hands the tab it read at $get to no tab controller")
        val target = code[call].tabCall()!!
        if (field.type != target.definingClass) refuseTabs("$where reads its tab controller off ${field.type}, not ${target.definingClass}")
        if (tab > 15 || holder > 15) refuseTabs("$where keeps the tab or its holder in v$tab or v$holder, past v15")
        Triple(StartTabSite(at, tab, holder), field.definingClass, target.toString())
    }
    val holder = calls.map { it.second }.distinct().singleOrNull() ?: refuseTabs("$where reads its tabs off more than one holder")
    if (calls.map { it.third }.distinct().size != 1) refuseTabs("$where starts its tabs through more than one call")
    val holderClass = classDefByOrNull(holder) ?: refuseTabs("this build has no $holder")
    if (!AccessFlags.PUBLIC.isSet(holderClass.accessFlags)) refuseTabs("the tab holder $holder isn't public")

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
    )
}

/**
 * Hands the tab each read starts the search results on to [START_TAB] with the tab's holder, right
 * after the read, and starts on the tab it answers. Instagram's branches onto the controller's read
 * (the tab you left the screen on, or no arguments) still land past the hook. Fills the reader's
 * stubs with the holder's list of tab kinds and its own kind-to-number method.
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
