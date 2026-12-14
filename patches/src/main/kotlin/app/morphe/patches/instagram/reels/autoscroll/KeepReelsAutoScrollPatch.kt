/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.autoscroll

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.classesTouching
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.filterEveryBooleanReturn
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.EXTENSION_ROOT
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import app.morphe.util.addInstructionsAtControlFlowLabel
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
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import java.util.BitSet

private const val PATCH = "Keep Reels auto scroll on"

internal const val REEL_AUTO_SCROLL = "$EXTENSION_PACKAGE/reels/ReelAutoScroll;"
internal const val AUTO_SCROLL_ANSWER = "$REEL_AUTO_SCROLL->answer(I)Z"
internal const val AUTO_SCROLL_SAVED = "$REEL_AUTO_SCROLL->saved(I)Z"
internal const val AUTO_SCROLL_CHOSEN = "$REEL_AUTO_SCROLL->chosen(I)V"
internal const val AUTO_SCROLL_STORED = "$REEL_AUTO_SCROLL->stored(I)V"

/**
 * The MobileConfig flag the Reels auto scroll plugin's check of whether auto scroll is on reads
 * (0D6m.A01 on 456's 386214574), loaded as a wide constant. The plugin's handler for its switches,
 * a static copy of the check and the Reels viewer's item builder load it too, and none of them is
 * an instance method taking the session and answering a boolean.
 */
// 459 moved it from 458's 0x8108d1000a325f.
internal const val AUTOSCROLL_ACTIVE_FLAG = 0x8108c0000a320fL

/** What the plugin's handler for the switches that turn auto scroll on or off logs (0D6m.A00 on 456's 386214574). */
internal const val AUTOSCROLL_TAP = "instagram_clips_viewer_autoplay_tap"

/** The kept name of the lifecycle listener the class keeping auto scroll in memory holds in a field of its own. */
internal const val AUTOSCROLL_MEMORY_CALLBACKS =
    "Linstagram/features/clips/viewer/controller/autoscroll/ClipsSessionAutoscrollManager\$lifecycleCallbacks\$1;"

/** The saved auto scroll preference's key, and Kotlin's name for its getter. Its class's initializer loads both. */
internal const val AUTOSCROLL_PREFERENCE = "preference_clips_auto_scroll_enabled"
internal const val AUTOSCROLL_GETTER_NAME = "getClipsAutoscrollEnabled(Lcom/instagram/preferences/user/UserPreferences;)Z"

/** The server setting's value under which the Reels viewer's onPause clears the saved preference. */
internal const val AUTO_SCROLL_SURFACE = "auto_scroll"

/** What the Reels tab's long-press action keeps, to reach the signed-in account. */
internal const val MAIN_ACTIVITY = "Lcom/instagram/mainactivity/InstagramMainActivity;"

private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"

/**
 * Auto scroll in Reels stays the way it was last set. See the extension's ReelAutoScroll for the
 * rule. In the default selection with its switch off: auto scroll is Instagram's own choice to
 * make, and keeping it on across restarts is the user's pick. Asked for in #21.
 *
 * Instagram 449's auto scroll plugin answers whether auto scroll is on from memory, a timer or a
 * saved preference, as its server says. The scroller and each auto scroll switch ask the plugin, and
 * each of its answers passes through the extension, and so does each answer of the saved
 * preference's getter, through a hook of its own that remembers nothing. Two more places read the
 * memory itself rather than asking: the Reels viewer's state (07Bj.A0V on 449) and its picture in
 * picture (0Xrc.onCreate). Every read of the memory outside the plugin's check passes through the
 * extension too, so they get the same answer. The plugin's handler for its switches hands the
 * extension the choice first thing, and again right after it keeps it in memory or saves it, so an
 * "on" made there is remembered at once. The Reels tab's long-press action hands its choice over
 * right after it saves it.
 *
 * Its second switch, Move on when a reel ends, is for accounts Instagram offers no auto scroll to.
 * There the Reels viewer builds no scroller at all, so where the viewer reads whether auto scroll is
 * offered, the extension answers for it while that switch is on, and Instagram builds its own
 * scroller, which asks the plugin the extension already answers. See [findScrollerInstall]. Asked
 * for in #175.
 *
 * Where a scroller exists, a server setting decides whether it moves on just before a reel ends or
 * only once the reel has started over, which plays its first second again during the move. The
 * extension answers the scroller's constructor that it moves on just before. See
 * [findScrollerLead]. Reported in #473.
 *
 * Every method is found by Instagram's own flags, strings and kept class names, and everything is
 * found and checked before anything changes, so a build that differs stops the patch naming what
 * it couldn't find, and nothing is half done.
 */
