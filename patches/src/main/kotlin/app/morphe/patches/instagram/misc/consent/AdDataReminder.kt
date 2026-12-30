/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.consent

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.liveAcrossInjection
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.namedRegisters
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

/**
 * The Bloks app the Quick Promotion controller asks for when the promotion is the ad data review,
 * right before it makes the callback that shows it. Up to 458 the callback also logged
 * consent_qp_controller_load_qp_bloks_parse_success; 459 dropped that log and merged the callback
 * into a class shared with other Bloks callbacks.
 */
internal const val CONSENT_QP_APP = "com.bloks.www.qp.async.bloks_action"

/** The start of the static that builds Bloks to show over an activity, from a null SparseArray and the activity. */
private val SHOW_OVER_ACTIVITY = listOf("Landroid/util/SparseArray;", "Landroidx/fragment/app/FragmentActivity;")

/** Opens the consent flow for an account its eligibility check found. The name isn't obfuscated. */
internal const val EVERGREEN_LAUNCHER = "Lcom/instagram/consent/evergreenlaunch/AcvEvergreenConsentLauncher;"

/** Asks the server for the consent flow by a trigger. The name isn't obfuscated. */
internal const val UCF_LAUNCHER = "Lcom/instagram/consent/ucf/IGUCFLauncher;"

/** What a diagnostics log calls each route, so a report names the one that fired. */
internal const val ROUTE_QUICK_PROMOTION = "quick promotion"
internal const val ROUTE_EVERGREEN = "evergreen launcher"
internal const val ROUTE_TRIGGER = "trigger"

private const val CONTEXT = "Landroid/content/Context;"
private const val SESSION = "Lcom/instagram/common/session/UserSession;"
private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"

/** A Bloks callback's success path: an instance (Object)V. */
private fun Method.isBloksSuccess() = !AccessFlags.STATIC.isSet(accessFlags) && returnType == "V" &&
    parameterTypes.map(Any::toString) == listOf(OBJECT)

/** The static this calls, or null for anything else. */
private fun Instruction.staticCall() = if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) null else
    (this as ReferenceInstruction).reference as MethodReference

private fun MethodReference.takesActivityAfterArray() = parameterTypes.map(Any::toString).take(SHOW_OVER_ACTIVITY.size) == SHOW_OVER_ACTIVITY

/** Where [code] calls the static that builds Bloks over an activity, or one that hands it the null SparseArray itself. */
private fun showCalls(code: List<Instruction>) = code.indices.filter { at ->
    code[at].staticCall()?.let { it.takesActivityAfterArray() || handsOverNullArray(it) } == true
}

/**
 * Whether [call] takes the activity first and starts by loading a null and handing it, the activity
 * and the rest to the static that builds Bloks over an activity. 460's v7a build drops the array the
 * callback always gave as null from the static between them (0PCV.A00 on 386614098, which hands
 * 03xE.A03 the null). Void statics checking arguments may sit between the null and that call.
 * 460's newer builds (386614048, 386614050 and 386614051) go one static further: the callback's
 * (0OWS.A00 on 386614048) first hands the activity to one (03xD.A06) that hands over the null.
 */
private fun handsOverNullArray(call: MethodReference, depth: Int = 0): Boolean {
    val takes = call.parameterTypes.map(Any::toString)
    if (takes.firstOrNull() != SHOW_OVER_ACTIVITY.last()) return false
    val method = classDefByOrNull(call.definingClass)?.methods?.singleOrNull {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.name == call.name && it.returnType == call.returnType && it.parameterTypes.map(Any::toString) == takes
    } ?: return false
    val code = method.implementation?.instructions?.toList().orEmpty()
    val activity = method.localRegisterCount()
    val first = code.firstOrNull() ?: return false
    if (depth == 0 && first.staticCall() != null && first.namedRegisters().firstOrNull() == activity) {
        return handsOverNullArray(first.staticCall()!!, depth + 1)
    }
    val none = first as? NarrowLiteralInstruction ?: return false
    val build = code.drop(1).firstOrNull { step ->
        step.staticCall()?.let { it.returnType == "V" && !it.takesActivityAfterArray() } != true
    } ?: return false
    return none.narrowLiteral == 0 && build.staticCall()?.takesActivityAfterArray() == true &&
        build.namedRegisters().take(2) == listOf((none as OneRegisterInstruction).registerA, activity)
}

/**
 * The types the Quick Promotion controller makes right after asking for [CONSENT_QP_APP]: the first
 * new-instance after each load of the string, in every method that loads it.
 */
internal fun consentQpCallbacks(): Set<String> =
    classesLoadingString(CONSENT_QP_APP).flatMap { holder ->
        holder.methods.filter { loadsString(it, CONSENT_QP_APP) }.flatMap { method ->
            val code = method.implementation?.instructions?.toList() ?: emptyList()
            code.indices.filter { stringLoadedAt(code, it) == CONSENT_QP_APP }.mapNotNull { load ->
                code.drop(load + 1).firstOrNull { it.opcode == Opcode.NEW_INSTANCE }
                    ?.let { ((it as ReferenceInstruction).reference as TypeReference).type }
            }
        }
    }.toSet()

/**
 * The first instruction of the straight run of code the show call is in: back from [at] to an
 * instruction something jumps to, or to the one after a branch, a goto, a switch or a return.
 */
