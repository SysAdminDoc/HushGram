/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.following

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.removeInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.flags.FlagRead
import app.morphe.patches.instagram.misc.flags.answerFlagReads
import app.morphe.patches.instagram.misc.flags.findFlagReads
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val PATCH = "Start Home on Following"
internal const val FEED_FLAG = "$EXTENSION_PACKAGE/feed/FollowingFeed;->flag(I)Z"
internal const val SAVED_FEED = "$EXTENSION_PACKAGE/feed/FollowingFeed;->saved(Ljava/lang/String;)Ljava/lang/String;"
internal const val LIMIT_PICKER = "$EXTENSION_PACKAGE/feed/FollowingFeed;->limitPicker(Ljava/util/List;)V"
internal const val KEEP_LOGO = "$EXTENSION_PACKAGE/feed/FollowingFeed;->keepLogo(Ljava/lang/Object;ILjava/lang/String;)I"
internal const val PICKED_FEED = "$EXTENSION_PACKAGE/feed/FollowingFeed;->picked(Ljava/lang/Object;)Ljava/lang/Object;"
internal const val SAVED_FEED_WINS = "$EXTENSION_PACKAGE/feed/FollowingFeed;->savedFeedWins(Ljava/lang/Object;I)Z"

/** The parameter a request for Home's posts names its feed with. */
internal const val SOURCE_PARAM = "pagination_source"

/** How far after the source check the remembered feed flag is read. */
internal const val SOURCE_CHECK_REACH = 10

/** The picker's For you feed type. The enum loading it is the feed types Home switches between. */
internal const val FOR_YOU_FEED = "BLENDED_FOR_YOU"
private const val ENUM = "Ljava/lang/Enum;"

/** Home's title view: a view Instagram's layouts name, so its class keeps its name across builds. */
internal const val TITLE_SWITCHER = "Lcom/instagram/actionbar/ActionBarTitleViewSwitcher;"
private const val VIEW_ANIMATOR = "Landroid/widget/ViewAnimator;"
private const val STRING = "Ljava/lang/String;"

/** The trace name of the code that builds Home's feed picker. */
internal const val FEED_PICKER = "FeedPickerStateManager"

/** How far before its read of the saved feed the picker may freeze its list of feeds. */
private const val FREEZE_REACH = 6

/** The preference Instagram keeps the feed you last picked from Home's feed picker in. */
internal const val SAVED_FEED_KEY = "last_selected_feed_type"

/** The server flag that has Instagram remember the feed you pick. 451 had it as 810e5f00064f24, 453 as 810e3300064e36, 454 as 810dfb00064e49, 455 as 810de400064e1b. */
// 460 moved it from 459's 0x810d5e00064c4a.
internal const val REMEMBERED_FEED_FLAG = 0x810d3000064bf0L

/**
 * The server flag that puts For you first in Home's feed picker and the picked feed's name at the
 * top of Home. 451 had it as 810e5f00004f1e, 453 as 810e3300004e30, 454 as 810dfb00004e43, 455 as 810de400004e15. Without it the picker has no
 * For you, since Home stands for it, and Home's top shows only the picker's arrow.
 */
// 460 moved it from 459's 0x810d5e00004c44.
internal const val FOR_YOU_PICKER_FLAG = 0x810d3000004beaL

/** The flags the patch answers on: together they're Instagram's own For you and Following picker. */
internal val FEED_PICKER_FLAGS = listOf(REMEMBERED_FEED_FLAG, FOR_YOU_PICKER_FLAG)

/**
 * Opens Home on the Following feed. In the default selection with its switch off: which feed Home
 * starts on is the user's pick, and For you stays one tap away at the top of Home.
 */
