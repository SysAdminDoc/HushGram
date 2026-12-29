/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.classesTouching
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.util.ControlFlow
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

/** What every failure to place Keep clear mode on starts with, before ": " and the detail. */
internal const val KEEP_CLEAR_MODE = "Clean up Reels: Keep clear mode on"
private const val KEEP = KEEP_CLEAR_MODE

internal const val CLEAR_MODE = "$EXTENSION_PACKAGE/reels/ReelClearMode;"
internal const val CLEAR_MODE_LEFT = "$CLEAR_MODE->left(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val CLEAR_MODE_CURRENT = "$CLEAR_MODE->current(Ljava/lang/Object;)Ljava/lang/Object;"
internal const val CLEAR_MODE_PAGED = "$CLEAR_MODE->paged()V"
internal const val CLEAR_MODE_BUILT = "$CLEAR_MODE->built(Ljava/lang/Object;)V"
internal const val CLEAR_MODE_SCRUBBER = "$CLEAR_MODE->scrubber(II)Z"
internal const val CLEAR_MODE_CHROME_ALPHA = "$CLEAR_MODE->chrome(Ljava/lang/Object;FF)F"
internal const val CLEAR_MODE_SETTLED = "$CLEAR_MODE->settled(Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val CLEAR_MODE_READY = "$CLEAR_MODE->ready(Ljava/lang/Object;)V"
internal const val CLEAR_MODE_QUIET = "$CLEAR_MODE->quiet()Z"
internal const val CLEAR_MODE_ENTER_STUB = "enter"
internal const val CLEAR_MODE_ID_STUB = "reelId"
internal const val CLEAR_MODE_ACTION_STUB = "turnOnAction"
internal const val CLEAR_MODE_SET_ACTION_STUB = "setTurnOnAction"
internal const val CLEAR_MODE_CHROME_STUB = "setChrome"
internal const val CLEAR_MODE_LEAVE_STUB = "leave"

/** The reason Instagram turns clear mode off with when a reel leaves the screen, which its enum has to name. */
internal const val CLEAR_MODE_SWIPED_AWAY = "REELS_VIEWER_SWIPE_OR_EXIT"

/** What the pager's scroll state calls the pager at rest, which its enum has to name for the extension to tell. */
internal const val REEL_AT_REST = "IDLE"

/** The pager the scroll state change reads. */
internal const val VIEW_PAGER = "Landroidx/viewpager2/widget/ViewPager2;"

/** What the reel's state names its clear mode flag with in its toString, right before appending it. */
internal const val CLEAR_MODE_FLAG_NAME = ", isFullscreenViewActive="

/** What Instagram's haptics helper buzzes through (#480). */
internal const val VIBRATOR = "Landroid/os/Vibrator;"

/** The traces the pager's listener names its page report and its scroll state change with. */
internal const val REEL_PAGE_SELECTED_TRACE = "ClipsViewerViewPagerListener.onPageSelected"
internal const val REEL_SCROLL_STATE_TRACE = "ClipsViewerViewPagerListener.onScrollStateChanged"

/** What the handler's turn-on action is. Its callers run it themselves. */
internal const val FUNCTION1 = "Lkotlin/jvm/functions/Function1;"

/** The transition key the seek bar row is built under, which the row's builder loads. */
internal const val SCRUBBER_ROW_TRANSITION = "trans_key_scrubber"

private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"

/**
 * Clear mode stays on from reel to reel. See the extension's ReelClearMode for the rule.
 *
 * The handler has no turn-on method: each caller reads the handler's turn-on action and runs it
 * itself. So the enter stub runs the action the same way, the action's two stubs let the extension
 * wrap it once the viewer's setup has set it, and the wrapper tells the extension after each turn-on.
 * The handler's turn-off tells the extension right after its action ran, with what it was handed. A
 * handler with no action set branches past its call, and the hook goes in after the call, where that
 * branch doesn't land, so it reports only what happened. The viewer's turn-on passes the reel it read
 * off the pager through the extension before testing it, so a turn-on the extension asked for can be
 * held back by answering no reel, which Instagram's own test takes as nothing to do. The pager's
 * listener tells the extension first thing about each page, and the exit button's render hands over
 * its reel first thing. The reel holder's chrome alpha setter passes itself and the alpha it was asked
 * for through the extension, with the one it holds, right after reading that one, and stores what
 * comes back. The extension's setChrome stub is filled with a call to that setter, so the pages it
 * kept hidden get their buttons back once clear mode isn't wanted (#740). The pager listener's scroll
 * state change hands the extension the pager and the state right after reading the pager. The
 * viewer's setup hands the extension the handler right after setting its turn-on action. The exit
 * button's render also buzzes as it draws, and the extension is asked right before that call whether
 * to skip it (#480). The reel's render builds the seek bar row through a function of the row's, which
 * adds the scrubber to the row once it's called, so the extension is asked in front of that add with
 * the reel state's clear mode flag, and a no leaves the scrubber out of the row (#277). The
 * extension's reelId and leave stubs are filled with the reel's getId and the handler's turn-off.
 *
 * Everything is found by the strings Instagram keeps and checked before anything changes, so a build
 * that differs stops the patch saying what it couldn't find, and nothing is half done.
 */
internal fun keepClearMode() {
    val found = findClearMode()
    val stubs = clearModeStubs()
    applyClearMode(found)
    stubs.fill(found)
}

/**
 * What [findClearMode] finds, or null with a note when the build differs, so Clean up Reels goes
 * in without Keep clear mode on rather than not at all.
 */
internal fun findClearModeWhereItFits(): ClearModeHooks? = try {
    findClearMode()
} catch (unknown: PatchException) {
    patchLog.info("${unknown.message}. Clean up Reels goes in without Keep clear mode on.")
    null
}

