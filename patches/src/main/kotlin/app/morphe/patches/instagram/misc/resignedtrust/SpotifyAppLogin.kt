/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.resignedtrust

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.classesCreating
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

/** The Spotify SDK's sign-in request, which each of Instagram's Spotify sign-ins builds. */
internal const val SPOTIFY_AUTH_REQUEST = "Lcom/spotify/sdk/android/auth/AuthorizationRequest;"

/** Notes' own Spotify sign-in page, where Instagram signs in when the Spotify app isn't installed. */
internal const val SPOTIFY_WEB_AUTH =
    "Lcom/instagram/bloks/extensions/plugins/bkactionignotesopenlinkspotifyflow/SpotifyWebAuthActivity;"

/** The Spotify app, the package each sign-in asks about. */
internal const val SPOTIFY_PACKAGE = "com.spotify.music"

internal const val SPOTIFY_APP_INSTALLED = "Lapp/hushgram/extension/instagram/misc/SpotifyAppLogin;->" +
    "spotifyInstalled(Landroid/content/pm/PackageManager;I)Z"

private val APP_CHECK_PARAMETERS = listOf("Landroid/content/pm/PackageManager;", "Ljava/lang/String;", "Z")

private fun spotifyLoginShape(why: String): Nothing =
    throw PatchException("Restore trust on re-signed builds: the Spotify sign-in: $why")

/** The indexes of [this] method's static (PackageManager, String, boolean) boolean calls: Instagram's "is this app installed". */
internal fun Method.appInstalledChecks(): List<Int> =
    implementation?.instructions?.toList().orEmpty().withIndex().filter { (_, instruction) ->
        val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        (instruction.opcode == Opcode.INVOKE_STATIC || instruction.opcode == Opcode.INVOKE_STATIC_RANGE) &&
            reference != null && reference.returnType == "Z" &&
            reference.parameterTypes.map(CharSequence::toString) == APP_CHECK_PARAMETERS
    }.map { it.index }

private fun Method.refersTo(type: String, opcode: Opcode): Boolean =
    implementation?.instructions?.any {
        it.opcode == opcode && ((it as ReferenceInstruction).reference as TypeReference).type == type
    } == true

/** Whether [this] method opens Notes' own Spotify sign-in page. */
internal fun Method.opensSpotifyWebAuth(): Boolean = refersTo(SPOTIFY_WEB_AUTH, Opcode.CONST_CLASS)

/**
 * Instagram's Spotify sign-ins that first ask whether the Spotify app is installed (#1191): the
 * methods building the Spotify SDK's sign-in request that load the Spotify app's package name and
 * make an "is this app installed" call. With the app there they sign in through it, and the Spotify
 * app checks who signed the app asking. On 460 that's the Notes music link (0a2S.Aql on 386614099),
 * which otherwise opens its own sign-in page, and Meta's third party sign-in helper (0sn4.A01),
 * which otherwise uses the in-app browser. The Notes one must be there, or the patch stops.
 */
internal fun BytecodePatchContext.spotifyAppLogins(): List<Method> {
    val found = classesCreating(SPOTIFY_AUTH_REQUEST).flatMap { owner ->
        owner.methods.filter { method ->
            method.refersTo(SPOTIFY_AUTH_REQUEST, Opcode.NEW_INSTANCE) && method.appInstalledChecks().isNotEmpty() &&
                loadsString(method, SPOTIFY_PACKAGE)
        }
    }
    val notes = found.count { it.opensSpotifyWebAuth() }
    if (notes != 1) {
        spotifyLoginShape(
            "expected one Notes Spotify sign-in, found $notes among ${found.map { "${it.definingClass}->${it.name}" }}",
        )
    }
    return found
}

/**
 * Hands the sign-in's "is Spotify installed" answer to the extension right after it's read, with
 * the PackageManager the check was given, and reads the extension's answer back into the same
 * register. On a re-signed build the extension answers no, so Instagram signs in the way it does on
 * a phone without the Spotify app (#1191). The answer may land in the package name's register (it
 * does in 0sn4.A01), so the name isn't handed on: the finder holds the method to the Spotify app's
 * name. Nothing jumps to where it goes.
 */
internal fun MutableMethod.askExtensionWhetherSpotifyIsInstalled() {
    val checks = appInstalledChecks()
    if (checks.size != 1) spotifyLoginShape("expected one app check in $definingClass->$name, found ${checks.size}")
    val at = checks.single()
    val code = implementation!!.instructions.toList()
    val packages = when (val call = code[at]) {
        is RegisterRangeInstruction -> call.startRegister
        is FiveRegisterInstruction -> call.registerC
        else -> spotifyLoginShape("the app check is a ${call.opcode}")
    }
    val read = code.getOrNull(at + 1)
    if (read?.opcode != Opcode.MOVE_RESULT) spotifyLoginShape("the app check's answer isn't read right after it")
    val result = (read as OneRegisterInstruction).registerA
    if (result == packages) spotifyLoginShape("the answer is read over the PackageManager")
    listOf(packages, result).firstOrNull { it > 15 }?.let { spotifyLoginShape("v$it doesn't fit the hook's call") }
    if (at + 2 in jumpTargets()) spotifyLoginShape("something jumps to instruction ${at + 2}, right after the app check")
    addInstructions(
        at + 2,
        """
            invoke-static { v$packages, v$result }, $SPOTIFY_APP_INSTALLED
            move-result v$result
        """,
    )
}
