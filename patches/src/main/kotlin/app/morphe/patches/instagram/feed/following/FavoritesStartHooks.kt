/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.following

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.feed.back.enumConstantName
import app.morphe.patches.instagram.feed.confirm.staticStub
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoading
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.util.ControlFlow
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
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
 * Writes [findFollowingPage]'s hooks, or logs a note and leaves them out, so Start Home on Favorites
 * still opens Home on Following and every other switch stays. Answers whether they're in.
 */
internal fun BytecodePatchContext.favoritesStartOrWarn(): Boolean = try {
    findFollowingPage().write()
    true
} catch (refusal: PatchException) {
    patchLog.info("${refusal.message}. Start Home on Favorites opens Home on Following instead.")
    false
}

private fun Method.isOnCreate() =
    name == "onCreate" && returnType == "V" && parameterTypes.map(CharSequence::toString) == listOf(BUNDLE) &&
        !AccessFlags.STATIC.isSet(accessFlags)

private const val FAVORITES_HEADER = "Favorites in Home's header"
internal const val HEADER_ON_FAVORITES = "$FOLLOWING_FEED_CLASS->headerOnFavorites(Ljava/lang/Object;)Z"

/** Home's header, a view Instagram's layouts name, so its class keeps its name across builds. */
internal const val MAIN_FEED_BAR = "Linstagram/features/feed/mainfeed/actionbar/MainFeedActionBar;"

/** The name of the Following feed's constant, the one feed Home's header names with the picker's arrow. */
private const val FOLLOWING_NAME = "FOLLOWING"

private fun refuseHeader(detail: String): Nothing = throw PatchException("$FAVORITES_HEADER: $detail")

/**
 * Where Home's header setup asks whether Home's picker is on Following, the one feed it names there
 * with the picker's arrow (04kV.A08 on 460's 386614099): [method], the index of that test [testAt],
 * the register holding the picker's feed [feed], the index the test goes on to when the feed is
 * Following [following], and a local [free] nothing reads there.
 */
internal class HeaderFollowingTest(
    val method: MutableMethod,
    val testAt: Int,
    val feed: Int,
    val following: Int,
    val free: Int,
) {
    /**
     * Right before the test, asks [HEADER_ON_FAVORITES] with the picker's feed, and a yes goes on as
     * for Following: the header reads the picker's feed again for its name, which is Favorites'.
     */
    fun write() {
        method.addInstructionsWithLabels(
            testAt,
            """
                invoke-static/range { v$feed .. v$feed }, $HEADER_ON_FAVORITES
                move-result v$free
                if-nez v$free, :following
            """,
            ExternalLabel("following", method.getInstruction(following)),
        )
    }
}

/**
 * Finds Home's header setup: the one static method taking [MAIN_FEED_BAR] first and answering
 * nothing that loads [REMEMBERED_FEED_FLAG] and calls [title]'s name method once. The nearest test
 * of two registers before that call compares the feed Home's picker is on, read from a field, with
 * the Following constant of the feed type enum (the one loading [FOR_YOU_FEED]), and when they're
 * equal it runs on to the call, past tests of one register that leave where the test does
 * otherwise. Nothing jumps to the test. Fails when any of it isn't so, since that's an update the
 * patch hasn't seen. Instagram opens a picked Favorites as a page of its own, so this header names
 * no feed but Following and For you (#643).
 */
