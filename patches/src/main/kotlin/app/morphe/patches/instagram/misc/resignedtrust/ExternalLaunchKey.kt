/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.resignedtrust

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/** The names Meta's external app launcher gives its two scopes, both loaded by its handler filter. */
internal const val EXTERNAL_INTENT_SCOPE = "ExternalIntentScope"
internal const val DIFFERENT_KEY_INTENT_SCOPE = "DifferentKeyIntentScope"

internal const val CHECK_SIGNATURES = "Landroid/content/pm/PackageManager;->checkSignatures(II)I"
internal const val APPLICATION_UID = "Landroid/content/pm/ApplicationInfo;->uid:I"
internal const val COMPONENT_APPLICATION =
    "Landroid/content/pm/ComponentInfo;->applicationInfo:Landroid/content/pm/ApplicationInfo;"

internal const val EXTERNAL_LAUNCH_SAME_KEY = "Lapp/hushgram/extension/instagram/misc/InstagramSignature;->" +
    "externalLaunchSameKey(Landroid/content/Context;Landroid/content/pm/ApplicationInfo;I)Z"

private val FILTER_PARAMETERS = listOf("Landroid/content/Context;", "Landroid/content/Intent;", "Ljava/util/List;")
private val SAME_KEY_PARAMETERS = listOf("Landroid/content/Context;", "I", "I")

private fun externalLaunchShape(why: String): Nothing =
    throw PatchException("Restore trust on re-signed builds: the external app launcher: $why")

/**
 * The launcher filter's same-key answer: the call at [call] compares the uids of this app and of an
 * app that can open the link, its result lands in v[result] at [call] + 1, v[context] holds the
 * call's Context and v[target] that app's ApplicationInfo, and both still do once the result is in.
 */
internal class SameKeyAnswer(val call: Int, val context: Int, val target: Int, val result: Int)

/**
 * The handler filter of Meta's external app launcher, which a link from a chat goes through when an
 * app other than a browser can open it (0JkT.A00 on 457 arm64, called from 0JkT.Ayy and 0JkT.Az2):
 * the one method of the classes loading the External scope's name that loads the Different key scope's name too, takes a Context,
 * the Intent and the apps that answered it, and returns the Intent to start. Exactly one, or the
 * patch stops.
 */
internal fun BytecodePatchContext.externalLaunchFilter(): Method {
    val found = classesLoadingString(EXTERNAL_INTENT_SCOPE).flatMap { owner ->
        owner.methods.filter { method ->
            method.returnType == "Landroid/content/Intent;" &&
                method.parameterTypes.map(CharSequence::toString) == FILTER_PARAMETERS &&
                loadsString(method, EXTERNAL_INTENT_SCOPE) && loadsString(method, DIFFERENT_KEY_INTENT_SCOPE)
        }
    }
    return found.singleOrNull() ?: externalLaunchShape(
        "expected one handler filter, found ${found.size}: ${found.map { "${it.definingClass}->${it.name}" }}",
    )
}

/**
 * Whether the static method [reference] compares two apps' signers: it calls
 * PackageManager.checkSignatures(int, int) itself, or through a static method it calls, as Meta's
 * same-key check does through its PackageManagerCompat step (02mP.A03 to 06RZ.A00 on 457 arm64).
 */
internal fun BytecodePatchContext.comparesSigners(reference: MethodReference, hops: Int = 1): Boolean {
    val method = classDefByOrNull(reference.definingClass)?.methods?.firstOrNull {
        it.name == reference.name && it.returnType == reference.returnType &&
            it.parameterTypes.map(CharSequence::toString) == reference.parameterTypes.map(CharSequence::toString)
    } ?: return false
    val calls = method.implementation?.instructions?.toList().orEmpty().filter {
        it.opcode == Opcode.INVOKE_VIRTUAL || it.opcode == Opcode.INVOKE_STATIC
    }
    if (calls.any { (it as ReferenceInstruction).reference.toString() == CHECK_SIGNATURES }) return true
    return hops > 0 && calls.any {
        it.opcode == Opcode.INVOKE_STATIC && comparesSigners((it as ReferenceInstruction).reference as MethodReference, hops - 1)
    }
}

