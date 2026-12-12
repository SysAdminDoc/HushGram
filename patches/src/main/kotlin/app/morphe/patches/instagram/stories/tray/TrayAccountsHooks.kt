/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.tray

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.download.pandoGetter
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.poolAsks
import app.morphe.patches.instagram.misc.extension.pooledString
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.instagram.stories.seen.StoryTrayTargets
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import app.morphe.patches.instagram.misc.extension.modelUser

internal const val TRAY_ACCOUNTS = "$EXTENSION_PACKAGE/stories/TrayAccounts;"

/** The key the tray's reel response writes its muted flag under. */
internal const val REEL_MUTED_KEY = "muted"

/** The tray's reel response, which keeps "muted" as a Boolean. */
internal const val REEL_RESPONSE = "Lcom/instagram/model/reels/ReelResponseItem;"

/** The SettingsStatus methods saying this build filled the muted reader (#977) and the account type reader (#940). */
internal const val TRAY_MUTED_STATUS = "trayMuted"
internal const val TRAY_PAGES_STATUS = "trayPages"

private const val ACCOUNTS_PATCH = "Hide suggested stories"
private val BytecodePatchContext.ACCOUNTS_USER: String get() = modelUser
private const val ACCOUNTS_BOOLEAN = "Ljava/lang/Boolean;"
private const val ACCOUNTS_OBJECT = "Ljava/lang/Object;"

private fun refuseAccounts(detail: String): Nothing = throw PatchException("$ACCOUNTS_PATCH: $detail")