@Suppress("unused")
val startOnFollowingPatch = bytecodePatch(
    name = "Start Home on Following",
    description = "Opens Home on posts from accounts you follow instead of For you. A second switch removes For " +
        "you from Home, and a third keeps Instagram's logo at the top of Home in place of the feed's name. A " +
        "fourth, Fall back to Following, opens Home on Following for an account whose For you brings only " +
        "suggested posts, unless you picked a feed. A fifth, Mix in Following, shows a page of posts from " +
        "accounts you follow after each page of For you. Restart Instagram to see the change. Start Home on " +
        "Favorites opens Home on your Favorites instead, with the stories row kept. Keep the tab bar on " +
        "Favorites leaves Search and Messages a tap away there, and a tab you choose can open Favorites with a long " +
        "press. Starts off. Turn it on in HushGram settings > Feed.",
) {
    category("Feed")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("followingFeed")
        requireStatusMethod("followingMix")
        requireStatusMethod("favoritesFeed")
        val reads = findFlagReads(PATCH, FEED_PICKER_FLAGS)
        val saved = findSavedFeedReturn()
        val title = findTitleLabel()
        val switches = findFeedSwitches(reads)
        val source = findHomeSourceCheck()
        // The getter reads its flag before it returns, so its return is hooked first, while the
        // reads' indexes still hold.
        defaultSavedFeed(saved)
        answerFlagReads(reads, FEED_FLAG)
        // Found again as it's written, so the reads' hooks above can't have moved it.
        keepSavedFeedSource(source)
        // Found after the flags are answered, since the picker reads them in the same method.
        limitPicker(findPickerFreeze(saved))
        keepLogoInTitle(title)
        // Hooked at their starts once the reads in them are answered, so the reads' indexes held.
        keepFeedLinksInPlace(switches)
        enableStatus("followingFeed")
        // Hooks the feed switch's constructor and the tab hosts, which nothing above touches.
        if (favoritesOrWarn(switches)) enableStatus("favoritesFeed")
        // Home's page for Following, which none of the above touches, shows Favorites for Start Home on Favorites.
        favoritesStartOrWarn()
        // Home's header setup, whose flag reads are answered above, names Favorites when Home's picker starts there.
        favoritesHeaderOrWarn(title)
        // Last, so nothing above moves the indexes it finds; a build without Home's paging as it
        // knows it keeps every other switch.
        if (mixInFollowingOrWarn()) enableStatus("followingMix")
    }
}

/** Where the saved feed's getter hands back the name it read: the class, the method, and the return's index and register. */
internal class SavedFeedReturn(
    val type: String,
    val name: String,
    val returnAt: Int,
    val register: Int,
)

/**
 * Finds the one class whose constructor names [SAVED_FEED_KEY], its one getter (an instance method
 * taking nothing and answering a String) that loads [REMEMBERED_FEED_FLAG], and in it the
 * return of the name it read, cast to a String. Fails when any of them isn't exactly one, since
 * that's an update the patch hasn't seen.
 */
internal fun BytecodePatchContext.findSavedFeedReturn(): SavedFeedReturn {
    val holders = mutableListOf<Pair<String, List<Method>>>()
    classesHolding(SAVED_FEED_KEY).forEach { classDef ->
        if (classDef.methods.any { it.name == "<init>" && SAVED_FEED_KEY in it.strings() }) {
            holders += classDef.type to classDef.methods.toList()
        }
    }
    val (type, methods) = holders.singleOrNull()
        ?: refuse("expected one class keeping $SAVED_FEED_KEY, found ${holders.size}")
    val getters = methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.name != "<init>" &&
            it.parameterTypes.isEmpty() && it.returnType == "Ljava/lang/String;"
    }
    val getter = getters.singleOrNull() ?: refuse("$type has ${getters.size} getters of the saved feed, expected one")
    val code = getter.implementation!!.instructions.toList()
    val where = "$type->${getter.name}"
    if (code.none { it.opcode == Opcode.CONST_WIDE && (it as WideLiteralInstruction).wideLiteral == REMEMBERED_FEED_FLAG }) {
        refuse("$where doesn't ask the remembered feed flag")
    }
    val returns = code.indices.filter { at ->
        val cast = code.getOrNull(at - 1)
        code[at].opcode == Opcode.RETURN_OBJECT && cast?.opcode == Opcode.CHECK_CAST &&
            (cast as ReferenceInstruction).reference.toString() == "Ljava/lang/String;" &&
            (cast as OneRegisterInstruction).registerA == (code[at] as OneRegisterInstruction).registerA
    }
    val returnAt = returns.singleOrNull() ?: refuse("$where returns a saved name ${returns.size} times, expected once")
    return SavedFeedReturn(type, getter.name, returnAt, (code[returnAt] as OneRegisterInstruction).registerA)
}

