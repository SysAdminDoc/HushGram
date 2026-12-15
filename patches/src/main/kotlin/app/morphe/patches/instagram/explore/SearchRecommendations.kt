/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.feed.back.enumConstantName
import app.morphe.patches.instagram.feed.sound.writesReaching
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.util.ControlFlow
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.cloneMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Hide the Explore grid"

internal const val SEARCH_RECOMMENDATIONS = "$EXTENSION_PACKAGE/explore/SearchRecommendations;"
internal const val RECOMMENDATION_UNITS = "$SEARCH_RECOMMENDATIONS->units(Ljava/lang/Object;)Ljava/lang/Object;"

/** Asked first thing in a results page's answer to whether more pages come after it, with the page's units. */
internal const val LAST_PAGE = "$SEARCH_RECOMMENDATIONS->lastPage(Ljava/lang/Object;)Z"

/** The stub the patch fills with Instagram's own check of a results unit. */
internal const val SEARCH_RECOMMENDATION_READER = "$EXTENSION_PACKAGE/explore/SearchRecommendationReader;"
internal const val IS_RECOMMENDATION = "isRecommendation"
internal const val IS_RECOMMENDATION_SHAPE = "(Ljava/lang/Object;)Z"

/** The second stub, filled with a test of a unit's kind against [HEADER_KIND]. Same shape as the first. */
internal const val IS_HEADER = "isHeader"

/**
 * The kind of results unit that's a section's title. The You may also like title is one, a unit of
 * its own right before the block, and both builders look at the unit after a title to see whether
 * it's the block's.
 */
internal const val HEADER_KIND = "HEADER"

private const val ENUM = "Ljava/lang/Enum;"

/**
 * The marker Instagram's server puts on the You may also like unit at the end of search results.
 * Only the check of a unit for it and a few logging classes load it.
 */
internal const val END_OF_SERP_RECOMMENDATION = "end_of_serp_recommendation"

private const val UNITS_LIST = "Ljava/util/List;"
private const val OBJECT = "Ljava/lang/Object;"

/** The Kotlin lambda bridge every merged lambda class carries, `invoke(Object, Object)Object`. */
internal const val LAMBDA_INVOKE = "invoke"
internal const val LAMBDA_SHAPE = "($OBJECT$OBJECT)$OBJECT"

private val COPIES = setOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16)

/**
 * Instagram's check of a results unit for [END_OF_SERP_RECOMMENDATION] (as a smali reference), the
 * unit's class, the getter of its kind and the [HEADER_KIND] constant (both smali references), and
 * the two builders of the results page it's asked in: a lambda handed the list of units as its
 * second argument, with each place it casts that argument to a list and the register it's in there
 * ([lambdaCasts]), and a static builder taking the list as its one list parameter. Then a page of
 * results: its class, the name of its `()Z` answer to whether more pages come after it, and the
 * field holding its units (a smali reference).
 */
internal class SearchRecommendationSites(
    val predicate: String,
    val unitType: String,
    val kindGetter: String,
    val headerKind: String,
    val lambdaType: String,
    val lambdaCasts: List<Pair<Int, Int>>,
    val builderType: String,
    val builderName: String,
    val builderParameters: List<String>,
    val builderRegister: Int,
    val pageType: String,
    val moreName: String,
    val pageUnits: String,
)

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * Finds the one static check taking one unit and answering a boolean that loads
 * [END_OF_SERP_RECOMMENDATION], then every method outside its class asking it. Two of them build
 * the results page out of the list of units: the merged lambda whose `invoke` casts its second
 * argument to a list before it asks the check, and the static method with one list parameter. Up to
 * 457 the cast came before the lambda's first branch. 458 merges two more bodies into the class
 * behind a `$t` test (`LX/0Vtj;->invoke` on 386421780), two of the three taking the units, so
 * every such cast is a site and no path may reach the check around them all. 459's 32-bit builds
 * ask through helpers of the check's own class, called on its singleton (`LX/0J1a;->A03` and `A04`
 * on 386513438), so calling one of those counts as asking. Other
 * askers (a timing logger on 454) take no list and are left alone. One more, the static reducer
 * that hands back the results state it's given, reads a fetched page's units from one list field
 * and asks the page whether more pages come after it, in a final `()Z` method of the page's class.
 * The check, its class and the unit's class are public, since the extension asks it, the extension
 * carries the stub the check goes in, and nothing may jump back to the start of either builder or
 * the page's answer, where the hooks go. Fails before anything changes when any of it isn't so,
 * since that's an update this patch hasn't seen.
 */
