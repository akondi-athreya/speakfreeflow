package com.freeflow.voiceime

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

/**
 * Runs the model download in a foreground service, so Android does not kill
 * it when the user leaves the screen mid-transfer.
 */
class ModelDownloadService : Service() {

    companion object {
        const val EXTRA_ID = "model_id"
        private const val CHANNEL_ID = "freeflow_download"
        private const val NOTIF_ID = 11

        @Volatile
        var isRunning = false
            private set

        @Volatile
        var lastResult: String? = null
            private set

        fun start(context: Context, id: String) {
            val intent = Intent(context, ModelDownloadService::class.java)
                .putExtra(EXTRA_ID, id)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private var thread: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra(EXTRA_ID)
        if (id == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        // A transfer is already in flight: ignore the new request rather than
        // stopping the service that is doing the work.
        if (isRunning) return START_NOT_STICKY
        val spec = ModelCatalog.byId(id)
        createChannel()
        startForegroundCompat(getString(R.string.download_preparing))
        isRunning = true
        lastResult = null

        thread = Thread {
            val result = ModelDownloader.download(this, spec) { fraction, message ->
                notify(getString(R.string.download_notification, spec.label, message), fraction)
            }
            lastResult = result.message
            if (result.ok) Prefs.setModel(this, spec.id)
            isRunning = false
            stopForegroundCompat()
            stopSelf()
        }.also { it.start() }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.download_channel),
                        NotificationManager.IMPORTANCE_LOW
                    )
                )
            }
        }
    }

    private fun builder(text: String): Notification.Builder {
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return b.setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, Intent(this, ModelsActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
    }

    private fun startForegroundCompat(text: String) {
        val notification = builder(text).build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun notify(text: String, fraction: Float) {
        val notification = builder(text)
            .setProgress(100, (fraction * 100).toInt().coerceIn(0, 100), false)
            .build()
        runCatching {
            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(NOTIF_ID, notification)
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
}
