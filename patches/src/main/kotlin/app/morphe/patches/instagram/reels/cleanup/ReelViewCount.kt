/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.download.pandoGetter
import app.morphe.patches.instagram.feed.likes.LIKES_HIDDEN_FIELD
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireFreeAt
import app.morphe.patches.instagram.reels.lowviews.IG_PLAY_COUNT_FIELD
import app.morphe.patches.instagram.reels.lowviews.PLAY_COUNT_FIELD
import app.morphe.patches.instagram.reels.lowviews.VIEW_COUNT_FIELD
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.instagram.reels.partnership.isStaticStub
import app.morphe.util.namedRegisters
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.ImmutableTryBlock
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction

internal const val REEL_VIEW_COUNT = "$EXTENSION_PACKAGE/reels/ReelViewCount;"
internal const val VIEW_COUNT_STATE = "$REEL_VIEW_COUNT->state(Ljava/lang/Object;)Ljava/lang/Object;"
internal const val VIEW_COUNT_LABEL = "$REEL_VIEW_COUNT->label(Ljava/lang/String;)Ljava/lang/String;"
internal const val VIEW_COUNT_DESCRIPTION = "$REEL_VIEW_COUNT->description(Ljava/lang/Object;)Ljava/lang/String;"
internal const val VIEW_COUNT_BUILT = "$REEL_VIEW_COUNT->built(Ljava/lang/Object;)V"

/** The name of the view count's builder, a copy of the comment count's added to the clips UFI. */
internal const val VIEW_COUNT_BUILDER = "hushgramViewCount"

private const val VIEW_COUNT_SWITCH = "Show view counts on reels"
private const val OBJECT = "Ljava/lang/Object;"
private const val INTEGER = "Ljava/lang/Integer;"
private const val BOOLEAN = "Ljava/lang/Boolean;"
private const val LONG = "Ljava/lang/Long;"
private const val STRING = "Ljava/lang/String;"

/** Media's count of views across Instagram and Facebook, which 457 sends with reels that carry none of the other three (#1006). */
internal const val COMBINED_VIEW_COUNT_FIELD = "combined_view_count"

/**
 * Show view counts on reels (#936) puts a reel's play count under its comment count, in the column
 * beside the reel, drawn the way Instagram draws that count.
 *
 * The clips UFI builds the comment count in one method of its own, [builder]: it reads the count's
 * state off the UFI's model, the [modelType] interface held in one of the UFI's fields, at
 * instruction [state], keeps it only when it's the [countType] class, formats its int as the count's
 * text and its description at [describe], and hands both to the UFI's text builder at [build], text
 * in v[text]. The view count is that method copied, [code] frozen before Clean up Reels changes
 * anything, under the name [VIEW_COUNT_BUILDER]. In the copy the state comes from the extension's
 * [VIEW_COUNT_STATE], with the model, and is a [countType] holding the reel's play count or nothing,
 * so there's no view count where the extension answers null, the same as a reel without comments
 * has no comment count. The text goes through [VIEW_COUNT_LABEL], which keeps it as the number alone,
 * and the description comes from [VIEW_COUNT_DESCRIPTION] with the count v[counted] the stock code
 * describes. The rest is the comment count's: its look, its place and its tap, which opens the
 * comments.
 *
 * Every place the UFI adds the comment count to its column gets the view count added right after
 * it, from the same arguments; [adds] is how many there were as found. The model's one getter of the
 * reel's item, [getter], answers [item], which holds the reel's Media in [mediaField], and the
 * extension reads the play counts off Media through the getters [plays], [igPlays] and [views], in
 * that order, as Hide reels with few views does, then the combined view count through [combined]
 * when Media has that getter (#1006), and the poster's choice to hide like and view counts through
 * [hidden].
 */
internal class ReelViewCountSites(
    val builder: Method,
    val code: List<Instruction>,
    val tries: List<ImmutableTryBlock>,
    val registers: Int,
    val state: Int,
    val model: Int,
    val describe: Int,
    val counted: Int,
    val build: Int,
    val text: Int,
    val adds: Int,
    val modelType: String,
    val getter: String,
    val item: String,
    val mediaField: String,
    val countType: String,
    val plays: String,
    val igPlays: String,
    val views: String,
    val hidden: String,
    val combined: String?,
)

