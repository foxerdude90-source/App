package com.example.core.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

class ClipperBackgroundDownloadService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var notificationManager: NotificationManager? = null
    private var lastNotifyAtMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannels()
        acquireLocks()
        BackgroundDownloadCoordinator.markServiceActive(true)
        BackgroundDownloadCoordinator.setServiceCallbacks(
            onStatusUpdate = { title, detail, progressPct, indeterminate ->
                val now = System.currentTimeMillis()
                if (now - lastNotifyAtMs >= 500L || progressPct >= 100) {
                    lastNotifyAtMs = now
                    runCatching {
                        notificationManager?.notify(
                            PROGRESS_NOTIFICATION_ID,
                            buildProgressNotification(title, detail, progressPct, indeterminate),
                        )
                    }
                }
            },
            onAllWorkDone = { summaryText ->
                if (summaryText.isNotBlank()) {
                    postCompletionNotification(summaryText)
                }
                stopForegroundAndSelf()
            },
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_ALL) {
            BackgroundDownloadCoordinator.stopAllBackgroundDownloads(applicationContext)
            stopForegroundAndSelf()
            return START_NOT_STICKY
        }

        val initialNotification = buildProgressNotification(
            title = "Clipper Background Downloader",
            detail = "Keeping your downloads active in background...",
            progressPct = 0,
            indeterminate = true,
        )
        startForegroundCompat(initialNotification)

        BackgroundDownloadCoordinator.resumeFromServiceIfNeeded(applicationContext)
        if (!BackgroundDownloadCoordinator.hasAnyActiveWork()) {
            stopForegroundAndSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        BackgroundDownloadCoordinator.setServiceCallbacks(null, null)
        BackgroundDownloadCoordinator.markServiceActive(false)
        releaseLocks()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                PROGRESS_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(PROGRESS_NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundAndSelf() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        stopSelf()
    }

    private fun ensureNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = notificationManager ?: return
            val progressChannel = NotificationChannel(
                CHANNEL_PROGRESS,
                "Background Downloads",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shows live progress while Clipper downloads videos in the background"
                setShowBadge(false)
            }
            val doneChannel = NotificationChannel(
                CHANNEL_COMPLETED,
                "Completed Downloads",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Notifies when background downloads finish saving to Gallery"
            }
            nm.createNotificationChannel(progressChannel)
            nm.createNotificationChannel(doneChannel)
        }
    }

    private fun buildProgressNotification(
        title: String,
        detail: String,
        progressPct: Int,
        indeterminate: Boolean,
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            1001,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(this, ClipperBackgroundDownloadService::class.java).apply {
            action = ACTION_STOP_ALL
        }
        val stopPending = PendingIntent.getService(
            this,
            1002,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(100, progressPct.coerceIn(0, 100), indeterminate)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPending)
            .build()
    }

    private fun postCompletionNotification(summaryText: String) {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            1003,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_COMPLETED)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Clipper Downloads Complete")
            .setContentText(summaryText)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openPending)
            .build()
        runCatching {
            notificationManager?.notify(COMPLETED_NOTIFICATION_ID, notification)
        }
    }

    private fun acquireLocks() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "Clipper:BackgroundDownloadWakeLock",
            ).apply {
                setReferenceCounted(false)
                acquire(4L * 60L * 60L * 1000L)
            }
        }
        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "Clipper:BackgroundDownloadWifiLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
    }

    companion object {
        const val CHANNEL_PROGRESS = "clipper_bg_downloads"
        const val CHANNEL_COMPLETED = "clipper_bg_downloads_done"
        const val PROGRESS_NOTIFICATION_ID = 4401
        const val COMPLETED_NOTIFICATION_ID = 4402
        const val ACTION_STOP_ALL = "com.example.action.STOP_BACKGROUND_DOWNLOADS"

        fun start(context: Context) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, ClipperBackgroundDownloadService::class.java)
            runCatching {
                ContextCompat.startForegroundService(appCtx, intent)
            }
        }
    }
}
