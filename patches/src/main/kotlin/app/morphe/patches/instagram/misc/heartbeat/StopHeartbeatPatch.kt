/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.heartbeat

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.uniqueMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction

private const val STOP = "$EXTENSION_PACKAGE/misc/Heartbeat;->stop()Z"
private const val SET_UPLOAD_ALARM =
    "$EXTENSION_PACKAGE/misc/Heartbeat;->setUploadAlarm(Landroid/app/AlarmManager;IJLandroid/app/PendingIntent;)V"
private const val ALARM_SET = "Landroid/app/AlarmManager;->set(IJLandroid/app/PendingIntent;)V"
private const val STOP_BACKGROUND_FETCH = "$EXTENSION_PACKAGE/misc/Heartbeat;->stopBackgroundFetch(Ljava/lang/Class;)Z"
private const val SKIP_BACKGROUND_FETCH = "$EXTENSION_PACKAGE/misc/Heartbeat;->skipBackgroundFetch()Z"
private const val ANSWER_ACCOUNT_FEATURES = "$EXTENSION_PACKAGE/misc/Heartbeat;->answerAccountFeatures()Landroid/os/Bundle;"
private const val STOP_GALLERY_SCAN = "$EXTENSION_PACKAGE/misc/Heartbeat;->stopGalleryScan()Z"
private const val SKIP_GALLERY_SCAN = "$EXTENSION_PACKAGE/misc/Heartbeat;->skipGalleryScan()Z"
private const val STOP_LEAVE_PREFETCH = "$EXTENSION_PACKAGE/misc/Heartbeat;->stopLeavePrefetch()Z"
private const val SKIP_LEAVE_PREFETCH = "$EXTENSION_PACKAGE/misc/Heartbeat;->skipLeavePrefetch()Z"

/**
 * Skips Instagram's heartbeat alarm, its analytics upload alarm, its background prefetch job, its photo scan
 * job and the feed download it queues as you leave, and answers Android's account feature checks for it, each
 * behind its own switch. See Heartbeat in the extension. Its seventh switch, Stop Instagram's background
 * helpers, needs no hook: BackgroundHelpers in the extension turns two of Instagram's own components off
 * through the package manager as Instagram starts (#341). In the default selection with every switch off.
 */
@Suppress("unused")
val stopHeartbeatPatch = bytecodePatch(
    name = "Stop background wake-ups",
    description = "Stops seven things that keep Instagram busy while it's in the background. One alarm goes off " +
        "every minute or two only to note that Instagram is still running, another wakes it five minutes later to " +
        "upload usage events, and a job about every half hour downloads your feed ahead of time. About ten " +
        "minutes after you leave, another job scans the photos on your phone for suggestions, and each time you " +
        "leave, one more downloads your feed before you come back. When your " +
        "phone checks its accounts, Instagram never answers, which keeps it running for up to 15 minutes. " +
        "And two helpers of its own keep it running after you leave. " +
        "Messages and notifications still arrive. Starts off. Turn it on in HushGram settings > Battery.",
) {
    category("Fixes")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("stopHeartbeat")
        uniqueMethod("Stop background wake-ups", "heartbeat alarm", HeartbeatAlarmFingerprint).apply {
            requireLocals("Stop background wake-ups", 1)
            addInstructionsWithLabels(
                0,
                """
                    invoke-static { }, $STOP
                    move-result v0
                    if-eqz v0, :heartbeat
                    return-void
                """,
                ExternalLabel("heartbeat", getInstruction(0)),
            )
        }

        // The upload alarm's AlarmManager.set call goes to the extension instead, on the same registers.
        uniqueMethod("Stop background wake-ups", "analytics upload alarm", UploadAlarmFingerprint).apply {
            val calls = implementation!!.instructions.withIndex().filter { (_, instruction) ->
                (instruction as? ReferenceInstruction)?.reference?.toString() == ALARM_SET
            }
            val (index, call) = calls.singleOrNull()
                ?: throw PatchException("Stop background wake-ups: expected one AlarmManager.set in the upload scheduler, found ${calls.size}")
            val set = call as? FiveRegisterInstruction
                ?: throw PatchException("Stop background wake-ups: the upload alarm's AlarmManager.set is in a form it can't move")
            val registers = listOf(set.registerC, set.registerD, set.registerE, set.registerF, set.registerG)
                .take(set.registerCount)
            replaceInstruction(index, registers.joinToString(prefix = "invoke-static { ", postfix = " }, $SET_UPLOAD_ALARM") { "v$it" })
        }

        stopBackgroundFetch(
            findBgFetchScheduler(),
            uniqueMethod("Stop background wake-ups", "background prefetch job", BgFetchJobStartFingerprint),
        )

        stopGalleryScans(
            findGalleryScanScheduler(),
            uniqueMethod("Stop background wake-ups", "photo scan job", GalleryScanJobStartFingerprint),
        )

        stopLeavePrefetch(
            findLeavePrefetchScheduler(),
            uniqueMethod("Stop background wake-ups", "feed download job", LeavePrefetchJobStartFingerprint),
        )

        answerAccountChecks(uniqueMethod("Stop background wake-ups", "account feature check", AccountFeaturesFingerprint))

        enableStatus("stopHeartbeat")
    }
}