/**
 * Where a method of the clips UFI adds the comment count: instruction [at] calls the comment count's
 * builder with [arguments], the answer goes into v[result], and [add] hands it to the column at
 * [at] + 2. The view count goes in at the add's place: a copy of the add for the comment count, then
 * the view count built from the same arguments into v[result], for Instagram's add to hand on. A jump
 * onto that add keeps landing on Instagram's, past the view count.
 */
internal class ViewCountAdd(val method: Method, val at: Int, val call: String, val arguments: String, val result: Int, val add: String)

/** [findReelViewCount], or null with a warning, so Clean up Reels goes in without the view count. */
internal fun BytecodePatchContext.findReelViewCountWhereItFits(commentCount: Method): ReelViewCountSites? = try {
    findReelViewCount(commentCount)
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. Clean up Reels goes in without $VIEW_COUNT_SWITCH.")
    null
}

private fun stopViewCount(why: String): Nothing = throw PatchException("$VIEW_COUNT_SWITCH: $why")

/**
 * Finds [ReelViewCountSites] from [commentCount], the comment count's builder Clean up Reels found,
 * before anything changes. Fails naming what doesn't fit: the builder's state read, its count class,
 * its text and description, the model's reel item and Media, the play count getters, the extension's
 * hooks and stubs, and each place the UFI adds the comment count.
 */
