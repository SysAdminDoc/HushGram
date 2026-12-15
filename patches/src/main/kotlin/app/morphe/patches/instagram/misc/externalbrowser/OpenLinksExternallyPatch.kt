/*
 * Forked from:
 * https://github.com/andrewliang25/morphe-patches/blob/5db2e57e133aede5297c48b419168cf30fd89953/patches/src/main/kotlin/app/andrewliang/patches/facebook/externalbrowser/ForceExternalBrowserPatch.kt
 * Copyright 2026 Andrew Liang (GPL-3.0).
 *
 * Modified for Hushfacebook (Facebook), 2026, and for HushGram (Instagram), 2026.
 */
package app.morphe.patches.instagram.misc.externalbrowser

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import app.morphe.util.namedRegisters
import app.morphe.util.singleOrPatchException
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.util.BitSet

internal const val REDIRECT =
    "$EXTENSION_PACKAGE/misc/ExternalBrowser;->redirect(Landroid/app/Activity;Landroid/content/Intent;)Z"

private const val PATCH = "Open links in external browser"

/**
 * Instagram's in-app browser, Meta's BrowserLite run in the app's own process. The launchers for
 * a tapped link and for an ad both build an intent for this activity with the link as its data,
 * the ad's with an IABAdsContext in its extras. A kept name the manifest declares.
 */
internal const val IN_APP_BROWSER = "Lcom/instagram/inappbrowser/fragments/BrowserLiteInMainProcessIGActivity;"

@Suppress("unused")
val openLinksExternallyPatch = bytecodePatch(
    name = "Open links in external browser",
    description = "Opens web links you tap in your usual browser instead of Instagram's built-in one, without " +
        "Instagram's click tracker. Ads and Meta's own sites (Instagram, Facebook, Messenger, Threads) still open " +
        "in the app. On by default. Turn it off in HushGram settings > Ads and privacy.",
    default = true,
) {
    category("Privacy")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    // Each hook goes in after the superclass call. At that point the activity is a valid Activity
    // for the extension, and the browser is not built yet. The extension returns false when the
    // link must stay in the app. The injected branch then continues into the original code. From
    // 459 onNewIntent calls super only through a bridge, after the new link's checks, so its hook
    // goes in first thing and calls the bridge itself on a link that went out.
    execute {
        requireStatusMethod("externalBrowser")
        openLinksExternally()
        enableStatus("externalBrowser")
    }
}

/** Both of the browser's hooks, checked before either is written. */
internal fun BytecodePatchContext.openLinksExternally() {
    val browser = mutableClassDefByOrNull(IN_APP_BROWSER)
        ?: throw PatchException("$PATCH: no $IN_APP_BROWSER. Instagram's in-app browser has a new name.")

    // onCreate: the URL is the data of the launch intent. Read it from the activity.
    val onCreate = lifecycleMethod(browser.methods, IN_APP_BROWSER, "onCreate", "Landroid/os/Bundle;")
        .planRedirect(intentFromActivity = true)
    // onNewIntent: the new URL comes in as the parameter. getIntent() still returns the intent
    // that started the browser, which holds the previous link.
    val newIntent = lifecycleMethod(browser.methods, IN_APP_BROWSER, "onNewIntent", "Landroid/content/Intent;")
    val onNewIntent: () -> Unit = if (newIntent.hasOwnSuperCall()) {
        newIntent.planRedirect(intentFromActivity = false)::write
    } else {
        val bridge = newIntent.superBridge(browser.methods) ?: throw PatchException(
            "$PATCH: $IN_APP_BROWSER->onNewIntent's call to super.onNewIntent: none, in it or through a bridge of the activity's own",
        )
        newIntent.planEntryRedirect(bridge)::write
    }

    onCreate.write()
    onNewIntent()
}

/** Whether this method calls the method it overrides itself, as [ownSuperCallIndex] looks for it. */
internal fun MutableMethod.hasOwnSuperCall(): Boolean = instructions().any { it.callsOwnSuper(this) }

private fun Instruction.callsOwnSuper(method: Method): Boolean {
    val call = methodReferenceOrNull() ?: return false
    return (opcode == Opcode.INVOKE_SUPER || opcode == Opcode.INVOKE_SUPER_RANGE) &&
        call.name == method.name && call.returnType == method.returnType &&
        call.parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString)
}