/** Passes the saved feed's name through [SAVED_FEED] on its way out of the getter. */
internal fun BytecodePatchContext.defaultSavedFeed(saved: SavedFeedReturn) {
    val method = mutableClassDefBy(saved.type).methods.single {
        it.name == saved.name && it.parameterTypes.isEmpty() && it.returnType == "Ljava/lang/String;"
    }
    val name = saved.register
    method.addInstructionsAtControlFlowLabel(
        saved.returnAt,
        """
            invoke-static/range { v$name .. v$name }, $SAVED_FEED
            move-result-object v$name
        """,
    )
}

/** The method that settles the source of a request for Home's posts: its class, name and parameters. */
internal class HomeSourceCheck(val type: String, val name: String, val parameters: List<String>)

/**
 * Where [HomeSourceCheck]'s method asks if the request has no source yet: the index of its null test
 * of the source and the source's register, the tests of the request's kind that follow, the index
 * past them, where the flag's read starts, and, after the flag, the test of the saved feed, the read
 * of its source into the answer and the return it runs into. [droppedAt] is where 460 drops the
 * source it was handed and goes on past the null test, or null on builds before it.
 */
internal class HomeSourceSite(
    val testAt: Int,
    val source: Int,
    val kindTests: List<Int>,
    val droppedAt: Int?,
    val flagAt: Int,
    val noneAt: Int,
    val readAt: Int,
    val exitAt: Int,
)

/**
 * Finds the one method that settles the source of a request for Home's posts and gives the
 * remembered feed's source only while there's none yet (#952): it loads [REMEMBERED_FEED_FLAG] and
 * [SOURCE_PARAM]. On 458's 386421780 that's LX/03ca->A00, which the request's builder and the check
 * for a changed source both ask. 460's (LX/03ch->A00 on 386614099) puts in no source of its own, so
 * only the builder beside it, which sends what it answers, loads [SOURCE_PARAM]. Fails when it isn't
 * there once or [homeSourceSite] can't read it, since that's an update the patch hasn't seen.
 */
internal fun BytecodePatchContext.findHomeSourceCheck(): HomeSourceCheck {
    val builders = mutableListOf<Pair<String, Method>>()
    classesLoadingString(SOURCE_PARAM).forEach { classDef ->
        val senders = classDef.methods.filter { SOURCE_PARAM in it.strings() }
        classDef.methods.filter { method ->
            val code = method.readOnly().implementation?.instructions ?: return@filter false
            val signature = "${classDef.type}->${method.name}(${method.parameterTypes.joinToString("")})${method.returnType}"
            code.any { it.opcode == Opcode.CONST_WIDE && (it as WideLiteralInstruction).wideLiteral == REMEMBERED_FEED_FLAG } &&
                (method in senders || method.returnType == STRING && senders.any { sender ->
                    sender.implementation!!.instructions.any { (it as? ReferenceInstruction)?.reference?.toString() == signature }
                })
        }.forEach { builders += classDef.type to it }
    }
    val (type, builder) = builders.singleOrNull()
        ?: refuse("expected one method settling $SOURCE_PARAM with the remembered feed flag, found ${builders.size}")
    val site = homeSourceSite(builder.readOnly())
    builder.readOnly().freeLocalsAt(PATCH, site.testAt, 1, targets = listOf(site.flagAt))
    return HomeSourceCheck(type, builder.name, builder.parameterTypes.map(CharSequence::toString))
}