internal fun BytecodePatchContext.findReelViewCount(commentCount: Method): ReelViewCountSites {
    val extension = classDefByOrNull(REEL_VIEW_COUNT) ?: stopViewCount("the extension has no $REEL_VIEW_COUNT")
    listOf(
        Triple("state", listOf(OBJECT), OBJECT), Triple("label", listOf(STRING), STRING),
        Triple("description", listOf(OBJECT), STRING), Triple("media", listOf(OBJECT), OBJECT),
        Triple("playCount", listOf(OBJECT), INTEGER), Triple("igPlayCount", listOf(OBJECT), INTEGER),
        Triple("viewCount", listOf(OBJECT), INTEGER), Triple("countsHidden", listOf(OBJECT), BOOLEAN),
        Triple("combinedViewCount", listOf(OBJECT), LONG), Triple("countState", listOf("I"), OBJECT),
    ).forEach { (name, parameters, returns) ->
        if (extension.methods.none { it.isStaticStub(name, parameters, returns) }) {
            stopViewCount("the extension has no static $name(${parameters.joinToString("")})$returns")
        }
    }

    val builder = commentCount.readOnly()
    val ufi = builder.definingClass
    val where = "the comment count's builder $ufi->${builder.name}"
    val implementation = builder.implementation ?: stopViewCount("$where has no body")
    if (AccessFlags.STATIC.isSet(builder.accessFlags) || !AccessFlags.PRIVATE.isSet(builder.accessFlags)) {
        stopViewCount("$where isn't a private instance method")
    }
    val code = implementation.instructions.toList()

    // The state read: an interface getter of the model, read off the UFI's own field right before,
    // its answer checked against the count class before anything else reads it.
    class StateRead(val at: Int, val read: Int, val model: Int, val modelType: String, val result: Int, val countType: String)
    val reads = code.indices.mapNotNull { at ->
        val call = code[at]
        if (call.opcode != Opcode.INVOKE_INTERFACE && call.opcode != Opcode.INVOKE_INTERFACE_RANGE) return@mapNotNull null
        val reference = call.methodCall() ?: return@mapNotNull null
        if (reference.parameterTypes.isNotEmpty() || !reference.returnType.startsWith("L")) return@mapNotNull null
        val model = call.namedRegisters().singleOrNull() ?: return@mapNotNull null
        val read = (at - 1 downTo 0).firstOrNull { model in code[it].namedRegisters() } ?: return@mapNotNull null
        val field = (code[read] as? ReferenceInstruction)?.reference as? FieldReference
        if (code[read].opcode != Opcode.IGET_OBJECT || (code[read] as TwoRegisterInstruction).registerA != model ||
            field?.definingClass != ufi || field.type != reference.definingClass
        ) return@mapNotNull null
        val moved = code.getOrNull(at + 1)
        if (moved?.opcode != Opcode.MOVE_RESULT_OBJECT) return@mapNotNull null
        val result = (moved as OneRegisterInstruction).registerA
        val check = (at + 2 until code.size).firstOrNull { result in code[it].namedRegisters() } ?: return@mapNotNull null
        val checked = code[check]
        if (checked.opcode != Opcode.INSTANCE_OF || (checked as TwoRegisterInstruction).registerB != result) return@mapNotNull null
        StateRead(at, read, model, field.type, result, ((checked as ReferenceInstruction).reference as TypeReference).type)
    }
    val state = reads.singleOrNull()
        ?: stopViewCount("expected one read of the count's state off the UFI's model in $where, found ${reads.size}")
    val modelClass = classDefByOrNull(state.modelType) ?: stopViewCount("the UFI's model ${state.modelType} isn't in this build")
    if (!AccessFlags.INTERFACE.isSet(modelClass.accessFlags) || !AccessFlags.PUBLIC.isSet(modelClass.accessFlags)) {
        stopViewCount("the UFI's model ${state.modelType} isn't a public interface")
    }

    // The count class: public, made from an int its public constructor keeps in the field the builder reads.
    val countClass = classDefByOrNull(state.countType) ?: stopViewCount("the count's class ${state.countType} isn't in this build")
    if (!AccessFlags.PUBLIC.isSet(countClass.accessFlags) || AccessFlags.INTERFACE.isSet(countClass.accessFlags) ||
        AccessFlags.ABSTRACT.isSet(countClass.accessFlags)
    ) stopViewCount("the count's class ${state.countType} isn't a public class the extension can make")
    val counted = code.drop(state.at).mapNotNull { (it as? ReferenceInstruction)?.reference as? FieldReference }
        .filter { it.definingClass == state.countType && it.type == "I" }.map { it.name }.toSet()
    val constructor = countClass.methods.singleOrNull { it.name == "<init>" && it.parameterTypes.map(Any::toString) == listOf("I") }
        ?: stopViewCount("the count's class ${state.countType} has no constructor taking an int")
    val kept = constructor.readOnly().implementation?.let { body ->
        body.instructions.any { instruction ->
            val field = (instruction as? ReferenceInstruction)?.reference as? FieldReference
            instruction.opcode == Opcode.IPUT && field?.definingClass == state.countType && field.name in counted &&
                (instruction as TwoRegisterInstruction).registerA == body.registerCount - 1
        }
    } == true
    if (!AccessFlags.PUBLIC.isSet(constructor.accessFlags) || !kept) {
        stopViewCount("the count's class ${state.countType} doesn't keep the int its public constructor takes where $where reads it")
    }

    // The text builder: the one call of the UFI's own builder answering what the count's builder does,
    // handed the text first among its strings and the description right after.
    val builds = code.indices.filter { at ->
        val call = code[at]
        (call.opcode == Opcode.INVOKE_DIRECT || call.opcode == Opcode.INVOKE_DIRECT_RANGE) &&
            call.methodCall()?.let { it.definingClass == ufi && it.returnType == builder.returnType } == true
    }
    val build = builds.singleOrNull() ?: stopViewCount("expected one call of the UFI's text builder in $where, found ${builds.size}")
    val buildCall = code[build].methodCall()!!
    val arguments = argumentRegisters(code[build], buildCall, static = false)
    val strings = buildCall.parameterTypes.indices.filter { buildCall.parameterTypes[it].toString() == STRING }
    if (strings.size < 2) stopViewCount("the UFI's text builder ${buildCall.name} takes ${strings.size} strings, not a text and a description")
    val text = arguments[strings[0]]
    val description = arguments[strings[1]]
    if (text > 255) stopViewCount("$where hands the text over in v$text, past what a move-result can name")
    if (build <= state.at) stopViewCount("$where builds its text before it reads the count's state")

    // Nothing may jump into the way from the model's read to the text builder, so it's the one way there.
    val targets = builder.jumpTargets()
    (state.read + 1..build).firstOrNull { it in targets }?.let { stopViewCount("something jumps to instruction $it of $where") }

    // The description: the String call whose answer is the last write of the description's register, taking the count.
    val written = (build - 1 downTo state.at + 1).firstOrNull { at -> code[at].writesTo(description) }
        ?: stopViewCount("$where hands the text builder a description it doesn't make")
    val describe = written - 1
    val describeCall = code.getOrNull(describe)?.methodCall()
    if (code[written].opcode != Opcode.MOVE_RESULT_OBJECT || describeCall == null || describeCall.returnType != STRING ||
        (code[describe].opcode != Opcode.INVOKE_STATIC && code[describe].opcode != Opcode.INVOKE_STATIC_RANGE)
    ) stopViewCount("$where's description isn't the answer of a static call")
    val describeArguments = argumentRegisters(code[describe], describeCall, static = true)
    val countArguments = describeCall.parameterTypes.indices.filter { describeCall.parameterTypes[it].toString() in setOf(OBJECT, INTEGER) }
    val count = countArguments.singleOrNull()?.let { describeArguments[it] }
        ?: stopViewCount("$where's description ${describeCall.name} doesn't take one count")

    // The reel's item and its Media, the way the column's other hooks read them.
    val items = modelClass.methods.mapNotNull { getter ->
        if (AccessFlags.STATIC.isSet(getter.accessFlags) || getter.parameterTypes.isNotEmpty()) return@mapNotNull null
        val item = classDefByOrNull(getter.returnType) ?: return@mapNotNull null
        val media = item.fields.singleOrNull { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == MEDIA } ?: return@mapNotNull null
        Triple(getter, item, media)
    }
    val (getter, item, mediaField) = items.singleOrNull()
        ?: stopViewCount("expected one getter on ${state.modelType} answering a reel item with a Media, found ${items.size}")
    if (!AccessFlags.PUBLIC.isSet(item.accessFlags) || !AccessFlags.PUBLIC.isSet(mediaField.accessFlags)) {
        stopViewCount("the reel item ${item.type} or its Media isn't public")
    }
    val media = classDefByOrNull(MEDIA) ?: stopViewCount("$MEDIA isn't in this build")
    if (!AccessFlags.PUBLIC.isSet(media.accessFlags)) stopViewCount("$MEDIA isn't public")
    fun publicGetter(field: String, returns: String): String {
        // pandoGetter's refusal already starts with the switch's name.
        val found = try {
            pandoGetter(VIEW_COUNT_SWITCH, MEDIA, field, returns)
        } catch (unknown: PatchException) {
            val why = unknown.message ?: "no getter on $MEDIA for $field"
            if (why.startsWith("$VIEW_COUNT_SWITCH: ")) throw unknown
            stopViewCount(why)
        }
        if (!AccessFlags.PUBLIC.isSet(found.accessFlags)) stopViewCount("$MEDIA->${found.name}, its $field, isn't public")
        return found.name
    }
    val plays = publicGetter(PLAY_COUNT_FIELD, INTEGER)
    val igPlays = publicGetter(IG_PLAY_COUNT_FIELD, INTEGER)
    val views = publicGetter(VIEW_COUNT_FIELD, INTEGER)
    val hidden = publicGetter(LIKES_HIDDEN_FIELD, BOOLEAN)
    // The last fallback, and a build without it keeps the other three.
    val combined = try {
        pandoGetter(VIEW_COUNT_SWITCH, MEDIA, COMBINED_VIEW_COUNT_FIELD, LONG).takeIf { AccessFlags.PUBLIC.isSet(it.accessFlags) }?.name
    } catch (_: PatchException) {
        null
    }

    val adds = viewCountAdds(classDefBy(ufi), builder).size

    return ReelViewCountSites(
        builder = builder,
        code = code.map { ImmutableInstruction.of(it) },
        tries = ImmutableTryBlock.immutableListOf(implementation.tryBlocks),
        registers = implementation.registerCount,
        state = state.at,
        model = state.model,
        describe = describe,
        counted = count,
        build = build,
        text = text,
        adds = adds,
        modelType = state.modelType,
        getter = getter.name,
        item = item.type,
        mediaField = mediaField.name,
        countType = state.countType,
        plays = plays,
        igPlays = igPlays,
        views = views,
        hidden = hidden,
        combined = combined,
    )
}

