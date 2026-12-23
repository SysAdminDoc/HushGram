/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.heartbeat

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.string
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.download.video.mutable
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsConstStringContaining
import app.morphe.patches.instagram.misc.extension.loadsString
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

/**
 * The method that sets Instagram's next heartbeat alarm. The heartbeat is Instagram's note to itself
 * that it's still running, which lets a later start tell that Android killed it. The method sets the
 * alarm through AlarmManager, or logs that there isn't one to set, and takes its own class, so the
 * two strings and the shape tell it from the class's other methods.
 */
internal object HeartbeatAlarmFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("L"),
    filters = listOf(string("AlarmManager not available, cannot schedule heartbeat")),
    custom = { method, _ -> method.loadsConstStringContaining("WarmHeartbeat") },
)

/**
 * The method that schedules Instagram's analytics uploads. One of the ways it can schedule them is an
 * AlarmManager alarm that wakes the phone five minutes on, tagged AnalyticsUploadAlarm and carrying the
 * action_batch_upload intent, and it holds both strings.
 */
internal object UploadAlarmFingerprint : Fingerprint(
    returnType = "V",
    filters = listOf(string("action_batch_upload")),
    custom = { method, _ -> method.loadsConstStringContaining("AnalyticsUploadAlarm") },
)

/** Instagram's background prefetch job, which keeps its framework name since Android starts it by that name. */
internal const val BG_FETCH_SERVICE = "Lcom/instagram/jobscheduler/bgfetch/scheduler/IgBgFetchSchedulerService;"

/** What the prefetch scheduler logs when JobScheduler, or WorkManager, refuses a job. */
internal const val BG_FETCH_JOB_FAILED = "scheduleJobWithJobScheduler() failed: "
internal const val BG_FETCH_WORK_FAILED = "scheduleJobWithWorkManager() failed: "

/**
 * The static method that queues Instagram's background prefetch jobs. For each job it either asks
 * JobScheduler for a persisted, network-bound run about half an hour on, aimed at the class it's handed,
 * or enqueues the same run with WorkManager, and it logs a failure of each by its own message. Found
 * through the Redex string pool too, since 450's builds pool strings differently from build to build.
 * The class and the job list come last: 458 put what woke the fetch ahead of them.
 */
internal fun BytecodePatchContext.findBgFetchScheduler(): MutableMethod {
    val found = classesLoadingString(BG_FETCH_JOB_FAILED).flatMap { owner ->
        owner.methods.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                method.parameterTypes.map(Any::toString).let {
                    it.size in 3..4 && it.takeLast(2) == SCHEDULER_INPUTS && it.dropLast(2).all { input -> input.startsWith("L") }
                } &&
                loadsString(method, BG_FETCH_JOB_FAILED) && loadsString(method, BG_FETCH_WORK_FAILED)
        }
    }
    val scheduler = found.singleOrNull()
        ?: throw PatchException("Stop background wake-ups: expected one background prefetch scheduler, found ${found.size}")
    return mutable(scheduler)
}

private val SCHEDULER_INPUTS = listOf("Ljava/lang/Class;", "Ljava/util/List;")

internal const val ACCOUNT_AUTHENTICATOR = "Landroid/accounts/AbstractAccountAuthenticator;"

/**
 * Instagram's account authenticator's hasFeatures (#341), which returns null without ever answering, so
 * Android's account service stays bound to Instagram until its own timeout. The framework names the method
 * and its inputs, and Instagram has one authenticator, LX/0e3g; on 460.0.0.45.74's arm64 build 386614099
 * (LX/0e2E; on 459's, LX/0e6d; on 458's). Since 458 it answers by itself (a booleanResult, whose key
 * comes from a string pool since 459); the extension's answer still comes first.
 */
internal object AccountFeaturesFingerprint : Fingerprint(
    name = "hasFeatures",
    returnType = "Landroid/os/Bundle;",
    parameters = listOf("Landroid/accounts/AccountAuthenticatorResponse;", "Landroid/accounts/Account;", "[Ljava/lang/String;"),
    custom = { _, classDef -> classDef.superclass == ACCOUNT_AUTHENTICATOR },
)