/**
 * Reads the source check out of [method], which answers the source it was handed, a String
 * parameter, from one register. Before the flag it tests that source for null once, leaving for a
 * return when there is one, then tests its boolean parameters the same way (the request pages on,
 * or isn't one for the top of Home), and reads [REMEMBERED_FEED_FLAG] within [SOURCE_CHECK_REACH]
 * instructions. After the flag it looks the saved feed up, answers null without one, and otherwise
 * reads that feed's source into the answer right before the return. Fails when any of it isn't so.
 *
 * 460 keeps one null in a register of its own from the start, answers that without a saved feed, and
 * for some accounts puts it in place of the source it was handed, going on past the null test. The
 * null test itself sits at the end and jumps back to the last kind test.
 */
internal fun homeSourceSite(method: Method): HomeSourceSite {
    val where = "${method.definingClass}->${method.name}"
    val code = method.implementation?.instructions?.toList() ?: refuse("$where has no code")
    val flow = ControlFlow.of(method)
    fun landing(at: Int) = flow.normal[at].firstOrNull()
    val parameters = method.parameterTypes.map(CharSequence::toString)
    fun registersOf(type: String) = parameters.indices.filter { parameters[it] == type }.map { method.parameterRegisterNumber(it) }
    val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
    val answers = returns.map { (code[it] as OneRegisterInstruction).registerA }.distinct()
    val source = answers.singleOrNull { it in registersOf(STRING) }
        ?: refuse("$where doesn't answer the source it was handed from its own register")
    val straight = code.indices.firstOrNull { code[it] is OffsetInstruction } ?: code.size
    fun Instruction.isNull() = opcode == Opcode.CONST_4 && (this as NarrowLiteralInstruction).narrowLiteral == 0
    val nothing = (answers - source).singleOrNull()
    if (answers.size > 2 || nothing != null && code.indices.filter { code[it].writes(nothing) }.let { it.size != 1 || it[0] >= straight || !code[it[0]].isNull() }) {
        refuse("$where doesn't answer the source it was handed from its own register")
    }
    if (source > 15) refuse("$where holds the source in v$source, past v15")
    val flags = code.indices.filter {
        code[it].opcode == Opcode.CONST_WIDE && (code[it] as WideLiteralInstruction).wideLiteral == REMEMBERED_FEED_FLAG
    }
    val flag = flags.singleOrNull() ?: refuse("$where loads the remembered feed flag ${flags.size} times, expected once")

    val tests = code.indices.filter {
        code[it].opcode == Opcode.IF_NEZ && (code[it] as OneRegisterInstruction).registerA == source && landing(it) in returns
    }
    val testAt = tests.singleOrNull() ?: refuse("$where tests ${tests.size} sources for null, expected one")
    val exitAt = landing(testAt)!!
    val kinds = registersOf("Z")
    val kindTests = mutableListOf<Int>()
    val passed = mutableListOf(testAt)
    var flagAt = testAt + 1
    while (flagAt < code.size && flagAt !in passed) {
        val step = code[flagAt]
        val leaves = (step.opcode == Opcode.IF_EQZ || step.opcode == Opcode.IF_NEZ) &&
            (step as OneRegisterInstruction).registerA in kinds && landing(flagAt) == exitAt
        val jumps = step.opcode == Opcode.GOTO || step.opcode == Opcode.GOTO_16 || step.opcode == Opcode.GOTO_32
        if (!leaves && !jumps) break
        passed += flagAt
        if (leaves) kindTests += flagAt
        flagAt = if (leaves) flagAt + 1 else landing(flagAt) ?: refuse("$where jumps nowhere after its source test")
    }
    if (flag < flagAt || flag - flagAt > SOURCE_CHECK_REACH || (flagAt until flag).any { code[it] is OffsetInstruction }) {
        refuse("$where doesn't read the remembered feed flag right after its source test")
    }
    // What gets past the null test another way: on 460, the source dropped for the method's null.
    val around = code.indices.filter { at -> at !in passed && flow.normal[at].any { it == flagAt || it in passed.drop(1) } }
    val droppedAt = around.singleOrNull()
    if (around.size > 1 || droppedAt != null && code[droppedAt].let {
            it.opcode != Opcode.MOVE_OBJECT || !it.writes(source) || nothing == null || (it as TwoRegisterInstruction).registerB != nothing
        }
    ) refuse("$where goes around its source test ${around.size} times, expected once at most, with no source")

    val writes = (flag until code.size).filter { code[it].writes(source) }
    val reads = writes.filter {
        code[it].opcode == Opcode.IGET_OBJECT && ((code[it] as ReferenceInstruction).reference as FieldReference).type == STRING
    }
    val readAt = reads.singleOrNull() ?: refuse("$where reads ${reads.size} saved feeds' sources into its answer, expected one")
    val saved = (code[readAt] as TwoRegisterInstruction).registerB
    val noneAt = readAt - 1
    val none = code[noneAt].takeIf { it.opcode == Opcode.IF_EQZ && (it as OneRegisterInstruction).registerA == saved }
        ?.let { landing(noneAt) }
        ?: refuse("$where doesn't test the saved feed right before reading its source")
    val nulled = code[none].isNull() && code[none].writes(source) && none + 1 in returns
    val answersNull = none in returns && nothing != null && (code[none] as OneRegisterInstruction).registerA == nothing
    val written = if (nulled) setOf(readAt, none) else setOf(readAt)
    if (!nulled && !answersNull || writes.toSet() != written) refuse("$where doesn't answer null alone when there's no saved feed")
    if (readAt + 1 != exitAt) refuse("$where doesn't return the saved feed's source right after reading it")
    if (readAt in method.jumpTargets()) refuse("something in $where jumps to its read of the saved feed's source")
    return HomeSourceSite(testAt, source, kindTests, droppedAt, flagAt, noneAt, readAt, exitAt)
}

