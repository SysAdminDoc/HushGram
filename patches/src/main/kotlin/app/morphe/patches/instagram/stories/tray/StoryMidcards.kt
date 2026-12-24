/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.tray

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.settings.EXTENSION_ROOT
import app.morphe.util.ControlFlow
import app.morphe.util.RegisterLiveness
import app.morphe.util.reachingWrites
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderInstruction
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

private const val PATCH = "Hide suggested stories"

internal const val STORY_MIDCARD = "$EXTENSION_PACKAGE/stories/StoriesTray;->midcard(Ljava/lang/String;)Z"

/** The name Instagram gives the type of the full-screen Suggested for you page between stories. */
internal const val SUGGESTED_USERS_MIDCARD = "story_interstitial_suggested_users_midcard"

/** The repository the code adding that page asks first. Instagram keeps its name. */
internal const val SUGGESTED_USERS_REPOSITORY = "Lcom/instagram/reels/midcards/suggestedusers/data/StorySuggestedUsersRepository;"

private const val INTEGER = "Ljava/lang/Integer;"
private const val STRING = "Ljava/lang/String;"
private const val LIST = "Ljava/util/List;"
private val LISTS = setOf(LIST, "Ljava/util/ArrayList;")

/** What the midcard reel's constructor takes after its first object: 454 added a String after the type. */
private val REEL_TAKES = setOf(listOf(INTEGER, LIST, LIST), listOf(INTEGER, STRING, LIST, LIST))

/** The lists a midcard built inline is added to, at a position: 458 adds through AbstractList. */
private val POSITIONAL_LISTS = LISTS + "Ljava/util/AbstractList;"

/** How far a midcard built inline may be from its add, or the branch before it: 458's are 24 and 8 apart. */
private const val INLINE_REACH = 40

private val GOTOS = setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)
private val CONSTANTS = setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST, Opcode.CONST_HIGH16)

private val BRANCHES = setOf(
    Opcode.IF_EQ, Opcode.IF_NE, Opcode.IF_LT, Opcode.IF_GE, Opcode.IF_GT, Opcode.IF_LE,
    Opcode.IF_EQZ, Opcode.IF_NEZ, Opcode.IF_LTZ, Opcode.IF_GEZ, Opcode.IF_GTZ, Opcode.IF_LEZ,
)

private const val HAS_NEXT = "Ljava/util/Iterator;->hasNext()Z"

/**
 * What [hideStoryMidcards] needs: the static `(Integer)String` naming a midcard type, the reel
 * constructor that takes the type and names the reel with it, the static helpers that build and add
 * such a reel for their caller, the methods adding a midcard reel to the viewer's list, either
 * building it themselves or through one of those helpers, and the methods that build a midcard and
 * add it to a list in the middle of other work, answering nothing about it ([inline]).
 */
internal class StoryMidcards(
    val mapper: MethodReference,
    val reel: MethodReference,
    val helpers: List<MethodReference>,
    val adders: List<MethodSite>,
    val inline: List<MethodSite> = emptyList(),
)

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * Finds the code that adds a midcard between stories. On 451 each midcard reel is built with
 * `new Reel(null, type, list, list)` (454 adds a String after the type, so the type stays the
 * constructor's second argument), the type an Integer that the reel's constructor turns into
 * its id through one static `(Integer)String`, the method holding [SUGGESTED_USERS_MIDCARD] among
 * the other types' names (457 asks a string pool for each of them, one merged switch case jumping
 * to one pool call). The adders are the static methods making that call that take the
 * viewer's list and answer a boolean (whether they added a card) or an object they may answer
 * null for (no card). Some builds move one build into a static void helper taking the type as an
 * Integer and the list, which builds the reel with that type and adds it (the x86 453.0.0.57.79
 * build does it for two midcards, and so does the armeabi-v7a 454.0.0.54.77 one), so the methods calling such a helper that answer the same way
 * are adders too. 458.0.0.58.163 builds the Suggested for you page and the Instants card right in
 * the story viewer's reel setup instead, a build followed by an add to a list at a position, so a
 * method that isn't an adder or a helper and builds a midcard that way is found too ([inlineMidcards]);
 * 459's armeabi-v7a build moves the Instants card into a static of its own answering an int, which
 * is found the same way.
 * One of the adders or those methods has to ask [SUGGESTED_USERS_REPOSITORY]. Fails before anything
 * changes when any of it isn't so, since that's an update this patch hasn't seen.
 */
