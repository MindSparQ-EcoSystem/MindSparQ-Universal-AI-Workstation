package com.example.runtime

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
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.core.AppContainer
import com.example.ui.components.formatBytes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Play-compliant dataSync Foreground Service that keeps GGUF model downloads running
 * reliably in the background with real-time progress, speed, and turbo stream status.
 */
class ModelDownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitorJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        ensureNotificationChannel()
        val initial = buildNotification(
            title = "MindSparQ Turbo Model Downloader",
            detail = "Preparing high-speed resumable transfer…",
            percent = 0,
            indeterminate = true,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, initial, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, initial)
        }

        startTelemetryMonitor()
        return START_STICKY
    }

    private fun startTelemetryMonitor() {
        if (monitorJob?.isActive == true) return
        val dm = AppContainer.getInstance(applicationContext).downloadManager
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        monitorJob = serviceScope.launch {
            dm.telemetry.collectLatest { map ->
                if (map.isEmpty()) {
                    // Grace delay in case a new transfer is starting right after another finished
                    delay(1500L)
                    if (dm.telemetry.value.isEmpty()) {
                        stopForegroundCompat()
                        stopSelf()
                    }
                    return@collectLatest
                }
                val active = map.values.first()
                val title = if (map.size == 1) {
                    "Downloading ${active.displayName}"
                } else {
                    "Downloading ${map.size} GGUF models"
                }
                val speedText = if (active.speedBytesPerSec > 0L) {
                    "${formatBytes(active.speedBytesPerSec)}/s"
                } else {
                    active.phaseLabel
                }
                val etaText = if (active.etaSeconds > 0L) " · ETA ${formatEta(active.etaSeconds)}" else ""
                val streamsTag = if (active.parallelStreams > 1) " · ${active.parallelStreams}× Turbo" else ""
                val detail = "${formatBytes(active.downloadedBytes)} / ${formatBytes(active.totalBytes)} · $speedText$streamsTag$etaText"

                nm.notify(
                    NOTIF_ID,
                    buildNotification(
                        title = title,
                        detail = detail,
                        percent = active.percent,
                        indeterminate = active.totalBytes <= 0L || active.phaseLabel == "CONNECTING",
                    )
                )
            }
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.download_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = getString(R.string.download_channel_desc)
                    setShowBadge(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(
        title: String,
        detail: String,
        percent: Int,
        indeterminate: Boolean,
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setProgress(100, percent.coerceIn(0, 100), indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .build()
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "mindsparq_model_downloads"
        private const val NOTIF_ID = 4202
        private const val ACTION_STOP = "com.example.runtime.ACTION_STOP_DOWNLOAD_SERVICE"

        fun ensureStarted(context: Context) {
            val intent = Intent(context.applicationContext, ModelDownloadForegroundService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context.applicationContext, ModelDownloadForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.applicationContext.startService(intent) }
        }

        fun formatEta(seconds: Long): String {
            return when {
                seconds < 60L -> "${seconds}s"
                seconds < 3600L -> "${seconds / 60}m ${seconds % 60}s"
                else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
            }
        }
    }
}