private fun Instruction.writes(register: Int): Boolean {
    val written = (this as? OneRegisterInstruction)?.registerA ?: return false
    return opcode.setsRegister() && (written == register || opcode.setsWideRegister() && written + 1 == register)
}

/**
 * Has [SAVED_FEED_WINS] answer the source check, so the remembered feed's source takes the place
 * of one Instagram put in first while Home is kept to Following. The check is found again first,
 * since answering the flag reads in the same method moves it.
 *
 * In front of the null test, for a request the tests after it let through, the extension is handed
 * the source and whether there's none, and a yes goes on to the flag's read with the source still
 * in place. The read of the saved feed's source then goes through the saved feed's own register,
 * and a saved feed that's missing or has no source leaves for the return, so the source so far is
 * answered, as it was while the request's parameters were a map. With no source to begin with
 * that's the null Instagram answered there. Where 460 drops the source and goes on past the null
 * test, it goes to the null test instead, which lets no source through the same way, so the
 * extension hears about each request for the top of Home.
 */
internal fun BytecodePatchContext.keepSavedFeedSource(check: HomeSourceCheck) {
    val method = mutableClassDefBy(check.type).methods.single {
        it.name == check.name && it.parameterTypes.map(CharSequence::toString) == check.parameters
    }
    val site = homeSourceSite(method)
    val scratch = method.freeLocalsAt(PATCH, site.testAt, 1, targets = listOf(site.flagAt)).single()
    val source = site.source
    val test = method.getInstruction(site.testAt)
    val flag = method.getInstruction(site.flagAt)
    val exit = ExternalLabel("exit", method.getInstruction(site.exitAt))
    val kinds = site.kindTests.map { at ->
        val kind = method.getInstruction(at)
        "${if (kind.opcode == Opcode.IF_EQZ) "if-eqz" else "if-nez"} v${(kind as OneRegisterInstruction).registerA}, :stock"
    }
    val read = method.getInstruction(site.readAt)
    val saved = (read as TwoRegisterInstruction).registerB
    val field = (read as ReferenceInstruction).reference as FieldReference
    val none = method.getInstruction(site.noneAt)
    fun now(instruction: Instruction) = method.implementation!!.instructions.indexOfFirst { it === instruction }

    // On 460 the null test comes after the read, so each index is looked up as it's needed.
    val readAt = site.readAt
    method.replaceInstruction(readAt, "move-object v$source, v$saved")
    method.addInstructionsWithLabels(
        readAt,
        """
            iget-object v$saved, v$saved, ${field.definingClass}->${field.name}:${field.type}
            if-eqz v$saved, :exit
        """,
        exit,
    )
    method.addInstructionsWithLabels(now(none), "if-eqz v$saved, :exit", exit)
    // The label lands on the null test here and moves to the hook with the test's others below.
    if (site.droppedAt != null) method.addInstructionsWithLabels(site.droppedAt + 1, "goto :test", ExternalLabel("test", test))
    // What jumps to the null test has to reach the hook first, and the copied tests skip to the null
    // test itself. Moving the test's labels onto a placeholder keeps the test where "stock" finds it,
    // and dropping the placeholder hands its labels to the hook's first line.
    val testAt = now(test)
    method.addInstructionsAtControlFlowLabel(testAt, "nop")
    method.addInstructionsWithLabels(
        testAt + 1,
        (
            kinds + listOf(
                "const/4 v$scratch, 0x1",
                "if-eqz v$source, :ask",
                "const/4 v$scratch, 0x0",
                ":ask",
                "invoke-static { v$source, v$scratch }, $SAVED_FEED_WINS",
                "move-result v$scratch",
                "if-nez v$scratch, :flag",
            )
            ).joinToString("\n"),
        ExternalLabel("stock", test),
        ExternalLabel("flag", flag),
    )
    method.removeInstruction(testAt)
}