/**
 * The static bridge of the activity's own that calls the method this one overrides, when this one
 * doesn't itself: from 459, onNewIntent leaves super.onNewIntent and the loading of the new link to
 * a lambda, which calls super through `A06(Intent, BrowserLiteInMainProcessIGActivity)` on
 * 386513489. Its whole body is that invoke-super, handed the activity and the intent from its own
 * parameters, and a return. Null when the activity has none; two stop the patch.
 */
internal fun MutableMethod.superBridge(methods: Iterable<Method>): Method? {
    val own = parameterTypes.map(CharSequence::toString)
    val bridges = methods.filter { bridge ->
        val code = bridge.implementation?.instructions?.toList().orEmpty()
        val types = bridge.parameterTypes.map(CharSequence::toString)
        AccessFlags.STATIC.isSet(bridge.accessFlags) && bridge.returnType == "V" &&
            types.sorted() == (own + definingClass).sorted() && types.count { it == definingClass } == 1 &&
            code.size == 2 && code[1].opcode == Opcode.RETURN_VOID && code[0].callsOwnSuper(this) &&
            code[0].namedRegisters() == bridgeOrder(bridge).map { bridge.parameterRegister(it) }
    }
    if (bridges.size > 1) throw PatchException("$PATCH: $definingClass has ${bridges.size} bridges calling super.$name")
    return bridges.singleOrNull()
}

/** The bridge's parameters in the order its super call passes them: the activity, then the rest. */
private fun MutableMethod.bridgeOrder(bridge: Method): List<Int> {
    val types = bridge.parameterTypes.map(CharSequence::toString)
    val activity = types.indexOf(definingClass)
    return listOf(activity) + types.indices.filter { it != activity }
}

/** The register a static method with one-register parameters keeps its parameter [index] in. */
private fun Method.parameterRegister(index: Int): Int = implementation!!.registerCount - parameterTypes.size + index

/**
 * The redirect first thing in this method, for a method whose super call sits in [bridge] (see
 * [superBridge]), checked without writing anything. It asks about the new intent in the
 * parameter's own register, read at entry before anything can write over it, and on a link that
 * went out calls super through the bridge itself and returns, so nothing of the in-app browser's
 * loading runs. Any other link goes on into the method as it was.
 */
internal fun MutableMethod.planEntryRedirect(bridge: Method): EntryRedirectPlan {
    val registers = implementation!!.registerCount
    val activity = registers - parameterTypes.size - 1
    val intent = activity + 1
    if (parameterTypes.map(CharSequence::toString) != listOf("Landroid/content/Intent;")) {
        throw PatchException("$PATCH: $definingClass->$name takes ${parameterTypes.joinToString("")}, not one Intent")
    }
    if (intent > 15) throw PatchException("$PATCH: $definingClass->$name keeps a register the redirect names in v$intent, above v15")
    if (activity < 1) throw PatchException("$PATCH: $definingClass->$name has no local for the redirect's answer")
    val flow = ControlFlow.of(this)
    if (flow.instructions.indices.any { 0 in flow.normal[it] }) {
        throw PatchException("$PATCH: $definingClass->$name branches back onto its first instruction, where the redirect goes")
    }
    val types = bridge.parameterTypes.map(CharSequence::toString)
    val passed = types.map { if (it == definingClass) activity else intent }
    return EntryRedirectPlan(this, 0, activity, intent, "${bridge.definingClass}->${bridge.name}(${types.joinToString("")})V", passed)
}

/** A redirect [planEntryRedirect] checked, written by [write]. */
internal class EntryRedirectPlan(
    private val method: MutableMethod,
    private val register: Int,
    private val activity: Int,
    private val intent: Int,
    private val bridge: String,
    private val passed: List<Int>,
) {
    fun write() {
        method.addInstructionsWithLabels(
            0,
            """
                invoke-static { v$activity, v$intent }, $REDIRECT
                move-result v$register
                if-eqz v$register, :keepInApp
                invoke-static { ${passed.joinToString { "v$it" }} }, $bridge
                return-void
            """.trimIndent(),
            ExternalLabel("keepInApp", method.getInstruction(0)),
        )
    }
}