@Suppress("unused")
val keepReelsAutoScrollPatch = bytecodePatch(
    name = "Keep Reels auto scroll on",
    description = "Keeps Instagram's auto scroll in Reels turned on after you leave Reels or restart Instagram, " +
        "until you turn it off yourself. It can also move on to the next reel when one ends on accounts where " +
        "Instagram doesn't offer auto scroll. Starts off. Turn it on in HushGram settings > Reels.",
) {
    category("Reels")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("reelAutoScroll")
        val sites = findReelAutoScroll()
        keepReelAutoScroll(sites)
        enableStatus("reelAutoScroll")
    }
}

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/** A method by its class, name and parameters, which is how it's found again to change it. */
internal class MethodSite(val definingClass: String, val name: String, val parameters: List<String>) {
    override fun toString() = "$definingClass->$name(${parameters.joinToString("")})"
}

/** Every place the patch changes. */
internal class ReelAutoScrollSites(
    /** The plugin's check of whether auto scroll is on: every return is answered. */
    val isActive: MethodSite,
    /** Static copies of the check Redex put beside it (09FH.A02 on 454's 386014758): every return is answered too. */
    val checkCopies: List<MethodSite>,
    /** The saved preference's getter: every return goes through [AUTO_SCROLL_SAVED]. */
    val getter: MethodSite,
    /** The plugin's handler for its switches, and the register of its choice, read first thing. */
    val click: MethodSite,
    val clickChoice: Int,
    /**
     * In the handler, the index right after each place it keeps its choice, in memory or in the saved
     * preference, and the register holding the choice there. Each goes through [AUTO_SCROLL_STORED].
     */
    val clickKeeps: List<Kept>,
    /** The Reels tab's long-press action, the index right after it saves its choice, and the choice's register. */
    val toggle: MethodSite,
    val toggleAt: Int,
    val toggleChoice: Int,
    /** Every read of the memory outside the check: each goes through [AUTO_SCROLL_ANSWER]. */
    val memoryReads: List<MemoryRead>,
    /** The completed duration callback and the proved wide timestamps it saves. */
    val timer: TimerChoices,
    /** Where the Reels viewer reads whether to build its scroller: the read goes through [AUTO_SCROLL_INSTALL]. */
    val install: ScrollerInstall,
)

/** In the handler, right [after] it keeps its choice, which [register] holds. */
internal class Kept(val after: Int, val register: Int)

/** A read of the memory at [index] of [method], into [register]. */
internal class MemoryRead(val method: MethodSite, val index: Int, val register: Int)

/**
 * Finds the plugin's two methods, both in one class: the check, the one instance method taking the
 * [USER_SESSION] and answering a boolean that loads [AUTOSCROLL_ACTIVE_FLAG], and the handler, the
 * one method loading [AUTOSCROLL_TAP], an instance method taking the choice last as a boolean. The
 * saved preference's class is the one whose initializer
 * loads [AUTOSCROLL_PREFERENCE] and [AUTOSCROLL_GETTER_NAME]; its one static getter answering a
 * boolean has to be read by the check, and its one static setter, taking what the getter takes and
 * a boolean, has to be called by the handler, saving the choice it was handed (see
 * [requireKeepsChoice]), so the choice read first thing is the one Instagram goes on to save.
 *
 * The setter has three callers on 449: the handler, the Reels viewer's onPause, which loads
 * [AUTO_SCROLL_SURFACE] and clears the preference, and the Reels tab's long-press action, an
 * instance method taking nothing in a class keeping a [MAIN_ACTIVITY]. That last one, which calls
 * the setter once with no jump landing right after the call, is where its choice is read. From 459
 * that class is a merged lambda keeping the activity as an Object, which the action casts to
 * [MAIN_ACTIVITY] right as it reads it (see [keepsMainActivity]).
 *
 * The completed duration callback hands over the actual expiration timestamp after each native
 * save. [findTimerChoices] proves its captured preferences and the wide value through the setter.
 * The memory is the one boolean field the check reads. Its class has a static method answering it
 * (or from 457 a constructor taking the session, `LX/0Fev;` on 386314341), holds an
 * [AUTOSCROLL_MEMORY_CALLBACKS] and keeps no other instance boolean. The handler writes it once,
 * with the choice it was handed (see [requireKeepsChoice]). Every other read of it anywhere in the
 * app is found here, so none is left reading Instagram's own value.
 *
 * Where the Reels viewer decides whether to build its scroller is found last, by [findScrollerInstall].
 *
 * Fails when any of them isn't there, or there's more than one, since that's an update this patch
 * hasn't seen.
 */