/** Where the picker freezes its list of feeds: the method, the call's index and the list's register. */
internal class PickerFreeze(val type: String, val name: String, val parameters: List<String>, val at: Int, val register: Int)

/**
 * Finds the one method outside the extension that loads [FEED_PICKER] and reads the saved feed
 * through [saved]'s getter, once. Just before that read, within [FREEZE_REACH] instructions, a
 * static call takes a List and freezes the picker's feeds: the list it's handed is the one the
 * patch filters. Fails when any of these isn't there exactly once, since that's an update the
 * patch hasn't seen.
 */
internal fun BytecodePatchContext.findPickerFreeze(saved: SavedFeedReturn): PickerFreeze {
    val getter = "${saved.type}->${saved.name}()Ljava/lang/String;"
    val pickers = mutableListOf<Pair<String, Method>>()
    classesHolding(FEED_PICKER).forEach { classDef ->
        classDef.methods.filter { FEED_PICKER in it.strings() && it.calls(getter) > 0 }.forEach { pickers += classDef.type to it }
    }
    val (type, picker) = pickers.singleOrNull()
        ?: refuse("expected one method loading $FEED_PICKER and reading the saved feed, found ${pickers.size}")
    val code = picker.implementation!!.instructions.toList()
    val where = "$type->${picker.name}"
    val read = code.indices.singleOrNull { code[it].calledSignature() == getter }
        ?: refuse("$where reads the saved feed ${picker.calls(getter)} times, expected once")
    val freezes = (maxOf(0, read - FREEZE_REACH) until read).filter { at ->
        val instruction = code[at]
        val called = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        instruction.opcode == Opcode.INVOKE_STATIC && called != null &&
            called.parameterTypes.map(CharSequence::toString) == listOf("Ljava/util/List;") && called.returnType != "V"
    }
    val at = freezes.singleOrNull() ?: refuse("$where freezes ${freezes.size} lists before reading the saved feed, expected one")
    val list = (code[at] as FiveRegisterInstruction).registerC
    if (code.subList(0, at).none { it.addsTo(list) }) refuse("$where adds nothing to the list it freezes")
    return PickerFreeze(type, picker.name, picker.parameterTypes.map(CharSequence::toString), at, list)
}

/**
 * Just before the picker freezes its list, hands the list to [LIMIT_PICKER]. Every branch that
 * landed on the freeze lands on the call first.
 */
