/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.metaai

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patches.instagram.feed.emptiedPageHeaderPatch
import app.morphe.patches.instagram.feed.filterParsedFeedItems
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.originalName
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.misc.flags.FlagRead
import app.morphe.patches.instagram.misc.flags.answerFlagReads
import app.morphe.patches.instagram.misc.flags.findFlagReads
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.Reference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Hide Meta AI"
private const val META_AI = "$EXTENSION_PACKAGE/metaai/MetaAi;"
internal const val SEARCH_FLAG = "$META_AI->searchFlag(I)Z"
internal const val META_AI_FILTER = "$META_AI->filter(Ljava/lang/Object;)Ljava/lang/Object;"
internal const val FOLLOW_UP_STUB = "$META_AI->followUpStub(Landroid/view/View;)Landroid/view/View;"

/** Two strings only the search results page's bottom bar setup holds (0U7F.A07 on 386614099). */
internal val FOLLOW_UP_SETUP = listOf("keyboardHeightChangeDetector", "bottomSearchSuggestionPillsHelper")
private const val FIND_VIEW = "Landroid/view/View;->findViewById(I)Landroid/view/View;"
private const val REQUIRE_VIEW = "Landroid/view/View;->requireViewById(I)Landroid/view/View;"
private const val INFLATE = "Landroid/view/ViewStub;->inflate()Landroid/view/View;"
private const val VIEW_STUB = "Landroid/view/ViewStub;"

/**
 * How far after the null test of the bar's stub the helper inflating it may come: 386614098 puts one
 * call between them (0RIN.A0G and its move-result).
 */
private const val INFLATE_WITHIN = 4

private const val VIEW = "Landroid/view/View;"

/**
 * The server flags the search switch answers off on Instagram 460. Three decide whether a search bar
 * offers Meta AI: the Search tab's, which also covers its results and Meta AI's answers there, the
 * messages inbox's "ask Meta AI" bar, and the Meta AI ring at the end of the inbox's bar. The fourth
 * puts a Meta AI chats ("hatch") button in Home's top bar when the server's list has no messages
 * button, and the same item in the bar's settings list.
 */
// 460 moved them from 459's 0x81061000111d2a, 0x8103cc00060fb0, 0x8103ca001b0fa6 and 0x8115340001781b.
internal val SEARCH_FLAGS = listOf(0x81060500111cd9L, 0x8103c600060f6cL, 0x8103c4001b0f62L, 0x8114ee00017803L)

/** The Search tab's flag, which the search results page reads too (#152). */
internal val RESULTS_FLAG = SEARCH_FLAGS[0]

/** The search results page's two fragments, by the names Instagram's build keeps for them. */
internal val RESULTS_PAGES = listOf("BaseSerpGridFragment", "CompositeSerpTabbedFragment")

/** The name of the search results' own feed, which the results' content holds and the rest of the app doesn't. */
internal const val RESULTS_CONTENT = "top_serp"

/** What the results page's row builder keys Meta AI's summary rows with. It names neither fragment. */
internal const val SUMMARY_ROWS = "hcm_sources_"

/** Meta AI's feed item kinds: Vibes videos, Meta AI chats and Imagine pictures of you. */
internal val META_AI_UNITS = listOf("VIBES_IN_FEED_UNIT", "HATCH_IMMERSIVE_IN_FEED_UNIT", "MEMU_IN_FEED_UNIT")