/** Every place Keep clear mode on changes, by method and instruction index, and what the stubs reach. */
internal class ClearModeHooks(
    /** The handler's field holding its turn-on action, which the setup writes and its callers run. */
    val action: String,
    /** The handler's turn-off, and the index after its action's call. */
    val dismiss: Method,
    val left: Int,
    /** The viewer's turn-on, the index of its test of the pager's reel, and the register the reel is in. */
    val enabled: Method,
    val current: Int,
    val reel: Int,
    /** The pager listener's page report. */
    val paged: Method,
    /** The exit button's render, and the field of its class holding the reel. */
    val button: Method,
    val buttonReel: String,
    /**
     * The index of the render's buzz and the local the hook asks the extension into, or null where
     * the render's buzz couldn't be told apart, which leaves Don't vibrate in clear mode out (#480).
     */
    val buzz: Int?,
    val quiet: Int,
    /** The handler, the reason's enum and the reel, as types. */
    val handler: String,
    val reason: String,
    val item: String,
    /** The reel holder's chrome alpha setter, the index after it read the alpha it holds, and the register that alpha is in. */
    val chrome: Method,
    val hold: Int,
    val alpha: Int,
    /** The pager listener's scroll state change, the index after it read the pager, and the registers of the pager and the state. */
    val scrolled: Method,
    val settle: Int,
    val pager: Int,
    val scrollState: Int,
    /** The viewer's setup, the index after it set the handler's turn-on action, and the register the handler is in. */
    val setup: Method,
    val ready: Int,
    val readyHandler: Int,
    /**
     * How many instructions the turn-off, the viewer's turn-on, the chrome setter, the scroll state
     * change, the viewer's setup and the exit button's render had when their places were found, then
     * [scrubberAdd]'s builder where there is one.
     */
    val lengths: List<Int>,
    /**
     * The seek bar row's builder and its add of the scrubber, or null with a note where the builder
     * differs, which leaves the scrubber showing in clear mode. Its length comes last in [lengths].
     */
    val scrubberAdd: ClearModeScrubberAdd? = null,
)

/**
 * The seek bar row's builder, the index of its add of the scrubber to the row's list, the register
 * its row state came in, and the two locals the hook borrows there, one for the clear mode flag and
 * the answer, one to walk to the flag in. Then the row state's field holding the reel's state, and
 * the reel state's clear mode flag.
 */
internal class ClearModeScrubberAdd(
    val method: Method,
    val add: Int,
    val rowState: Int,
    val flag: Int,
    val scratch: Int,
    val reelState: String,
    val flagField: String,
)

/**
 * Finds every place by what Instagram keeps: the reason naming the swipe away, the pager listener's
 * traces and the reel state's clear mode flag. The reason is the enum naming the swipe away. The
 * handler's turn-on action is the Function1 its callers read off the handler and run with one of the
 * reason's constants, and the handler's turn-off is its method taking the reel and the reason. The
 * setup is the one method writing the action, and the viewer's turn-on is the one method of the
 * setup's class taking the reason and reading the reel off the pager once. The reel holder is the
 * class the viewer's turn-on tells the page's tag by, the pager listener's two methods load their own
 * traces, and the exit button is the class holding the reel, its state and the handler whose render
 * reads the state's clear mode flag. The scrubber's hook goes in the seek bar row's builder, which
 * [findScrubberAdd] finds, and stays out with a note where it can't.
 */
internal fun findClearMode(): ClearModeHooks {
    val anchors = clearModeAnchors()
    val reason = anchors.reason.type
    val action = anchors.action
    val handler = action.definingClass
    val item = anchors.item
    val dismiss = anchors.dismiss
    val left = dismiss.afterAction(listOf(0, 1))

    // The viewer's setup: the one method writing the action.
    val setups = classesAccessing(handler, action.name, Opcode.IPUT_OBJECT).flatMap { it.methods }.filter { method ->
        method.body().any { it.opcode == Opcode.IPUT_OBJECT && it.fieldReference()?.describe() == action.describe() }
    }
    val setup = setups.singleOrNull() ?: stop("expected one method setting ${action.describe()}, found ${setups.size}")
    val (ready, readyHandler) = afterSetting(setup, action)

    // The viewer's turn-on: the setup's class's one method taking the reason that reads the reel off the pager once.
    val turnOns = classDefBy(setup.definingClass).methods.filter { method ->
        method.returnType == "V" && reason in method.parameterTypes.map(Any::toString) && method.pagerReads(item).size == 1
    }
    val enabled = turnOns.singleOrNull()
        ?: stop("${setup.definingClass} has ${turnOns.size} methods taking the reason and reading the reel once, expected one")
    val (current, reel) = enabled.viewerTurnOn(item)

    // The reel holder: what the viewer's turn-on tells the page's tag by, with one instance method taking the alpha.
    val tagged = enabled.body().filter { it.opcode == Opcode.INSTANCE_OF }
        .mapNotNull { ((it as ReferenceInstruction).reference as? TypeReference)?.type }.distinct()
    val setters = tagged.flatMap { type ->
        classDefByOrNull(type)?.methods?.filter { !it.isStatic() && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("F") }
            ?: emptyList()
    }
    val chrome = setters.singleOrNull()
        ?: stop("${enabled.describe()} tells reel holders with ${setters.size} alpha setters by type, expected one")
    val (hold, alpha) = chromeSetter(chrome, "the holder ${enabled.describe()} tells by type")

    val paged = traced(REEL_PAGE_SELECTED_TRACE)
    paged.requirePageReport("loading \"$REEL_PAGE_SELECTED_TRACE\"")
    val scrolled = traced(REEL_SCROLL_STATE_TRACE)
    val (settle, pager, scrollState) = scrollStateChange(scrolled, "loading \"$REEL_SCROLL_STATE_TRACE\"")

    val button = anchoredButton(anchors)
    val exit = exitButton(button, item, "reading the reel state's clear mode flag")

    val scrubberAdd = scrubberAddWhereItFits(item)

    val every = listOfNotNull(dismiss, enabled, paged, button, chrome, scrolled, setup, scrubberAdd?.method).map { it.describe() }
    if (every.toSet().size != every.size) stop("two hooks would go in one method: $every")

    return ClearModeHooks(
        action.describe(), dismiss, left, enabled, current, reel, paged, button,
        exit.reel.describe(), exit.buzz, exit.quiet, handler, reason, item,
        chrome, hold, alpha,
        scrolled, settle, pager, scrollState,
        setup, ready, readyHandler,
        (listOf(dismiss, enabled, chrome, scrolled, setup, button) + listOfNotNull(scrubberAdd?.method)).map { it.body().size },
        scrubberAdd,
    )
}

/**
 * [findScrubberAdd], or null with a note where the seek bar row's builder can't be told or differs.
 * Keep clear mode on still goes in, and a long reel in clear mode keeps its seek bar.
 */