/** The browser activity's [name] method taking one [parameter], or a refusal naming it. */
internal fun <T : Method> lifecycleMethod(methods: Iterable<T>, activity: String, name: String, parameter: String): T =
    methods.filter { it.name == name && it.parameterTypes.map(CharSequence::toString) == listOf(parameter) }
        .singleOrPatchException("$PATCH: $activity's $name($parameter)")

/** Puts the redirect after the superclass call of this method. See [planRedirect]. */
internal fun MutableMethod.hookRedirect(intentFromActivity: Boolean) = planRedirect(intentFromActivity).write()

/**
 * Where the redirect goes in this method and what it borrows, checked without writing anything.
 *
 * With [intentFromActivity] the redirect asks the activity for its intent, as onCreate has to;
 * without it the intent is the method's parameter, as onNewIntent gets it.
 *
 * The redirect must go after the superclass call. Before it, the superclass call does not run, and
 * Android answers with `SuperNotCalledException`.
 *
 * The redirect reads the activity, and onNewIntent's intent, from the registers the super call was
 * handed them in, which hold them right after it: the parameters' own, or copies R8 made in low
 * locals (see [superCallParameters]).
 */
internal fun MutableMethod.planRedirect(intentFromActivity: Boolean): RedirectPlan {
    val superCall = ownSuperCallIndex()
    val injectIndex = superCall + 1
    val passed = superCallParameters(superCall, if (intentFromActivity) 1 else 2)

    // The calls below name them in operands that only reach v15. The patcher's smali compiler
    // leaves out an instruction whose register doesn't fit, without a word, so a method keeping
    // them higher up has to stop the patch here instead.
    passed.firstOrNull { it > 15 }?.let { highest ->
        throw PatchException(
            "$PATCH: $definingClass->$name keeps a register the redirect names in v$highest, above v15",
        )
    }

    val traceClose = traceCloseIndex(superCall)
    val register = redirectRegister(injectIndex, traceClose, passed)
    return RedirectPlan(this, injectIndex, traceClose, register, passed[0], passed.getOrNull(1))
}

/**
 * A redirect [planRedirect] checked, written by [write]. The activity is in [activity], and the
 * new intent in [intent], or in [register] once read from the activity when [intent] is null.
 */
internal class RedirectPlan(
    private val method: MutableMethod,
    private val injectIndex: Int,
    private val traceClose: Int?,
    private val register: Int,
    private val activity: Int,
    private val intent: Int?,
) {
    fun write() {
        val loadIntent = if (intent == null) {
            """
                invoke-virtual { v$activity }, Landroid/app/Activity;->getIntent()Landroid/content/Intent;
                move-result-object v$register
            """
        } else {
            ""
        }
        val call = """
            $loadIntent
            invoke-static { v$activity, v${intent ?: register} }, $REDIRECT
            move-result v$register
        """

        if (traceClose != null) {
            // The method opens a trace section in its prologue. A direct return leaves that
            // section open. Thus the branch jumps to the instruction that loads the marker of the
            // close call.
            method.addInstructionsWithLabels(
                injectIndex,
                "$call\nif-nez v$register, :handled",
                ExternalLabel("handled", method.getInstruction(traceClose)),
            )
        } else {
            // There is no trace section to balance, thus the redirect returns. The label binds to
            // the real instruction that comes after, and never to one inside the injected block.
            method.addInstructionsWithLabels(
                injectIndex,
                "$call\nif-eqz v$register, :keepInApp\nreturn-void",
                ExternalLabel("keepInApp", method.getInstruction(injectIndex)),
            )
        }
    }
}

/**
 * The register the redirect borrows after the super call at [injectIndex] - 1: the lowest local,
 * v15 or below since the redirect call names it, that nothing reads from there on. When the
 * redirect jumps to the trace section's close at [traceClose], nothing may read it from there
 * either. The redirect sits in the middle of the method, where a local can still hold something
 * the rest of it wants, so v0 isn't taken on trust. Nor is one of [reads], the registers the
 * redirect reads the activity and intent from after writing the one it borrows.
 */
