/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download.reel

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

private const val NI_PATCH = "Download any reel"

internal const val NOT_INTERESTED_TYPE = "$EXTENSION_PACKAGE/download/ReelNotInterestedButton;"
internal const val NOT_INTERESTED_ON = "$NOT_INTERESTED_TYPE->on()Z"
internal const val NOT_INTERESTED_LITHO =
    "$NOT_INTERESTED_TYPE->litho(Ljava/lang/Object;Ljava/lang/Object;JJ)Ljava/lang/Object;"
internal const val NOT_INTERESTED_LITHO_ABOVE_MORE =
    "$NOT_INTERESTED_TYPE->lithoAboveMore(Ljava/lang/Object;Ljava/lang/Object;JJ)Ljava/lang/Object;"
internal const val NOT_INTERESTED_REMEMBER = "$NOT_INTERESTED_TYPE->remember(Ljava/lang/Object;Ljava/lang/Object;)Z"

/**
 * The option Instagram's own Not interested sends for a reel. Instagram 456 dropped the delegate's
 * purge markers, so Not interested is the one public method of a reel's item and state reading it.
 */
internal const val SEE_FEWER = "SEE_FEWER"

/** The Reels viewer's config, a type of Instagram's own library that keeps its name. */
internal const val VIEWER_CONFIG = "Lcom/instagram/clips/intf/ClipsViewerConfig;"

private const val NI_OBJECT = "Ljava/lang/Object;"

/** How many instructions the Download icon's block is, which the icon's block goes in front of. */
internal const val DOWNLOAD_BLOCK = 14

/**
 * What the Not interested icon beside a reel (#191) needs, all found by structure.
 *
 * Instagram's own Not interested is [run], a method of [delegate], the object that binds the
 * viewer's items. It takes the reel's item ([itemType]) and the reel's state ([stateType]). The
 * column's state interface [stateInterface] answers both through [stateGetter] and the viewer's
 * config through [configGetter]. [constructor] is the delegate's constructor, which takes that same
 * config as its parameter [configRegister] (a p register number) and ends at [returnAt].
 */
internal class NotInterestedSite(
    val delegate: String,
    val run: MethodReference,
    val itemType: String,
    val stateType: String,
    val stateInterface: String,
    val configGetter: MethodReference,
    val stateGetter: MethodReference,
    val constructor: MethodReference,
    val configRegister: Int,
    val returnAt: Int,
)

private fun refuseNotInterested(detail: String): Nothing = throw PatchException("$NI_PATCH, the Not interested button beside a reel: $detail")

internal fun Method.readsSeeFewer() = readOnly().implementation?.instructions?.any { instruction ->
    instruction.opcode == Opcode.SGET_OBJECT && ((instruction as ReferenceInstruction).reference as? FieldReference)
        ?.let { it.definingClass == OPTION && it.name == SEE_FEWER } == true
} == true

internal fun Method.parameterNames() = parameterTypes.map(CharSequence::toString)

private fun methodReference(method: Method) =
    ImmutableMethodReference(method.definingClass, method.name, method.parameterNames(), method.returnType)

/**
 * Adds the Not interested button beside a reel (#191) next to the Download one when both columns
 * are as this patch knows them, then the Interested button in front of it (#1002) and the Block
 * button in front of that, which both borrow its delegate. Each is a step of its own: a build where
 * one doesn't fit gets a warning and keeps Download any reel and the Download button without it, and
 * without the Interested and Block buttons when Not interested is the one that doesn't fit.
 */
internal fun BytecodePatchContext.addNotInterestedButtonWhereItFits(site: ReelButtonSite) {
    val found = try {
        findNotInterestedSite(site).also { addNotInterestedButton(site, it) }
    } catch (unknown: PatchException) {
        patchLog.warning("${unknown.message}. $NI_PATCH goes in without the Not interested, Interested or Block buttons beside a reel.")
        return
    }
    try {
        addInterestedButton(site, found, findInterestedSite(site, found))
    } catch (unknown: PatchException) {
        patchLog.warning("${unknown.message}. $NI_PATCH goes in without the Interested button beside a reel.")
    }
    try {
        addBlockButton(site, found, findBlockSite(found))
    } catch (unknown: PatchException) {
        patchLog.warning("${unknown.message}. $NI_PATCH goes in without the Block button beside a reel.")
    }
}