internal fun BytecodePatchContext.findReelAutoScroll(): ReelAutoScrollSites {
    val checks = methodsLoadingWide(AUTOSCROLL_ACTIVE_FLAG).filter {
        !it.isStatic() && it.returnType == "Z" && it.parameters() == listOf(USER_SESSION)
    }
    val isActive = checks.singleOrNull() ?: refuse(
        "expected one instance ($USER_SESSION) method answering a boolean to load flag 0x${AUTOSCROLL_ACTIVE_FLAG.toString(16)}, found ${checks.size}",
    )
    val clicks = classesLoadingString(AUTOSCROLL_TAP).flatMap { type -> type.methods.filter { loadsString(it, AUTOSCROLL_TAP) } }
    val click = clicks.singleOrNull() ?: refuse("expected one method loading \"$AUTOSCROLL_TAP\", found ${clicks.size}")
    if (click.definingClass != isActive.definingClass) refuse("${click.text()}, which loads \"$AUTOSCROLL_TAP\", isn't in ${isActive.definingClass}")
    if (click.isStatic() || click.returnType != "V" || click.parameters().lastOrNull() != "Z") {
        refuse("${click.text()}, which loads \"$AUTOSCROLL_TAP\", isn't an instance method taking the choice last and returning nothing")
    }
    if (0 in click.jumpTargets()) refuse("something in ${click.text()} jumps back to its first instruction")

    val preferenceClasses = classesHolding(AUTOSCROLL_PREFERENCE).filter { classDef ->
        classDef.methods.any { it.name == "<clinit>" && it.holdsString(AUTOSCROLL_PREFERENCE) }
    }
    val preference = preferenceClasses.singleOrNull()
        ?: refuse("expected one class whose initializer loads \"$AUTOSCROLL_PREFERENCE\", found ${preferenceClasses.size}")
    if (preference.methods.none { it.name == "<clinit>" && it.holdsString(AUTOSCROLL_GETTER_NAME) }) {
        refuse("${preference.type} doesn't name \"$AUTOSCROLL_GETTER_NAME\"")
    }
    val getters = preference.methods.filter {
        it.isStatic() && it.returnType == "Z" && it.parameters().size == 1 && it.parameters().single().startsWith("L")
    }
    val getter = getters.singleOrNull()
        ?: refuse("expected ${preference.type} to have one static getter answering a boolean, found ${getters.size}")
    val setters = preference.methods.filter {
        it.isStatic() && it.returnType == "V" && it.parameters() == listOf(getter.parameters().single(), "Z")
    }
    val setter = setters.singleOrNull()
        ?: refuse("expected ${preference.type} to have one static setter taking a boolean, found ${setters.size}")
    if (isActive.code().none { it.calls(getter) }) refuse("${isActive.text()} doesn't read ${getter.text()}")
    if (click.code().none { it.calls(setter) }) refuse("${click.text()} doesn't save to ${setter.text()}")
    val memories = isActive.code().filter { it.opcode == Opcode.IGET_BOOLEAN }.map { it.field() }.distinctBy { it.text() }
    val memory = memories.singleOrNull()
        ?: refuse("expected ${isActive.text()} to read one boolean field, found ${memories.size}")
    val clickKeeps = click.requireKeepsChoice(setter, memory)
    if (isActive.code().none { it.opcode == Opcode.RETURN } || getter.code().none { it.opcode == Opcode.RETURN }) {
        refuse("${isActive.text()} or ${getter.text()} has no return to answer at")
    }

    val callers = mutableListOf<Pair<ClassDef, Method>>()
    val memoryClasses = mutableListOf<ClassDef>()
    val reads = mutableListOf<Pair<Method, Int>>()
    val reaching = classesCalling(setter.definingClass, setter.name).mapTo(HashSet()) { it.type } +
        classesTouching(memory.definingClass, memory.name).map { it.type }
    classDefForEach { classDef ->
        if (classDef.type.startsWith(EXTENSION_ROOT)) return@classDefForEach
        if (classDef.type == memory.definingClass) memoryClasses += classDef
        if (classDef.type !in reaching) return@classDefForEach
        classDef.methods.forEach { method ->
            val code = method.code()
            if (code.any { it.calls(setter) }) callers += classDef to method
            code.forEachIndexed { index, instruction -> if (instruction.reads(memory)) reads += method to index }
        }
    }
    val memoryClass = memoryClasses.singleOrNull() ?: refuse("${memory.definingClass}, whose boolean ${isActive.text()} reads, isn't in the app")
    // Through 456 a static answers the session's one; from 457 the session makes it through its constructor.
    if (memoryClass.methods.none {
            it.isStatic() && it.returnType == memoryClass.type || it.name == "<init>" && it.parameters() == listOf(USER_SESSION)
        }
    ) {
        refuse("${memoryClass.type}, whose boolean ${isActive.text()} reads, has no static method answering it and no constructor taking the session")
    }
    if (memoryClass.fields.none { it.type == AUTOSCROLL_MEMORY_CALLBACKS && !AccessFlags.STATIC.isSet(it.accessFlags) }) {
        refuse("${memoryClass.type}, whose boolean ${isActive.text()} reads, keeps no $AUTOSCROLL_MEMORY_CALLBACKS")
    }
    val flags = memoryClass.fields.filter { it.type == "Z" && !AccessFlags.STATIC.isSet(it.accessFlags) }.map { it.name }
    if (flags != listOf(memory.name)) refuse("expected ${memoryClass.type} to keep one instance boolean, ${memory.name}, found $flags")
    val memoryReads = reads.filter { (method, _) -> method.text() != isActive.text() }.map { (method, index) ->
        val read = method.code()[index]
        if (read.opcode != Opcode.IGET_BOOLEAN) {
            refuse("${method.text()} reads ${memory.text()} with ${read.opcode.name.lowercase()} at instruction $index, not iget-boolean")
        }
        MemoryRead(method.site(), index, (read as TwoRegisterInstruction).registerA)
    }
    // A copy answers what the check does from the memory, the timer and the getter; 454's reads the timer
    // too, so its memory read alone isn't enough and every return goes through the check's answer.
    val checkCopies = reads.map { it.first }.distinctBy { it.text() }.filter { method ->
        method.text() != isActive.text() && method.isStatic() && method.returnType == "Z" &&
            method.parameters() == listOf(USER_SESSION) && method.code().any { it.calls(getter) }
    }
    if (checkCopies.any { copy -> copy.code().none { it.opcode == Opcode.RETURN } }) {
        refuse("a copy of ${isActive.text()} in ${checkCopies.map { it.text() }} has no return to answer at")
    }
    val others = callers.filter { (_, method) -> method.text() != click.text() }
    val pauses = others.filter { (_, method) ->
        method.name == "onPause" && !method.isStatic() && method.parameters().isEmpty() && method.returnType == "V" &&
            loadsString(method, AUTO_SCROLL_SURFACE)
    }
    val toggles = others - pauses.toSet()
    if (pauses.size != 1 || toggles.size != 1) {
        refuse(
            "expected ${setter.text()} to be called by ${click.text()}, one onPause loading \"$AUTO_SCROLL_SURFACE\" " +
                "and one more method, found ${others.map { it.second.text() }}",
        )
    }
    val (toggleClass, toggle) = toggles.single()
    if (toggle.isStatic() || toggle.returnType != "V" || toggle.parameters().isNotEmpty()) {
        refuse("${toggle.text()}, which saves to ${setter.text()}, isn't an instance method taking and returning nothing")
    }
    if (!toggleClass.keepsMainActivity(toggle)) {
        refuse("${toggleClass.type}, which saves to ${setter.text()}, keeps no $MAIN_ACTIVITY")
    }
    val code = toggle.code()
    val saves = code.indices.filter { code[it].calls(setter) }
    val save = saves.singleOrNull() ?: refuse("${toggle.text()} calls ${setter.text()} ${saves.size} times, expected once")
    val toggleChoice = code[save].argumentRegisters().getOrNull(1)
        ?: refuse("${toggle.text()}'s call to ${setter.text()} names no choice")
    val toggleAt = save + 1
    if (toggleAt >= code.size || toggleAt in toggle.jumpTargets()) {
        refuse("${toggle.text()} has no place right after its call to ${setter.text()} that only that call leads to")
    }
    memoryReads.firstOrNull { it.method.toString() == click.site().toString() || it.method.toString() == toggle.site().toString() }?.let {
        refuse("${it.method} reads ${memory.text()} and hands its choice over too")
    }

    val timer = findTimerChoices(isActive, click, getter.parameters().single())
    val install = findScrollerInstall(isActive)
    // Every index here was read off Instagram's own code, so no method may be changed in two places.
    val changed = listOf(isActive.site(), getter.site(), click.site(), toggle.site(), timer.method) + memoryReads.map { it.method } +
        checkCopies.map { it.site() }
    if (changed.any { it.toString() == install.builder.toString() }) {
        refuse("${install.builder} builds the Reels auto scroller and is changed for something else too")
    }
    if ((changed + install.builder).any { it.toString() == install.lead.constructor.toString() }) {
        refuse("${install.lead.constructor} sets up the Reels auto scroller and is changed for something else too")
    }

    return ReelAutoScrollSites(
        isActive.site(), checkCopies.map { it.site() }, getter.site(), click.site(), click.parameterRegisterNumber(click.parameterTypes.lastIndex), clickKeeps,
        toggle.site(), toggleAt, toggleChoice, memoryReads, timer, install,
    )
}

