/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore.recent

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.string
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.uniqueMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val PATCH = "Don't save recent searches"
internal const val RECENT_SEARCHES = "$EXTENSION_PACKAGE/explore/RecentSearches;"
internal const val KEEP = "$RECENT_SEARCHES->keep()Z"

private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"

/** The endpoint search tells about each result you open, which keeps Recent on Instagram's side. */
internal const val REGISTER_RECENT = "fbsearch/register_recent_search_click/"

/** Two lines the recent searches cache logs when it can't write its list, which find its class. */
internal const val RECENT_CACHE = "RecentSearchCache"
internal const val RECENT_CACHE_FAILED = "Error saving recent searches. Clearing results."

/** The cache's add puts the new entry at the top of its list, which its remove doesn't. */
internal const val LIST_ADD_AT = "Ljava/util/List;->add(ILjava/lang/Object;)V"

/**
 * Search's fetcher of suggestions while you type (#1198): the one method loading [OVERFETCHED] asks
 * Instagram for each prefix you type, and compares its query's endpoint with [IG_TYPEAHEAD] to pick
 * how. [LOOK_UP] gets that endpoint first, and a false leaves before anything is asked.
 */
internal const val OVERFETCHED = "OVERFETCHED_KEYWORDS"
internal const val IG_TYPEAHEAD = "fbsearch/ig_typeahead/"
internal const val LOOK_UP = "$RECENT_SEARCHES->lookUp(Ljava/lang/String;)Z"

/** The fetcher, the parameter register holding its query, and the query's String field naming the endpoint. */
internal class TypeaheadFetch(val method: MutableMethod, val query: Int, val endpoint: FieldReference)

/** The method that tells Instagram's servers about a search result you opened. */
internal object RegisterRecentSearchFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf(USER_SESSION, "Ljava/lang/String;", "Ljava/lang/String;", "I"),
    filters = listOf(string(REGISTER_RECENT)),
)

@Suppress("unused")
val dontSaveRecentSearchesPatch = bytecodePatch(
    name = "Don't save recent searches",
    description = "Keeps the accounts and tags you open from search out of your Recent list. Searches already in " +
        "Recent stay until you clear them. Its second switch, Search only when I tap search, keeps what you type " +
        "from going to Instagram letter by letter. Both start off. Turn them on in HushGram settings > Explore. " +
        "Meta can see these.",
    default = true,
) {
    category("Privacy")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("recentSearches")
        val register = uniqueMethod(PATCH, "method holding \"$REGISTER_RECENT\"", RegisterRecentSearchFingerprint)
        val add = findRecentAdd()
        val fetch = findTypeaheadFetch()
        listOf(register, add).forEach { it.askFirst() }
        fetch.askBeforeFetching()
        enableStatus("recentSearches")
    }
}

/**
 * The fetcher of suggestions while you type: the one method loading both [OVERFETCHED] and
 * [IG_TYPEAHEAD], returning nothing, with no switch in it (Redex merges look-alike methods into
 * one that switches on a case, and leaving such a method early would stop the others too). The
 * endpoint is the String field read right before [IG_TYPEAHEAD] is loaded, off the one parameter
 * of that field's class, which the hook reads at entry.
 */
internal fun BytecodePatchContext.findTypeaheadFetch(): TypeaheadFetch {
    val fetchers = classesLoadingString(OVERFETCHED).flatMap { classDef ->
        classDef.methods.filter { loadsString(it, OVERFETCHED) && loadsString(it, IG_TYPEAHEAD) && it.returnType == "V" }
    }
    val found = fetchers.singleOrNull() ?: refuse("expected one method loading \"$OVERFETCHED\" and \"$IG_TYPEAHEAD\", found ${fetchers.size}")
    val code = found.implementation?.instructions?.toList().orEmpty()
    if (code.any { it.opcode == Opcode.PACKED_SWITCH || it.opcode == Opcode.SPARSE_SWITCH }) {
        refuse("${found.definingClass}->${found.name} switches on a case, so leaving it early could stop more than search")
    }
    if (0 in found.jumpTargets()) refuse("something in ${found.definingClass}->${found.name} jumps back to its start")
    val compare = code.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == IG_TYPEAHEAD }
    val endpoint = (compare - 1 downTo 0).asSequence().map { code[it] }
        .firstOrNull { it.opcode == Opcode.IGET_OBJECT }
        ?.let { (it as ReferenceInstruction).reference as FieldReference }
        ?.takeIf { it.type == "Ljava/lang/String;" }
        ?: refuse("${found.definingClass}->${found.name} reads no String field before \"$IG_TYPEAHEAD\"")
    val holders = found.parameterTypes.map(CharSequence::toString).withIndex().filter { it.value == endpoint.definingClass }
    val holder = holders.singleOrNull() ?: refuse("expected one parameter of ${endpoint.definingClass} in ${found.name}, found ${holders.size}")
    val query = found.parameterRegisterNumber(holder.index)
    if (query > 15) refuse("${found.name}'s query sits in v$query, past what an iget can name")
    val method = mutableClassDefBy(found.definingClass).methods.single { it.toString() == found.toString() }
    return TypeaheadFetch(method, query, endpoint)
}

/**
 * Puts [LOOK_UP] first with the endpoint the query names: on a false the fetcher returns before
 * asking Instagram anything. It returns nothing, so leaving early needs no answer.
 */
internal fun TypeaheadFetch.askBeforeFetching() {
    val free = method.freeLocalsAt(PATCH, 0, 1).single()
    method.addInstructionsWithLabels(
        0,
        """
            iget-object v$free, v$query, $endpoint
            invoke-static { v$free }, $LOOK_UP
            move-result v$free
            if-nez v$free, :fetch
            return-void
        """,
        ExternalLabel("fetch", method.getInstruction(0)),
    )
}

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * The recent searches cache's add: in the one class holding [RECENT_CACHE] and
 * [RECENT_CACHE_FAILED], the one instance method taking an object and returning nothing that
 * calls [LIST_ADD_AT].
 */
internal fun BytecodePatchContext.findRecentAdd(): MutableMethod {
    val caches = classesHolding(RECENT_CACHE, RECENT_CACHE_FAILED)
    val cache = caches.singleOrNull() ?: refuse("expected one class holding \"$RECENT_CACHE\", found ${caches.size}")
    val adds = cache.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
            method.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Object;") && method.callsListAddAt()
    }
    val add = adds.singleOrNull() ?: refuse("expected one add in ${cache.type}, found ${adds.size}")
    return mutableClassDefBy(cache.type).methods.single {
        it.name == add.name && it.returnType == "V" && it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Object;")
    }
}

/**
 * Puts [KEEP] first: on a false the method returns before doing anything, so nothing is saved or
 * sent. Both methods return nothing, so leaving early needs no answer.
 */
internal fun MutableMethod.askFirst() {
    val free = freeLocalsAt(PATCH, 0, 1).single()
    addInstructionsWithLabels(
        0,
        """
            invoke-static { }, $KEEP
            move-result v$free
            if-nez v$free, :keep
            return-void
        """,
        ExternalLabel("keep", getInstruction(0)),
    )
}

private fun Method.callsListAddAt(): Boolean = readOnly().implementation?.instructions?.any {
    ((it as? ReferenceInstruction)?.reference as? MethodReference)?.toString() == LIST_ADD_AT
} == true