private fun Method.accountsCode(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

private fun Instruction.accountsField(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun Instruction.accountsCall(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

/** Hide stories you've muted (#977): the reel's own muted flag, a public boolean of [reelClass]. */
internal class ReelMuted(val reelClass: String, val field: FieldReference)

/**
 * Hide stories from business and creator accounts (#940): the reel's owner getter, and that User's
 * is_professional_account and account_type getters.
 */
internal class ReelOwnerType(val reelClass: String, val owner: MethodReference, val professional: Method, val accountType: Method)

/**
 * Finds the reel's muted flag by what fills it. The tray's reel response keeps "muted" in a Boolean
 * field: the response's writer reads that field right before it writes the [REEL_MUTED_KEY] key.
 * The response answers it through one getter whose whole body reads the field, and the reel takes
 * it in a static method handed the response's interface: the first boolean of the reel written
 * after the first call of that getter is the reel's muted flag (457's 04ot.A1v, set from Cnh).
 */
internal fun BytecodePatchContext.findReelMuted(tray: StoryTrayTargets): ReelMuted {
    val writers = classesLoadingString(REEL_MUTED_KEY).flatMap { classDef ->
        classDef.methods.filter { method ->
            method.returnType == "V" && REEL_RESPONSE in method.parameterTypes.map(Any::toString) && loadsString(method, REEL_MUTED_KEY)
        }
    }
    val responseFields = writers.mapNotNull { method ->
        val code = method.accountsCode()
        val asked = poolAsks(code).filter { (at, number) ->
            pooledString(code[at].accountsCall()!!, number) == REEL_MUTED_KEY
        }.map { it.first }
        val loads = code.indices.filter { at ->
            (code[at].opcode == Opcode.CONST_STRING || code[at].opcode == Opcode.CONST_STRING_JUMBO) &&
                ((code[at] as ReferenceInstruction).reference as StringReference).string == REEL_MUTED_KEY
        }
        val key = (loads + asked).minOrNull() ?: return@mapNotNull null
        code.subList(0, key).lastOrNull { instruction ->
            val field = instruction.accountsField()
            instruction.opcode == Opcode.IGET_OBJECT && field?.definingClass == REEL_RESPONSE && field.type == ACCOUNTS_BOOLEAN
        }?.accountsField()?.let { "${it.name}:${it.type}" }
    }.distinct()
    val responseField = responseFields.singleOrNull()
        ?: refuseAccounts("expected the reel response's writer to read one Boolean before \"$REEL_MUTED_KEY\", found $responseFields")

    val response = classDefByOrNull(REEL_RESPONSE) ?: refuseAccounts("$REEL_RESPONSE isn't in this build")
    val getters = response.methods.filter { method ->
        val code = method.accountsCode()
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.isEmpty() && method.returnType == ACCOUNTS_BOOLEAN &&
            code.size == 2 && code[0].opcode == Opcode.IGET_OBJECT && code[1].opcode == Opcode.RETURN_OBJECT &&
            code[0].accountsField()?.let { "${it.name}:${it.type}" } == responseField
    }
    val getter = getters.singleOrNull()
        ?: refuseAccounts("expected one getter of $REEL_RESPONSE answering its muted field, found ${getters.size}")

    val reel = classDefByOrNull(tray.reelClass) ?: refuseAccounts("${tray.reelClass}, the reel, isn't in this build")
    val writes = reel.methods.mapNotNull { method ->
        if (TRAY_ITEM_INTF !in method.parameterTypes.map(Any::toString)) return@mapNotNull null
        val code = method.accountsCode()
        val read = code.indexOfFirst { instruction ->
            val call = instruction.accountsCall()
            instruction.opcode == Opcode.INVOKE_INTERFACE && call?.definingClass == TRAY_ITEM_INTF && call.name == getter.name &&
                call.parameterTypes.isEmpty() && call.returnType == ACCOUNTS_BOOLEAN
        }
        if (read < 0) return@mapNotNull null
        code.drop(read + 1).firstOrNull { instruction ->
            instruction.opcode == Opcode.IPUT_BOOLEAN && instruction.accountsField()?.definingClass == tray.reelClass
        }?.accountsField()?.name
    }.distinct()
    val name = writes.singleOrNull()
        ?: refuseAccounts("expected ${tray.reelClass} to take the response's muted flag into one boolean, found $writes")
    val field = reel.fields.singleOrNull { it.name == name && it.type == "Z" }
        ?: refuseAccounts("${tray.reelClass}->$name isn't a boolean field")
    if (AccessFlags.STATIC.isSet(field.accessFlags) || !AccessFlags.PUBLIC.isSet(field.accessFlags) || !AccessFlags.PUBLIC.isSet(reel.accessFlags)) {
        refuseAccounts("${tray.reelClass}->$name isn't a public instance field, so the extension can't read it")
    }
    return ReelMuted(tray.reelClass, ImmutableFieldReference(tray.reelClass, name, "Z"))
}

/** [findReelMuted], or null with a warning: the patch goes in, and Hide stories you've muted keeps every account. */
internal fun BytecodePatchContext.findReelMutedOrWarn(tray: StoryTrayTargets): ReelMuted? = try {
    findReelMuted(tray)
} catch (moved: PatchException) {
    patchLog.warning("${moved.message}. Hide suggested stories goes in without Hide stories you've muted.")
    null
}

/**
 * Finds the reel's owner getter (the one Stories priority reads) and the User's
 * is_professional_account and account_type getters, which have to be public for the extension.
 */
internal fun BytecodePatchContext.findReelOwnerType(tray: StoryTrayTargets): ReelOwnerType {
    val user = classDefByOrNull(ACCOUNTS_USER) ?: refuseAccounts("the User model isn't present")
    val professional = pandoGetter(ACCOUNTS_PATCH, ACCOUNTS_USER, "is_professional_account", ACCOUNTS_BOOLEAN)
    val accountType = pandoGetter(ACCOUNTS_PATCH, ACCOUNTS_USER, "account_type", "Ljava/lang/Integer;")
    for (getter in listOf(professional, accountType)) {
        if (!AccessFlags.PUBLIC.isSet(user.accessFlags) || !AccessFlags.PUBLIC.isSet(getter.accessFlags)) {
            refuseAccounts("$ACCOUNTS_USER->${getter.name} isn't public, so the extension can't reach it")
        }
    }
    val owner = tray.identity.owner
    if (owner.returnType != ACCOUNTS_USER) refuseAccounts("${tray.reelClass}->${owner.name} doesn't answer a User")
    return ReelOwnerType(tray.reelClass, owner, professional, accountType)
}

/** [findReelOwnerType], or null with a warning: the patch goes in, and Hide stories from business and creator accounts keeps every account. */
internal fun BytecodePatchContext.findReelOwnerTypeOrWarn(tray: StoryTrayTargets): ReelOwnerType? = try {
    findReelOwnerType(tray)
} catch (moved: PatchException) {
    patchLog.warning("${moved.message}. Hide suggested stories goes in without Hide stories from business and creator accounts.")
    null
}

/**
 * Fills the readers this build has and switches on each one's own status, so the settings offer
 * only the switches that work. A reader that didn't match ([muted] or [ownerType] null) leaves its
 * stub as built and its status off: its switch isn't offered and reads off at run time.
 */
internal fun BytecodePatchContext.hookTrayAccounts(muted: ReelMuted?, ownerType: ReelOwnerType?) {
    muted?.let {
        fillReelMuted(it)
        enableStatus(TRAY_MUTED_STATUS)
    }
    ownerType?.let {
        fillReelOwnerType(it)
        enableStatus(TRAY_PAGES_STATUS)
    }
}

/** Fills TrayAccounts' muted stub: 1 when the reel's muted flag is set, 0 for anything else. */
internal fun BytecodePatchContext.fillReelMuted(found: ReelMuted) {
    fillStub(
        TRAY_ACCOUNTS, "muted", "I", 2,
        """
            instance-of v0, p0, ${found.reelClass}
            if-eqz v0, :none
            check-cast p0, ${found.reelClass}
            iget-boolean v0, p0, ${found.field}
            return v0
            :none
            const/4 v0, 0x0
            return v0
        """,
    )
}

/**
 * Fills TrayAccounts' owner, professional and accountType stubs. The owner is null for anything
 * but a reel. professional answers 2 for is_professional_account true, 1 for false, 0 when the
 * User doesn't say; accountType answers account_type, 0 when it doesn't say. Each way out returns
 * on its own, so no register merges an object and an int.
 */
internal fun BytecodePatchContext.fillReelOwnerType(found: ReelOwnerType) {
    fillStub(
        TRAY_ACCOUNTS, "owner", ACCOUNTS_OBJECT, 2,
        """
            instance-of v0, p0, ${found.reelClass}
            if-eqz v0, :none
            check-cast p0, ${found.reelClass}
            invoke-virtual { p0 }, ${found.owner}
            move-result-object v0
            return-object v0
            :none
            const/4 v0, 0x0
            return-object v0
        """,
    )
    fillStub(
        TRAY_ACCOUNTS, "professional", "I", 2,
        """
            instance-of v0, p0, $ACCOUNTS_USER
            if-eqz v0, :none
            check-cast p0, $ACCOUNTS_USER
            invoke-virtual { p0 }, $ACCOUNTS_USER->${found.professional.name}()$ACCOUNTS_BOOLEAN
            move-result-object v0
            if-eqz v0, :none
            invoke-virtual { v0 }, $ACCOUNTS_BOOLEAN->booleanValue()Z
            move-result v0
            add-int/lit8 v0, v0, 0x1
            return v0
            :none
            const/4 v0, 0x0
            return v0
        """,
    )
    fillStub(
        TRAY_ACCOUNTS, "accountType", "I", 2,
        """
            instance-of v0, p0, $ACCOUNTS_USER
            if-eqz v0, :none
            check-cast p0, $ACCOUNTS_USER
            invoke-virtual { p0 }, $ACCOUNTS_USER->${found.accountType.name}()Ljava/lang/Integer;
            move-result-object v0
            if-eqz v0, :none
            invoke-virtual { v0 }, Ljava/lang/Integer;->intValue()I
            move-result v0
            return v0
            :none
            const/4 v0, 0x0
            return v0
        """,
    )
}
