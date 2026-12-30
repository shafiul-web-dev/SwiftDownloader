package com.swiftdl.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.swiftdl.app.MainActivity
import com.swiftdl.app.R
import com.swiftdl.app.SwiftDlApp
import com.swiftdl.app.model.DownloadStatus
import com.swiftdl.app.model.DownloadTask
import com.swiftdl.app.util.Formatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val notificationManager by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        acquireWakeLock()
        startForegroundCompat(buildNotification(emptyList()))
        observeDownloads()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = (application as SwiftDlApp).downloadManager
        when (intent?.action) {
            ACTION_PAUSE_ALL -> manager.pauseAll()
            ACTION_RESUME_ALL -> manager.resumeAll()
        }
        return START_STICKY
    }

    private fun observeDownloads() {
        val manager = (application as SwiftDlApp).downloadManager
        observerJob?.cancel()
        observerJob = scope.launch {
            while (true) {
                val tasks = manager.tasks.value
                val active = tasks.filter {
                    it.status == DownloadStatus.DOWNLOADING ||
                        it.status == DownloadStatus.CONNECTING ||
                        it.status == DownloadStatus.QUEUED
                }
                if (active.isEmpty()) {
                    stopForegroundCompat()
                    stopSelf()
                    break
                }
                notificationManager.notify(NOTIFICATION_ID, buildNotification(active))
                delay(800L)
            }
        }
    }

    private fun buildNotification(activeTasks: List<DownloadTask>): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DownloadService::class.java).apply { action = ACTION_PAUSE_ALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val primary = activeTasks.firstOrNull { it.status == DownloadStatus.DOWNLOADING }
            ?: activeTasks.firstOrNull()

        val totalSpeed = activeTasks.sumOf { it.speedBytesPerSec }
        val title = when {
            primary == null -> "SwiftDL Ready"
            activeTasks.size == 1 -> primary.fileName
            else -> "${activeTasks.size} downloads active"
        }

        val contentText = if (primary != null && primary.totalBytes > 0L) {
            val pct = (primary.progress * 100).toInt()
            val eta = Formatters.formatEta(primary.etaSeconds)
            "${Formatters.formatSpeed(totalSpeed)} • $pct% • ETA $eta"
        } else if (primary != null) {
            "${Formatters.formatSpeed(totalSpeed)} • ${Formatters.formatBytes(primary.downloadedBytes)}"
        } else {
            "Preparing download..."
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download_notif)
            .setContentTitle(title)
            .setContentText(contentText)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(0, "Pause All", pauseIntent)

        if (primary != null && primary.totalBytes > 0L) {
            builder.setProgress(100, (primary.progress * 100).toInt(), false)
        } else {
            builder.setProgress(0, 0, true)
        }

        return builder.build()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Active Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress and speed of active downloads"
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SwiftDL::DownloadWakeLock").apply {
            setReferenceCounted(false)
            acquire(60 * 60 * 1000L) // 1 hour safety timeout
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        scope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "swiftdl_downloads"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_PAUSE_ALL = "com.swiftdl.app.ACTION_PAUSE_ALL"
        const val ACTION_RESUME_ALL = "com.swiftdl.app.ACTION_RESUME_ALL"

        fun start(context: Context) {
            val intent = Intent(context, DownloadService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
