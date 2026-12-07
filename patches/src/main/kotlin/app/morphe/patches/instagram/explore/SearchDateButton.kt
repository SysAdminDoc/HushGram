/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.comment.replace
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val SEARCH_DATE_BUTTON = "$EXTENSION_PACKAGE/explore/SearchDateButton;"

/** Handed the top bar first thing as a results screen sets it up. */
internal const val SEARCH_BAR_CONFIGURE = "$SEARCH_DATE_BUTTON->configure(Ljava/lang/Object;)V"

/** Called right before each return of that set up, to put the calendar on the bar. */
internal const val SEARCH_BAR_CONFIGURED = "$SEARCH_DATE_BUTTON->configured()V"

/** The stub the patch fills with the bar's own call for its icon button. */
internal const val ADD_BUTTON_STUB = "addButton"
internal const val ADD_BUTTON_SHAPE = "(Ljava/lang/Object;Landroid/view/View\$OnClickListener;I)Ljava/lang/Object;"

/** Answers true once the bar of search results was found, so the switch is offered. */
internal const val SEARCH_DATE_BUTTON_STATUS = "searchDateButton"

/**
 * The name of the results screen's bar helper, a late set field, which the screen's bar set up loads
 * for the error it throws when the helper isn't set yet.
 */
internal const val SERP_BAR_CONFIGURATOR = "serpActionBarConfigurator"

internal const val ACTION_BUTTON = "Lcom/instagram/actionbar/ActionButton;"
private const val CLICK_LISTENER = "Landroid/view/View\$OnClickListener;"

/**
 * The results screen's bar set up, [method], which takes the bar of type [bar], and [add], the bar's
 * public `(OnClickListener, int)ActionButton` that puts one icon button on its right.
 */
internal class SearchDateBar(val method: Method, val bar: String, val add: Method)

/**
 * Finds the bar set up of a search's results screen: the one instance method returning nothing that
 * loads [SERP_BAR_CONFIGURATOR] and takes one object, a bar with an icon button setter. The setter is
 * the bar's one public instance `(OnClickListener, int)ActionButton` that hands on to the bar's own
 * `(OnClickListener, int, int)ActionButton` with the color its buttons take, as Instagram's screens
 * call it for a single icon. Fails naming what's missing when any of it isn't there exactly once, or
 * the extension has no hook or stub for it.
 */
internal fun BytecodePatchContext.findSearchDateBar(): SearchDateBar {
    val extension = classDefByOrNull(SEARCH_DATE_BUTTON) ?: refuse("the extension has no $SEARCH_DATE_BUTTON")
    for (hook in listOf(SEARCH_BAR_CONFIGURE, SEARCH_BAR_CONFIGURED, "$SEARCH_DATE_BUTTON->$ADD_BUTTON_STUB$ADD_BUTTON_SHAPE")) {
        val shape = hook.substringAfter("->")
        if (extension.methods.none { it.isPublicStatic() && it.shape() == shape }) refuse("$SEARCH_DATE_BUTTON has no public static $shape")
    }

    val found = classesLoadingString(SERP_BAR_CONFIGURATOR).flatMap { owner ->
        owner.methods.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && method.parameterTypes.size == 1 &&
                method.implementation != null && loadsString(method, SERP_BAR_CONFIGURATOR) &&
                barAdder(method.parameterTypes.single().toString()) != null
        }
    }
    val method = found.singleOrNull()
        ?: refuse("expected one bar set up taking a bar with an icon button that loads $SERP_BAR_CONFIGURATOR, found ${found.size}")
    val bar = method.parameterTypes.single().toString()
    val code = method.implementation!!.instructions.toList()
    if (code.none { it.opcode == Opcode.RETURN_VOID }) refuse("the bar set up ${method.definingClass}->${method.name} never returns")
    return SearchDateBar(method, bar, barAdder(bar)!!)
}