@Suppress("unused")
val hideMetaAiPatch = patch(
    name = "Hide Meta AI",
    description = "Removes Meta AI from Instagram's search bars, messages, home top bar, reels menus, share sheet, " +
        "stories and feed, and its restyle credits from stories and reels. Each part has its own switch. " +
        "The search one and the Meta AI posts one start on, the rest start off. Change them in HushGram " +
        "settings > Meta AI.",
) {
    category("Interface")
    dependsOn(settingsPatch, instagramExtensionPatch, emptiedPageHeaderPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        // Every read is found and checked, and SettingsStatus is confirmed to carry the switch's
        // method, before any hook changes an instruction.
        requireStatusMethod("metaAi")
        val reads = searchFlagSites(findSearchFlagReads())
        val followUpStub = findFollowUpBarStub()
        val summaryRows = findSummaryRows()
        val composer = findComposerButtonVisibility()
        val inbox = findOptionalInboxRow()
        val about = findAboutSummaryCalls()
        val askBox = findAskMetaAiBox()
        val shareTarget = findShareTargetCheck()
        val museRecipient = findMuseRecipientSetter()
        val museBanner = findMuseBannerBuilder()
        val museCard = findQuickPromotionBuilder()
        val museButton = findMuseButtonTest()
        val blend = findBlendVisibilityCheck()
        val storyCredit = findStoryCreditCheck()
        val restyleByline = findRestyleBylineGate()
        val restylePill = findRestylePillCheck()
        filterParsedFeedItems(PATCH, META_AI_FILTER, META_AI_UNITS)
        answerSearchFlagReads(reads)
        dropFollowUpBarStub(followUpStub)
        foldSummaryRows(summaryRows)
        holdComposerButtons(composer)
        holdOptionalInboxRow(inbox)
        dropAboutSummary(about)
        holdAskMetaAiBox(askBox)
        holdShareTarget(shareTarget)
        holdMuseRecipient(museRecipient)
        holdMuseBanner(museBanner)
        holdQuickPromotion(museCard)
        holdMuseButton(museButton)
        holdBlendButton(blend)
        holdStoryCredit(storyCredit)
        holdRestyleByline(restyleByline)
        holdRestylePill(restylePill)
        enableStatus("metaAi")
    }
}

/**
 * Every place the app loads one of [SEARCH_FLAGS] and reads it as a boolean (see [findFlagReads]).
 * Fails when a flag is never read, or is loaded for any other use.
 */
internal fun findSearchFlagReads(): List<FlagRead> = findFlagReads(PATCH, SEARCH_FLAGS)

/**
 * Where the switch answers [reads] (#152). [RESULTS_FLAG]'s read sits in a static wrapper that hands
 * the answer straight back, called from many places, and the search results page is among them.
 * The page builds its rows from that answer and opens a tapped reel by its row's place in the list
 * the server sent, so with Meta AI's rows left out, a reel past them opened another one. So the
 * page keeps Instagram's answer, and everything else that reads it, the Search tab's bar and Home's
 * included, gets the switch's.
 *
 * Each call of the wrapper whose answer is kept is a site, as is a read of the flag outside a
 * wrapper. A site is on the results page when its class is one of [RESULTS_PAGES] or names either
 * one's type anywhere, or its method loads [SUMMARY_ROWS] (the row builder), held or pooled. The other flags'
 * reads are answered where they are. Fails when either fragment doesn't read the flag, the row
 * builder doesn't, or nothing off the page does.
 *
 * The results' content keeps Instagram's answer too ([resultsContent]), #1068: the results'
 * view model and the settings the results request is built with read the flag as well, and with
 * those answered off while the page kept its answer, the page laid out Meta AI's summary while its
 * sections were built without it, so a topic search showed only the Accounts row and the summary
 * card.
 */
internal fun searchFlagSites(reads: List<FlagRead>): List<FlagRead> {
    val (results, others) = reads.partition { it.flag == RESULTS_FLAG }
    val sites = results.flatMap { read -> if (handsBack(read)) wrapperCalls(read) else listOf(read) }
    val callers = sites.map { it.type }.distinct().map { classDefBy(it) }
    val pages = callers.filter { it.originalName() in RESULTS_PAGES }.map { it.type }.toSet()
    if (pages.size != RESULTS_PAGES.size) {
        refuse("${pages.size} of the search results page's ${RESULTS_PAGES.size} fragments read ${RESULTS_FLAG.toString(16)}")
    }
    val onPage = callers.filter { it.type in pages || it.names(pages) }.map { it.type }.toSet()
    fun buildsRows(site: FlagRead): Boolean {
        val code = methodOf(site).implementation?.instructions?.toList().orEmpty()
        return code.indices.any { stringLoadedAt(code, it) == SUMMARY_ROWS }
    }
    val content = resultsContent(sites)
    val (kept, answered) = sites.partition { it.type in onPage || buildsRows(it) || it in content }
    if (kept.none(::buildsRows)) refuse("the search results page's row builder doesn't read ${RESULTS_FLAG.toString(16)}")
    if (answered.isEmpty()) refuse("only the search results page reads ${RESULTS_FLAG.toString(16)}")
    return others + answered
}

