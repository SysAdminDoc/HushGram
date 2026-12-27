/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download.reel

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.download.subtitlesUriBridge
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

private const val WHAT = "Download any reel's Transcript in the reel menu"

internal const val REEL_TRANSCRIPT = "$EXTENSION_PACKAGE/reels/ReelTranscript;"

/** What the player's loader of a whole caption file hands over once it has read one: the bytes, how many, the address. */
internal const val TRANSCRIPT_LOADED = "$REEL_TRANSCRIPT->loaded([BILjava/lang/Object;)V"

internal const val REEL_TRANSCRIPT_STATUS = "reelTranscript"

/**
 * What Media3's SingleSampleMediaPeriod logs when a load fails. It loads one whole file, which is how
 * Instagram's player loads a reel's caption file, and no other class logs this.
 */
internal const val SINGLE_SAMPLE_FAILED = "Loading failed, treating as end-of-stream."

private const val URI = "Landroid/net/Uri;"

/**
 * Where a loaded caption file is handed over: [completed], the loader's end of a load, which keeps the
 * bytes in [bytes] and how many in [size], and goes in right before its return at [at]; [spec], the
 * loader's request, whose [uri] is the file's address.
 */
internal class TranscriptSites(
    val completed: Method,
    val bytes: FieldReference,
    val size: FieldReference,
    val spec: FieldReference,
    val uri: FieldReference,
    val at: Int,
)

/**
 * Finds where the player's loader of a single file (Media3's SingleSampleMediaPeriod, the one class
 * loading [SINGLE_SAMPLE_FAILED]) ends a load: its one instance method taking the load and two longs
 * that keeps a byte array in a field of its own, the bytes read, beside an int, how many. The loader's
 * request is the one field whose class holds a single Uri, the address. Changes nothing.
 */
internal fun findTranscriptSites(): TranscriptSites {
    val extension = classDefByOrNull(REEL_TRANSCRIPT) ?: refuse("the extension has no $REEL_TRANSCRIPT")
    val hook = TRANSCRIPT_LOADED.substringAfter("->")
    if (extension.methods.none { it.isPublicStatic() && "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == hook }) {
        refuse("$REEL_TRANSCRIPT has no public static $hook")
    }
    requireStatusMethod(REEL_TRANSCRIPT_STATUS)
    val periods = classesLoadingString(SINGLE_SAMPLE_FAILED).filter { holder -> holder.methods.any { loadsString(it, SINGLE_SAMPLE_FAILED) } }
    val period = periods.singleOrNull()
        ?: refuse("expected one loader of a single file logging \"$SINGLE_SAMPLE_FAILED\", found ${periods.map { it.type }}")
    val ends = period.methods.filter { method ->
        val takes = method.parameterTypes.map(Any::toString)
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && takes.size == 3 &&
            takes[0].startsWith("L") && takes[1] == "J" && takes[2] == "J" && method.ownPuts(period, Opcode.IPUT_OBJECT, "[B").isNotEmpty()
    }
    val completed = ends.singleOrNull()
        ?: refuse("expected one end of a load in ${period.type} keeping the bytes read, found ${ends.map { it.name }}")
    val bytes = completed.ownPuts(period, Opcode.IPUT_OBJECT, "[B").distinct().singleOrNull()
        ?: refuse("${period.type}->${completed.name} keeps more than one byte array")
    val size = completed.ownPuts(period, Opcode.IPUT, "I").distinct().singleOrNull()
        ?: refuse("${period.type}->${completed.name} keeps no single count of the bytes read")
    val requests = period.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type.startsWith("L") }.mapNotNull { field ->
        val uris = classDefByOrNull(field.type)?.fields?.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == URI }
        uris?.singleOrNull()?.let { field to it }
    }
    val (spec, uri) = requests.singleOrNull()
        ?: refuse("expected ${period.type} to keep one request holding a single address, found ${requests.map { it.first.name }}")
    val code = completed.implementation?.instructions?.toList() ?: refuse("${period.type}->${completed.name} has no body")
    val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_VOID }
    val at = returns.singleOrNull() ?: refuse("${period.type}->${completed.name} returns in ${returns.size} places")
    if (at in completed.jumpTargets()) refuse("something jumps onto ${period.type}->${completed.name}'s return")
    return TranscriptSites(completed, bytes, size, spec.asReference(period.type), uri.asReference(spec.type), at)
}

/**
 * Hands each caption file the loader read whole to the extension, right before the end of a load
 * returns: the bytes, how many, and the address they came from. Every local is free there.
 */
internal fun addTranscript(sites: TranscriptSites) {
    val method = mutable(sites.completed)
    method.requireLocals(WHAT, 3)
    method.addInstructions(
        sites.at,
        """
            move-object/from16 v2, p0
            iget-object v0, v2, ${sites.bytes}
            iget v1, v2, ${sites.size}
            iget-object v2, v2, ${sites.spec}
            iget-object v2, v2, ${sites.uri}
            invoke-static { v0, v1, v2 }, $TRANSCRIPT_LOADED
        """,
    )
}

/**
 * Finds and writes Transcript in the reel menu: the loader's hand-over and the bridge reading a reel's
 * caption address, then turns its status on. A build whose loader or Media has moved goes in without
 * it, after the patch log says why, and the switch isn't offered. Called after the rest of Download any
 * reel is written.
 */
internal fun addTranscriptWhereItFits() {
    val sites: TranscriptSites
    val writeAddress: () -> Unit
    try {
        sites = findTranscriptSites()
        writeAddress = subtitlesUriBridge(WHAT)
    } catch (moved: PatchException) {
        patchLog.info("${moved.message}. Download any reel goes in without Transcript in the reel menu.")
        return
    }
    addTranscript(sites)
    writeAddress()
    enableStatus(REEL_TRANSCRIPT_STATUS)
}

/** The fields of [owner] of [type] that [this] stores with [opcode]. */
private fun Method.ownPuts(owner: ClassDef, opcode: Opcode, type: String): List<FieldReference> =
    implementation?.instructions?.filter { it.opcode == opcode }
        ?.mapNotNull { (it as? ReferenceInstruction)?.reference as? FieldReference }
        ?.filter { it.definingClass == owner.type && it.type == type }.orEmpty()

private fun com.android.tools.smali.dexlib2.iface.Field.asReference(owner: String): FieldReference =
    com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference(owner, name, type)

private fun mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.returnType == method.returnType &&
            it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
    }

private fun Method.isPublicStatic() = AccessFlags.PUBLIC.isSet(accessFlags) && AccessFlags.STATIC.isSet(accessFlags)

private fun refuse(detail: String): Nothing = throw PatchException("$WHAT: $detail")