/** The bar [type]'s icon button setter, or null when it isn't a public class with exactly one. */
private fun BytecodePatchContext.barAdder(type: String): Method? {
    val bar = classDefByOrNull(type) ?: return null
    if (!AccessFlags.PUBLIC.isSet(bar.accessFlags) || AccessFlags.INTERFACE.isSet(bar.accessFlags)) return null
    val adders = bar.methods.filter { method ->
        AccessFlags.PUBLIC.isSet(method.accessFlags) && !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.returnType == ACTION_BUTTON && method.parameterTypes.map(Any::toString) == listOf(CLICK_LISTENER, "I") &&
            method.implementation?.instructions?.any { it.handsOnTo(bar) } == true
    }
    return adders.singleOrNull()
}

/** Whether this is a call on [bar] to one of its own `(OnClickListener, int, int)ActionButton` methods. */
private fun Instruction.handsOnTo(bar: ClassDef): Boolean {
    if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_VIRTUAL_RANGE && opcode != Opcode.INVOKE_DIRECT) return false
    val called = (this as ReferenceInstruction).reference as? MethodReference ?: return false
    return called.definingClass == bar.type && called.returnType == ACTION_BUTTON &&
        called.parameterTypes.map(Any::toString) == listOf(CLICK_LISTENER, "I", "I")
}

/**
 * Hands the bar to [SEARCH_BAR_CONFIGURE] first thing in the bar set up, while it's still in its
 * parameter register, calls [SEARCH_BAR_CONFIGURED] right before each return, where a jump to the
 * return goes through the call too, and writes the [ADD_BUTTON_STUB] stub to call the bar's icon
 * button setter. Only called once [findSearchDateBar] found everything.
 */
internal fun BytecodePatchContext.addSearchDateButton(found: SearchDateBar) {
    val method = mutableClassDefBy(found.method.definingClass).methods.single {
        it.name == found.method.name && it.parameterTypes.map(Any::toString) == listOf(found.bar) && it.returnType == "V"
    }
    val returns = method.implementation!!.instructions.withIndex().filter { it.value.opcode == Opcode.RETURN_VOID }.map { it.index }
    // Last first, so each index still names its return, then the entry, which moves them all.
    for (at in returns.sortedDescending()) method.addInstructionsAtControlFlowLabel(at, "invoke-static {}, $SEARCH_BAR_CONFIGURED")
    method.addInstructions(0, "invoke-static/range { p1 .. p1 }, $SEARCH_BAR_CONFIGURE")

    val stub = mutableClassDefBy(SEARCH_DATE_BUTTON).methods.single { it.isPublicStatic() && it.name == ADD_BUTTON_STUB && it.shape() == "$ADD_BUTTON_STUB$ADD_BUTTON_SHAPE" }
    val add = found.add
    replace(stub, 4, """
        instance-of v0, p0, ${found.bar}
        if-eqz v0, :none
        check-cast p0, ${found.bar}
        invoke-virtual { p0, p1, p2 }, ${add.definingClass}->${add.name}(${CLICK_LISTENER}I)$ACTION_BUTTON
        move-result-object v0
        return-object v0
        :none
        const/4 v0, 0x0
        return-object v0
    """)
}

/**
 * Finds and writes the date button, and answers whether it went in. A build whose bar of search
 * results has moved goes in without it, after the patch log says why, and the switch isn't offered.
 */
internal fun BytecodePatchContext.searchDateButton(): (() -> Unit)? = try {
    val found = findSearchDateBar()
    val write: () -> Unit = {
        addSearchDateButton(found)
        enableStatus(SEARCH_DATE_BUTTON_STATUS)
    }
    write
} catch (moved: PatchException) {
    patchLog.warning("${moved.message}. Hide the Explore grid goes in without the date button on search results.")
    null
}

private fun Method.isPublicStatic() = AccessFlags.PUBLIC.isSet(accessFlags) && AccessFlags.STATIC.isSet(accessFlags)

private fun Method.shape() = "$name(${parameterTypes.joinToString("")})$returnType"

private fun refuse(detail: String): Nothing = throw PatchException("Hide the Explore grid: $detail")