private fun scrubberAddWhereItFits(item: String): ClearModeScrubberAdd? = try {
    findScrubberAdd(item)
} catch (unfit: PatchException) {
    patchLog.info("${unfit.message}, so the scrubber shows in clear mode on long reels")
    null
}

/**
 * The seek bar row's builder, which the reel's render calls (01R9.A00 on 386614099, 06GB.A00 on
 * 386614098, 01Y9.A00 on 386614100, 01S6.A00 on 386614101): the one static method loading the row's
 * transition key that takes the reel [item] and the row's state, the one class among its parameters
 * holding a reel state, and answers a component. It makes one component from the row's state, the
 * scrubber, and adds it to the row's list in a straight line after making it. The hook goes in front
 * of that add, where a no jumps past it and leaves the row empty, as the rows Instagram keeps the
 * scrubber's place with under the same key are.
 */
internal fun findScrubberAdd(item: String): ClearModeScrubberAdd {
    val flagged = reelStateNames()
    fun rowStates(method: Method) = method.parameterTypes.map(Any::toString).withIndex().filter { (_, type) ->
        classDefByOrNull(type)?.instanceFields?.any { it.type in flagged } == true
    }
    val builders = classesLoadingString(SCRUBBER_ROW_TRANSITION).flatMap { it.methods }.filter { method ->
        method.isStatic() && method.implementation != null && method.returnType.startsWith("L") &&
            item in method.parameterTypes.map(Any::toString) && rowStates(method).isNotEmpty() &&
            loadsString(method, SCRUBBER_ROW_TRANSITION)
    }
    val builder = builders.singleOrNull()
        ?: stop("${builders.size} static methods build a row under \"$SCRUBBER_ROW_TRANSITION\" from the reel and a row state, expected one")
    val states = rowStates(builder)
    val (parameter, rowState) = states.singleOrNull()
        ?: stop("${builder.describe()} takes ${states.size} classes holding a reel state, expected the row's state alone")
    val reelStates = classDefBy(rowState).instanceFields.filter { it.type in flagged }
    val reelState = reelStates.singleOrNull() ?: stop("the row state $rowState holds ${reelStates.size} reel states, expected one")
    val flag = clearModeFlag(flagged.getValue(reelState.type))
    listOf(reelState, flag).forEach { field ->
        if (!readableFrom(field, builder.definingClass)) stop("the seek bar row's builder ${builder.definingClass} can't read ${field.describe()}")
    }

    // The scrubber: the one component the builder makes from the row's state.
    val code = builder.body()
    val made = code.indices.filter { at ->
        val built = (code[at] as? ReferenceInstruction)?.reference as? TypeReference
        code[at].opcode == Opcode.NEW_INSTANCE && built != null &&
            classDefByOrNull(built.type)?.methods?.any { constructor ->
                constructor.name == "<init>" && rowState in constructor.parameterTypes.map(Any::toString)
            } == true
    }
    val scrubber = made.singleOrNull() ?: stop("${builder.describe()} makes ${made.size} components from the row's state, expected the scrubber alone")
    val component = (code[scrubber] as OneRegisterInstruction).registerA

    // Its add to the row's list: the first call after it handing that register to a list.
    val add = (scrubber + 1 until code.size).firstOrNull { at ->
        val call = code[at].methodReference()
        val registers = (code[at] as? FiveRegisterInstruction)?.takeIf { it.registerCount == 2 }
        (code[at].opcode == Opcode.INVOKE_VIRTUAL || code[at].opcode == Opcode.INVOKE_INTERFACE) && registers?.registerD == component &&
            call?.name == "add" && call.returnType == "Z" && call.parameterTypes.map(Any::toString) == listOf(OBJECT)
    } ?: stop("${builder.describe()} adds the scrubber to no list")
    val targets = builder.jumpTargets()
    val straight = (scrubber + 1..add).none { it in targets } &&
        (scrubber until add).none { code[it] is OffsetInstruction || code[it].opcode in RETURNS || code[it].opcode in THROWS } &&
        (scrubber + 1 until add).none { code[it].writes(component) }
    if (!straight) stop("${builder.describe()} doesn't add the scrubber in a straight line after making it")
    if (add + 1 >= code.size) stop("${builder.describe()} ends at its add of the scrubber")
    if (code[add + 1].opcode == Opcode.MOVE_RESULT) stop("${builder.describe()} reads what its add of the scrubber answers")
    builder.requireParameterIntact(KEEP, parameter, listOf(add))
    val (flagLocal, scratch) = builder.freeLocalsAt(KEEP, add, 2, targets = listOf(add + 1))
    return ClearModeScrubberAdd(
        builder, add, builder.parameterRegisterNumber(parameter), flagLocal, scratch, reelState.describe(), flag.describe(),
    )
}

/**
 * Puts the seek bar's hook in front of the add [add] names, in the row's builder. The builder has
 * decided to draw by the time it adds the scrubber, so the hook is asked with a yes and the reel's
 * clear mode flag, and a no jumps past the add. The flag starts as off and is read through a second
 * local, so a row or reel state that isn't there leaves it off.
 */
internal fun MutableMethod.askBeforeScrubberAdd(add: ClearModeScrubberAdd) {
    val flag = add.flag
    val walk = add.scratch
    addInstructions(
        add.add,
        """
            const/4 v$flag, 0x0
            move-object/from16 v$walk, v${add.rowState}
            if-eqz v$walk, :ask
            iget-object v$walk, v$walk, ${add.reelState}
            if-eqz v$walk, :ask
            iget-boolean v$flag, v$walk, ${add.flagField}
            :ask
            const/4 v$walk, 0x1
            invoke-static { v$walk, v$flag }, $CLEAR_MODE_SCRUBBER
            move-result v$flag
            if-eqz v$flag, :hidden
        """,
        ExternalLabel("hidden", getInstruction(add.add + 1)),
    )
}

/** What [findClearMode] reads first: the reason, the handler's turn-on action, its turn-off and the reel that takes. */
private class ClearModeAnchors(
    val reason: ClassDef,
    val action: FieldReference,
    val dismiss: Method,
    val item: String,
)

