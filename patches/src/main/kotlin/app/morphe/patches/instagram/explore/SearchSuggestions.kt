/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patches.instagram.feed.requireOneKindField
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.settings.EXTENSION_ROOT
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Hide the Explore grid"

internal const val SEARCH_SUGGESTIONS = "$EXTENSION_PACKAGE/explore/SearchSuggestions;"
internal const val NULL_STATE_ITEMS = "$SEARCH_SUGGESTIONS->items(Ljava/util/List;)Ljava/util/List;"

/**
 * The analytics name of the Suggested for you accounts under the search bar before you type, and
 * the name of their follow chaining unit. Only the builder of that screen loads both.
 */
internal const val NULL_STATE_SUGGESTED = "null_state_suggested_users"
internal const val FOLLOW_CHAINING_UNIT = "search_follow_chaining_unit"

/** The Show more row of recent searches, which the builder draws. */
internal const val SHOW_MORE_RECENTS = "show_more_recents"

/**
 * The kinds of item the builder groups by, which the extension reads by name: recent searches, and
 * the suggested accounts it drops.
 */
internal val SEARCH_ITEM_KINDS = listOf("RECENTS", "SUGGESTED_USERS")

private const val LIST = "Ljava/util/List;"

/**
 * Instagram's static builder of what shows under the search bar before you type, with the register
 * of the list of items it's handed and those items' class.
 */
internal class SearchSuggestionSites(
    val builderType: String,
    val builderName: String,
    val builderParameters: List<String>,
    val itemsRegister: Int,
    val itemType: String,
)

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * Finds the builder: the one method loading [NULL_STATE_SUGGESTED], [FOLLOW_CHAINING_UNIT] and
 * [SHOW_MORE_RECENTS] that answers something and takes one list. It builds the screen out of that
 * list's items, and the items' class is the one class it casts to with an enum field naming
 * [SEARCH_ITEM_KINDS]. The builder is static, since the hook counts its list's parameter register,
 * and nothing jumps back to its start. Fails before anything changes when any of it isn't so, since
 * that's an update this patch hasn't seen.
 */
internal fun findSearchSuggestions(): SearchSuggestionSites {
    val holders = classesLoadingString(NULL_STATE_SUGGESTED).flatMap { classDef ->
        classDef.methods.filter { loadsString(it, NULL_STATE_SUGGESTED) && loadsString(it, FOLLOW_CHAINING_UNIT) }
    }
    val builders = holders.filter { it.returnType != "V" && loadsString(it, SHOW_MORE_RECENTS) && it.parameters().count { type -> type == LIST } == 1 }
    val builder = builders.singleOrNull()
        ?: refuse("expected one builder of the search screen taking a list and holding $SHOW_MORE_RECENTS, found ${builders.size}")
    val where = "${builder.definingClass}->${builder.name}"
    if (!AccessFlags.STATIC.isSet(builder.accessFlags)) refuse("$where isn't static")
    if (0 in builder.jumpTargets()) refuse("something in $where jumps back to its start")

    val casts = builder.implementation?.instructions?.toList().orEmpty()
        .filter { it.opcode == Opcode.CHECK_CAST }
        .map { ((it as ReferenceInstruction).reference as TypeReference).type }
        .distinct()
    val items = casts.filter { type -> !type.startsWith(EXTENSION_ROOT) && namesSuggestedUsers(type) }
    val itemType = items.singleOrNull()
        ?: refuse("expected the search screen's builder to cast to one class with a kind naming SUGGESTED_USERS, found $items")
    requireOneKindField(PATCH, itemType, SEARCH_ITEM_KINDS)

    return SearchSuggestionSites(
        builder.definingClass, builder.name, builder.parameters(),
        builder.parameterRegisterNumber(builder.parameters().indexOf(LIST)), itemType,
    )
}

/**
 * The screen's builder starts by passing its list of items through [NULL_STATE_ITEMS], which hands
 * back the list without the suggested accounts while the switch is on. Without them the builder
 * draws no Suggested for you header or See all row either, since it draws those for a group of
 * suggested accounts only.
 */
internal fun hideSearchSuggestions(sites: SearchSuggestionSites) {
    val builder = mutableClassDefBy(sites.builderType).methods.single {
        it.name == sites.builderName && it.parameterTypes.map(CharSequence::toString) == sites.builderParameters
    }
    builder.addInstructions(
        0,
        """
            invoke-static/range { v${sites.itemsRegister} .. v${sites.itemsRegister} }, $NULL_STATE_ITEMS
            move-result-object v${sites.itemsRegister}
        """,
    )
}

/** Whether [type] has an instance field of an enum whose setup names SUGGESTED_USERS. */
private fun namesSuggestedUsers(type: String): Boolean {
    val classDef = classDefByOrNull(type) ?: return false
    return classDef.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.any { field ->
        val enum = classDefByOrNull(field.type)?.takeIf { it.superclass == "Ljava/lang/Enum;" } ?: return@any false
        enum.methods.filter { it.name == "<clinit>" }.any { setup ->
            setup.implementation?.instructions?.toList().orEmpty().any {
                ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "SUGGESTED_USERS"
            }
        }
    }
}

private fun Method.parameters(): List<String> = parameterTypes.map(CharSequence::toString)