/**
 * The [sites] that are the search results' content: in a class that loads [RESULTS_CONTENT], held or
 * pooled, or a method such a class calls, and so on from each class found, until no more turn up.
 * The results request's settings are read through a call from the request's own class, which
 * holds the feed's name, rather than in a class holding it.
 */
private fun resultsContent(sites: List<FlagRead>): Set<FlagRead> {
    val content = classesLoadingString(RESULTS_CONTENT).mapTo(HashSet()) { it.type }
    val found = HashSet<FlagRead>()
    var grew = true
    while (grew) {
        grew = false
        for (site in sites) {
            if (site in found) continue
            val inContent = site.type in content ||
                classesCalling(site.type, site.name, site.parameters, site.returnType).any { it.type in content }
            if (!inContent) continue
            found += site
            content += site.type
            grew = true
        }
    }
    return found
}

/** Passes each site's answer through MetaAi.searchFlag, right after its move-result. */
internal fun answerSearchFlagReads(reads: List<FlagRead>) = answerFlagReads(reads, SEARCH_FLAG)

private fun methodOf(read: FlagRead): Method = classDefBy(read.type).methods.single {
    it.name == read.name && it.returnType == read.returnType && it.parameterTypes.map(CharSequence::toString) == read.parameters
}

/** Whether [read] is a static method's, which returns the answer right after reading it. */
private fun handsBack(read: FlagRead): Boolean {
    val method = methodOf(read)
    val next = method.implementation!!.instructions.toList().getOrNull(read.moveResult + 1)
    return AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "Z" &&
        next?.opcode == Opcode.RETURN && (next as OneRegisterInstruction).registerA == read.register
}

/**
 * Each call of [read]'s method outside the extension whose answer is kept, as a read of
 * [read]'s flag at the call's move-result. Fails when nothing calls it.
 */
private fun wrapperCalls(read: FlagRead): List<FlagRead> {
    val calls = mutableListOf<FlagRead>()
    classesCalling(read.type, read.name).forEach { classDef ->
        classDef.methods.forEach { method ->
            val code = method.readOnly().implementation?.instructions?.toList() ?: return@forEach
            code.forEachIndexed { index, instruction ->
                val call = instruction.methodReference() ?: return@forEachIndexed
                if (instruction.opcode != Opcode.INVOKE_STATIC && instruction.opcode != Opcode.INVOKE_STATIC_RANGE) return@forEachIndexed
                if (call.definingClass != read.type || call.name != read.name || call.returnType != read.returnType ||
                    call.parameterTypes.map(CharSequence::toString) != read.parameters
                ) {
                    return@forEachIndexed
                }
                val result = code.getOrNull(index + 1)
                if (result?.opcode != Opcode.MOVE_RESULT) return@forEachIndexed
                calls += FlagRead(
                    read.flag, classDef.type, method.name, method.parameterTypes.map(CharSequence::toString), method.returnType,
                    index + 1, (result as OneRegisterInstruction).registerA,
                )
            }
        }
    }
    if (calls.isEmpty()) refuse("nothing uses ${read.type}->${read.name}'s answer for ${read.flag.toString(16)}")
    return calls
}