private fun clearModeAnchors(): ClearModeAnchors {
    val reasons = classesLoadingString(CLEAR_MODE_SWIPED_AWAY).filter {
        it.superclass == "Ljava/lang/Enum;" && CLEAR_MODE_SWIPED_AWAY in it.namedConstants()
    }
    val reason = reasons.singleOrNull() ?: stop("expected one enum naming $CLEAR_MODE_SWIPED_AWAY, found ${reasons.size}")
    requireReason(reason)
    fun turnOff(holder: String) = classDefByOrNull(holder)?.methods?.filter { method ->
        !method.isStatic() && method.returnType == "V" && method.parameterTypes.size == 2 &&
            method.parameterTypes[1].toString() == reason.type
    } ?: emptyList()

    // Every Function1 read off a class with a turn-off and run with one of the reason's constants.
    val constants = reason.fields.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.type == reason.type }
    val callers = constants.flatMap { classesTouching(reason.type, it.name) }.distinctBy { it.type }
    val actions = callers.flatMap { it.methods }.flatMap { method ->
        val code = method.body()
        code.indices.mapNotNull { at ->
            val call = code[at].methodReference()
            val registers = code[at].registers()
            if ((code[at].opcode != Opcode.INVOKE_INTERFACE && code[at].opcode != Opcode.INVOKE_INTERFACE_RANGE) || call == null ||
                call.definingClass != FUNCTION1 || call.name != "invoke" || registers.size != 2
            ) {
                return@mapNotNull null
            }
            val constant = code.lastWrite(registers[1], at)?.takeIf { it.opcode == Opcode.SGET_OBJECT }?.fieldReference()
            val read = code.lastWrite(registers[0], at)?.takeIf { it.opcode == Opcode.IGET_OBJECT }?.fieldReference()
            read?.takeIf { constant?.definingClass == reason.type && it.type == FUNCTION1 && turnOff(it.definingClass).isNotEmpty() }
        }
    }.distinctBy { it.describe() }
    val action = actions.singleOrNull()
        ?: stop("expected one Function1 run with a constant of ${reason.type}, found ${actions.map { it.describe() }}")
    val handler = action.definingClass
    val handlerClass = classDefBy(handler)
    val field = handlerClass.instanceFields.singleOrNull { it.name == action.name && it.type == FUNCTION1 }
        ?: stop("$handler has no instance field ${action.name}")
    if (!AccessFlags.PUBLIC.isSet(handlerClass.accessFlags) || !AccessFlags.PUBLIC.isSet(field.accessFlags) ||
        AccessFlags.FINAL.isSet(field.accessFlags)
    ) {
        stop("${action.describe()} isn't a public field of a public class the extension can set")
    }

    val turnOffs = turnOff(handler)
    val dismiss = turnOffs.singleOrNull() ?: stop("$handler has ${turnOffs.size} instance (reel, reason) methods, expected one")
    val item = dismiss.parameterTypes[0].toString()
    requireReel(item)
    return ClearModeAnchors(reason, action, dismiss, item)
}

/** The one method loading [trace] (one of the pager listener's), however the build keeps the string. */
private fun traced(trace: String): Method {
    val found = classesLoadingString(trace).flatMap { holder -> holder.methods.filter { loadsString(it, trace) } }
    return found.singleOrNull() ?: stop("expected one method loading \"$trace\", found ${found.size}")
}

/**
 * The exit button's render found by [anchors]: the one instance render taking one scope, in a class
 * holding the reel, its state and the handler, that reads the reel state's clear mode flag.
 */
private fun anchoredButton(anchors: ClearModeAnchors): Method {
    val flag = reelClearModeFlag()
    val state = flag.definingClass
    val wanted = setOf(anchors.item, state, anchors.action.definingClass)
    val renders = classesAccessing(state, flag.name, Opcode.IGET_BOOLEAN)
        .filter { holder -> holder.instanceFields.map { it.type }.containsAll(wanted) }
        .flatMap { holder ->
            holder.methods.filter { method ->
                !method.isStatic() && method.parameterTypes.size == 1 && method.returnType.startsWith("L") &&
                    method.body().any { it.opcode == Opcode.IGET_BOOLEAN && it.fieldReference()?.describe() == flag.describe() }
            }
        }
    return renders.singleOrNull()
        ?: stop("expected one render reading ${flag.describe()} in a class holding the reel, its state and the handler, found ${renders.size}")
}

/** The exit button's render, for the speaker in clear mode, found the way Keep clear mode on finds it. */
internal fun findClearModeButton(): Method = anchoredButton(clearModeAnchors())

/** Throws unless [reasonClass] is a public enum naming the swipe away, which is how the extension tells a swipe. */
private fun requireReason(reasonClass: ClassDef) {
    val reason = reasonClass.type
    if (reasonClass.superclass != "Ljava/lang/Enum;" || !AccessFlags.PUBLIC.isSet(reasonClass.accessFlags)) {
        stop("the reason $reason isn't a public enum, so the extension can't tell a swipe from your own way out")
    }
    if (CLEAR_MODE_SWIPED_AWAY !in reasonClass.namedConstants()) stop("the reason $reason doesn't name $CLEAR_MODE_SWIPED_AWAY")
}

/** Throws unless the reel [item] is public with one public getId answering a string, which the reelId stub calls. */
private fun requireReel(item: String) {
    val itemClass = classDefByOrNull(item) ?: stop("the reel $item isn't in the app")
    if (!AccessFlags.PUBLIC.isSet(itemClass.accessFlags)) stop("the reel $item isn't public, so the extension can't reach it")
    val ids = itemClass.methods.filter {
        it.name == "getId" && it.parameterTypes.isEmpty() && it.returnType == STRING && it.isPublic() && !it.isStatic()
    }
    if (ids.size != 1) stop("the reel $item has ${ids.size} public getId() answering a string, expected one")
}

/** Where [this] method reads the reel the pager is on: an instance call taking nothing and answering the reel. */
private fun Method.pagerReads(item: String): List<Int> {
    val code = body()
    return code.indices.filter { at ->
        val call = code[at].methodReference() ?: return@filter false
        call.returnType == item && call.parameterTypes.isEmpty() && !code[at].isStaticCall()
    }
}

/**
 * The viewer's turn-on: reads the reel the pager is on once, keeps it and tests it for null right
 * away. Answers the index of the test and the register the reel is in.
 */