internal fun BytecodePatchContext.findSearchRecommendations(): SearchRecommendationSites {
    val checks = classesLoadingString(END_OF_SERP_RECOMMENDATION).flatMap { classDef ->
        classDef.methods.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "Z" && method.parameterTypes.size == 1 &&
                loadsString(method, END_OF_SERP_RECOMMENDATION)
        }
    }
    val check = checks.singleOrNull()
        ?: refuse("expected one static check of a results unit loading $END_OF_SERP_RECOMMENDATION, found ${checks.size}")
    val where = "${check.definingClass}->${check.name}"
    val unitType = check.parameterTypes.single().toString()
    val owner = classDefByOrNull(check.definingClass)
    val unit = classDefByOrNull(unitType)
    if (owner == null || unit == null || !AccessFlags.PUBLIC.isSet(owner.accessFlags) ||
        !AccessFlags.PUBLIC.isSet(check.accessFlags) || !AccessFlags.PUBLIC.isSet(unit.accessFlags)
    ) {
        refuse("$where or its unit $unitType isn't public")
    }

    // The check reads the unit's kind (an enum) before its marker; the title kind is the enum's HEADER.
    val kindReads = check.implementation?.instructions?.toList().orEmpty().mapNotNull { instruction ->
        if (instruction.opcode != Opcode.INVOKE_VIRTUAL && instruction.opcode != Opcode.INVOKE_VIRTUAL_RANGE) return@mapNotNull null
        val called = (instruction as ReferenceInstruction).reference as? MethodReference ?: return@mapNotNull null
        called.takeIf {
            it.definingClass == unitType && it.parameterTypes.isEmpty() && classDefByOrNull(it.returnType)?.superclass == ENUM
        }
    }.distinctBy { it.toString() }
    val kindRead = kindReads.singleOrNull() ?: refuse("expected $where to read one kind of its unit, found ${kindReads.size}")
    val kind = classDefByOrNull(kindRead.returnType)!!
    val getter = unit.methods.singleOrNull { it.name == kindRead.name && it.shapeText() == "()${kindRead.returnType}" }
    val headers = kind.fields.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.type == kind.type && enumConstantName(kind, it) == HEADER_KIND
    }
    val header = headers.singleOrNull() ?: refuse("expected one $HEADER_KIND kind in ${kind.type}, found ${headers.size}")
    if (getter == null || !AccessFlags.PUBLIC.isSet(getter.accessFlags) || !AccessFlags.PUBLIC.isSet(kind.accessFlags) ||
        !AccessFlags.PUBLIC.isSet(header.accessFlags)
    ) {
        refuse("$kindRead or ${kind.type}'s $HEADER_KIND isn't public")
    }

    val reader = classDefByOrNull(SEARCH_RECOMMENDATION_READER) ?: refuse("the extension has no $SEARCH_RECOMMENDATION_READER")
    for (name in listOf(IS_RECOMMENDATION, IS_HEADER)) {
        val stub = reader.methods.singleOrNull {
            it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.shapeText() == IS_RECOMMENDATION_SHAPE
        } ?: refuse("$SEARCH_RECOMMENDATION_READER has no static $name$IS_RECOMMENDATION_SHAPE")
        if (stub.implementation == null) refuse("$SEARCH_RECOMMENDATION_READER->$name has no code to fill")
    }

    val asking = listOf<MethodReference>(check) + owner.methods.filter { method -> !method.sameAs(check) && method.asks(listOf(check)) }
    val askers = asking.flatMap { asked ->
        classesCalling(asked.definingClass, asked.name, asked.parameterTypes.map(CharSequence::toString), asked.returnType)
    }.distinctBy { it.type }
        .filter { it.type != check.definingClass }
        .flatMap { classDef -> classDef.methods.filter { it.asks(asking) } }
    val lambdas = askers.filter { it.name == LAMBDA_INVOKE && it.shapeText() == LAMBDA_SHAPE }
    val lambda = lambdas.singleOrNull()
        ?: refuse("expected one lambda asking $where, found ${lambdas.size}")
    val lambdaCasts = lambda.listCastsOf(1)
    if (lambdaCasts.isEmpty() || lambda.asksAround(asking, lambdaCasts.map { it.first })) {
        refuse("${lambda.definingClass}->invoke doesn't cast its second argument to a list before it asks $where")
    }
    val builders = askers.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.count { type -> type.toString() == UNITS_LIST } == 1
    }
    val builder = builders.singleOrNull()
        ?: refuse("expected one static builder taking a list and asking $where, found ${builders.size}")
    // The reducer folding a fetched page into the results state hands back the state it's given. It
    // reads the page's units from one list field and asks the page one yes or no question: whether
    // more pages come after it, which is what puts the load more button under the results.
    val reducers = askers.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.any { type -> type.toString() == it.returnType }
    }
    val reducer = reducers.singleOrNull()
        ?: refuse("expected one static reducer asking $where that hands back the state it's given, found ${reducers.size}")
    val reducerName = "${reducer.definingClass}->${reducer.name}"
    val reducerParameters = reducer.parameterTypes.map(CharSequence::toString).toSet()
    val reducerReferences = reducer.implementation?.instructions?.toList().orEmpty().mapNotNull { (it as? ReferenceInstruction)?.reference }
    val questions = reducerReferences.filterIsInstance<MethodReference>()
        .filter { it.definingClass in reducerParameters && it.parameterTypes.isEmpty() && it.returnType == "Z" }
        .distinctBy { it.toString() }
    val question = questions.singleOrNull() ?: refuse("expected $reducerName to ask its page one yes or no question, found ${questions.size}")
    val pageType = question.definingClass
    val unitFields = reducerReferences.filterIsInstance<FieldReference>()
        .filter { it.definingClass == pageType && it.type == UNITS_LIST }
        .distinctBy { it.toString() }
    val unitField = unitFields.singleOrNull() ?: refuse("expected $reducerName to read one list of $pageType, found ${unitFields.size}")
    val pageClass = classDefByOrNull(pageType) ?: refuse("no class $pageType")
    val more = pageClass.methods.singleOrNull { it.name == question.name && it.shapeText() == "()Z" }
    if (more == null || more.implementation == null || AccessFlags.STATIC.isSet(more.accessFlags)) refuse("$question isn't code of $pageType")
    if (!AccessFlags.FINAL.isSet(more.accessFlags) && !AccessFlags.FINAL.isSet(pageClass.accessFlags)) refuse("$question isn't final")
    // The hook reads the units into the method's first local with a 4-bit iget, so it needs one
    // besides `this`, and `this` no higher than v15.
    val registers = more.implementation!!.registerCount
    if (registers < 2) refuse("$question has no register of its own")
    if (registers > 16) refuse("$question keeps this past v15")

    for (method in listOf(builder, more)) {
        if (0 in method.jumpTargets()) refuse("something in ${method.definingClass}->${method.name} jumps back to its start")
    }

    val builderParameters = builder.parameterTypes.map(CharSequence::toString)
    return SearchRecommendationSites(
        "$where($unitType)Z", unitType, kindRead.toString(), "${kind.type}->${header.name}:${kind.type}",
        lambda.definingClass, lambdaCasts,
        builder.definingClass, builder.name, builderParameters, builder.parameterRegisterNumber(builderParameters.indexOf(UNITS_LIST)),
        pageType, more.name, unitField.toString(),
    )
}