/** Whether this class names any of [types]: as its superclass, a field's, in a signature or in its code. */
private fun ClassDef.names(types: Set<String>): Boolean =
    superclass in types || fields.any { it.type in types } || methods.any { method ->
        method.returnType in types || method.parameterTypes.any { it.toString() in types } ||
            method.implementation?.instructions?.any { (it as? ReferenceInstruction)?.reference?.names(types) == true } == true
    }

private fun Reference.names(types: Set<String>): Boolean = when (this) {
    is TypeReference -> type in types
    is FieldReference -> definingClass in types || type in types
    is MethodReference -> definingClass in types || returnType in types || parameterTypes.any { it.toString() in types }
    else -> false
}

/** A value one of the hooks passes through: the method, and the index and register of the instruction that last sets it. */
internal class HookSite(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val returnType: String,
    val moveResult: Int,
    val register: Int,
)

/** Whether this sets [register], a wide value's second half included. */
private fun Instruction.writes(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val first = (this as? OneRegisterInstruction)?.registerA ?: return false
    return first == register || (opcode.setsWideRegister() && first + 1 == register)
}

/** The search results page's bottom bar setup: the one method holding [FOLLOW_UP_SETUP]. */
private fun followUpSetup(): Pair<ClassDef, Method> {
    val setups = mutableListOf<Pair<ClassDef, Method>>()
    classesHolding(*FOLLOW_UP_SETUP.toTypedArray()).forEach { classDef ->
        classDef.methods.forEach { method ->
            if (method.strings().containsAll(FOLLOW_UP_SETUP)) setups += classDef to method
        }
    }
    return setups.singleOrNull()
        ?: refuse("${setups.size} methods hold ${FOLLOW_UP_SETUP.joinToString(" and ")}, not one")
}

/**
 * Where the search results page's bottom bar setup (the one method holding [FOLLOW_UP_SETUP])
 * finds the "Ask a follow-up…" bar's stub, before it inflates it. The page looks the stub
 * up in its own view with a findViewById (the bottom bar's id, or the floating bar's in the
 * floating design), tests the answer for null, and only then hands the same view and id to a
 * static (View, int) helper answering a View (0248.A05 on 386614098), which looks the stub up again
 * and inflates it. A null
 * at the test skips the helper and takes the path for a bar set up earlier, which reads the bar
 * back, none on a new page, and checks it for null, as does every later use of the bar, its search
 * field and its buttons. So the page is built without the bar, and without the topic pills, which
 * are looked up inside it. The rest of the page, its header with Back and the query included, is
 * set up elsewhere.
 *
 * The site is that findViewById's move-result: the only findViewById in the method whose answer
 * is tested for null right away and whose view and id go, unchanged, to such a helper within
 * [INFLATE_WITHIN] instructions of the test. The helper's own steps can stand in its place (386614099):
 * the same view and id asked for again, cast to a stub and inflated. The setup also inflates two
 * ViewSwitcher stubs, neither lookup tested for null right after it, so on every 460 build the bar's
 * stub is the only one found this way. Nothing may jump to the test, or the hook would be skipped on
 * that path.
 */