/**
 * The handler's choice goes to [AUTO_SCROLL_STORED] right after each place it keeps it, then to
 * [AUTO_SCROLL_CHOSEN] first thing; the long-press action's goes to [AUTO_SCROLL_CHOSEN] right after
 * it saves it. Every read of the memory outside the check passes what it read through
 * [AUTO_SCROLL_ANSWER] right after the read. Code put right after an instruction is skipped by a
 * jump to the instruction that followed it, which keeps its label: that jump didn't come through the
 * read or the keeping. The Reels viewer's read of whether auto scroll is offered passes through
 * [AUTO_SCROLL_INSTALL] right after it, in front of the branch that goes by it, which nothing jumps
 * to. In the scroller's constructor, whether it moves on before a reel ends passes through
 * [AUTO_SCROLL_LEAD] and how long before through [AUTO_SCROLL_LEAD_TIME], each right before the
 * write that keeps it, at its label. Then every return of the check passes its answer through
 * [AUTO_SCROLL_ANSWER], and every return of the getter through [AUTO_SCROLL_SAVED], at the return's
 * own label, so a branch straight to a return passes through it too.
 */
internal fun BytecodePatchContext.keepReelAutoScroll(sites: ReelAutoScrollSites) {
    val duration = mutable(sites.timer.method)
    sites.timer.keeps.sortedByDescending { it.after }.forEach { kept ->
        duration.addInstructions(kept.after, "invoke-static/range { v${kept.register} .. v${kept.register + 1} }, $AUTO_SCROLL_TIMER_SET")
    }
    val click = mutable(sites.click)
    sites.clickKeeps.sortedByDescending { it.after }.forEach { kept ->
        click.addInstructions(kept.after, "invoke-static/range { v${kept.register} .. v${kept.register} }, $AUTO_SCROLL_STORED")
    }
    click.addInstructions(
        0,
        "invoke-static/range { v${sites.clickChoice} .. v${sites.clickChoice} }, $AUTO_SCROLL_CHOSEN",
    )
    sites.memoryReads.groupBy { it.method.toString() }.values.forEach { reads ->
        val reader = mutable(reads.first().method)
        reads.sortedByDescending { it.index }.forEach { read ->
            reader.addInstructions(
                read.index + 1,
                """
                    invoke-static/range { v${read.register} .. v${read.register} }, $AUTO_SCROLL_ANSWER
                    move-result v${read.register}
                """,
            )
        }
    }
    mutable(sites.toggle).addInstructions(
        sites.toggleAt,
        "invoke-static/range { v${sites.toggleChoice} .. v${sites.toggleChoice} }, $AUTO_SCROLL_CHOSEN",
    )
    mutable(sites.install.builder).addInstructions(
        sites.install.after,
        """
            invoke-static/range { v${sites.install.register} .. v${sites.install.register} }, $AUTO_SCROLL_INSTALL
            move-result v${sites.install.register}
        """,
    )
    val lead = sites.install.lead
    mutable(lead.constructor).apply {
        // The time's write comes after the switch's, so it goes in first and the switch's index holds.
        addInstructionsAtControlFlowLabel(
            lead.timeAt,
            """
                invoke-static/range { v${lead.timeRegister} .. v${lead.timeRegister} }, $AUTO_SCROLL_LEAD_TIME
                move-result v${lead.timeRegister}
            """,
        )
        addInstructionsAtControlFlowLabel(
            lead.switchAt,
            """
                invoke-static/range { v${lead.switchRegister} .. v${lead.switchRegister} }, $AUTO_SCROLL_LEAD
                move-result v${lead.switchRegister}
            """,
        )
    }
    mutable(sites.isActive).filterEveryBooleanReturn(PATCH, AUTO_SCROLL_ANSWER)
    // A copy's memory read is answered above already; the answer gives the same back for what it gave.
    sites.checkCopies.forEach { mutable(it).filterEveryBooleanReturn(PATCH, AUTO_SCROLL_ANSWER) }
    mutable(sites.getter).filterEveryBooleanReturn(PATCH, AUTO_SCROLL_SAVED)
}