/**
 * Fills [SEARCH_RECOMMENDATION_READER]'s stubs with Instagram's check and a test of the unit's kind
 * against [HEADER_KIND], each asked only of a unit of its class, and passes both builders' list of
 * units through [RECOMMENDATION_UNITS], which hands back the list without the You may also like
 * units and their title while the switch is on: first thing in the static builder, whose parameter
 * is a list, so the answer is cast back to one, and in the lambda right before each of its own casts
 * of the argument to a list, later ones first so the earlier indexes hold. The page's answer to whether more
 * pages come after it starts by asking [LAST_PAGE] about its units, and answers no when told to.
 */
internal fun BytecodePatchContext.hideSearchRecommendations(sites: SearchRecommendationSites) {
    // D8 compiles a stub's `return false` into p0 alone, so each gets the locals it answers in.
    val methods = mutableClassDefBy(SEARCH_RECOMMENDATION_READER).methods
    fun fill(name: String, locals: Int, code: String) {
        val original = methods.single { it.name == name && it.shapeText() == IS_RECOMMENDATION_SHAPE }
        val stub = original.cloneMutable(additionalRegisters = (locals + 1 - original.implementation!!.registerCount).coerceAtLeast(0))
        methods.remove(original)
        methods.add(stub)
        stub.addInstructionsWithLabels(0, code)
    }
    fill(
        IS_RECOMMENDATION, 1,
        """
            instance-of v0, p0, ${sites.unitType}
            if-eqz v0, :not_a_unit
            check-cast p0, ${sites.unitType}
            invoke-static { p0 }, ${sites.predicate}
            move-result v0
            :not_a_unit
            return v0
        """,
    )
    fill(
        IS_HEADER, 2,
        """
            const/4 v0, 0x0
            instance-of v1, p0, ${sites.unitType}
            if-eqz v1, :not_a_header
            check-cast p0, ${sites.unitType}
            invoke-virtual { p0 }, ${sites.kindGetter}
            move-result-object v1
            sget-object p0, ${sites.headerKind}
            if-ne v1, p0, :not_a_header
            const/4 v0, 0x1
            :not_a_header
            return v0
        """,
    )

    val lambda = mutableClassDefBy(sites.lambdaType).methods.single { it.name == LAMBDA_INVOKE && it.shapeText() == LAMBDA_SHAPE }
    for ((at, register) in sites.lambdaCasts.sortedByDescending { it.first }) {
        lambda.addInstructionsAtControlFlowLabel(
            at,
            """
                invoke-static/range { v$register .. v$register }, $RECOMMENDATION_UNITS
                move-result-object v$register
            """,
        )
    }

    val builder = mutableClassDefBy(sites.builderType).methods.single {
        it.name == sites.builderName && it.parameterTypes.map(CharSequence::toString) == sites.builderParameters
    }
    builder.addInstructions(
        0,
        """
            invoke-static/range { v${sites.builderRegister} .. v${sites.builderRegister} }, $RECOMMENDATION_UNITS
            move-result-object v${sites.builderRegister}
            check-cast v${sites.builderRegister}, $UNITS_LIST
        """,
    )

    // A page holding the block is the last one while the switch is on; otherwise Instagram answers.
    val more = mutableClassDefBy(sites.pageType).methods.single { it.name == sites.moreName && it.shapeText() == "()Z" }
    more.addInstructionsWithLabels(
        0,
        """
            iget-object v0, p0, ${sites.pageUnits}
            invoke-static { v0 }, $LAST_PAGE
            move-result v0
            if-eqz v0, :instagram_answers
            const/4 v0, 0x0
            return v0
            :instagram_answers
            nop
        """,
    )
}