internal fun findFollowUpBarStub(): HookSite {
    val (classDef, method) = followUpSetup()
    val where = "${classDef.type}->${method.name}"
    val code = method.implementation!!.instructions.toList()
    fun inflates(index: Int): Boolean {
        val call = code[index].methodReference() ?: return false
        return (code[index].opcode == Opcode.INVOKE_STATIC || code[index].opcode == Opcode.INVOKE_STATIC_RANGE) &&
            call.returnType == VIEW && call.parameterTypes.map(CharSequence::toString) == listOf(VIEW, "I")
    }
    fun inflateAt(find: Int): Int? {
        val result = code.getOrNull(find + 1)
        val test = code.getOrNull(find + 2)
        val searched = code[find].arguments()
        if (code[find].methodReference()?.toString() != FIND_VIEW || searched.size != 2) return null
        if (result?.opcode != Opcode.MOVE_RESULT_OBJECT || test?.opcode != Opcode.IF_EQZ) return null
        if ((test as OneRegisterInstruction).registerA != (result as OneRegisterInstruction).registerA) return null
        val inflate = (find + 3..minOf(code.lastIndex, find + 2 + INFLATE_WITHIN)).firstOrNull { inflates(it) }
        if (inflate != null) {
            if (code[inflate].arguments() != searched || (find + 3 until inflate).any { at -> searched.any { code[at].writes(it) } }) return null
            return inflate
        }
        // 460 puts the helper's own steps here (0U7F.A07 on 386614099): the stub looked up again, cast and inflated.
        val again = (find + 3..minOf(code.lastIndex, find + 2 + INFLATE_WITHIN))
            .firstOrNull { code[it].methodReference()?.toString() == REQUIRE_VIEW } ?: return null
        if (code[again].arguments() != searched || (find + 3 until again).any { at -> searched.any { code[at].writes(it) } }) return null
        val stub = (code.getOrNull(again + 1) as? OneRegisterInstruction)
            ?.takeIf { code[again + 1].opcode == Opcode.MOVE_RESULT_OBJECT }?.registerA ?: return null
        val cast = code.getOrNull(again + 2)
        if (cast?.opcode != Opcode.CHECK_CAST || (cast as ReferenceInstruction).reference.toString() != VIEW_STUB ||
            (cast as OneRegisterInstruction).registerA != stub
        ) return null
        return (again + 3).takeIf { code.getOrNull(it)?.methodReference()?.toString() == INFLATE && code[it].arguments() == listOf(stub) }
    }
    val finds = code.indices.filter { inflateAt(it) != null }
    val find = finds.singleOrNull() ?: refuse("$where finds and inflates a stub of its page ${finds.size} times, not once")
    val flow = ControlFlow.of(method)
    val jumpedTo = code.indices.any { from ->
        (flow.normal[from].filter { it != from + 1 } + flow.exceptional[from]).contains(find + 2)
    }
    if (jumpedTo) refuse("$where jumps to the test of the bar's stub")
    return HookSite(
        classDef.type, method.name, method.parameterTypes.map(CharSequence::toString), method.returnType,
        find + 1, (code[find + 1] as OneRegisterInstruction).registerA,
    )
}

/**
 * Passes the bar's stub through MetaAi.followUpStub, right after its move-result. A site that
 * moved since it was found fails the patch rather than hooking another instruction.
 */
internal fun dropFollowUpBarStub(stub: HookSite) {
    val code = mutableClassDefBy(stub.type).methods.single {
        it.name == stub.name && it.returnType == stub.returnType && it.parameterTypes.map(CharSequence::toString) == stub.parameters
    }.implementation!!.instructions.toList()
    val result = code.getOrNull(stub.moveResult)
    val find = code.getOrNull(stub.moveResult - 1)
    if (result?.opcode != Opcode.MOVE_RESULT_OBJECT || (result as OneRegisterInstruction).registerA != stub.register ||
        find?.methodReference()?.toString() != FIND_VIEW
    ) {
        refuse("${stub.type}->${stub.name} moved the bar's stub before it was hooked")
    }
    passThrough(stub, FOLLOW_UP_STUB)
}

/** Puts [hook] on [site]'s register right after the instruction that sets it, and the answer back in it. */
internal fun passThrough(site: HookSite, hook: String) {
    val method = mutableClassDefBy(site.type).methods.single {
        it.name == site.name && it.returnType == site.returnType &&
            it.parameterTypes.map(CharSequence::toString) == site.parameters
    }
    method.addInstructions(
        site.moveResult + 1,
        """
            invoke-static/range { v${site.register} .. v${site.register} }, $hook
            move-result-object v${site.register}
        """,
    )
}

private fun Method.strings(): Set<String> = readOnly().implementation?.instructions
    ?.mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }?.toSet() ?: emptySet()

private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

/** The registers an invoke passes, in order. */
private fun Instruction.arguments(): List<Int> = when (this) {
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")