internal fun BytecodePatchContext.findStoryMidcards(): StoryMidcards {
    val mappers = classesLoadingString(SUGGESTED_USERS_MIDCARD).filterNot { it.type.startsWith(EXTENSION_ROOT) }.flatMap { classDef ->
        classDef.methods.filter {
            it.isStatic() && it.parameters() == listOf(INTEGER) && it.returnType == STRING && loadsString(it, SUGGESTED_USERS_MIDCARD)
        }
    }
    if (mappers.isEmpty()) refuse("expected a static (Integer)String holding \"$SUGGESTED_USERS_MIDCARD\", found none")
    val built = mappers.mapNotNull { mapper ->
        val reels = classesCalling(mapper.definingClass, mapper.name).flatMap { classDef ->
            classDef.methods.filter { method ->
                val parameters = method.parameters()
                method.name == "<init>" && parameters.firstOrNull()?.startsWith("L") == true &&
                    parameters.drop(1) in REEL_TAKES && method.calls().any { it.matches(mapper) }
            }
        }
        reels.singleOrNull()?.let { mapper to it }
    }
    val (mapper, reel) = built.singleOrNull()
        ?: refuse("expected one static (Integer)String holding \"$SUGGESTED_USERS_MIDCARD\" with one reel constructor (Object, Integer, [String,] List, List) asking it, found ${built.size}")
    val reelAt = "${reel.definingClass}-><init>(${reel.parameters().joinToString("")})"

    val builders = classesCalling(reel.definingClass, "<init>").filterNot { it.type.startsWith(EXTENSION_ROOT) }
        .flatMap { classDef -> classDef.methods.filter { it.reelBuilds(reel).isNotEmpty() } }
    val helpers = builders.filter { it.addsFromItsType(reel) }
    val callers = helpers.flatMap { helper ->
        classesCalling(helper.definingClass, helper.name).filterNot { it.type.startsWith(EXTENSION_ROOT) }.flatMap { classDef ->
            classDef.methods.filter { method -> method.helperCalls(listOf(helper.reference())).isNotEmpty() }
        }
    }
    val adders = (builders + callers).filter { it.addsToAList() }.distinctBy { it.key() }
    if (adders.isEmpty()) refuse("nothing taking a list builds a midcard with $reelAt")
    val known = (adders + helpers).map { it.key() }.toSet()
    val inline = builders.filter { it.key() !in known && it.inlineMidcards(reel).isNotEmpty() }.distinctBy { it.key() }
    val askers = adders + inline
    if (askers.none { it.asks(SUGGESTED_USERS_REPOSITORY) }) {
        refuse("none of the ${askers.size} midcard adder(s) asks $SUGGESTED_USERS_REPOSITORY")
    }
    return StoryMidcards(
        mapper.reference(),
        reel.reference(),
        helpers.map { it.reference() },
        adders.map { MethodSite(it.definingClass, it.name, it.parameters()) },
        inline.map { MethodSite(it.definingClass, it.name, it.parameters()) },
    )
}

/**
 * One check for a midcard built inline: put in front of instruction [at], right after the build,
 * naming the type in [type] and borrowing [free], with [around] the instruction a yes goes on with,
 * [restored] first, and [instagram] the one a no does.
 */
private class InlineCheck(
    val at: Int, val type: Int, val free: Int, val around: Instruction, val restored: Map<Int, Int>, val instagram: Instruction,
)

/** Where Instagram goes on without a midcard ([at]), and the constants the card's code wrote over that are read there ([restored]). */
private class Around(val at: Int, val restored: Map<Int, Int>)