private fun Instruction.writes(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val written = (this as? OneRegisterInstruction)?.registerA ?: return false
    return written == register || (opcode.setsWideRegister() && written + 1 == register)
}

/** The index of the last instruction before [before] that writes v[register], or null. */
private fun List<Instruction>.lastWrite(before: Int, register: Int): Int? =
    (before - 1 downTo 0).firstOrNull { this[it].writes(register) }

private fun Instruction.isField(opcode: Opcode, field: String): Boolean =
    this.opcode == opcode && (this as ReferenceInstruction).reference.toString() == field

/**
 * Where the filter asks whether an app has this build's key: its one static (Context, int, int)
 * boolean call that [comparesSigners] says compares signers, the result read right after. One of
 * its two uids is the uid of an ApplicationInfo the filter took from the app's ComponentInfo; that
 * app is the one asked about. Straight-line code with nothing landing in it runs from that read
 * through the result, so the registers hold what they did there. Anything else stops the patch.
 */
internal fun Method.sameKeyAnswer(comparesSigners: (MethodReference) -> Boolean): SameKeyAnswer {
    val code = implementation?.instructions?.toList() ?: externalLaunchShape("$definingClass->$name has no body")
    val calls = code.indices.filter { at ->
        val reference = (code[at] as? ReferenceInstruction)?.reference as? MethodReference
        code[at].opcode == Opcode.INVOKE_STATIC && reference != null && reference.returnType == "Z" &&
            reference.parameterTypes.map(CharSequence::toString) == SAME_KEY_PARAMETERS && comparesSigners(reference)
    }
    if (calls.size != 1) externalLaunchShape("expected one same-key check in $definingClass->$name, found ${calls.size}")
    val at = calls.single()
    val call = code[at] as FiveRegisterInstruction
    val read = code.getOrNull(at + 1)
    if (read?.opcode != Opcode.MOVE_RESULT) externalLaunchShape("the same-key answer isn't read right after the check")
    val result = (read as OneRegisterInstruction).registerA

    // Of the two uids, the one read off an ApplicationInfo the ComponentInfo gave.
    val targets = listOf(call.registerD, call.registerE).mapNotNull { uid ->
        val uidRead = code.lastWrite(at, uid)?.takeIf { code[it].isField(Opcode.IGET, APPLICATION_UID) }
            ?: return@mapNotNull null
        val info = (code[uidRead] as TwoRegisterInstruction).registerB
        val infoRead = code.lastWrite(uidRead, info)?.takeIf { code[it].isField(Opcode.IGET_OBJECT, COMPONENT_APPLICATION) }
            ?: return@mapNotNull null
        Triple(info, infoRead, uidRead)
    }
    if (targets.size != 1) externalLaunchShape("expected one app's uid in the same-key check, found ${targets.size}")
    val (target, infoRead, _) = targets.single()
    if (target == result || call.registerC == result) externalLaunchShape("the answer is read over the app or the Context")
    if (code.lastWrite(at + 2, target) != infoRead) externalLaunchShape("v$target is written between its read and the answer")
    listOf(call.registerC, target, result).firstOrNull { it > 15 }?.let { externalLaunchShape("v$it doesn't fit the hook's call") }
    val landing = jumpTargets().firstOrNull { it in infoRead + 1..at + 2 }
    if (landing != null) externalLaunchShape("something jumps to instruction $landing, inside the same-key check")
    return SameKeyAnswer(at, call.registerC, target, result)
}

/**
 * Hands the filter's same-key answer to the extension right after it's read, with the Context and
 * the app's ApplicationInfo, and reads the extension's answer back into the same register (#941).
 * Nothing jumps to where it goes, so the filter's own code after it runs as before.
 */
internal fun MutableMethod.askExtensionForSameKey(answer: SameKeyAnswer) {
    addInstructions(
        answer.call + 2,
        """
            invoke-static { v${answer.context}, v${answer.target}, v${answer.result} }, $EXTERNAL_LAUNCH_SAME_KEY
            move-result v${answer.result}
        """,
    )
}