/**
 * Finds what [addNotInterestedButton] needs: Not interested, the one instance method of the reel's
 * item and one more object that reads [SEE_FEWER] in a class whose one constructor takes the viewer's
 * config, that constructor, the column state's getters of the reel's state and of the viewer's
 * config, and the one place the constructor ends. Fails naming what it didn't find exactly once,
 * before anything changes.
 */
internal fun BytecodePatchContext.findNotInterestedSite(site: ReelButtonSite): NotInterestedSite {
    fun configConstructors(type: String) =
        classDefByOrNull(type)?.methods?.filter { it.name == "<init>" && VIEWER_CONFIG in it.parameterNames() }.orEmpty()
    val runs = classesAccessing(OPTION, SEE_FEWER, Opcode.SGET_OBJECT).flatMap { classDef ->
        classDef.methods.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && method.parameterNames().size == 2 &&
                method.parameterNames()[0] == site.itemType && method.parameterNames()[1].startsWith("L") &&
                method.readsSeeFewer()
        }
    }.distinctBy { "${it.definingClass}->${it.name}${it.parameterNames()}" }.filter { configConstructors(it.definingClass).isNotEmpty() }
    val run = runs.singleOrNull()
        ?: refuseNotInterested("expected one method of the reel's item reading $SEE_FEWER beside the viewer's config, found ${runs.size}")
    val init = configConstructors(run.definingClass).singleOrNull()
        ?: refuseNotInterested("expected one constructor of ${run.definingClass} taking $VIEWER_CONFIG")
    val delegate = run.definingClass
    val delegateClass = classDefByOrNull(delegate) ?: refuseNotInterested("the delegate $delegate is missing")
    val arguments = run.parameterNames()
    if (!AccessFlags.PUBLIC.isSet(delegateClass.accessFlags) || !AccessFlags.PUBLIC.isSet(run.accessFlags) ||
        AccessFlags.STATIC.isSet(run.accessFlags) || run.returnType != "V" || arguments.size != 2 ||
        arguments.any { !it.startsWith("L") }
    ) {
        refuseNotInterested("$delegate->${run.name} isn't a public method of a reel's item and state")
    }

    val state = classDefByOrNull(site.state.type) ?: refuseNotInterested("the column's state ${site.state.type} is missing")
    fun getter(returns: String): Method = state.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.isEmpty() && it.returnType == returns
    }.singleOrNull() ?: refuseNotInterested("expected one getter of $returns in the column's state ${state.type}")
    val stateGetter = getter(arguments[1])
    val configGetter = getter(VIEWER_CONFIG)
    if (!AccessFlags.PUBLIC.isSet(state.accessFlags) || !AccessFlags.PUBLIC.isSet(stateGetter.accessFlags) ||
        !AccessFlags.PUBLIC.isSet(configGetter.accessFlags)
    ) {
        refuseNotInterested("the column's state ${state.type} or its getters aren't public")
    }

    val parameters = init.parameterNames()
    val configAt = parameters.indices.filter { parameters[it] == VIEWER_CONFIG }.singleOrNull()
        ?: refuseNotInterested("expected one $VIEWER_CONFIG parameter in the constructor of $delegate")
    val register = 1 + parameters.take(configAt).sumOf { if (it == "J" || it == "D") 2 else 1 }

    val body = mutableClassDefBy(delegate).methods.singleOrNull { it.name == "<init>" && it.parameterNames() == parameters }
        ?: refuseNotInterested("expected one constructor of $delegate taking ${parameters.joinToString()}")
    val code = body.implementation?.instructions?.toList() ?: refuseNotInterested("the constructor of $delegate has no body")
    val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_VOID }
    val returnAt = returns.singleOrNull()
        ?: refuseNotInterested("expected one return in the constructor of $delegate, found ${returns.size}")
    if (returnAt != code.lastIndex || returnAt in body.jumpTargets()) {
        refuseNotInterested("the constructor of $delegate doesn't end in a return nothing jumps to")
    }
    if (body.localRegisterCount() < 2) refuseNotInterested("the constructor of $delegate has fewer than two local registers")
    if (classDefByOrNull(NOT_INTERESTED_TYPE) == null) refuseNotInterested("$NOT_INTERESTED_TYPE is missing")

    return NotInterestedSite(
        delegate, methodReference(run), arguments[0], arguments[1], state.type, methodReference(configGetter),
        methodReference(stateGetter), methodReference(init), register, returnAt,
    )
}