private fun Method.viewerTurnOn(item: String): Pair<Int, Int> {
    val code = body()
    val reads = pagerReads(item)
    val read = reads.singleOrNull() ?: stop("${describe()} reads the reel the pager is on ${reads.size} times, expected once")
    val kept = code.getOrNull(read + 1) as? OneRegisterInstruction
    val test = code.getOrNull(read + 2) as? OneRegisterInstruction
    if (kept == null || test == null || kept.opcode != Opcode.MOVE_RESULT_OBJECT || test.opcode != Opcode.IF_EQZ ||
        test.registerA != kept.registerA
    ) {
        stop("${describe()} doesn't test the reel for null right after reading it off the pager")
    }
    val current = read + 2
    if (current in jumpTargets()) stop("${describe()} jumps to its test of the reel, so the hook would be skipped")
    requireNothingWithoutReel(current)
    return current to kept.registerA
}

/** Throws unless [this] pager listener's page report, found [how], is an instance (int, int) method returning nothing. */
private fun Method.requirePageReport(how: String) {
    if (isStatic() || returnType != "V" || parameterTypes.map(Any::toString) != listOf("I", "I") || implementation == null) {
        stop("${describe()}, $how, isn't an instance (int, int) method returning nothing")
    }
}

/** The exit button's field holding the reel, and where its render buzzes with the local the check asks into. */
private class ExitButton(val reel: Field, val buzz: Int?, val quiet: Int)

/** The exit button's render, found [how]: an instance method taking the scope, in a class holding the reel once. */
private fun exitButton(button: Method, item: String, how: String): ExitButton {
    if (button.isStatic() || button.parameterTypes.size != 1 || !button.returnType.startsWith("L") || button.implementation == null) {
        stop("${button.describe()}, $how, isn't a render taking one scope and answering a component")
    }
    val reels = classDefBy(button.definingClass).fields.filter { it.type == item && !AccessFlags.STATIC.isSet(it.accessFlags) }
    val reel = reels.singleOrNull()
        ?: stop("the exit button ${button.definingClass} holds the reel in ${reels.size} fields, expected one")
    if (button.localRegisterCount() < 1) stop("${button.describe()} has no local register for the hook")
    val (buzz, quiet) = clearModeBuzz(button) ?: (null to 0)
    return ExitButton(reel, buzz, quiet)
}

/** The reel state's clear mode flag, from the one reel state whose toString names it. */
internal fun reelClearModeFlag(): Field {
    val states = reelStateNames().values.toList()
    val toString = states.singleOrNull() ?: stop("expected one reel state naming its clear mode flag, found ${states.size}")
    return clearModeFlag(toString)
}

/** Every reel state's toString naming its clear mode flag, by the state's type. */
private fun reelStateNames(): Map<String, Method> =
    classesLoadingString(CLEAR_MODE_FLAG_NAME).mapNotNull { state ->
        state.methods.singleOrNull {
            it.name == "toString" && it.parameterTypes.isEmpty() && it.returnType == STRING && loadsString(it, CLEAR_MODE_FLAG_NAME)
        }
    }.associateBy { it.definingClass }

/**
 * The reel holder's chrome alpha setter, found [how]: a public instance method of a public class,
 * taking the alpha, which reads the alpha it holds once, compares and stores the asked one. The hook
 * goes right after the read, where the holder and both alphas are in hand, and answers the alpha to
 * store in the asked one's register. The extension calls the setter itself to give a holder its
 * buttons back (#740), so it has to reach it. Answers that index and the register the held alpha is in.
 */
private fun chromeSetter(chrome: Method, how: String): Pair<Int, Int> {
    if (chrome.isStatic() || chrome.returnType != "V" || chrome.parameterTypes.map(Any::toString) != listOf("F") ||
        chrome.implementation == null
    ) {
        stop("${chrome.describe()}, $how, isn't an instance method taking the alpha")
    }
    val holder = classDefByOrNull(chrome.definingClass) ?: stop("${chrome.describe()}, $how, isn't in the app")
    if (!AccessFlags.PUBLIC.isSet(holder.accessFlags) || !AccessFlags.PUBLIC.isSet(chrome.accessFlags)) {
        stop("${chrome.describe()}, $how, isn't public, so the extension can't give a reel its buttons back")
    }
    val chromeCode = chrome.body()
    val heldReads = chromeCode.indices.filter { at ->
        val call = chromeCode[at].methodReference()
        call?.definingClass == NUMBER && call.name == "floatValue" && call.parameterTypes.isEmpty() && call.returnType == "F"
    }
    val heldRead = heldReads.singleOrNull()
        ?: stop("${chrome.describe()} reads the alpha it holds ${heldReads.size} times, expected once")
    val heldKept = chromeCode.getOrNull(heldRead + 1) as? OneRegisterInstruction
    if (heldKept == null || heldKept.opcode != Opcode.MOVE_RESULT) stop("${chrome.describe()} doesn't keep the alpha it holds")
    val hold = heldRead + 2
    if (hold >= chromeCode.size) stop("${chrome.describe()} ends at reading the alpha it holds")
    if (hold in chrome.jumpTargets()) stop("${chrome.describe()} jumps past its read of the alpha it holds, so the hook would be skipped")
    val asked = chrome.parameterRegisterNumber(0)
    val alpha = heldKept.registerA
    if (asked > 15 || alpha > 15) stop("${chrome.describe()} keeps the alphas in v$asked and v$alpha, which the hook's call can't name")
    chrome.requireParameterIntact(KEEP, 0, listOf(hold))
    chrome.requireThisIntact(KEEP, listOf(hold))
    val stored = (hold until chromeCode.size).any { at ->
        val call = chromeCode[at].methodReference()
        call?.definingClass == FLOAT && call.name == "valueOf" && call.parameterTypes.map(Any::toString) == listOf("F") &&
            chromeCode[at].registers() == listOf(asked)
    }
    if (!stored) stop("${chrome.describe()} doesn't store the alpha it was asked for")
    return hold to alpha
}

/**
 * The pager listener's scroll state change, found [how]: an instance method taking the state, an
 * enum naming the pager at rest, which reads the pager once. The hook goes right after that read,
 * where the pager and the state are both in hand. Answers
 * that index and the registers of the pager and the state.
 */