internal fun Method.redirectRegister(injectIndex: Int, traceClose: Int?, reads: Collection<Int> = emptyList()): Int =
    freeLocalsAt(PATCH, injectIndex, 1, targets = listOfNotNull(traceClose), except = reads).single()

/**
 * The registers the super call at [superCall] passes as the method's own first [count]
 * parameters, `this` and then the rest, in order. The redirect right after it reads them as the
 * activity and onNewIntent's new intent.
 *
 * Each is the parameter's own register, or a copy of it. Builds 385611395 and 385611400 of
 * Instagram 450 keep onCreate's parameters in v17 and v18 and copy them into low locals for the
 * super call (#77). A copy counts when every path from the start to the super call last writes it
 * with a move-object from the parameter and never writes the parameter on the way (see
 * [holdsCopyAt]). 454 makes the copies first and branches after them, with a loop back on the
 * way (`BrowserLiteInMainProcessIGActivity;->onCreate` on 386014757). A method that had put
 * something else in a parameter would still hand the super call the real one from another
 * register, and the redirect would read the other value without a word.
 */
internal fun Method.superCallParameters(superCall: Int, count: Int): List<Int> {
    val code = implementation!!.instructions.toList()
    val passed = code[superCall].namedRegisters()
    val parameters = (0 until count).map { localRegisterCount() + it }
    // A branch landing between instructions leaves no flow to prove a copy with.
    val flow = runCatching { ControlFlow.of(this) }.getOrNull()
    val named = parameters.mapIndexedNotNull { at, parameter ->
        val register = passed.getOrNull(at) ?: return@mapIndexedNotNull null
        register.takeIf { it == parameter || flow?.holdsCopyAt(superCall, it, parameter) == true }
    }
    if (named.size != count) {
        throw PatchException(
            "$PATCH: $definingClass->$name's super call passes ${passed.joinToString { "v$it" }}, not its own " +
                parameters.joinToString { "v$it" } + " or copies of them, so they may hold something else where the redirect reads them",
        )
    }
    return named
}

private val OBJECT_MOVES = setOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16)

/**
 * Whether [copy] holds [parameter]'s own value each time the method reaches [at]: on every path
 * from the start, following branches, loops and handlers, the last write of [copy] before it is a
 * move-object from [parameter], and nothing wrote [parameter] first. A path reaching [at] with no
 * copy yet, or after anything wrote the parameter, fails it.
 */
private fun ControlFlow.holdsCopyAt(at: Int, copy: Int, parameter: Int): Boolean {
    if (instructions.isEmpty()) return false
    // One state per index and pair of facts: whether the copy holds the parameter, and whether the
    // parameter still holds its own value.
    val seen = Array(4) { BitSet() }
    val pending = ArrayDeque<Triple<Int, Boolean, Boolean>>()
    fun enqueue(index: Int, copied: Boolean, intact: Boolean) {
        val bits = seen[(if (copied) 2 else 0) + (if (intact) 1 else 0)]
        if (!bits[index]) {
            bits.set(index)
            pending += Triple(index, copied, intact)
        }
    }
    enqueue(0, copied = false, intact = true)
    while (pending.isNotEmpty()) {
        val (index, copied, intact) = pending.removeFirst()
        if (index == at && !(copied && intact)) return false
        val instruction = instructions[index]
        // An instruction that throws writes nothing, so its handlers see the state before it.
        exceptional[index].forEach { enqueue(it, copied, intact) }
        val stillIntact = intact && !instruction.writes(parameter)
        val nowCopied = if (instruction.writes(copy)) {
            intact && instruction.opcode in OBJECT_MOVES && (instruction as TwoRegisterInstruction).registerB == parameter
        } else {
            copied
        }
        normal[index].forEach { enqueue(it, nowCopied, stillIntact) }
    }
    return true
}

private fun Instruction.writes(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val first = (this as? OneRegisterInstruction)?.registerA ?: return false
    return first == register || (opcode.setsWideRegister() && first + 1 == register)
}

/**
 * Where this method calls the method it overrides: the one `invoke-super` with its own name,
 * parameters and return type. Not simply the first super call, since a browser activity can make
 * another one first, such as `getResources()`. None, or two, stops the patch.
 *
 * Instagram 452 adds a second one of the same shape to onCreate, on the path that hands a link to
 * the activity's preserved copy and finishes this one. Of several, a call with `Activity.finish()`
 * after it, before the next one or within [FINISH_WINDOW] instructions, is that exit, not the way
 * the browser starts, so it is left out; several that don't finish still stop the patch.
 */