/**
 * Right after each midcard build in each adder, or right before each call to a helper that builds
 * one: hands the type the reel is built with to [StoryMidcards.mapper], the same name the reel takes
 * as its id, and asks [STORY_MIDCARD]. A yes answers the adder false or null, what it answers when
 * it has no card, before the reel reaches the list. A no runs on into Instagram's own code. The one
 * local it borrows is one nothing reads afterwards; the type's own register, when that's free after
 * a build, does fine. A midcard built inline ([StoryMidcards.inline]) asks the same right after its
 * build, and a yes goes where Instagram goes on without that card ([aroundInlineMidcard]).
 */
internal fun BytecodePatchContext.hideStoryMidcards(midcards: StoryMidcards) {
    // Where each check goes, the register holding the type there, and the instruction Instagram goes
    // on with, for every adder before any is written.
    val plans = midcards.adders.map { site ->
        val method = mutableClassDefBy(site.type).methods.single {
            it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters
        }
        val where = "${site.type}->${site.name}"
        val builds = method.reelBuilds(midcards.reel)
        val helped = method.helperCalls(midcards.helpers)
        if (builds.isEmpty() && helped.isEmpty()) refuse("$where no longer builds a midcard")
        method to builds.map { at -> Triple(at + 1, method.typeRegister(method.getInstruction(at)), method.getInstruction(at + 1)) } +
            helped.map { at ->
                if ((method.implementation!!.instructions[at] as BuilderInstruction).location.labels.isNotEmpty()) {
                    refuse("$where jumps straight to its midcard helper call at $at, so a check before it could be skipped")
                }
                Triple(at, method.helperTypeRegister(method.getInstruction(at)), method.getInstruction(at))
            }
    }
    // The same for each midcard built inline, with the way around the card, also before any is written.
    val inlinePlans = midcards.inline.map { site ->
        val method = mutableClassDefBy(site.type).methods.single {
            it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters
        }
        val where = "${site.type}->${site.name}"
        val builds = method.inlineMidcards(midcards.reel)
        if (builds.isEmpty()) refuse("$where no longer builds a midcard and adds it")
        val entered = method.jumpTargets()
        method to builds.map { build ->
            if (build + 1 in entered) refuse("$where jumps to right after its midcard build at $build, so a check there could be skipped")
            val around = method.aroundInlineMidcard(build, method.reelBuilds(midcards.reel))
                ?: refuse("$where adds the midcard it builds at $build with no way around it this patch can read")
            val free = method.freeLocalsAt(PATCH, build + 1, 1, targets = listOf(around.at), highest = 255).single()
            InlineCheck(
                build + 1, method.typeRegister(method.getInstruction(build)), free, method.getInstruction(around.at),
                around.restored, method.getInstruction(build + 1),
            )
        }
    }
    plans.forEach { (method, checks) ->
        val answer = if (method.returnType == "Z") "return" else "return-object"
        // Placed from the end so the indexes before each one still hold.
        checks.sortedByDescending { it.first }.forEach { (at, type, instagram) ->
            val free = method.freeLocalsAt(PATCH, at, 1, highest = 255).single()
            method.addInstructionsWithLabels(
                at,
                """
                    invoke-static/range { v$type .. v$type }, ${midcards.mapper}
                    move-result-object v$free
                    invoke-static/range { v$free .. v$free }, $STORY_MIDCARD
                    move-result v$free
                    if-eqz v$free, :instagram
                    const/16 v$free, 0x0
                    $answer v$free
                """,
                ExternalLabel("instagram", instagram),
            )
        }
    }
    inlinePlans.forEach { (method, checks) ->
        checks.sortedByDescending { it.at }.forEach { check ->
            method.addInstructionsWithLabels(
                check.at,
                """
                    invoke-static/range { v${check.type} .. v${check.type} }, ${midcards.mapper}
                    move-result-object v${check.free}
                    invoke-static/range { v${check.free} .. v${check.free} }, $STORY_MIDCARD
                    move-result v${check.free}
                """ + if (check.restored.isEmpty()) "if-nez v${check.free}, :around" else """
                    if-eqz v${check.free}, :instagram
                    ${check.restored.entries.joinToString("\n") { (register, value) -> "const v$register, $value" }}
                    goto :around
                """,
                ExternalLabel("around", check.around),
                ExternalLabel("instagram", check.instagram),
            )
        }
    }
}