private fun scrollStateChange(scrolled: Method, how: String): Triple<Int, Int, Int> {
    if (scrolled.isStatic() || scrolled.returnType != "V" || scrolled.parameterTypes.size != 1 || scrolled.implementation == null) {
        stop("${scrolled.describe()}, $how, isn't an instance method taking the scroll state")
    }
    val state = scrolled.parameterTypes.single().toString()
    val stateClass = classDefByOrNull(state) ?: stop("the scroll state $state isn't in the app")
    if (stateClass.superclass != "Ljava/lang/Enum;") stop("the scroll state $state isn't an enum")
    if (REEL_AT_REST !in stateClass.namedConstants()) stop("the scroll state $state doesn't name $REEL_AT_REST")
    val scrolledCode = scrolled.body()
    val pagerReads = scrolledCode.indices.filter { at ->
        scrolledCode[at].opcode == Opcode.IGET_OBJECT &&
            ((scrolledCode[at] as ReferenceInstruction).reference as FieldReference).type == VIEW_PAGER
    }
    val pagerRead = pagerReads.singleOrNull()
        ?: stop("${scrolled.describe()} reads the pager ${pagerReads.size} times, expected once")
    val settle = pagerRead + 1
    if (settle >= scrolledCode.size) stop("${scrolled.describe()} ends at reading the pager")
    if (settle in scrolled.jumpTargets()) stop("${scrolled.describe()} jumps past its read of the pager, so the hook would be skipped")
    val pager = (scrolledCode[pagerRead] as TwoRegisterInstruction).registerA
    val scrollState = scrolled.parameterRegisterNumber(0)
    if (pager > 15 || scrollState > 15) {
        stop("${scrolled.describe()} keeps the pager and the state in v$pager and v$scrollState, which the hook's call can't name")
    }
    scrolled.requireParameterIntact(KEEP, 0, listOf(settle))
    return Triple(settle, pager, scrollState)
}

/**
 * The viewer's [setup]: the one write of the handler's turn-on [action]. The hook goes right after
 * it, where the register written through still holds the handler (#138). Answers that index and
 * the handler's register.
 */
private fun afterSetting(setup: Method, action: FieldReference): Pair<Int, Int> {
    val setupCode = setup.body()
    val sets = setupCode.indices.filter { at ->
        val written = (setupCode[at] as? ReferenceInstruction)?.reference as? FieldReference
        setupCode[at].opcode == Opcode.IPUT_OBJECT && written != null &&
            written.definingClass == action.definingClass && written.name == action.name && written.type == action.type
    }
    val set = sets.singleOrNull() ?: stop("${setup.describe()} sets the handler's turn-on action ${sets.size} times, expected once")
    val ready = set + 1
    if (ready >= setupCode.size) stop("${setup.describe()} ends at setting the handler's turn-on action")
    if (ready in setup.jumpTargets()) stop("${setup.describe()} jumps past its setting of the turn-on action, so the hook would be skipped")
    return ready to (setupCode[set] as TwoRegisterInstruction).registerB
}

/**
 * Where the exit button's [render] buzzes (#480): the one call to a method answering nothing that
 * runs Android's vibrate itself or through a method of its own class (Instagram 453's haptics
 * helper buzzes for 30 ms through one more of its own methods), and the lowest local the hook may
 * ask the extension into there. A build where that isn't one call, or the hook can't go in front of
 * it, logs a note and leaves only Don't vibrate in clear mode out, so Keep clear mode on goes in all the same.
 */
private fun clearModeBuzz(render: Method): Pair<Int, Int>? {
    fun leftOut(why: String): Nothing? {
        patchLog.info("$KEEP: ${render.describe()} $why. Don't vibrate in clear mode does nothing in this build.")
        return null
    }
    val code = render.body()
    val buzzes = code.indices.filter { at ->
        val call = code[at].methodReference() ?: return@filter false
        call.returnType == "V" && vibrates(call, 1)
    }
    val buzz = buzzes.singleOrNull() ?: return leftOut("buzzes ${buzzes.size} times, expected once")
    if (buzz + 1 >= code.size) return leftOut("ends at its buzz")
    if (buzz in render.jumpTargets()) return leftOut("jumps to its buzz, so the hook would be skipped")
    val quiet = try {
        render.freeLocalsAt(KEEP, buzz, 1, targets = listOf(buzz + 1), highest = 255).single()
    } catch (busy: PatchException) {
        return leftOut("has no local free at its buzz (${busy.message})")
    }
    return buzz to quiet
}

/**
 * Whether [call] is Android's vibrate, or a method of the app whose code makes such a call, or
 * makes a call to a method of its own class that does, up to [depth] calls further down.
 */
private fun vibrates(call: MethodReference, depth: Int): Boolean {
    if (call.definingClass == VIBRATOR) return call.name == "vibrate"
    val method = classDefByOrNull(call.definingClass)?.methods?.firstOrNull {
        it.name == call.name && it.returnType == call.returnType &&
            it.parameterTypes.map(Any::toString) == call.parameterTypes.map(Any::toString)
    } ?: return false
    return method.body().any { inner ->
        val next = inner.methodReference() ?: return@any false
        (next.definingClass == VIBRATOR && next.name == "vibrate") ||
            (depth > 0 && next.definingClass == call.definingClass && vibrates(next, depth - 1))
    }
}

/** The names an enum's initializer gives its constants, as the strings it loads. */
private fun ClassDef.namedConstants(): List<String> = methods.filter { it.name == "<clinit>" }.flatMap { initializer ->
    initializer.body().mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }
}

/**
 * The boolean field of its own class that [toString] appends right after naming the clear mode
 * flag: the register handed to the first boolean append after the name, traced back through moves
 * to the field read that filled it, with nothing jumping in between.
 */