internal fun BytecodePatchContext.limitPicker(freeze: PickerFreeze) {
    val method = mutableClassDefBy(freeze.type).methods.single {
        it.name == freeze.name && it.parameterTypes.map(CharSequence::toString) == freeze.parameters
    }
    method.addInstructionsAtControlFlowLabel(
        freeze.at,
        "invoke-static/range { v${freeze.register} .. v${freeze.register} }, $LIMIT_PICKER",
    )
}

/**
 * Where Home's title view shows the picked feed's name: the class, the method that shows a name
 * (it takes the arrow's visibility and the name), the sibling that shows the logo instead (it takes
 * a title, a second label, a delay flag and the arrow's visibility), and a free local register.
 */
internal class TitleLabel(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val logo: String,
    val free: Int,
)

/**
 * Finds the two ways [TITLE_SWITCHER], a ViewAnimator, shows its title: its one method taking a
 * boolean and a String that switches to its second child (the feed's name and arrow), and its one
 * taking two Strings and two booleans that switches to its first (Instagram's logo). Fails when
 * either isn't there exactly once, when the name method has no free local register to hold the
 * hook's answer, when its registers pass v15 or when something jumps to its start.
 */
internal fun BytecodePatchContext.findTitleLabel(): TitleLabel {
    val switcher = classDefByOrNull(TITLE_SWITCHER) ?: refuse("this Instagram build has no $TITLE_SWITCHER")
    if (switcher.superclass != VIEW_ANIMATOR) refuse("$TITLE_SWITCHER extends ${switcher.superclass}, not a ViewAnimator")
    val labels = switcher.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
            method.parameterTypes.map(CharSequence::toString) == listOf("Z", STRING) && method.showsChild(1)
    }
    val label = labels.singleOrNull() ?: refuse("expected one method in $TITLE_SWITCHER showing the feed's name, found ${labels.size}")
    val logos = switcher.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
            method.parameterTypes.map(CharSequence::toString) == listOf(STRING, STRING, "Z", "Z") && method.showsChild(0)
    }
    val logo = logos.singleOrNull() ?: refuse("expected one method in $TITLE_SWITCHER showing the logo, found ${logos.size}")
    // The call to the logo method names this, the arrow's flag and the free local, all within v15.
    if (label.localRegisterCount() + 1 > 15) refuse("${label.name} in $TITLE_SWITCHER keeps its parameters past v15")
    if (label.jumpTargets().contains(0)) refuse("something jumps to the start of ${label.name} in $TITLE_SWITCHER")
    val free = label.freeLocalsAt("Home title logo", 0, 1).single()
    return TitleLabel(switcher.type, label.name, label.parameterTypes.map(CharSequence::toString), logo.name, free)
}

/**
 * First thing in the name method, asks [KEEP_LOGO] with the view, the arrow's flag and the name, so
 * the log can say what Home's header shows (#643). A 1 shows the logo, with the arrow the caller
 * asked for, and returns before the name is set. A 2 (the logo is already up) returns without
 * showing it again, since that restarts its fade on every scroll step. Only called once
 * [findTitleLabel] found it.
 */
internal fun BytecodePatchContext.keepLogoInTitle(title: TitleLabel) {
    val method = mutableClassDefBy(title.type).methods.single {
        it.name == title.name && it.parameterTypes.map(CharSequence::toString) == title.parameters
    }
    val free = "v${title.free}"
    method.addInstructionsWithLabels(
        0,
        """
            invoke-static/range { p0 .. p2 }, $KEEP_LOGO
            move-result $free
            if-eqz $free, :name
            add-int/lit8 $free, $free, -0x1
            if-nez $free, :shown
            const/4 $free, 0x0
            invoke-virtual { p0, $free, $free, $free, p1 }, ${title.type}->${title.logo}(${STRING}${STRING}ZZ)V
            :shown
            return-void
        """,
        ExternalLabel("name", method.getInstruction(0)),
    )
}

/** A method that switches Home to a feed: its class, its name and the feed type enum it takes. */
internal class FeedSwitch(val type: String, val name: String, val feedType: String)