/** The indexes of the calls to [reel], the midcard reel's constructor. */
private fun Method.reelBuilds(reel: MethodReference): List<Int> =
    implementation?.instructions?.toList().orEmpty().withIndex().filter { (_, instruction) ->
        instruction.opcode.let { it == Opcode.INVOKE_DIRECT || it == Opcode.INVOKE_DIRECT_RANGE } &&
            ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.matches(reel) == true
    }.map { it.index }

/**
 * The midcard builds that go on to add to a list at a position, within [INLINE_REACH] instructions
 * along [straightPath] with no other build, return or throw first: the Suggested for you page and
 * the Instants card 458.0.0.58.163 builds right in the story viewer's reel setup. Rebuilding reels
 * from their ids adds them at no position, so those builds aren't among them.
 */
private fun Method.inlineMidcards(reel: MethodReference): List<Int> {
    val builds = reelBuilds(reel)
    if (builds.isEmpty()) return emptyList()
    val flow = ControlFlow.of(this)
    return builds.filter { build -> flow.straightPath(build + 1, builds).any { flow.instructions[it].addsAtAPosition() } }
}

/**
 * The instructions run from [from] on when every branch falls through and every goto is taken, at
 * most [INLINE_REACH] of them, stopping before any of [stops] and after a return or a throw.
 */
private fun ControlFlow.straightPath(from: Int, stops: Collection<Int>): List<Int> {
    val path = mutableListOf<Int>()
    var at = from
    while (path.size < INLINE_REACH && at < instructions.size && at !in stops && at !in path) {
        path += at
        // A branch lists its target first and the next instruction last; a goto lists its target only.
        at = normal[at].lastOrNull() ?: break
    }
    return path
}

/**
 * Where Instagram goes on when it doesn't add the midcard built inline at [build]. When the first
 * goto after the add goes back to an `Iterator.hasNext()` above the build, the card is one of a
 * loop's (458's Suggested for you page, one per suggestion) and that's the next turn. Otherwise it's
 * where the branch right before the build goes, when nothing else jumps in between (458's Instants
 * card, skipped when there are too few). When only jumps lead into the code building the card and a
 * return comes right before it, it's that return ([exitBefore], 459's armeabi-v7a build outlining the
 * Instants card into a static answering an int). Null when it's none of them, or when a register
 * written between that loop's head, that branch or that return and the build is read on from there:
 * going around the card would hand it a value Instagram's own way there never does. The exception is
 * a constant the branch always finds in that register, which a yes puts back first: 460 loads the
 * Instants card's type over the 1 the reel setup keeps (ReelViewerFragment.A1R on 386614099).
 */
private fun Method.aroundInlineMidcard(build: Int, builds: Collection<Int>): Around? {
    val flow = ControlFlow.of(this)
    val code = flow.instructions
    val add = flow.straightPath(build + 1, builds).firstOrNull { code[it].addsAtAPosition() } ?: return null
    val back = flow.straightPath(add + 1, builds).firstOrNull { code[it].opcode in GOTOS }?.let { flow.normal[it].single() }
    val (from, around) = if (back != null && back < build && code[back].referenceText() == HAS_NEXT) {
        back to back
    } else {
        val entered = jumpTargets()
        val guard = flow.branchBefore(build, entered)
        if (guard != null) {
            val target = flow.normal[guard].first()
            if (target in guard..add) return null
            guard to target
        } else {
            val exit = flow.exitBefore(build, entered) ?: return null
            exit to exit
        }
    }
    val written = (from + 1..build).flatMap { code[it].written() }.toSet()
    val lost = RegisterLiveness.of(this).liveInto(around).filter { it in written }
    if (lost.isNotEmpty() && code[from].opcode !in BRANCHES) return null
    return Around(around, lost.associateWith { constantAt(code, it, from) ?: return null })
}

