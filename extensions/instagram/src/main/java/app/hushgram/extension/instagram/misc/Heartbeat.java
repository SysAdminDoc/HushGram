/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.accounts.AccountManager;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/** Helper for the "Stop background wake-ups" patch. */
public final class Heartbeat {

    private Heartbeat() {}

    /**
     * Asked at the start of the method that sets Instagram's next heartbeat alarm. True makes it
     * return without setting one. The heartbeat is a note to itself that Instagram is still running,
     * woken every minute or two by an alarm, which lets it tell afterwards that Android killed it. Nothing
     * you see or receive depends on it. False while the switch is off, HushGram is paused or the settings
     * aren't ready. Never throws.
     */
    public static boolean stop() {
        HookStatus.invoked(FamilyNames.STOP_HEARTBEAT);
        try {
            return acted(Utils.settingsReady() && Settings.STOP_HEARTBEAT.get(),
                    BackgroundWork.HEARTBEAT_ALARM, "heartbeat alarm stopped");
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STOP_HEARTBEAT, "switch read", t);
            return false;
        }
    }

    /**
     * Stands in for the AlarmManager.set call that sets Instagram's analytics upload alarm, which wakes the
     * phone five minutes on to send the usage events it has gathered. With the switch on the alarm isn't set,
     * and the events go when Instagram next uploads while you're using it. Off, or with the settings not
     * ready, it sets the alarm as Instagram would, and anything AlarmManager throws reaches Instagram's own
     * handler as before.
     */
    public static void setUploadAlarm(AlarmManager alarms, int type, long at, PendingIntent operation) {
        HookStatus.invoked(FamilyNames.STOP_HEARTBEAT);
        boolean skip;
        try {
            skip = Utils.settingsReady() && Settings.STOP_UPLOAD_ALARM.get();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STOP_HEARTBEAT, "upload alarm switch read", t);
            skip = false;
        }
        if (!acted(skip, BackgroundWork.UPLOAD_ALARM, "upload alarm stopped")) alarms.set(type, at, operation);
    }

    /**
     * Asked at the start of the method that queues Instagram's background prefetch jobs, handed the job
     * service they run in. True makes it return without queueing any. Those jobs wake the phone about every
     * half hour, Wi-Fi or mobile data permitting, to download the feed ahead of time. With the switch on it
     * also cancels the ones it queued earlier, so none is left to go off. False while the switch is off,
     * HushGram is paused or the settings aren't ready. Never throws.
     */
    public static boolean stopBackgroundFetch(Class<?> service) {
        if (!backgroundFetchOff("prefetch scheduler switch read")) return false;
        try {
            Context context = Utils.getContext();
            JobScheduler jobs = context == null ? null : (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (jobs != null && service != null) {
                ComponentName component = new ComponentName(context, service);
                for (JobInfo job : jobs.getAllPendingJobs()) {
                    if (component.equals(job.getService())) jobs.cancel(job.getId());
                }
            }
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STOP_HEARTBEAT, "prefetch job cancel", t);
        }
        return acted(true, BackgroundWork.BACKGROUND_FETCH, "feed refresh queueing stopped");
    }

    /**
     * Asked as a background prefetch job starts. True ends it at once, done and not to be retried, with
     * nothing downloaded: a job Instagram queued before the switch went on. Never throws.
     */
    public static boolean skipBackgroundFetch() {
        return acted(backgroundFetchOff("prefetch job switch read"), BackgroundWork.BACKGROUND_FETCH, "feed refresh job ended");
    }

    /**
     * Asked at the start of the method Instagram runs each time you leave it, which queues a scan of the photos
     * on your phone ten minutes on, for its camera roll suggestions (#341). True makes it return without
     * queueing one, and cancels a scan it queued earlier. False while the switch is off, HushGram is paused or
     * the settings aren't ready. Never throws.
     */
    public static boolean stopGalleryScan() {
        if (!galleryScanOff("photo scan scheduler switch read")) return false;
        try {
            Context context = Utils.getContext();
            JobScheduler jobs = context == null ? null : (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (jobs != null) {
                for (JobInfo job : jobs.getAllPendingJobs()) {
                    ComponentName service = job.getService();
                    if (service != null && GALLERY_SCAN_SERVICE.equals(service.getClassName())) jobs.cancel(job.getId());
                }
            }
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STOP_HEARTBEAT, "photo scan job cancel", t);
        }
        return acted(true, BackgroundWork.PHOTO_SCAN, "photo scan queueing stopped");
    }

    /**
     * Asked as a photo scan job starts. True ends it at once, done, with nothing scanned: a scan Instagram
     * queued before the switch went on. Never throws.
     */
    public static boolean skipGalleryScan() {
        return acted(galleryScanOff("photo scan job switch read"), BackgroundWork.PHOTO_SCAN, "photo scan job ended");
    }

    /** Instagram's photo scan job, which keeps its own name under a clone's package too. */
    private static final String GALLERY_SCAN_SERVICE = "com.instagram.gallery.scanner.MediaScannerJobService";

    private static boolean galleryScanOff(String where) {
        HookStatus.invoked(FamilyNames.STOP_HEARTBEAT);
        try {
            return Utils.settingsReady() && Settings.STOP_GALLERY_SCAN.get();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STOP_HEARTBEAT, where, t);
            return false;
        }
    }

    /**
     * Asked at the start of the method Instagram runs each time you leave it, which queues a job that downloads
     * your feed before you come back (#341). The delay is a server value, a guess from how long you usually stay
     * away, or ten minutes. True makes it return without queueing one, and cancels one it queued earlier. False
     * while the switch is off, HushGram is paused or the settings aren't ready. Never throws.
     */
    public static boolean stopLeavePrefetch() {
        if (!leavePrefetchOff("feed download scheduler switch read")) return false;
        try {
            Context context = Utils.getContext();
            JobScheduler jobs = context == null ? null : (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (jobs != null) {
                for (JobInfo job : jobs.getAllPendingJobs()) {
                    ComponentName service = job.getService();
                    if (service != null && LEAVE_PREFETCH_SERVICE.equals(service.getClassName())) jobs.cancel(job.getId());
                }
            }
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STOP_HEARTBEAT, "feed download job cancel", t);
        }
        return acted(true, BackgroundWork.FEED_DOWNLOAD, "feed download queueing stopped");
    }

    /**
     * Asked as that feed download job starts. True ends it at once, done, with nothing downloaded: a job
     * Instagram queued before the switch went on. Never throws.
     */
    public static boolean skipLeavePrefetch() {
        return acted(leavePrefetchOff("feed download job switch read"), BackgroundWork.FEED_DOWNLOAD, "feed download job ended");
    }

    /** Instagram's feed download job, which keeps its own name under a clone's package too. */
    private static final String LEAVE_PREFETCH_SERVICE = "com.instagram.util.offline.BackgroundPrefetchJobService";

    private static boolean leavePrefetchOff(String where) {
        HookStatus.invoked(FamilyNames.STOP_HEARTBEAT);
        try {
            return Utils.settingsReady() && Settings.STOP_LEAVE_PREFETCH.get();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STOP_HEARTBEAT, where, t);
            return false;
        }
    }

    /**
     * Counts a hook that stopped or answered something, by name in the hook report and over time in the
     * background work part of Diagnostics (#341), and hands [acted] back. Never throws.
     */
    private static boolean acted(boolean acted, BackgroundWork.Source source, String what) {
        if (!acted) return false;
        BackgroundWork.acted(source);
        HookStatus.counted(FamilyNames.STOP_HEARTBEAT, what);
        return true;
    }

    private static boolean backgroundFetchOff(String where) {
        HookStatus.invoked(FamilyNames.STOP_HEARTBEAT);
        try {
            return Utils.settingsReady() && Settings.STOP_BACKGROUND_FETCH.get();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STOP_HEARTBEAT, where, t);
            return false;
        }
    }

    /**
     * Asked first thing in Instagram's account authenticator's hasFeatures (#341). Instagram's own answer is
     * null with nothing sent back, which Android reads as "the answer comes later", so its account service
     * stays bound to Instagram until its 15-minute timeout and keeps the app running at foreground priority
     * the whole time, swiped away or not. Android asks whenever accounts change, at boot included. With the
     * switch on this answers at once that the account has none of the features asked about, the answer the
     * caller is left with anyway once the wait times out. Null while the switch is off, HushGram is paused or
     * the settings aren't ready, which keeps Instagram's own answer. Never throws.
     */
    public static Bundle answerAccountFeatures() {
        HookStatus.invoked(FamilyNames.STOP_HEARTBEAT);
        try {
            if (!Utils.settingsReady() || !Settings.ANSWER_ACCOUNT_CHECKS.get()) return null;
            Bundle answer = new Bundle();
            answer.putBoolean(AccountManager.KEY_BOOLEAN_RESULT, false);
            acted(true, BackgroundWork.ACCOUNT_CHECK, "account check answered");
            return answer;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STOP_HEARTBEAT, "account check switch read", t);
            return null;
        }
    }
}