internal fun MutableMethod.ownSuperCallIndex(): Int {
    val code = instructions().toList()
    val own = code.indices.filter { at ->
        val call = code[at].methodReferenceOrNull()
        (code[at].opcode == Opcode.INVOKE_SUPER || code[at].opcode == Opcode.INVOKE_SUPER_RANGE) &&
            call != null && call.name == name && call.returnType == returnType &&
            call.parameterTypes.map(CharSequence::toString) == parameterTypes.map(CharSequence::toString)
    }
    val starts = if (own.size < 2) own else own.filter { at ->
        val end = own.firstOrNull { it > at } ?: minOf(code.size, at + 1 + FINISH_WINDOW)
        code.subList(at + 1, end).none { it.methodReferenceOrNull()?.toString() == FINISH }
    }
    // 453's 320dpi build also calls super on its hand-off path with a null Bundle. Keep the call
    // that passes the method's own parameters, which is the one that starts the browser.
    val ownParameters = if (starts.size < 2) starts else starts.filter { at ->
        runCatching { superCallParameters(at, parameterTypes.size + 1) }.isSuccess
    }
    return ownParameters.singleOrPatchException("$PATCH: $definingClass->$name's call to super.$name")
}

private const val FINISH = "Landroid/app/Activity;->finish()V"
private const val FINISH_WINDOW = 40

/**
 * Where the trace section of the method closes, or null when the method opens none.
 *
 * Instagram wraps onCreate in a section, as Facebook does: a static call before the super call
 * returns the section's marker, and the last static call on the same class that returns nothing
 * takes it back. Instagram 449 loads the close's own label with a `const` just before that call,
 * and a jump to that `const` keeps the section balanced with the right label. A close fed any
 * other way would get whatever its registers held at the jump, so it stops the patch.
 *
 * The close is the last one that returns. From 456 the method's catch-all handler closes the
 * section too and rethrows, and its close comes last, so a jump there ended in the handler's
 * `throw` of a register holding no exception. A section closed only on a rethrowing path stops
 * the patch.
 */
internal fun MutableMethod.traceCloseIndex(superCall: Int): Int? {
    val instructions = instructions()

    val tracer = instructions.take(superCall).firstNotNullOfOrNull { instruction ->
        instruction.methodReferenceOrNull()
            ?.takeIf { instruction.opcode == Opcode.INVOKE_STATIC && it.returnType == "I" }
            ?.definingClass
    } ?: return null

    val closes = instructions.indices.filter { at ->
        at > superCall && instructions[at].opcode == Opcode.INVOKE_STATIC &&
            instructions[at].methodReferenceOrNull()
                ?.let { it.definingClass == tracer && it.returnType == "V" } == true
    }
    if (closes.isEmpty()) return null
    val closeIndex = closes.lastOrNull { instructions.getOrNull(it + 1)?.opcode == Opcode.RETURN_VOID }
        ?: throw PatchException(
            "$PATCH: $definingClass->$name closes its trace section only on paths that don't return " +
                "(instructions $closes), so the redirect has no close to jump to that returns",
        )

    val feed = instructions[closeIndex - 1]
    val feedsTheClose = feed.opcode in MARKER_LOADS &&
        (feed as OneRegisterInstruction).registerA in instructions[closeIndex].namedRegisters()
    if (!feedsTheClose) {
        throw PatchException(
            "$PATCH: $definingClass->$name closes its trace section at instruction $closeIndex without a const " +
                "loading its label just before, so the redirect has nowhere to jump that keeps the section balanced",
        )
    }
    return closeIndex - 1
}

private val MARKER_LOADS = setOf(Opcode.CONST, Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST_HIGH16)

private fun MutableMethod.instructions(): List<Instruction> =
    implementation?.instructions?.toList()
        ?: throw IllegalStateException("$definingClass->$name has no body to patch")

private fun Instruction.methodReferenceOrNull() =
    (this as? ReferenceInstruction)?.reference as? MethodReference