private fun Method.blockStart(at: Int): Int {
    val code = implementation!!.instructions.toList()
    val targets = jumpTargets()
    var start = at
    while (start > 0 && start !in targets) {
        val before = code[start - 1]
        if (before is OffsetInstruction || !before.opcode.canContinue()) break
        start--
    }
    return start
}

/** The evergreen launcher's launch: its one instance (Context, *, UserSession, *, *)V. */
private fun Method.launchesEvergreen() = !AccessFlags.STATIC.isSet(accessFlags) && returnType == "V" &&
    parameterTypes.map(Any::toString).let { it.size == 5 && it[0] == CONTEXT && it[2] == SESSION }

/** The trigger's suspend call: (UserSession, String, String, continuation)Object. */
private fun Method.asksByTrigger() = !AccessFlags.STATIC.isSet(accessFlags) && returnType == OBJECT &&
    parameterTypes.map(Any::toString).let { it.size == 4 && it[0] == SESSION && it[1] == STRING && it[2] == STRING }

/** A local below the parameters, for the route's name and the answer. */
private fun Method.hasSpareRegister(): Boolean {
    val body = implementation ?: return false
    val parameters = parameterTypes.fold(1) { count, type -> count + if (type.toString() == "J" || type.toString() == "D") 2 else 1 }
    return body.instructions.any() && body.registerCount - parameters >= 1
}

/**
 * Asks [hook] in each of the three routes that bring up the ad data review by themselves, and on a
 * yes leaves as the route does when it has nothing to show.
 *
 * The Quick Promotion route asks right before the callback builds the parsed Bloks over the
 * activity and leaves the callback on a yes, so nothing shows and no impression goes out. Since 459
 * that callback is one case of a class Redex merged with other Bloks callbacks, so the ask goes in
 * front of the consent case's own run of code, never at the top of the shared method. The evergreen
 * route returns before its rate limit records anything. The trigger route answers null, which its
 * callers already take as a response with no flow in it. All three are found before any is changed,
 * and the shared host activity is left alone so the flow still opens from a settings link or a
 * tapped button. Answers null on success, or why not.
 */
internal fun skipAdDataReminder(hook: String): String? {
    val callbacks = consentQpCallbacks()
    val callback = callbacks.singleOrNull()
        ?: return "expected one callback made after asking for $CONSENT_QP_APP, found ${callbacks.size}: ${callbacks.sorted()}"
    val callbackClass = classDefByOrNull(callback) ?: return "this build has no $callback"
    val shows = callbackClass.methods.filter { it.isBloksSuccess() }.flatMap { method ->
        showCalls(method.implementation?.instructions?.toList() ?: emptyList()).map { method.name to it }
    }
    val (shownName, showAt) = shows.singleOrNull()
        ?: return "expected $callback to build Bloks over an activity once, found ${shows.size}"
    val quickPromotion = mutableClassDefBy(callback).methods.single { it.isBloksSuccess() && it.name == shownName }
    val quickPromotionCode = quickPromotion.implementation!!.instructions.toList()
    val start = quickPromotion.blockStart(showAt)
    val leave = (quickPromotionCode.indices.filter { it > showAt } + quickPromotionCode.indices)
        .firstOrNull { quickPromotionCode[it].opcode == Opcode.RETURN_VOID }
        ?: return "${quickPromotion.definingClass}->$shownName has no return-void to leave by"
    val live = quickPromotion.liveAcrossInjection(start, listOf(leave))
    val answer = (0 until minOf(quickPromotion.localRegisterCount(), 16)).firstOrNull { it !in live }
        ?: return "${quickPromotion.definingClass}->$shownName has no local up to v15 free at instruction $start"

    val evergreenClass = classDefByOrNull(EVERGREEN_LAUNCHER) ?: return "this build has no $EVERGREEN_LAUNCHER"
    if (evergreenClass.methods.count { it.launchesEvergreen() } != 1) return "expected one launch method in $EVERGREEN_LAUNCHER"
    val evergreen = mutableClassDefBy(EVERGREEN_LAUNCHER).methods.single { it.launchesEvergreen() }

    val triggerClass = classDefByOrNull(UCF_LAUNCHER) ?: return "this build has no $UCF_LAUNCHER"
    if (triggerClass.methods.count { it.asksByTrigger() } != 1) return "expected one trigger method in $UCF_LAUNCHER"
    val trigger = mutableClassDefBy(UCF_LAUNCHER).methods.single { it.asksByTrigger() }

    listOf(evergreen, trigger).firstOrNull { !it.hasSpareRegister() }?.let {
        return "${it.definingClass}->${it.name} has no body or spare register"
    }

    quickPromotion.addInstructionsAtControlFlowLabel(
        start,
        """
            const-string v$answer, "$ROUTE_QUICK_PROMOTION"
            invoke-static { v$answer }, $hook
            move-result v$answer
            if-nez v$answer, :leave
        """,
        ExternalLabel("leave", quickPromotion.getInstruction(leave)),
    )
    evergreen.askFirst(hook, ROUTE_EVERGREEN, "return-void")
    trigger.askFirst(hook, ROUTE_TRIGGER, "const/4 v0, 0x0\n        return-object v0")
    return null
}

private fun MutableMethod.askFirst(hook: String, route: String, leave: String) {
    addInstructions(
        0,
        """
            const-string v0, "$route"
            invoke-static { v0 }, $hook
            move-result v0
            if-eqz v0, :open
            $leave
        """,
        ExternalLabel("open", getInstruction(0)),
    )
}
