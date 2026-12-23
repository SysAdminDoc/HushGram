/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.extension

import app.morphe.patcher.patch.BytecodePatchContext
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/** The row under a list that loads its next page, and its method taking the row's state first. */
internal const val LOAD_MORE_BUTTON = "Lcom/instagram/ui/widget/loadmore/LoadMoreButton;"
internal const val SET_VIEW_TYPE = "setViewType"

/** What the load more state calls whether its list is loading, on every build that keeps the name. */
internal const val IS_LOADING = "isLoading"

/** Whether this class or interface declares the instance question [name]()Z. */
internal fun ClassDef.declaresQuestion(name: String): Boolean = methods.any {
    it.name == name && it.returnType == "Z" && it.parameterTypes.isEmpty() && !AccessFlags.STATIC.isSet(it.accessFlags)
}

/**
 * The question this picker of the load more row's look asks its [state] first, ahead of everything
 * else it does, or null when it starts with anything else.
 */
internal fun Method.firstQuestionOf(state: String): String? {
    val first = implementation?.instructions?.firstOrNull() ?: return null
    val asked = (first as? ReferenceInstruction)?.reference as? MethodReference ?: return null
    return asked.name.takeIf {
        first.opcode == Opcode.INVOKE_INTERFACE && asked.definingClass == state && asked.returnType == "Z" && asked.parameterTypes.isEmpty()
    }
}

/**
 * What [type] calls whether its list is loading: [IS_LOADING] where it declares that. 460's 32-bit
 * builds rename the load more state's questions (LX/1Lqy;->Eci on 386614098, LX/0nqc;->EUv on
 * 386614100), and there it's the one the row's look picker asks first, whose yes is the loading
 * look. Where the name is kept, that first question is isLoading (LX/01Wk;->A00 on 386513489,
 * LX/01Qy;->A00 on 386614099). Null when [type] declares neither, or is no load more state.
 */
internal fun BytecodePatchContext.loadingQuestion(type: ClassDef): String? {
    if (type.declaresQuestion(IS_LOADING)) return IS_LOADING
    val setViewType = classDefByOrNull(LOAD_MORE_BUTTON)?.methods?.singleOrNull { it.name == SET_VIEW_TYPE && it.parameterTypes.size == 2 }
        ?: return null
    val state = setViewType.parameterTypes.first().toString()
    if (type.type != state && state !in type.interfaces) return null
    val pickers = setViewType.implementation?.instructions?.filter { it.opcode == Opcode.INVOKE_STATIC }.orEmpty()
        .map { (it as ReferenceInstruction).reference as MethodReference }
        .filter { it.returnType == "Ljava/lang/Integer;" && it.parameterTypes.map(CharSequence::toString) == listOf(state) }
    val picker = pickers.singleOrNull() ?: return null
    val asked = classDefByOrNull(picker.definingClass)?.methods?.singleOrNull {
        it.name == picker.name && it.returnType == picker.returnType && it.parameterTypes.map(CharSequence::toString) == listOf(state)
    }?.firstQuestionOf(state)
    return asked?.takeIf { type.declaresQuestion(it) }
}