/**
 * Finds where Home switches to a feed: each instance method among [reads] that reads
 * [REMEMBERED_FEED_FLAG], takes only a feed type (a constant of the enum loading [FOR_YOU_FEED]) and
 * returns nothing. On 452 that's the picker's switch, LX/02tF.A00, and the listener it hands the
 * feed to, LX/02tL.A00. With the flag on, the listener switches Home in place to For you or
 * Following and opens any other feed as a page of its own, named by the feed type. Fails when
 * there's no feed type enum or no such method, since that's an update the patch hasn't seen.
 */
internal fun BytecodePatchContext.findFeedSwitches(reads: List<FlagRead>): List<FeedSwitch> {
    val feedTypes = classesLoadingString(FOR_YOU_FEED).filter { it.superclass == ENUM }.mapTo(HashSet()) { it.type }
    if (feedTypes.isEmpty()) refuse("no enum loads $FOR_YOU_FEED")
    val switches = reads.filter { read ->
        read.flag == REMEMBERED_FEED_FLAG && read.returnType == "V" && read.parameters.singleOrNull() in feedTypes &&
            classDefByOrNull(read.type)?.methods?.any {
                it.name == read.name && it.returnType == "V" && !AccessFlags.STATIC.isSet(it.accessFlags) &&
                    it.parameterTypes.map(CharSequence::toString) == read.parameters
            } == true
    }.distinctBy { it.type to it.name }.map { FeedSwitch(it.type, it.name, it.parameters.single()) }
    if (switches.isEmpty()) refuse("no instance method taking only a feed type reads the remembered feed flag")
    return switches
}

/**
 * First thing in each of [switches], hands the feed through [PICKED_FEED]. Following's end card
 * asks for the plain Home feed, which the picker this patch turns on doesn't offer, so Instagram
 * opened it as a page whose feed has no name and closed on it. The extension answers a feed the
 * picker switches to in place.
 */
internal fun BytecodePatchContext.keepFeedLinksInPlace(switches: List<FeedSwitch>) {
    switches.forEach { switch ->
        val method = mutableClassDefBy(switch.type).methods.single {
            it.name == switch.name && it.returnType == "V" &&
                it.parameterTypes.map(CharSequence::toString) == listOf(switch.feedType)
        }
        method.addInstructions(
            0,
            """
                invoke-static/range { p1 .. p1 }, $PICKED_FEED
                move-result-object p1
                check-cast p1, ${switch.feedType}
            """,
        )
    }
}

/** Whether this calls setDisplayedChild with [child], set by the constant right before the call. */
private fun Method.showsChild(child: Int): Boolean {
    val code = implementation?.instructions?.toList() ?: return false
    return code.indices.any { at ->
        val call = (code[at] as? ReferenceInstruction)?.reference as? MethodReference ?: return@any false
        if (call.name != "setDisplayedChild" || call.parameterTypes.map(CharSequence::toString) != listOf("I")) return@any false
        val arguments = code[at] as? FiveRegisterInstruction ?: return@any false
        val set = code.getOrNull(at - 1)
        set is NarrowLiteralInstruction && set is OneRegisterInstruction && set.registerA == arguments.registerD &&
            set.narrowLiteral == child
    }
}

private fun Instruction.calledSignature(): String? {
    if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_VIRTUAL_RANGE) return null
    val called = (this as ReferenceInstruction).reference as MethodReference
    return "${called.definingClass}->${called.name}(${called.parameterTypes.joinToString("")})${called.returnType}"
}

private fun Method.calls(signature: String) = implementation?.instructions?.count { it.calledSignature() == signature } ?: 0

/** Whether this calls add on a collection held in [register], as the picker fills its list. */
private fun Instruction.addsTo(register: Int): Boolean {
    if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_INTERFACE) return false
    val called = (this as ReferenceInstruction).reference as MethodReference
    return called.name == "add" && called.parameterTypes.size == 1 && (this as FiveRegisterInstruction).registerC == register
}

private fun Method.strings(): Set<String> = readOnly().implementation?.instructions
    ?.mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }
    ?.toSet() ?: emptySet()

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")