/**
 * Each place a method of the clips UFI [ufi] adds what [builder], the comment count's builder,
 * answers: its call, the answer moved into a register no argument is in, and right after it a
 * one-argument add of the column answering nothing. Nothing may jump onto the answer's move, and
 * nothing may read the answer's register after the add, since the view count is built into it.
 * Something may jump onto the add itself (459's arm64 build shares it with the comment button's add)
 * or past it, since the view count goes in before the add and those jumps go on skipping it. Read as
 * the methods are now. Fails when there's none.
 */
internal fun viewCountAdds(ufi: ClassDef, builder: Method): List<ViewCountAdd> {
    val parameters = builder.parameterTypes.map { it.toString() }
    val adds = ufi.methods.flatMap { method ->
        val view = method.readOnly()
        val code = view.implementation?.instructions?.toList() ?: return@flatMap emptyList()
        val calls = code.indices.filter { at ->
            code[at].methodCall()?.let {
                it.definingClass == builder.definingClass && it.name == builder.name &&
                    it.parameterTypes.map(Any::toString) == parameters && it.returnType == builder.returnType
            } == true
        }
        if (calls.isEmpty()) return@flatMap emptyList()
        val where = "${method.definingClass}->${method.name}"
        val targets = view.jumpTargets()
        calls.map { at ->
            val call = code[at]
            if (call.opcode != Opcode.INVOKE_DIRECT && call.opcode != Opcode.INVOKE_DIRECT_RANGE) {
                stopViewCount("$where calls the comment count's builder with ${call.opcode.name}") // opcode-name-ok
            }
            val moved = code.getOrNull(at + 1)
            val add = code.getOrNull(at + 2)
            val added = add?.methodCall()
            if (moved?.opcode != Opcode.MOVE_RESULT_OBJECT || added == null ||
                (add.opcode != Opcode.INVOKE_VIRTUAL && add.opcode != Opcode.INVOKE_VIRTUAL_RANGE)
            ) stopViewCount("$where doesn't add the comment count it builds at $at to its column right away")
            val result = (moved as OneRegisterInstruction).registerA
            val handed = add.namedRegisters()
            if (added.returnType != "V" || added.parameterTypes.size != 1 || !added.parameterTypes.single().startsWith("L") ||
                handed.size != 2 || handed[1] != result || handed[0] == result
            ) stopViewCount("$where hands the comment count built at $at to something other than a one-argument add")
            val passed = call.namedRegisters()
            if (result in passed) stopViewCount("$where keeps the comment count built at $at in a register it handed the builder")
            if (at + 3 >= code.size) stopViewCount("$where ends right after adding the comment count")
            if (at + 1 in targets) stopViewCount("something jumps to instruction ${at + 1} of $where")
            view.requireFreeAt("$VIEW_COUNT_SWITCH: the comment count's add at ${at + 2}", at + 3, listOf(result))
            val list = handed[0]
            val addArguments = if (add is RegisterRangeInstruction) "{ v$list .. v$result }" else "{ v$list, v$result }"
            ViewCountAdd(method, at, call.opcode.name, registerList(call), result, "${add.opcode.name} $addArguments, $added") // opcode-name-ok
        }
    }
    if (adds.isEmpty()) stopViewCount("nothing in ${ufi.type} adds what ${builder.name} builds")
    return adds
}