/**
 * The account authenticator's hasFeatures returns the extension's answer when it has one, and runs
 * Instagram's own code otherwise: through 457 a null that never answers (#341), on 458 an answer of its own.
 */
internal fun answerAccountChecks(hasFeatures: MutableMethod) {
    hasFeatures.apply {
        requireLocals("Stop background wake-ups", 1)
        addInstructionsWithLabels(
            0,
            """
                invoke-static { }, $ANSWER_ACCOUNT_FEATURES
                move-result-object v0
                if-eqz v0, :stock
                return-object v0
            """,
            ExternalLabel("stock", getInstruction(0)),
        )
    }
}

/**
 * The prefetch scheduler (static, the job service class its next-to-last input) returns before queueing anything
 * when the extension says so, and the extension cancels what it queued earlier for that class. A prefetch job
 * queued before the switch went on ends as soon as it starts, done, with nothing fetched.
 */
internal fun stopBackgroundFetch(scheduler: MutableMethod, start: MutableMethod) {
    scheduler.apply {
        requireLocals("Stop background wake-ups", 1)
        val service = implementation!!.registerCount - 2
        addInstructionsWithLabels(
            0,
            """
                invoke-static/range { v$service .. v$service }, $STOP_BACKGROUND_FETCH
                move-result v0
                if-eqz v0, :schedule
                return-void
            """,
            ExternalLabel("schedule", getInstruction(0)),
        )
    }
    start.apply {
        requireLocals("Stop background wake-ups", 1)
        addInstructionsWithLabels(
            0,
            """
                invoke-static { }, $SKIP_BACKGROUND_FETCH
                move-result v0
                if-eqz v0, :fetch
                const/4 v0, 0x0
                return v0
            """,
            ExternalLabel("fetch", getInstruction(0)),
        )
    }
}

/**
 * The photo scan scheduler (an instance method with no inputs, run each time you leave Instagram) returns
 * before queueing anything when the extension says so, and the extension cancels a scan queued earlier. A scan
 * queued before the switch went on ends as soon as it starts, done, with nothing scanned (#341).
 */
internal fun stopGalleryScans(schedule: MutableMethod, start: MutableMethod) {
    schedule.apply {
        requireLocals("Stop background wake-ups", 1)
        addInstructionsWithLabels(
            0,
            """
                invoke-static { }, $STOP_GALLERY_SCAN
                move-result v0
                if-eqz v0, :scan
                return-void
            """,
            ExternalLabel("scan", getInstruction(0)),
        )
    }
    start.apply {
        requireLocals("Stop background wake-ups", 1)
        addInstructionsWithLabels(
            0,
            """
                invoke-static { }, $SKIP_GALLERY_SCAN
                move-result v0
                if-eqz v0, :scan
                const/4 v0, 0x0
                return v0
            """,
            ExternalLabel("scan", getInstruction(0)),
        )
    }
}

/**
 * The feed download scheduler (static, run each time you leave Instagram with the scheduler and the delay)
 * returns before queueing anything when the extension says so, and the extension cancels a download queued
 * earlier. A download queued before the switch went on ends as soon as it starts, done, with nothing
 * fetched (#341).
 */
internal fun stopLeavePrefetch(schedule: MutableMethod, start: MutableMethod) {
    schedule.apply {
        requireLocals("Stop background wake-ups", 1)
        addInstructionsWithLabels(
            0,
            """
                invoke-static { }, $STOP_LEAVE_PREFETCH
                move-result v0
                if-eqz v0, :queue
                return-void
            """,
            ExternalLabel("queue", getInstruction(0)),
        )
    }
    start.apply {
        requireLocals("Stop background wake-ups", 1)
        addInstructionsWithLabels(
            0,
            """
                invoke-static { }, $SKIP_LEAVE_PREFETCH
                move-result v0
                if-eqz v0, :download
                const/4 v0, 0x0
                return v0
            """,
            ExternalLabel("download", getInstruction(0)),
        )
    }
}