/** The constant every way to [at] leaves in [register], from one instruction loading it. Null when it holds anything else. */
private fun Method.constantAt(code: List<Instruction>, register: Int, at: Int): Int? {
    if (code.any { it.opcode.setsWideRegister() && (it as? OneRegisterInstruction)?.registerA == register - 1 }) return null
    val load = code[reachingWrites(this, code, register, at).singleOrNull() ?: return null]
    return (load as? NarrowLiteralInstruction)?.takeIf { it.opcode in CONSTANTS }?.narrowLiteral
}

/**
 * The conditional branch the code runs straight from into [build], within [INLINE_REACH]
 * instructions, with nothing in [entered] (where jumps land) after it up to the build. Null otherwise.
 */
private fun ControlFlow.branchBefore(build: Int, entered: Set<Int>): Int? {
    var at = build
    while (build - at < INLINE_REACH) {
        if (at in entered) return null
        at--
        if (at < 0) return null
        val instruction = instructions[at]
        if (instruction.opcode in BRANCHES) return at
        if (!instruction.opcode.canContinue() || instruction is OffsetInstruction) return null
    }
    return null
}

/**
 * The return right before the code that runs straight into [build], within [INLINE_REACH]
 * instructions, when only jumps lead into that code: the way out of a method whose branches jump to
 * the card when it's wanted and fall through to that return when it isn't (459's armeabi-v7a
 * `ReelViewerFragment.A03`, which builds the Instants card alone). Null otherwise.
 */
private fun ControlFlow.exitBefore(build: Int, entered: Set<Int>): Int? {
    var at = build
    while (build - at < INLINE_REACH) {
        if (at in entered) {
            val exit = instructions.getOrNull(at - 1) ?: return null
            return (at - 1).takeIf { exit.opcode in RETURNS }
        }
        at--
        if (at < 0) return null
        val instruction = instructions[at]
        if (!instruction.opcode.canContinue() || instruction is OffsetInstruction) return null
    }
    return null
}

private val RETURNS = setOf(Opcode.RETURN, Opcode.RETURN_WIDE, Opcode.RETURN_OBJECT, Opcode.RETURN_VOID)

/** A call adding to a list at a position, `add(int, Object)`. */
private fun Instruction.addsAtAPosition(): Boolean {
    val called = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    return called.name == "add" && called.definingClass in POSITIONAL_LISTS && called.returnType == "V" &&
        called.parameterTypes.map(CharSequence::toString) == listOf("I", "Ljava/lang/Object;")
}

/** The registers the instruction writes, both halves of a wide one. */
private fun Instruction.written(): List<Int> {
    if (!opcode.setsRegister()) return emptyList()
    val register = (this as? OneRegisterInstruction)?.registerA ?: return emptyList()
    return if (opcode.setsWideRegister()) listOf(register, register + 1) else listOf(register)
}

private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

/**
 * A static method taking a list that answers whether it added something, or an object it answers
 * null for somewhere, as a midcard adder does. Anything else building a midcard reel (rebuilding the
 * viewer's reels from their ids, say) isn't one.
 */
private fun Method.addsToAList(): Boolean {
    if (!isStatic() || LIST !in parameters()) return false
    if (returnType == "Z") return true
    if (!returnType.startsWith("L")) return false
    val code = implementation?.instructions?.toList().orEmpty()
    return code.zipWithNext().any { (load, answer) ->
        load.opcode == Opcode.CONST_4 && (load as NarrowLiteralInstruction).narrowLiteral == 0 &&
            answer.opcode == Opcode.RETURN_OBJECT &&
            (answer as OneRegisterInstruction).registerA == (load as OneRegisterInstruction).registerA
    }
}

/**
 * A static void method taking one Integer and a list that builds the midcard reel with that Integer
 * as the type every time and adds to a list, as the helper some builds outline a midcard build into.
 * The armeabi-v7a 454 build hands the reel a copy of the Integer made first, in code that doesn't
 * branch, so a register that only ever held that copy counts too.
 */
