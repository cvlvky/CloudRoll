package com.cvlvky.cloudroll.faces

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.tg.Tg
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * People while the phone charges: a few minutes of looking for faces at a time, on Wi-Fi (or any
 * network when mobile data is allowed). Android runs it when it suits; the app being open does the rest.
 */
class FaceJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        Prefs.init(applicationContext)
        if (!Prefs.faceGroups.value && !Prefs.photoSearch.value) return false
        running = scope.launch {
            try {
                Tg.init(applicationContext)
                // Jobs get about ten minutes; stop well before that. People and photo search share it.
                if (Tg.awaitReady(60_000)) {
                    val deadline = System.currentTimeMillis() + 8 * 60_000L
                    val faces = launch { FaceScan.runForJob(deadline) }
                    val words = launch { com.cvlvky.cloudroll.photos.PhotoText.runForJob(deadline) }
                    faces.join()
                    words.join()
                }
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        FaceScan.jobStopped()
        com.cvlvky.cloudroll.photos.PhotoText.jobStopped()
        return true
    }
}

object FaceScheduler {
    const val ID = 4201

    /** Signed out: no looking until someone signs in again. */
    fun cancel(ctx: Context) {
        runCatching { ctx.getSystemService(JobScheduler::class.java)?.cancel(ID) }
    }

    /** Turns the charging job on or off to match People's settings. */
    @Suppress("DEPRECATION")
    fun update(ctx: Context) {
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return
        if (!Prefs.faceGroups.value && !Prefs.photoSearch.value) {
            js.cancel(ID)
            return
        }
        // Photo search always waits for Wi-Fi by itself; People may use mobile data when allowed.
        val network = if (Prefs.faceGroups.value && Prefs.faceMobile.value) JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_UNMETERED
        // Scheduling again would stop a job that is running: only when it is missing or changed.
        val now = runCatching { js.getPendingJob(ID) }.getOrNull()
        if (now != null && now.networkType == network) return
        try {
            js.schedule(
                JobInfo.Builder(ID, ComponentName(ctx, FaceJob::class.java))
                    .setRequiresCharging(true)
                    .setRequiredNetworkType(network)
                    .setPeriodic(30 * 60_000L)
                    .setPersisted(true)
                    .build(),
            )
        } catch (e: Exception) {
            // A phone that refuses the job still looks while the app is open.
        }
    }
}