/**
 * Right in front of the Download icon's block at each of [site]'s places, asks the extension whether
 * the Not interested icon is on, and when it is hands it the column, the column's color filter and
 * the size and margin Save was handed, and adds the icon it answers to the column. The Download
 * block is left as it was, so it still runs after this one and skips on its own. Then the delegate's
 * constructor reports the delegate with the viewer's config, and the bridges the extension reads the
 * column's config and state and runs Instagram's own Not interested through are written.
 */
internal fun BytecodePatchContext.addNotInterestedButton(site: ReelButtonSite, found: NotInterestedSite) {
    val render = mutableClassDefBy(site.column).methods.single {
        it.name == site.render.name && it.parameterNames() == site.render.parameterTypes.map(CharSequence::toString) &&
            it.returnType == site.render.returnType
    }
    // Everything that can refuse is checked before anything changes.
    val bridges = mutableClassDefBy(NOT_INTERESTED_TYPE)
    fun stub(name: String, returns: String, vararg parameters: String) = bridges.methods.singleOrNull {
        it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == returns &&
            it.parameterNames() == parameters.toList()
    } ?: throw PatchException("$NI_PATCH: $NOT_INTERESTED_TYPE has no static $returns $name(${parameters.joinToString()})")
    val configOf = stub("notInterestedConfig", NI_OBJECT, NI_OBJECT)
    val stateOf = stub("notInterestedState", NI_OBJECT, NI_OBJECT)
    val runOf = stub("notInterestedRun", NI_OBJECT, NI_OBJECT, NI_OBJECT, NI_OBJECT)
    val ascending = site.sites.sortedBy { it.at }
    val starts = ascending.mapIndexed { rank, place -> place to place.at + DOWNLOAD_BLOCK * rank }
    for ((_, start) in starts) {
        val first = render.implementation?.instructions?.elementAtOrNull(start)
        if ((first as? ReferenceInstruction)?.reference.toString() != REEL_BUTTON_ON) {
            throw PatchException("$NI_PATCH: the Download button's block isn't where the Not interested button goes in $start")
        }
    }
    val constructor = mutableClassDefBy(found.delegate).methods.single {
        it.name == "<init>" && it.parameterNames() == found.constructor.parameterTypes.map(CharSequence::toString)
    }

    starts.sortedByDescending { it.second }.forEach { (place, start) ->
        val litho = if (place.aboveMore) NOT_INTERESTED_LITHO_ABOVE_MORE else NOT_INTERESTED_LITHO
        render.addInstructionsWithLabels(
            start,
            columnIconBlock(site, place, NOT_INTERESTED_ON, litho),
            ExternalLabel("skip", render.getInstruction(start)),
        )
    }

    // The delegate is made with the viewer's config, which the column's state hands back. Both locals
    // are free where the constructor ends, as nothing reads one after its return.
    constructor.addInstructions(
        found.returnAt,
        """
            move-object/from16 v0, p${found.configRegister}
            move-object/from16 v1, p0
            invoke-static { v0, v1 }, $NOT_INTERESTED_REMEMBER
        """,
    )

    rewriteStub(
        bridges, configOf, 0,
        """
            check-cast p0, ${site.column}
            iget-object p0, p0, ${site.state}
            invoke-interface { p0 }, ${found.configGetter}
            move-result-object p0
            return-object p0
        """,
    )
    rewriteStub(
        bridges, stateOf, 0,
        """
            check-cast p0, ${site.column}
            iget-object p0, p0, ${site.state}
            invoke-interface { p0 }, ${found.stateGetter}
            move-result-object p0
            return-object p0
        """,
    )
    rewriteStub(
        bridges, runOf, 0,
        """
            check-cast p0, ${found.delegate}
            check-cast p1, ${found.itemType}
            check-cast p2, ${found.stateType}
            invoke-virtual { p0, p1, p2 }, ${found.run}
            const/4 p0, 0x0
            return-object p0
        """,
    )
}

/**
 * The fourteen instructions that add an extension's icon to the column at [place]: ask [on], and
 * when it answers yes hand [litho] the column, the column's color filter and the size and margin Save
 * was handed, and add what it answers with the column's own add. Each jumps to `:skip`, the
 * instruction the block goes in front of.
 */
