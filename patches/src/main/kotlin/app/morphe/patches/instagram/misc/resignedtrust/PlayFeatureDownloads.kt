/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.resignedtrust

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

/** The action Play Core binds Play's feature download service with. */
internal const val SPLIT_INSTALL_BIND = "com.google.android.play.core.splitinstall.BIND_SPLIT_INSTALL_SERVICE"

/** What Play Core logs when the Play Store it checks has no signature, held by the service builder. */
internal const val PLAY_STORE_UNSIGNED = "Phonesky package is not signed -- possibly self-built package. Could not verify."

internal const val GET_APPLICATION_INFO =
    "Landroid/content/pm/PackageManager;->getApplicationInfo(Ljava/lang/String;I)Landroid/content/pm/ApplicationInfo;"

internal const val PLAY_STORE_INFO = "Lapp/hushgram/extension/instagram/misc/PlayFeatureDownloads;->" +
    "applicationInfo(Landroid/content/pm/PackageManager;Ljava/lang/String;I)Landroid/content/pm/ApplicationInfo;"

private fun playDownloadsShape(why: String): Nothing =
    throw PatchException("Restore trust on re-signed builds: $why")

/** The indexes of [method]'s calls to PackageManager.getApplicationInfo. */
internal fun Method.applicationInfoCalls(): List<Int> =
    implementation?.instructions?.toList().orEmpty().withIndex().filter { (_, instruction) ->
        (instruction.opcode == Opcode.INVOKE_VIRTUAL || instruction.opcode == Opcode.INVOKE_VIRTUAL_RANGE) &&
            (instruction as ReferenceInstruction).reference.toString() == GET_APPLICATION_INFO
    }.map { it.index }

/** Whether [method] makes a [service] and writes one of the service's own fields. */
private fun Method.buildsService(service: ClassDef): Boolean {
    val code = implementation?.instructions?.toList().orEmpty()
    return code.any { it.opcode == Opcode.NEW_INSTANCE && ((it as ReferenceInstruction).reference as TypeReference).type == service.type } &&
        code.any { it.opcode == Opcode.IPUT_OBJECT && ((it as ReferenceInstruction).reference as FieldReference).definingClass == service.type }
}

/**
 * Play Core's split install service builder, where Instagram sets up Play's feature download
 * service: the one method that holds Play Core's unsigned Play Store message, makes the service
 * (the one class whose static initializer names its bind action), writes the service's connection
 * into it and checks the Play Store with one PackageManager.getApplicationInfo. Redex inlines the
 * check into the builder on every 457 build. Exactly one, or the patch stops.
 */
internal fun BytecodePatchContext.splitInstallServiceBuilder(): Method {
    val services = classesLoadingString(SPLIT_INSTALL_BIND).filter { owner ->
        owner.methods.any { it.name == "<clinit>" && loadsString(it, SPLIT_INSTALL_BIND) }
    }
    val service = services.singleOrNull() ?: playDownloadsShape(
        "expected one split install service, found ${services.size}: ${services.map { it.type }}",
    )
    val found = classesLoadingString(PLAY_STORE_UNSIGNED).flatMap { owner ->
        owner.methods.filter { method ->
            method.applicationInfoCalls().size == 1 && method.buildsService(service) && loadsString(method, PLAY_STORE_UNSIGNED)
        }
    }
    return found.singleOrNull() ?: playDownloadsShape(
        "expected one split install service builder, found ${found.size}: ${found.map { "${it.definingClass}->${it.name}" }}",
    )
}

/**
 * Sends the builder's Play Store check to the extension, which answers a turned-off Play Store on a
 * re-signed build, so Play Core never connects and Play's "Download features" dialog never comes
 * (#876). The call is replaced in place with the same registers, the PackageManager first, so
 * nothing that jumps to it moves, its result is read as before, and a missing Play Store still
 * throws into the builder's own handler.
 */
internal fun MutableMethod.checkPlayStoreThroughExtension() {
    val calls = applicationInfoCalls()
    if (calls.size != 1) playDownloadsShape("expected one Play Store check in $definingClass->$name, found ${calls.size}")
    val index = calls.single()
    val replacement = when (val call = implementation!!.instructions.elementAt(index)) {
        is RegisterRangeInstruction ->
            "invoke-static/range { v${call.startRegister} .. v${call.startRegister + call.registerCount - 1} }, $PLAY_STORE_INFO"
        is FiveRegisterInstruction -> {
            if (call.registerCount != 3) playDownloadsShape("the Play Store check passes ${call.registerCount} registers")
            "invoke-static { v${call.registerC}, v${call.registerD}, v${call.registerE} }, $PLAY_STORE_INFO"
        }
        else -> playDownloadsShape("the Play Store check is a ${call.opcode}")
    }
    replaceInstruction(index, replacement)
}