private fun clearModeFlag(toString: Method): Field {
    val code = toString.body()
    val names = code.indices.filter { stringLoadedAt(code, it) == CLEAR_MODE_FLAG_NAME }
    val name = names.singleOrNull() ?: stop("${toString.describe()} names the clear mode flag ${names.size} times, expected once")
    val append = (name + 1 until code.size).firstOrNull { at ->
        val call = code[at].methodReference()
        call?.definingClass == BUILDER && call.name == "append" && call.parameterTypes.map(Any::toString) == listOf("Z")
    } ?: stop("${toString.describe()} appends no yes or no after naming the clear mode flag")
    if ((name + 1 until append).any { stringLoadedAt(code, it) != null }) {
        stop("${toString.describe()} names something else before appending the clear mode flag")
    }
    var register = code[append].registers().getOrNull(1) ?: stop("${toString.describe()} appends the clear mode flag from no register")
    var read = append
    while (true) {
        read = (read - 1 downTo 0).firstOrNull { code[it].writes(register) }
            ?: stop("${toString.describe()} appends the clear mode flag from a register nothing filled")
        val write = code[read]
        when (write.opcode) {
            Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16 -> register = (write as TwoRegisterInstruction).registerB
            Opcode.IGET_BOOLEAN -> break
            else -> stop("${toString.describe()} appends the clear mode flag from a ${write.opcode.name}, not a field it read") // opcode-name-ok
        }
    }
    if (toString.jumpTargets().any { it in read + 1..append }) {
        stop("${toString.describe()} jumps between reading the clear mode flag and appending it")
    }
    val field = (code[read] as ReferenceInstruction).reference as FieldReference
    if (field.definingClass != toString.definingClass) stop("${toString.describe()} appends ${field.definingClass}'s flag, not its own")
    return classDefBy(field.definingClass).instanceFields.singleOrNull { it.name == field.name && it.type == "Z" }
        ?: stop("${field.definingClass} has no boolean field ${field.name}")
}

/** Whether code in [reader] may read [field]: it's [reader]'s own, or the field and its class are public, or same package and not private. */
private fun readableFrom(field: Field, reader: String): Boolean {
    if (field.definingClass == reader) return true
    val owner = classDefByOrNull(field.definingClass) ?: return false
    val near = field.definingClass.substringBeforeLast('/') == reader.substringBeforeLast('/')
    fun open(flags: Int) = AccessFlags.PUBLIC.isSet(flags) || (near && !AccessFlags.PRIVATE.isSet(flags))
    return open(owner.accessFlags) && open(field.accessFlags)
}

private const val BUILDER = "Ljava/lang/StringBuilder;"
private const val NUMBER = "Ljava/lang/Number;"
private const val FLOAT = "Ljava/lang/Float;"

/**
 * The index after the one action [this] handler method runs: an interface call named invoke that
 * takes objects and is handed each of the method's [parameters], whose registers and `this` still
 * hold what the method was called with there.
 */
private fun Method.afterAction(parameters: List<Int>): Int {
    val code = body()
    val actions = code.indices.filter { at ->
        val call = code[at].methodReference() ?: return@filter false
        (code[at].opcode == Opcode.INVOKE_INTERFACE || code[at].opcode == Opcode.INVOKE_INTERFACE_RANGE) &&
            call.name == "invoke" && call.returnType == OBJECT && call.parameterTypes.size == parameters.size &&
            call.parameterTypes.all { it.toString() == OBJECT }
    }
    val action = actions.singleOrNull() ?: stop("${describe()} runs ${actions.size} actions, expected one")
    val handed = code[action].registers().drop(1).toSet()
    if (handed != parameters.mapTo(HashSet()) { parameterRegisterNumber(it) }) {
        stop("${describe()} doesn't hand its action what it was called with")
    }
    val after = action + 1
    if (after >= code.size) stop("${describe()} ends at its action's call")
    // A hook between a call and the move that keeps its result leaves a class that won't verify.
    if (code[after].opcode == Opcode.MOVE_RESULT_OBJECT) {
        stop("${describe()} keeps what its action answers, so no hook can go right after the call")
    }
    requireThisIntact(KEEP, listOf(after))
    parameters.forEach { requireParameterIntact(KEEP, it, listOf(after)) }
    return after
}

/**
 * Throws unless the branch [this] takes at instruction [test] when there's no reel only returns:
 * nothing is called and nothing branches on the way. That is what lets the extension hold a
 * turn-on back by answering no reel.
 */
private fun Method.requireNothingWithoutReel(test: Int) {
    val code = body()
    var at = ControlFlow.of(this).normal[test].first()
    while (at < code.size && code[at].opcode !in RETURNS) {
        if (code[at].methodReference() != null || code[at] is OffsetInstruction || code[at].opcode in THROWS) {
            stop("${describe()} does more than return when the pager has no reel, at instruction $at")
        }
        at++
    }
    if (at >= code.size) stop("${describe()} doesn't return when the pager has no reel")
}

private val RETURNS = setOf(Opcode.RETURN_VOID, Opcode.RETURN, Opcode.RETURN_OBJECT, Opcode.RETURN_WIDE)
private val THROWS = setOf(Opcode.THROW)

/**
 * Each hook reads registers the find phase checked and borrows none but the exit button's, which
 * goes in first where no local holds anything yet, and the exit button's buzz check, a local
 * nothing reads past the buzz. The turn-off's hook and the viewer's go in with a plain insert on
 * purpose: the handler's own branch around a missing action keeps landing past the hook. Those
 * two, the chrome setter's, the scroll state change's, the setup's and the buzz check go in by the
 * index the find phase read, which holds only while each method is as long as it was, so one that
 * changed in between stops the patch before any hook is in. The seek bar row's builder gets the
 * scrubber's hook in front of its add of the scrubber, in two locals nothing reads from there on,
 * and its no jumps to the instruction after the add.
 */
internal fun applyClearMode(found: ClearModeHooks) {
    val dismiss = changing(found.dismiss)
    val enabled = changing(found.enabled)
    val chrome = changing(found.chrome)
    val scrolled = changing(found.scrolled)
    val setup = changing(found.setup)
    val button = changing(found.button)
    val builder = found.scrubberAdd?.let { changing(it.method) }
    val changed = listOf(dismiss, enabled, chrome, scrolled, setup, button) + listOfNotNull(builder)
    if (changed.size != found.lengths.size) stop("found ${found.lengths.size} methods to change but has ${changed.size}")
    changed.forEachIndexed { at, method ->
        if (method.body().size != found.lengths[at]) stop("${method.describe()} changed after its hook's place was found")
    }
    dismiss.addInstructions(found.left, "invoke-static/range { p0 .. p2 }, $CLEAR_MODE_LEFT")
    val reel = found.reel
    enabled.addInstructions(
        found.current,
        """
            invoke-static/range { v$reel .. v$reel }, $CLEAR_MODE_CURRENT
            move-result-object v$reel
            check-cast v$reel, ${found.item}
        """,
    )
    changing(found.paged).addInstructions(0, "invoke-static { }, $CLEAR_MODE_PAGED")
    // A yes skips the render's buzz to the instruction after it (#480). It goes in before the hook at
    // the top, which would move it.
    found.buzz?.let { buzz ->
        val quiet = found.quiet
        button.addInstructions(
            buzz,
            """
                invoke-static { }, $CLEAR_MODE_QUIET
                move-result v$quiet
                if-nez v$quiet, :quiet
            """,
            ExternalLabel("quiet", button.getInstruction(buzz + 1)),
        )
    }
    button.addInstructions(
        0,
        """
            move-object/from16 v0, p0
            iget-object v0, v0, ${found.buttonReel}
            invoke-static { v0 }, $CLEAR_MODE_BUILT
        """,
    )
    found.scrubberAdd?.let { add -> builder?.askBeforeScrubberAdd(add) }
    // The holder, the alpha asked for and the one held go in, and what comes back is what Instagram
    // compares and stores.
    chrome.addInstructions(
        found.hold,
        """
            invoke-static { p0, p1, v${found.alpha} }, $CLEAR_MODE_CHROME_ALPHA
            move-result p1
        """,
    )
    // The pager just read and the state go in, and nothing comes back.
    scrolled.addInstructions(found.settle, "invoke-static { v${found.pager}, v${found.scrollState} }, $CLEAR_MODE_SETTLED")
    // The handler just handed its turn-on action goes in, by range since the setup's locals run past v15.
    val handler = found.readyHandler
    setup.addInstructions(found.ready, "invoke-static/range { v$handler .. v$handler }, $CLEAR_MODE_READY")
}