/** The moves that copy a narrow value from one register to another. */
private val PLAIN_MOVES = setOf(Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16)

/**
 * Refuses unless every call in this handler to [setter] saves the choice the handler was handed
 * last, and its one write to [memory] keeps it: the setter's boolean, and the value written, have to
 * be the choice's own register, or a copy of it made by plain moves, with nothing written over the
 * choice or the copy on any path from the start, along branches and exception handlers alike. On
 * 449 the handler copies the choice once (`move/from16`) near its start, keeps the copy in memory
 * where Instagram goes by memory and saves it where Instagram goes by the preference. Answers where
 * each of those happens and which register holds the choice there.
 */
private fun Method.requireKeepsChoice(setter: Method, memory: FieldReference): List<Kept> {
    val writes = code().count { it.writes(memory) }
    if (writes != 1) refuse("expected ${text()} to keep its choice in ${memory.text()} once, found $writes")
    val flow = ControlFlow.of(this)
    val choice = parameterRegisterNumber(parameterTypes.lastIndex)
    // The registers holding the choice on every path into each instruction; null until one reaches it.
    val holding = arrayOfNulls<BitSet>(flow.instructions.size)
    val pending = ArrayDeque<Int>()
    fun flowInto(at: Int, held: BitSet) {
        val known = holding[at]
        val merged = (held.clone() as BitSet).apply { if (known != null) and(known) }
        if (merged != known) {
            holding[at] = merged
            pending += at
        }
    }
    flowInto(0, BitSet().apply { set(choice) })
    while (pending.isNotEmpty()) {
        val at = pending.removeFirst()
        val before = holding[at]!!
        val instruction = flow.instructions[at]
        // An instruction that throws writes nothing, so a handler sees the registers as they were.
        flow.exceptional[at].forEach { flowInto(it, before) }
        val after = before.clone() as BitSet
        if (instruction.opcode.setsRegister()) {
            val destination = (instruction as? OneRegisterInstruction)?.registerA
            if (destination == null) {
                after.clear()
            } else {
                after.clear(destination)
                if (instruction.opcode.setsWideRegister()) after.clear(destination + 1)
                if (instruction.opcode in PLAIN_MOVES && before[(instruction as TwoRegisterInstruction).registerB]) {
                    after.set(destination)
                }
            }
        }
        flow.normal[at].forEach { flowInto(it, after) }
    }
    val kept = mutableListOf<Kept>()
    flow.instructions.forEachIndexed { at, instruction ->
        val (held, where) = when {
            instruction.calls(setter) -> instruction.argumentRegisters().getOrNull(1) to "to ${setter.text()}"
            instruction.writes(memory) -> (instruction as TwoRegisterInstruction).registerA to "in ${memory.text()}"
            else -> return@forEachIndexed
        }
        if (held == null || holding[at]?.get(held) != true || at + 1 >= flow.instructions.size) {
            val verb = if (instruction.calls(setter)) "saves" else "keeps"
            refuse("${text()} $verb something other than its choice, parameter ${parameterTypes.lastIndex} (v$choice), $where at instruction $at")
        }
        kept += Kept(at + 1, held)
    }
    return kept
}

