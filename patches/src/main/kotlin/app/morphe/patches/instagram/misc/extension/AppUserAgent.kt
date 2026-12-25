/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.extension

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.misc.settings.EXTENSION_ROOT
import app.morphe.patches.shared.misc.extension.EXTENSION_CLASS_DESCRIPTOR
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/** The extension's reader of Instagram's User-Agent, whose body this writes. */
internal const val APP_USER_AGENT = "$EXTENSION_PACKAGE/download/AppUserAgent;"
internal const val APP_USER_AGENT_READ = "fromApp"

/** The two formats Instagram's User-Agent builder writes the string with: the whole, and the device's part. */
internal const val USER_AGENT_FORMAT = "%s %s Android %s"
internal const val USER_AGENT_DEVICE_FORMAT = "(%s/%s; %s; %s; %s; %s; %s; %s; %s)"

private const val STRING = "Ljava/lang/String;"
private const val CONTEXT = "Landroid/content/Context;"

/** Where the stub's body reads the User-Agent: the cached getter, or the builder handed the app's context. */
internal sealed class UserAgentSource {
    abstract val method: Method

    /** The static getter taking nothing that keeps the built string in a field of its class. */
    class Cached(override val method: Method) : UserAgentSource()

    /** The builder itself, for a build whose getter is gone; it's handed the extension's context. */
    class Built(override val method: Method) : UserAgentSource()
}

/**
 * Instagram's User-Agent builder: the one public static method taking a Context and answering a
 * String that loads both [USER_AGENT_FORMAT] and [USER_AGENT_DEVICE_FORMAT] (`LX/03yw;->A00` on
 * 460's 386614099). It writes `Instagram <version> Android (<sdk>/<release>; <dpi>dpi; <width>x
 * <height>; <maker>; <model>; <device>; <hardware>; <locale>; <build>)`. Null when there isn't
 * exactly one.
 */
internal fun BytecodePatchContext.userAgentBuilder(): Method? =
    classesLoadingString(USER_AGENT_FORMAT).asSequence().flatMap { it.methods.asSequence() }.filter { method ->
        method.isPublicStatic() && method.returnType == STRING && method.parameterTypes.map(Any::toString) == listOf(CONTEXT) &&
            loadsString(method, USER_AGENT_FORMAT) && loadsString(method, USER_AGENT_DEVICE_FORMAT)
    }.toList().singleOrNull()

/**
 * Where Instagram's User-Agent is read from, or null. Instagram builds the string once and keeps
 * it: the public static getter taking nothing that calls [userAgentBuilder] and puts the answer in
 * a static String field of its own class (`LX/03yv;->A00` on 386614099), the getter whose answer the
 * app hands its network stack when that starts (IGTigonService's TigonMNSServiceHolder) and its API
 * requests as their User-Agent. A build with no such getter, or more than one, reads the builder.
 */
internal fun BytecodePatchContext.userAgentSource(): UserAgentSource? {
    val builder = userAgentBuilder() ?: return null
    if (!classDefBy(builder.definingClass).isPublic()) return null
    val getters = methodsCalling(builder.definingClass, builder.name).filter { method ->
        method.isPublicStatic() && method.returnType == STRING && method.parameterTypes.isEmpty() &&
            !method.definingClass.startsWith(EXTENSION_ROOT) && method.calls(builder) && method.keepsInItsClass()
    }.distinctBy { "${it.definingClass}->${it.name}" }
    val getter = getters.singleOrNull()
    if (getter != null && classDefBy(getter.definingClass).isPublic()) return UserAgentSource.Cached(getter)
    return UserAgentSource.Built(builder)
}

/**
 * Writes the body of the extension's AppUserAgent.fromApp as a call to [userAgentSource], so each
 * save's request carries the User-Agent Instagram's own requests carry (piko #2304). A build where
 * it can't be found keeps the stub's null with a warning, and saves go out with no User-Agent of
 * their own, as they always did: nothing about the app changes, so nothing has to refuse.
 */
internal fun BytecodePatchContext.handTheExtensionInstagramsUserAgent() {
    val stub = mutableClassDefByOrNull(APP_USER_AGENT)?.methods?.singleOrNull {
        it.name == APP_USER_AGENT_READ && it.parameterTypes.isEmpty() && it.returnType == STRING &&
            AccessFlags.STATIC.isSet(it.accessFlags)
    }
    if (stub == null) {
        patchLog.warning("$APP_USER_AGENT has no $APP_USER_AGENT_READ(). Saves go out without Instagram's User-Agent.")
        return
    }
    // A stub written already starts with its call rather than the null it answers as built.
    if (stub.implementation!!.instructions.first().opcode == Opcode.INVOKE_STATIC) return
    val source = userAgentSource()
    if (source == null) {
        patchLog.warning(
            "No method of Instagram's builds its User-Agent from \"$USER_AGENT_FORMAT\". " +
                "Saves go out without Instagram's User-Agent.",
        )
        return
    }
    val method = source.method
    val call = "${method.definingClass}->${method.name}(${method.parameterTypes.joinToString("")})$STRING"
    stub.addInstructions(
        0,
        when (source) {
            is UserAgentSource.Cached -> """
                invoke-static {}, $call
                move-result-object v0
                return-object v0
            """
            is UserAgentSource.Built -> """
                invoke-static {}, $EXTENSION_CLASS_DESCRIPTOR->getContext()$CONTEXT
                move-result-object v0
                invoke-static {v0}, $call
                move-result-object v0
                return-object v0
            """
        },
    )
}

private fun Method.isPublicStatic() = AccessFlags.PUBLIC.isSet(accessFlags) && AccessFlags.STATIC.isSet(accessFlags)

private fun com.android.tools.smali.dexlib2.iface.ClassDef.isPublic() = AccessFlags.PUBLIC.isSet(accessFlags)

/** Whether this method's code invokes [target] itself. */
private fun Method.calls(target: Method): Boolean = implementation?.instructions?.any { instruction ->
    val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference ?: return@any false
    instruction.opcode == Opcode.INVOKE_STATIC && reference.definingClass == target.definingClass &&
        reference.name == target.name && reference.parameterTypes.map(Any::toString) == target.parameterTypes.map(Any::toString)
} == true

/** Whether this method both reads and writes one static String field of its own class: a cache. */
private fun Method.keepsInItsClass(): Boolean {
    val fields = implementation?.instructions?.mapNotNull { instruction ->
        if (instruction.opcode != Opcode.SGET_OBJECT && instruction.opcode != Opcode.SPUT_OBJECT) return@mapNotNull null
        val field = (instruction as ReferenceInstruction).reference as FieldReference
        if (field.definingClass != definingClass || field.type != STRING) null else instruction.opcode to field.name
    }.orEmpty()
    val read = fields.filter { it.first == Opcode.SGET_OBJECT }.map { it.second }.toSet()
    return fields.any { it.first == Opcode.SPUT_OBJECT && it.second in read }
}
