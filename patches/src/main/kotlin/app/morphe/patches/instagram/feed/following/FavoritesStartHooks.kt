/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.following

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.feed.confirm.staticStub
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

private const val FAVORITES_START = "Start Home on Favorites"
internal const val FOLLOWING_FEED_CLASS = "$EXTENSION_PACKAGE/feed/FollowingFeed;"
internal const val FOLLOWING_PAGE = "$FOLLOWING_FEED_CLASS->followingPage(Ljava/lang/Object;Ljava/lang/Object;Landroid/os/Bundle;)Ljava/lang/Object;"
internal const val SHOW_PAGE = "showPage"

/** The argument Home hands its page for the Following feed, naming the feed it shows there: Following or Favorites. */
internal const val PAGE_FOLLOWING_KEY = "main_feed_feed_switcher_following_feed_type"

/** The key that page saves the feed it shows under, and reads back when it's restored. */
internal const val PAGE_SELECTED_KEY = "main_feed_feed_switcher_page_selected_feed_type"

private const val BUNDLE = "Landroid/os/Bundle;"

private fun refuseStart(detail: String): Nothing = throw PatchException("$FAVORITES_START: $detail")

/**
 * Home's page for the Following feed, MainFeedFeedSwitcherPageHostFragment (LX/0c1B on 457):
 * [onCreate], the index of its one store of the feed it shows into [field] and the free local
 * [register] the hook borrows right after it, and [show], its static method showing that feed.
 */
internal class FollowingPage(
    val onCreate: MutableMethod,
    val storeAt: Int,
    val field: FieldReference,
    val register: Int,
    val show: Method,
    private val stub: MutableMethod,
) {
    /**
     * Hands the feed the page settled on through [FOLLOWING_PAGE] right after onCreate stores it,
     * with the page and its saved state, and stores the answer, then fills [SHOW_PAGE] with the
     * page's own switch: store the feed, then show it.
     */
    fun write() {
        val page = field.definingClass
        onCreate.addInstructions(
            storeAt + 1,
            """
                iget-object v$register, p0, $field
                invoke-static { p0, v$register, p1 }, $FOLLOWING_PAGE
                move-result-object v$register
                check-cast v$register, ${field.type}
                iput-object v$register, p0, $field
            """.trimIndent(),
        )
        stub.addInstructions(
            0,
            """
                check-cast p0, $page
                check-cast p1, ${field.type}
                iput-object p1, p0, $field
                invoke-static { p0 }, $page->${show.name}($page)V
                return-void
            """.trimIndent(),
        )
    }
}

/**
 * Finds Home's page for the Following feed: the one class loading both [PAGE_FOLLOWING_KEY] and
 * [PAGE_SELECTED_KEY] with an onCreate(Bundle). Its onCreate stores the feed it shows, a constant
 * of the feed type enum (the one loading [FOR_YOU_FEED]), once into a field of its own, and one
 * static method taking only the page reads that field to show its feed and hide the other. On 457
 * nothing else picks the page's feed: Instagram only ever names Following there. Fails when any of
 * them isn't exactly one, since that's an update the patch hasn't seen.
 */
internal fun BytecodePatchContext.findFollowingPage(): FollowingPage {
    val feedTypes = classesLoadingString(FOR_YOU_FEED).filter { it.superclass == "Ljava/lang/Enum;" }.mapTo(HashSet()) { it.type }
    if (feedTypes.isEmpty()) refuseStart("no enum loads $FOR_YOU_FEED")
    val saving = classesLoadingString(PAGE_SELECTED_KEY).mapTo(HashSet()) { it.type }
    val pages = classesLoadingString(PAGE_FOLLOWING_KEY).filter { page -> page.type in saving && page.methods.any { it.isOnCreate() } }
    val page = pages.singleOrNull()
        ?: refuseStart("expected one page loading $PAGE_FOLLOWING_KEY and $PAGE_SELECTED_KEY, found ${pages.size}")
    val onCreate = mutableClassDefBy(page.type).methods.single { it.isOnCreate() }
    val code = onCreate.implementation!!.instructions.toList()
    val stores = code.indices.filter { at ->
        code[at].opcode == Opcode.IPUT_OBJECT &&
            ((code[at] as ReferenceInstruction).reference as FieldReference).let { it.definingClass == page.type && it.type in feedTypes }
    }
    val storeAt = stores.singleOrNull() ?: refuseStart("${page.type}->onCreate stores its feed ${stores.size} times, expected once")
    val field = (code[storeAt] as ReferenceInstruction).reference as FieldReference
    val register = onCreate.freeLocalsAt(FAVORITES_START, storeAt + 1, 1).first()
    val shows = page.methods.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
            method.parameterTypes.map(CharSequence::toString) == listOf(page.type) &&
            method.implementation?.instructions?.any {
                it.opcode == Opcode.IGET_OBJECT && (it as ReferenceInstruction).reference.toString() == field.toString()
            } == true
    }
    val show = shows.singleOrNull() ?: refuseStart("${page.type} has ${shows.size} static methods showing its feed, expected one")
    // The extension's stub sets the field and calls the method from outside the page's class.
    val declared = page.fields.singleOrNull { it.name == field.name && it.type == field.type }
    if (declared == null || !AccessFlags.PUBLIC.isSet(declared.accessFlags) || !AccessFlags.PUBLIC.isSet(show.accessFlags) ||
        !AccessFlags.PUBLIC.isSet(page.accessFlags)
    ) {
        refuseStart("${page.type}'s feed or its switch isn't public")
    }
    val stub = mutableClassDefBy(FOLLOWING_FEED_CLASS).staticStub(SHOW_PAGE, listOf("Ljava/lang/Object;", "Ljava/lang/Object;"), "V", 2)
        ?: refuseStart("$FOLLOWING_FEED_CLASS has no static $SHOW_PAGE(Object, Object) to fill")
    return FollowingPage(onCreate, storeAt, field, register, show, stub)
}

/**
 * Writes [findFollowingPage]'s hooks, or warns and leaves them out, so Start Home on Favorites
 * still opens Home on Following and every other switch stays. Answers whether they're in.
 */
internal fun BytecodePatchContext.favoritesStartOrWarn(): Boolean = try {
    findFollowingPage().write()
    true
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. Start Home on Favorites opens Home on Following instead.")
    false
}

private fun Method.isOnCreate() =
    name == "onCreate" && returnType == "V" && parameterTypes.map(CharSequence::toString) == listOf(BUNDLE) &&
        !AccessFlags.STATIC.isSet(accessFlags)