/**
 * The extension's stubs, found before anything changes, and the step that fills them. The handler
 * has no turn-on of its own, so enter runs the handler's action the way Instagram's callers do,
 * and the action's stubs read and write it, so the extension can wrap it and hear each turn-on.
 */
internal class ClearModeStubs(
    val enter: MutableMethod,
    val reelId: MutableMethod,
    val action: MutableMethod,
    val setAction: MutableMethod,
    val chrome: MutableMethod,
    val leave: MutableMethod,
) {
    fun fill(found: ClearModeHooks) {
        // The handler's own turn-off, which Pinch for clear mode takes a reel out of clear mode
        // through (#744). The handler is public wherever it's found. A turn-off the extension can't
        // reach leaves the stub empty, which turns nothing off.
        val dismiss = found.dismiss
        if (dismiss.isPublic()) {
            leave.addInstructions(
                0,
                """
                    check-cast p0, ${found.handler}
                    check-cast p1, ${found.item}
                    check-cast p2, ${found.reason}
                    invoke-virtual { p0, p1, p2 }, ${found.handler}->${dismiss.name}(${found.item}${found.reason})V
                    return-void
                """,
            )
        }
        // The reel holder's own alpha setter, which the hook in it hears, so a holder hidden for clear
        // mode gets its buttons back the way Instagram would show them (#740).
        val setter = found.chrome
        chrome.addInstructions(
            0,
            """
                check-cast p0, ${setter.definingClass}
                invoke-virtual { p0, p1 }, ${setter.definingClass}->${setter.name}(F)V
                return-void
            """,
        )
        // A handler with no action yet turns nothing on, as Instagram's own callers skip it.
        enter.addInstructions(
            0,
            """
                check-cast p0, ${found.handler}
                iget-object p0, p0, ${found.action}
                if-eqz p0, :none
                invoke-interface { p0, p1 }, $FUNCTION1->invoke($OBJECT)$OBJECT
                :none
                return-void
            """,
        )
        action.addInstructions(
            0,
            """
                check-cast p0, ${found.handler}
                iget-object p0, p0, ${found.action}
                return-object p0
            """,
        )
        setAction.addInstructions(
            0,
            """
                check-cast p0, ${found.handler}
                check-cast p1, $FUNCTION1
                iput-object p1, p0, ${found.action}
                return-void
            """,
        )
        reelId.addInstructions(
            0,
            """
                check-cast p0, ${found.item}
                invoke-virtual { p0 }, ${found.item}->getId()$STRING
                move-result-object p0
                return-object p0
            """,
        )
    }
}

internal fun clearModeStubs(): ClearModeStubs {
    val extension = mutableClassDefBy(CLEAR_MODE)
    fun stub(name: String, parameters: List<String>, returns: String): MutableMethod = extension.methods.singleOrNull {
        it.name == name && it.returnType == returns && AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(Any::toString) == parameters
    } ?: stop("$CLEAR_MODE has no static $returns $name(${parameters.joinToString("")})")
    return ClearModeStubs(
        enter = stub(CLEAR_MODE_ENTER_STUB, listOf(OBJECT, OBJECT), "V"),
        reelId = stub(CLEAR_MODE_ID_STUB, listOf(OBJECT), STRING),
        action = stub(CLEAR_MODE_ACTION_STUB, listOf(OBJECT), OBJECT),
        setAction = stub(CLEAR_MODE_SET_ACTION_STUB, listOf(OBJECT, OBJECT), "V"),
        chrome = stub(CLEAR_MODE_CHROME_STUB, listOf(OBJECT, "F"), "V"),
        leave = stub(CLEAR_MODE_LEAVE_STUB, listOf(OBJECT, OBJECT, OBJECT), "V"),
    )
}

private fun stop(detail: String): Nothing = throw PatchException("$KEEP: $detail")

private fun changing(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
            it.returnType == method.returnType
    }

private fun Method.body(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Method.isStatic(): Boolean = AccessFlags.STATIC.isSet(accessFlags)

private fun Method.isPublic(): Boolean = AccessFlags.PUBLIC.isSet(accessFlags)

private fun Method.describe(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun FieldReference.describe(): String = "$definingClass->$name:$type"

private fun Instruction.fieldReference(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

/** The last instruction before [before] that writes [register], read in order, not by flow. */
private fun List<Instruction>.lastWrite(register: Int, before: Int): Instruction? =
    (before - 1 downTo 0).firstOrNull { this[it].writes(register) }?.let { this[it] }

/** Whether this instruction writes [register], or the pair starting just below it. */
private fun Instruction.writes(register: Int): Boolean {
    val written = (this as? OneRegisterInstruction)?.registerA ?: return false
    return opcode.setsRegister() && (written == register || (opcode.setsWideRegister() && written + 1 == register))
}

private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.isStaticCall(): Boolean = opcode == Opcode.INVOKE_STATIC || opcode == Opcode.INVOKE_STATIC_RANGE

/** The registers an invoke names, in order. */
private fun Instruction.registers(): List<Int> = when (this) {
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}