internal fun columnIconBlock(site: ReelButtonSite, place: ReelSaveSite, on: String, litho: String): String {
    val w = place.window
    val s = place.first
    val tint = if (site.tintPrivate) "invoke-direct/range" else "invoke-virtual/range"
    return """
        invoke-static {}, $on
        move-result v$w
        if-eqz v$w, :skip
        $tint { v$s .. v${s + 1} }, ${site.tint}
        move-result-object v${w + 1}
        move-object/from16 v$w, v$s
        move-wide/from16 v${w + 2}, v${s + 2}
        move-wide/from16 v${w + 4}, v${s + 4}
        invoke-static/range { v$w .. v${w + 5} }, $litho
        move-result-object v${w + 1}
        if-eqz v${w + 1}, :skip
        move-object/from16 v$w, v${place.list}
        check-cast v${w + 1}, ${site.addType}
        invoke-virtual/range { v$w .. v${w + 1} }, ${site.add}
    """
}

/** Swaps [stub] of [bridges] for the same method with [locals] locals and [body]. */
internal fun rewriteStub(bridges: MutableClass, stub: MutableMethod, locals: Int, body: String) {
    val parameters = stub.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }
    bridges.methods.remove(stub)
    bridges.methods.add(
        ImmutableMethod(
            stub.definingClass, stub.name, stub.parameters, stub.returnType, stub.accessFlags, stub.annotations,
            stub.hiddenApiRestrictions, ImmutableMethodImplementation(locals + parameters, emptyList(), null, null),
        ).toMutable().apply { addInstructions(0, body) },
    )
}

internal const val INTERESTED_TYPE = "$EXTENSION_PACKAGE/download/ReelInterestedButton;"
internal const val INTERESTED_ON = "$INTERESTED_TYPE->on()Z"
internal const val INTERESTED_LITHO = "$INTERESTED_TYPE->litho(Ljava/lang/Object;Ljava/lang/Object;JJ)Ljava/lang/Object;"
internal const val INTERESTED_LITHO_ABOVE_MORE =
    "$INTERESTED_TYPE->lithoAboveMore(Ljava/lang/Object;Ljava/lang/Object;JJ)Ljava/lang/Object;"

/** The option the reel menu's own Interested row sends, where its Not interested row sends [SEE_FEWER]. */
internal const val SEE_MORE = "SEE_MORE"

/** The name of the delegate's copy of Not interested that sends [SEE_MORE], which the Interested icon runs. */
internal const val INTERESTED_RUN = "hushgramInterested"

/**
 * What the Interested icon beside a reel (#1002) needs: [at], the one option read of the delegate's
 * Not interested, a read of [SEE_FEWER] into v[register], and [run], the copy of Not interested
 * reading [SEE_MORE] there instead, which is the reel menu's Interested.
 */
internal class InterestedSite(val at: Int, val register: Int, val run: MethodReference)

private fun refuseInterested(detail: String): Nothing = throw PatchException("$NI_PATCH, the Interested button beside a reel: $detail")

/**
 * Finds what [addInterestedButton] needs, with [found]'s Not interested in place. Instagram's reel menu
 * runs Interested exactly as it runs Not interested (the menu controller is handed the reel's item and
 * state, then the option), with [SEE_MORE] for [SEE_FEWER], so Not interested's one option read is
 * the one difference. Fails naming what it didn't find, before anything changes.
 */