internal fun BytecodePatchContext.findHeaderFollowingTest(title: TitleLabel): HeaderFollowingTest {
    val feedTypes = classesLoadingString(FOR_YOU_FEED).filter { it.superclass == "Ljava/lang/Enum;" }.associateBy { it.type }
    if (feedTypes.isEmpty()) refuseHeader("no enum loads $FOR_YOU_FEED")
    val name = "${title.type}->${title.name}(ZLjava/lang/String;)V"
    val setups = classesLoading(REMEMBERED_FEED_FLAG).flatMap { classDef ->
        classDef.methods.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                method.parameterTypes.firstOrNull()?.toString() == MAIN_FEED_BAR &&
                method.implementation?.instructions?.count { it.reference() == name } == 1
        }.map { classDef.type to it }
    }
    val (type, found) = setups.singleOrNull()
        ?: refuseHeader("expected one static method taking $MAIN_FEED_BAR that names a feed in Home's header, found ${setups.size}")
    val parameters = found.parameterTypes.map(CharSequence::toString)
    val method = mutableClassDefBy(type).methods.single {
        it.name == found.name && it.returnType == "V" && it.parameterTypes.map(CharSequence::toString) == parameters
    }
    val where = "$type->${method.name}"
    val code = method.implementation!!.instructions.toList()
    val call = code.indexOfFirst { it.reference() == name }
    val testAt = (call - 1 downTo 0).firstOrNull { code[it].opcode == Opcode.IF_EQ || code[it].opcode == Opcode.IF_NE }
        ?: refuseHeader("$where tests no feed before naming one")
    val targets = method.jumpTargets()
    if (testAt in targets) refuseHeader("something in $where jumps to its test of Following")
    val test = code[testAt] as TwoRegisterInstruction
    fun writer(register: Int): Instruction? {
        val at = (testAt - 1 downTo 0).firstOrNull { code[it].writes(register) || code[it] is OffsetInstruction } ?: return null
        if (code[at] is OffsetInstruction || (at + 1..testAt).any { it in targets }) return null
        return code[at]
    }
    val operands = listOf(test.registerA, test.registerB)
    val writers = operands.map(::writer)
    val constants = writers.indices.filter { at ->
        val read = writers[at]?.takeIf { it.opcode == Opcode.SGET_OBJECT }?.field() ?: return@filter false
        feedTypes[read.type]?.let { enumConstantName(it, read) } == FOLLOWING_NAME
    }
    val reads = writers.indices.filter { at ->
        writers[at]?.takeIf { it.opcode == Opcode.IGET_OBJECT }?.field()?.type in feedTypes.keys
    }
    if (constants.size != 1 || reads.size != 1 || constants == reads) {
        refuseHeader("$where doesn't test the picker's feed against Following before naming it")
    }
    val feed = operands[reads.single()]
    val flow = ControlFlow.of(method)
    // A branch's target comes first among where it goes.
    val branch = flow.normal[testAt].first()
    val (following, other) = if (code[testAt].opcode == Opcode.IF_NE) testAt + 1 to branch else branch to testAt + 1
    // From the Following side the code runs on to the name, past tests of one register that leave
    // where the test goes for any other feed: the remembered feed flag's, on 460.
    var at = following
    while (at < call) {
        val step = code[at]
        if (step is OffsetInstruction) {
            val leaves = (step.opcode == Opcode.IF_EQZ || step.opcode == Opcode.IF_NEZ) && flow.normal[at].first() == other
            if (!leaves) refuseHeader("$where doesn't run on to the name from its test of Following")
        } else if (!step.opcode.canContinue()) {
            refuseHeader("$where stops before the name from its test of Following")
        }
        at++
    }
    if (at != call) refuseHeader("$where doesn't run on to the name from its test of Following")
    val free = method.freeLocalsAt(FAVORITES_HEADER, testAt, 1, targets = listOf(following)).single()
    return HeaderFollowingTest(method, testAt, feed, following, free)
}

/**
 * Writes [findHeaderFollowingTest]'s hook, or logs a note and leaves it out, so Home's header keeps the
 * logo over Favorites and every other switch stays. Answers whether it's in.
 */
internal fun BytecodePatchContext.favoritesHeaderOrWarn(title: TitleLabel): Boolean = try {
    findHeaderFollowingTest(title).write()
    true
} catch (refusal: PatchException) {
    patchLog.info("${refusal.message}. Home's header keeps Instagram's logo over Favorites.")
    false
}

private fun Instruction.reference(): String? = (this as? ReferenceInstruction)?.reference?.toString()

private fun Instruction.field(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun Instruction.writes(register: Int): Boolean {
    val written = (this as? OneRegisterInstruction)?.registerA ?: return false
    return opcode.setsRegister() && (written == register || opcode.setsWideRegister() && written + 1 == register)
}