/** The prefetch job's onStartJob, the framework's own, so its name and shape are kept. */
internal object BgFetchJobStartFingerprint : Fingerprint(
    definingClass = BG_FETCH_SERVICE,
    name = "onStartJob",
    returnType = "Z",
    parameters = listOf("Landroid/app/job/JobParameters;"),
)

/** Instagram's photo scan job, which keeps its framework name since Android starts it by that name. */
internal const val GALLERY_SCAN_SERVICE = "Lcom/instagram/gallery/scanner/MediaScannerJobService;"

/** What Instagram logs as it queues a photo scan, and when it has queued as many as a session allows. */
internal const val GALLERY_SCAN_QUEUED = "Start scheduling media scan"
internal const val GALLERY_SCAN_CAPPED = "max scans per session reached: "

/**
 * The method Instagram runs each time you leave it, which queues a scan of the phone's photos ten minutes on
 * for its camera roll suggestions (#341), unless it isn't allowed to see them or a session's scans are used
 * up. An instance method with no inputs that logs both messages and names the scan job's class. Found
 * through the Redex string pool, since builds pool strings differently.
 */
internal fun BytecodePatchContext.findGalleryScanScheduler(): MutableMethod {
    val found = classesLoadingString(GALLERY_SCAN_QUEUED).flatMap { owner ->
        owner.methods.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && method.parameterTypes.isEmpty() &&
                loadsString(method, GALLERY_SCAN_QUEUED) && loadsString(method, GALLERY_SCAN_CAPPED) &&
                method.implementation?.instructions?.any {
                    ((it as? ReferenceInstruction)?.reference as? TypeReference)?.type == GALLERY_SCAN_SERVICE
                } == true
        }
    }
    val scheduler = found.singleOrNull()
        ?: throw PatchException("Stop background wake-ups: expected one photo scan scheduler, found ${found.size}")
    return mutable(scheduler)
}

/** The photo scan job's onStartJob, the framework's own, so its name and shape are kept. */
internal object GalleryScanJobStartFingerprint : Fingerprint(
    definingClass = GALLERY_SCAN_SERVICE,
    name = "onStartJob",
    returnType = "Z",
    parameters = listOf("Landroid/app/job/JobParameters;"),
)

/** Instagram's feed download job, which keeps its framework name since Android starts it by that name. */
internal const val LEAVE_PREFETCH_SERVICE = "Lcom/instagram/util/offline/BackgroundPrefetchJobService;"

/** The name the feed download scheduler gives its app-left observer, and two of the fields it logs as it queues. */
internal const val LEAVE_PREFETCH_OBSERVER = "BackgroundPrefetchSchedulerOnAppBackgrounded"
internal const val LEAVE_PREFETCH_LATENCY = "scheduled_latency_ms"
internal const val LEAVE_PREFETCH_JOB_CLASS = "job_class"

/**
 * The method Instagram runs each time you leave it, which queues a download of your feed before you come back
 * (#341), a delay that's a server value, a guess from how long you usually stay away, or ten minutes. A static
 * method on the scheduler class that names its app-left observer, taking that class and the delay, and logging
 * the delay and the job class as it queues. Found through the Redex string pool, since builds pool strings
 * differently.
 */
internal fun BytecodePatchContext.findLeavePrefetchScheduler(): MutableMethod {
    val found = classesLoadingString(LEAVE_PREFETCH_OBSERVER).flatMap { owner ->
        owner.methods.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                method.parameterTypes.map(Any::toString) == listOf(owner.type, "J") &&
                loadsString(method, LEAVE_PREFETCH_LATENCY) && loadsString(method, LEAVE_PREFETCH_JOB_CLASS)
        }
    }
    val scheduler = found.singleOrNull()
        ?: throw PatchException("Stop background wake-ups: expected one feed download scheduler, found ${found.size}")
    return mutable(scheduler)
}

/** The feed download job's onStartJob, the framework's own, so its name and shape are kept. */
internal object LeavePrefetchJobStartFingerprint : Fingerprint(
    definingClass = LEAVE_PREFETCH_SERVICE,
    name = "onStartJob",
    returnType = "Z",
    parameters = listOf("Landroid/app/job/JobParameters;"),
)