/**
 * Adds the view count's builder to the clips UFI, a copy of the comment count's from [sites], asks
 * for it right after each add of the comment count (a copy of that add, with Instagram's own add then
 * handing on the view count), and fills the extension's stubs. Every add is
 * found again as the methods read now, after the rest of Clean up Reels; when they aren't the ones
 * found before anything changed, the view count stays out with a warning.
 */
internal fun BytecodePatchContext.showReelViewCount(sites: ReelViewCountSites) {
    val builder = sites.builder
    val owner = mutableClassDefBy(builder.definingClass)
    val adds = try {
        viewCountAdds(owner, builder)
    } catch (unknown: PatchException) {
        patchLog.warning("${unknown.message}. Clean up Reels goes in without $VIEW_COUNT_SWITCH.")
        return
    }
    if (adds.size != sites.adds) {
        patchLog.warning("$VIEW_COUNT_SWITCH: the comment count is added ${adds.size} times now, not ${sites.adds}. Clean up Reels goes in without it.")
        return
    }

    val copy = ImmutableMethod(
        builder.definingClass, VIEW_COUNT_BUILDER, builder.parameters.map { ImmutableMethodParameter(it.type, null, null) },
        builder.returnType, AccessFlags.PRIVATE.value or AccessFlags.FINAL.value, null, null,
        ImmutableMethodImplementation(sites.registers, sites.code, sites.tries, null),
    ).toMutable()
    // From the last instruction to the first, so each index is still the stock one.
    copy.addInstructions(
        sites.build,
        """
            invoke-static/range { v${sites.text} .. v${sites.text} }, $VIEW_COUNT_LABEL
            move-result-object v${sites.text}
        """,
    )
    copy.replaceInstruction(sites.describe, "invoke-static/range { v${sites.counted} .. v${sites.counted} }, $VIEW_COUNT_DESCRIPTION")
    copy.replaceInstruction(sites.state, "invoke-static/range { v${sites.model} .. v${sites.model} }, $VIEW_COUNT_STATE")
    owner.methods.add(copy)

    val reference = "${builder.definingClass}->$VIEW_COUNT_BUILDER(${builder.parameterTypes.joinToString("")})${builder.returnType}"
    adds.groupBy { "${it.method.name}(${it.method.parameterTypes.joinToString("")})${it.method.returnType}" }.values.forEach { inMethod ->
        val first = inMethod.first().method
        val method = owner.methods.single {
            it.name == first.name && it.parameterTypes.map(Any::toString) == first.parameterTypes.map(Any::toString) &&
                it.returnType == first.returnType
        }
        // In front of the add: whatever jumps onto it keeps its label, so it lands past the view count.
        inMethod.sortedByDescending { it.at }.forEach { site ->
            method.addInstructions(
                site.at + 2,
                """
                    ${site.add}
                    ${site.call} ${site.arguments}, $reference
                    move-result-object v${site.result}
                    invoke-static/range { v${site.result} .. v${site.result} }, $VIEW_COUNT_BUILT
                """,
            )
        }
    }

    // Answers an Object, so its ways out may meet at one return.
    fillStub(
        REEL_VIEW_COUNT, "media", OBJECT, 1,
        """
            if-eqz p0, :none
            check-cast p0, ${sites.modelType}
            invoke-interface { p0 }, ${sites.modelType}->${sites.getter}()${sites.item}
            move-result-object p0
            if-eqz p0, :none
            iget-object p0, p0, ${sites.item}->${sites.mediaField}:$MEDIA
            :none
            return-object p0
        """,
    )
    fillStub(REEL_VIEW_COUNT, "playCount", INTEGER, 1, mediaGetterBody(sites.plays, INTEGER))
    fillStub(REEL_VIEW_COUNT, "igPlayCount", INTEGER, 1, mediaGetterBody(sites.igPlays, INTEGER))
    fillStub(REEL_VIEW_COUNT, "viewCount", INTEGER, 1, mediaGetterBody(sites.views, INTEGER))
    fillStub(REEL_VIEW_COUNT, "countsHidden", BOOLEAN, 1, mediaGetterBody(sites.hidden, BOOLEAN))
    sites.combined?.let { fillStub(REEL_VIEW_COUNT, "combinedViewCount", LONG, 1, mediaGetterBody(it, LONG)) }
    fillStub(
        REEL_VIEW_COUNT, "countState", OBJECT, 2,
        """
            new-instance v0, ${sites.countType}
            invoke-direct { v0, p0 }, ${sites.countType}-><init>(I)V
            return-object v0
        """,
        parameters = listOf("I"),
    )
}