private fun Method.addsFromItsType(reel: MethodReference): Boolean {
    val parameters = parameters()
    if (!isStatic() || returnType != "V" || LIST !in parameters || parameters.count { it == INTEGER } != 1) return false
    if (calls().none { it.name == "add" && it.definingClass in LISTS }) return false
    val code = implementation?.instructions?.toList() ?: return false
    val type = implementation!!.registerCount - parameters.sumOf { it.width() } +
        parameters.takeWhile { it != INTEGER }.sumOf { it.width() }
    val entered = jumpTargets()
    return reelBuilds(reel).all { at ->
        val passed = typeRegister(code[at])
        passed == type || code.copiesInto(passed, type, at, entered)
    }
}

/**
 * Whether the code before [at] runs straight through, never writes [source], and last writes
 * [target] with a plain object move from [source]. Nothing may jump or throw back to [at] or before
 * it from later code ([entered] holds every place a jump or a handler lands), since that way could
 * reach the build with [target] holding something else.
 */
private fun List<Instruction>.copiesInto(target: Int, source: Int, at: Int, entered: Set<Int>): Boolean {
    val before = take(at)
    if (before.any { it.opcode.canContinue().not() || it is OffsetInstruction }) return false
    if (entered.any { it <= at }) return false
    if (before.any { it.writes(source) }) return false
    val copy = before.lastOrNull { it.writes(target) } ?: return false
    return copy.opcode in OBJECT_MOVES && (copy as TwoRegisterInstruction).registerB == source
}

private val OBJECT_MOVES = setOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16)

private fun Instruction.writes(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val written = (this as? OneRegisterInstruction)?.registerA ?: return false
    return written == register || (opcode.setsWideRegister() && written + 1 == register)
}

/** The indexes of the calls to any of [helpers], the static methods building and adding a midcard. */
private fun Method.helperCalls(helpers: List<MethodReference>): List<Int> =
    implementation?.instructions?.toList().orEmpty().withIndex().filter { (_, instruction) ->
        instruction.opcode.let { it == Opcode.INVOKE_STATIC || it == Opcode.INVOKE_STATIC_RANGE } &&
            ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.let { called -> helpers.any { called.matches(it) } } == true
    }.map { it.index }

/** The register holding the type the reel constructor's call [build] passes, its third operand. */
private fun Method.typeRegister(build: Instruction): Int = when (build) {
    is FiveRegisterInstruction -> build.registerE
    is RegisterRangeInstruction -> build.startRegister + 2
    else -> refuse("$definingClass->$name builds a midcard with a ${build.opcode}")
}

/** The register holding the type a helper call [call] passes, the operand of its Integer parameter. */
private fun Method.helperTypeRegister(call: Instruction): Int {
    val parameters = ((call as ReferenceInstruction).reference as MethodReference).parameterTypes.map(CharSequence::toString)
    val operand = parameters.takeWhile { it != INTEGER }.sumOf { it.width() }
    return when (call) {
        is FiveRegisterInstruction -> listOf(call.registerC, call.registerD, call.registerE, call.registerF, call.registerG)[operand]
        is RegisterRangeInstruction -> call.startRegister + operand
        else -> refuse("$definingClass->$name calls a midcard helper with a ${call.opcode}")
    }
}

private fun String.width() = if (this == "J" || this == "D") 2 else 1

private fun Method.asks(type: String): Boolean = implementation?.instructions?.any { instruction ->
    (instruction as? ReferenceInstruction)?.reference?.toString()?.contains(type) == true
} == true

private fun MethodReference.matches(other: MethodReference): Boolean =
    definingClass == other.definingClass && name == other.name && returnType == other.returnType &&
        parameterTypes.map(CharSequence::toString) == other.parameterTypes.map(CharSequence::toString)

private fun Method.reference(): MethodReference =
    ImmutableMethodReference(definingClass, name, parameterTypes.map(CharSequence::toString), returnType)

private fun Method.key(): String = "$definingClass->$name${parameters()}"

private fun Method.calls(): List<MethodReference> = readOnly().implementation?.instructions
    ?.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }.orEmpty()

private fun Method.parameters(): List<String> = parameterTypes.map(CharSequence::toString)

private fun Method.isStatic() = AccessFlags.STATIC.isSet(accessFlags)