/** Whether the method's code calls one of [asking] (the check, or a helper asking it) itself. */
private fun Method.asks(asking: List<MethodReference>): Boolean =
    implementation?.instructions?.any { instruction ->
        instruction.opcode in ASKING_CALLS &&
            ((instruction as ReferenceInstruction).reference as? MethodReference)?.let { called -> asking.any { called.sameAs(it) } } == true
    } == true

private val ASKING_CALLS = setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE, Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE)

private fun MethodReference.sameAs(other: MethodReference): Boolean =
    definingClass == other.definingClass && name == other.name && returnType == other.returnType &&
        parameterTypes.map(CharSequence::toString) == other.parameterTypes.map(CharSequence::toString)

/**
 * Each place the method casts declared parameter [index] to a list, with the register it's in: a
 * `check-cast` to List of the parameter's own register while nothing has written it, or of a
 * register whose one write that can still be in it is a copy of the untouched parameter.
 */
private fun Method.listCastsOf(index: Int): List<Pair<Int, Int>> {
    val code = implementation?.instructions?.toList().orEmpty()
    val parameter = parameterRegisterNumber(index)
    fun untouched(at: Int) = writesReaching(this, at, parameter).isEmpty()
    return code.indices.mapNotNull { at ->
        val cast = code[at]
        if (cast.opcode != Opcode.CHECK_CAST || ((cast as ReferenceInstruction).reference as TypeReference).type != UNITS_LIST) {
            return@mapNotNull null
        }
        val register = (cast as OneRegisterInstruction).registerA
        val holds = if (register == parameter) untouched(at) else {
            val copy = writesReaching(this, at, register).singleOrNull()
            copy != null && code[copy].opcode in COPIES && (code[copy] as TwoRegisterInstruction).registerB == parameter && untouched(copy)
        }
        if (holds) at to register else null
    }
}

/** Whether some path from the method's start reaches a call of one of [asking] without passing one of [casts]. */
private fun Method.asksAround(asking: List<MethodReference>, casts: List<Int>): Boolean {
    val flow = ControlFlow.of(this)
    val code = flow.instructions
    val seen = mutableSetOf<Int>()
    val pending = ArrayDeque(listOf(0))
    while (pending.isNotEmpty()) {
        val at = pending.removeFirst()
        if (at in casts || !seen.add(at)) continue
        val asked = code[at].opcode in ASKING_CALLS
        if (asked &&((code[at] as ReferenceInstruction).reference as? MethodReference)?.let { called -> asking.any { called.sameAs(it) } } == true) return true
        pending.addAll(flow.normal[at])
        pending.addAll(flow.exceptional[at])
    }
    return false
}

private fun Method.shapeText(): String = parameterTypes.joinToString("", "(", ")") + returnType
