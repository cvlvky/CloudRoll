package com.cvlvky.cloudroll.transfer

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.cvlvky.cloudroll.R
import com.cvlvky.cloudroll.backup.BackupEngine
import com.cvlvky.cloudroll.saved.UploadEngine
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.util.Notify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/**
 * Keeps CloudRoll running while it backs up or saves files, with a progress notification,
 * so leaving the app does not stop a long upload or download.
 */
class TransferService : Service() {

    companion object {
        private const val EXTRA_BACKUP = "backup"
        private const val ACTION_STOP = "com.cvlvky.cloudroll.STOP_TRANSFERS"
        private const val ONGOING_ID = 7001
        private const val DONE_ID = 7002

        fun start(ctx: Context, backup: Boolean) {
            val intent = Intent(ctx, TransferService::class.java).putExtra(EXTRA_BACKUP, backup)
            try {
                ContextCompat.startForegroundService(ctx, intent)
            } catch (e: Exception) {
                // Android refuses foreground work from the background; the next app open retries.
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var backupJob: Job? = null
    private var saveJob: Job? = null
    private var uploadJob: Job? = null

    /** Set first thing in onDestroy: late job completions must not start work on a finished service. */
    @Volatile
    private var destroyed = false

    /** The newest start, so finishing never stops a start that arrived in the same moment. */
    @Volatile
    private var lastStartId = 0

    /** Which kinds of work ran since the service started, so the summary only tells about those. */
    private val ran = java.util.Collections.synchronizedSet(HashSet<String>())
    private var notifyJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        ServiceCompat.startForeground(this, ONGOING_ID, build("Getting ready…", "", 0, 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (intent?.action == ACTION_STOP) {
            stopAll()
            checkDone()
            return START_NOT_STICKY
        }
        Tg.init(applicationContext)
        if (intent?.getBooleanExtra(EXTRA_BACKUP, false) == true && backupJob?.isActive != true) {
            ran += "backup"
            backupJob = scope.launch { BackupEngine.run(applicationContext, background = false) }
                .also { it.invokeOnCompletion { checkDone() } }
        }
        startQueues()
        if (notifyJob == null) {
            notifyJob = scope.launch {
                combine(BackupEngine.state, SaveEngine.state, UploadEngine.state) { b, s, u -> Triple(b, s, u) }.conflate().collect { (b, s, u) ->
                    val nm = getSystemService(NotificationManager::class.java)
                    when {
                        b.running && b.total > 0 -> nm?.notify(
                            ONGOING_ID,
                            build("Backing up ${b.done + 1} of ${b.total}", "${b.currentName} · ${b.currentPct}%", b.total, b.done),
                        )
                        b.running -> nm?.notify(ONGOING_ID, build("Backup", b.message, 0, 0))
                        s.running && s.total > 0 -> nm?.notify(
                            ONGOING_ID,
                            build("Saving ${minOf(s.done + 1, s.total)} of ${s.total} to your phone", "${s.currentName} · ${s.currentPct}%", s.total, s.done),
                        )
                        u.running && u.total > 0 -> nm?.notify(
                            ONGOING_ID,
                            build("Uploading ${minOf(u.done + 1, u.total)} of ${u.total} to Saved Messages", "${u.currentName} · ${u.currentPct}%", u.total, u.done),
                        )
                    }
                    delay(800)
                }
            }
        }
        checkDone()
        return START_NOT_STICKY
    }

    private fun build(title: String, text: String, max: Int, progress: Int): Notification {
        val stop = PendingIntent.getService(
            this, 1, Intent(this, TransferService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, Notify.TRANSFERS)
            .setSmallIcon(R.drawable.ic_stat_cloud)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(Notify.openApp(this))
            .setProgress(max, progress, max == 0)
            .addAction(0, "Stop", stop)
            .build()
    }

    /** Starts the save and upload queues when they have files and nothing is working on them. */
    @Synchronized
    private fun startQueues() {
        if (destroyed) return
        if (saveJob?.isActive != true && SaveEngine.hasWork()) {
            ran += "save"
            saveJob = scope.launch { SaveEngine.drain(applicationContext) }
                .also { it.invokeOnCompletion { checkDone() } }
        }
        if (uploadJob?.isActive != true && UploadEngine.hasWork()) {
            ran += "upload"
            uploadJob = scope.launch { UploadEngine.drain(applicationContext) }
                .also { it.invokeOnCompletion { checkDone() } }
        }
    }

    /** Stop: the file in progress is stopped too, not only the ones waiting. */
    private fun stopAll() {
        BackupEngine.stop()
        SaveEngine.cancel()
        UploadEngine.cancel()
        backupJob?.cancel()
        saveJob?.cancel()
        uploadJob?.cancel()
    }

    // Android 15 limits how long a data-sync service may run in a day. When the limit is reached,
    // stop cleanly (the app would otherwise be closed with an error).
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopAll()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    @Synchronized
    private fun checkDone() {
        if (destroyed) return
        val startedWith = lastStartId
        // Files added just as a queue finished get a new run instead of leaving the service idle.
        startQueues()
        val busy = backupJob?.isActive == true || saveJob?.isActive == true || uploadJob?.isActive == true
        if (busy) return
        val b = BackupEngine.state.value
        val s = SaveEngine.state.value
        val u = UploadEngine.state.value
        val summary = listOfNotNull(
            b.message.takeIf { "backup" in ran },
            s.message.takeIf { "save" in ran },
            u.message.takeIf { "upload" in ran },
        ).filter { it.isNotBlank() && it != "Starting" && it != "Getting ready…" }
        ran.clear()
        if (summary.isNotEmpty()) {
            val done = NotificationCompat.Builder(this, Notify.RESULTS)
                .setSmallIcon(R.drawable.ic_stat_cloud)
                .setContentTitle("CloudRoll")
                .setContentText(summary.joinToString(" "))
                .setStyle(NotificationCompat.BigTextStyle().bigText(summary.joinToString("\n")))
                .setContentIntent(Notify.openApp(this))
                .setAutoCancel(true)
                .build()
            getSystemService(NotificationManager::class.java)?.notify(DONE_ID, done)
        }
        // Stops only if no newer start came in meanwhile (that one keeps the service and its notification).
        stopSelfResult(startedWith)
    }

    override fun onDestroy() {
        destroyed = true
        scope.cancel()
        super.onDestroy()
    }
}