internal fun BytecodePatchContext.findInterestedSite(site: ReelButtonSite, found: NotInterestedSite): InterestedSite {
    val bridges = classDefByOrNull(INTERESTED_TYPE) ?: refuseInterested("$INTERESTED_TYPE is missing")
    if (bridges.methods.none {
            it.name == "interestedRun" && AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == NI_OBJECT &&
                it.parameterNames() == listOf(NI_OBJECT, NI_OBJECT, NI_OBJECT)
        }
    ) {
        refuseInterested("$INTERESTED_TYPE has no static interestedRun(Object, Object, Object)")
    }
    val option = classDefByOrNull(OPTION) ?: refuseInterested("$OPTION is missing")
    if (option.fields.none { it.name == SEE_MORE && it.type == OPTION && AccessFlags.STATIC.isSet(it.accessFlags) }) {
        refuseInterested("$OPTION has no $SEE_MORE")
    }
    val delegate = classDefByOrNull(found.delegate) ?: refuseInterested("the delegate ${found.delegate} is missing")
    if (delegate.methods.any { it.name == INTERESTED_RUN }) refuseInterested("${found.delegate} already has $INTERESTED_RUN")
    val parameters = found.run.parameterTypes.map(CharSequence::toString)
    val run = delegate.methods.singleOrNull { it.name == found.run.name && it.parameterNames() == parameters && it.returnType == "V" }
        ?: refuseInterested("${found.run} is missing")
    val code = run.readOnly().implementation?.instructions?.toList() ?: refuseInterested("${found.run} has no body")
    val reads = code.indices.filter { at ->
        code[at].opcode == Opcode.SGET_OBJECT && ((code[at] as ReferenceInstruction).reference as FieldReference).definingClass == OPTION
    }
    val at = reads.singleOrNull() ?: refuseInterested("expected ${found.run} to read one option, found ${reads.size}")
    if (((code[at] as ReferenceInstruction).reference as FieldReference).name != SEE_FEWER) {
        refuseInterested("the option ${found.run} reads isn't $SEE_FEWER")
    }
    findPlayerIconStarts(site, INTERESTED_TYPE, "Interested")
    return InterestedSite(at, (code[at] as OneRegisterInstruction).registerA, ImmutableMethodReference(found.delegate, INTERESTED_RUN, parameters, "V"))
}

/**
 * Right in front of the Not interested icon's block at each of [site]'s places, the Interested icon's
 * block, the way the other icons join the column. The delegate gains [interested]'s copy of Not
 * interested that sends [SEE_MORE], and the bridge the extension runs it through is written.
 */
internal fun BytecodePatchContext.addInterestedButton(site: ReelButtonSite, found: NotInterestedSite, interested: InterestedSite) {
    val render = mutableClassDefBy(site.column).methods.single {
        it.name == site.render.name && it.parameterNames() == site.render.parameterTypes.map(CharSequence::toString) &&
            it.returnType == site.render.returnType
    }
    // Everything that can refuse is checked before anything changes.
    val starts = findPlayerIconStarts(site, INTERESTED_TYPE, "Interested")
    for ((_, start) in starts) {
        val first = render.implementation?.instructions?.elementAtOrNull(start)
        if ((first as? ReferenceInstruction)?.reference.toString() != NOT_INTERESTED_ON) {
            refuseInterested("the Not interested button's block isn't the first at $start")
        }
    }
    val bridges = mutableClassDefBy(INTERESTED_TYPE)
    val runOf = bridges.methods.single {
        it.name == "interestedRun" && AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterNames() == listOf(NI_OBJECT, NI_OBJECT, NI_OBJECT)
    }
    val delegate = mutableClassDefBy(found.delegate)
    val stock = ImmutableMethod.of(
        delegate.methods.single {
            it.name == found.run.name && it.parameterNames() == found.run.parameterTypes.map(CharSequence::toString) && it.returnType == "V"
        }.readOnly(),
    )
    val body = stock.implementation ?: refuseInterested("${found.run} has no body")
    val code = body.instructions.toList()
    val read = (code.getOrNull(interested.at) as? ReferenceInstruction)?.reference as? FieldReference
    if (code[interested.at].opcode != Opcode.SGET_OBJECT || read?.definingClass != OPTION || read.name != SEE_FEWER) {
        refuseInterested("${found.run} no longer reads $SEE_FEWER at ${interested.at}")
    }

    addPlayerIcons(site, starts, INTERESTED_ON, INTERESTED_LITHO, INTERESTED_LITHO_ABOVE_MORE)
    // The same body, the same size: one sget-object for another, so every branch still lands where it did.
    val swapped = code.mapIndexed { index, instruction ->
        if (index == interested.at) ImmutableInstruction21c(Opcode.SGET_OBJECT, interested.register, ImmutableFieldReference(OPTION, SEE_MORE, OPTION))
        else instruction
    }
    delegate.methods.add(
        ImmutableMethod(
            found.delegate, INTERESTED_RUN, stock.parameters, "V", stock.accessFlags, emptySet(), emptySet(),
            ImmutableMethodImplementation(body.registerCount, swapped, body.tryBlocks, null),
        ).toMutable(),
    )
    rewriteStub(
        bridges, runOf, 0,
        """
            check-cast p0, ${found.delegate}
            check-cast p1, ${found.itemType}
            check-cast p2, ${found.stateType}
            invoke-virtual { p0, p1, p2 }, ${interested.run}
            const/4 p0, 0x0
            return-object p0
        """,
    )
}