/** A stub's body handing its argument, a Media, to the getter [name] answering [returns]. */
private fun BytecodePatchContext.mediaGetterBody(name: String, returns: String) = """
    check-cast p0, $MEDIA
    invoke-virtual { p0 }, $MEDIA->$name()$returns
    move-result-object p0
    return-object p0
"""

private fun Instruction.methodCall(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

/** Whether the instruction writes [register] as its destination. */
private fun Instruction.writesTo(register: Int): Boolean =
    opcode.setsRegister() && (this as? OneRegisterInstruction)?.registerA.let { it == register || (opcode.setsWideRegister() && it == register - 1) }

/** The register each of [call]'s parameters is handed in, `this` left out unless [static]. */
private fun argumentRegisters(call: Instruction, reference: MethodReference, static: Boolean): List<Int> {
    val named = call.namedRegisters()
    var at = if (static) 0 else 1
    return reference.parameterTypes.map { type ->
        val register = named[at]
        at += if (type.toString() == "J" || type.toString() == "D") 2 else 1
        register
    }
}

/** An invoke's registers the way smali writes them. */
private fun registerList(call: Instruction): String = if (call is RegisterRangeInstruction) {
    "{ v${call.startRegister} .. v${call.startRegister + call.registerCount - 1} }"
} else {
    call.namedRegisters().joinToString(", ", "{ ", " }") { "v$it" }
}