private fun BytecodePatchContext.mutable(site: MethodSite): MutableMethod =
    mutableClassDefBy(site.definingClass).methods.single {
        it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters
    }

private fun Method.site() = MethodSite(definingClass, name, parameters())

private fun Method.parameters(): List<String> = parameterTypes.map(CharSequence::toString)

private fun Method.isStatic() = AccessFlags.STATIC.isSet(accessFlags)

private fun Method.text() = "$definingClass->$name(${parameters().joinToString("")})$returnType"

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Method.holdsString(value: String) = code().any {
    (it.opcode == Opcode.CONST_STRING || it.opcode == Opcode.CONST_STRING_JUMBO) &&
        ((it as ReferenceInstruction).reference as StringReference).string == value
}

/** Whether this instruction calls [method]. */
private fun Instruction.calls(method: Method): Boolean {
    val called = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    return called.definingClass == method.definingClass && called.name == method.name &&
        called.returnType == method.returnType && called.parameterTypes.map(CharSequence::toString) == method.parameters()
}

/** The registers an invoke hands over, in order. */
private fun Instruction.argumentRegisters(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}

private fun Instruction.field(): FieldReference = (this as ReferenceInstruction).reference as FieldReference

/**
 * Whether this class, whose [action] saves the auto scroll choice, keeps a [MAIN_ACTIVITY]: through
 * 458 as an instance field of that type; from 459, where the class is a merged lambda (`LX/0Qzn` on
 * 386513489), as one of its own instance fields that [action] reads and casts to it straight away.
 */
internal fun ClassDef.keepsMainActivity(action: Method): Boolean {
    val own = fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }
    if (own.any { it.type == MAIN_ACTIVITY }) return true
    val code = action.code()
    return code.indices.any { index ->
        val read = code[index]
        val cast = code.getOrNull(index + 1)
        read.opcode == Opcode.IGET_OBJECT && cast?.opcode == Opcode.CHECK_CAST &&
            (cast as ReferenceInstruction).reference.toString() == MAIN_ACTIVITY &&
            (cast as OneRegisterInstruction).registerA == (read as TwoRegisterInstruction).registerA &&
            read.field().let { field -> field.definingClass == type && own.any { it.name == field.name && it.type == field.type } }
    }
}

private fun FieldReference.text() = "$definingClass->$name:$type"

/** Whether this instruction reads or writes [field]. */
private fun Instruction.touches(field: FieldReference): Boolean {
    val touched = (this as? ReferenceInstruction)?.reference as? FieldReference ?: return false
    return touched.definingClass == field.definingClass && touched.name == field.name && touched.type == field.type
}

private fun Instruction.reads(field: FieldReference) = touches(field) && opcode.setsRegister()

private fun Instruction.writes(field: FieldReference) = touches(field) && !opcode.setsRegister()
