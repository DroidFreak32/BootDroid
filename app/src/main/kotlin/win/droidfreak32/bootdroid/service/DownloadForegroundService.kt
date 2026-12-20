package win.droidfreak32.bootdroid.service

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
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import win.droidfreak32.bootdroid.MainActivity
import win.droidfreak32.bootdroid.R
import win.droidfreak32.bootdroid.core.usb.PathNormalizer

class DownloadForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_UPDATE -> {
                val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Downloading ISO" }
                val statusText = intent.getStringExtra(EXTRA_STATUS).orEmpty().ifBlank { "Downloading…" }
                val downloaded = intent.getLongExtra(EXTRA_DOWNLOADED, 0L)
                val total = intent.getLongExtra(EXTRA_TOTAL, -1L)
                ensureChannel()
                val notification = buildNotification(title, statusText, downloaded, total)
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        ServiceCompat.startForeground(
                            this,
                            NOTIFICATION_ID,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                        )
                    } else {
                        startForeground(NOTIFICATION_ID, notification)
                    }
                } catch (_: Exception) {
                    // Continue download even if system restricts foreground notification
                }
            }

            ACTION_CANCEL -> {
                _cancelEvents.tryEmit(Unit)
                stopForegroundAndSelf()
            }

            ACTION_STOP -> {
                stopForegroundAndSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun stopForegroundAndSelf() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ISO Downloads",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shows progress while downloading official distro ISOs"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        title: String,
        statusText: String,
        downloaded: Long,
        total: Long,
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            10,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val cancelIntent = Intent(this, DownloadForegroundService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPending = PendingIntent.getService(
            this,
            11,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val subtitle = when {
            total > 0L -> {
                val pct = ((downloaded.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)
                "$statusText ${PathNormalizer.formatFileSize(downloaded)} / ${PathNormalizer.formatFileSize(total)} ($pct%)"
            }
            downloaded > 0L -> "$statusText ${PathNormalizer.formatFileSize(downloaded)}"
            else -> statusText
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_usb_notification)
            .setContentTitle("Downloading $title")
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPending)

        if (total > 0L) {
            val pct = ((downloaded.toDouble() / total.toDouble()) * 1000.0).toInt().coerceIn(0, 1000)
            builder.setProgress(1000, pct, false)
        } else {
            builder.setProgress(0, 0, true)
        }

        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "iso_download_channel"
        private const val NOTIFICATION_ID = 4092
        private const val ACTION_UPDATE = "win.droidfreak32.bootdroid.action.UPDATE_DOWNLOAD"
        private const val ACTION_STOP = "win.droidfreak32.bootdroid.action.STOP_DOWNLOAD"
        private const val ACTION_CANCEL = "win.droidfreak32.bootdroid.action.CANCEL_DOWNLOAD"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_STATUS = "extra_status"
        private const val EXTRA_DOWNLOADED = "extra_downloaded"
        private const val EXTRA_TOTAL = "extra_total"

        private val _cancelEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
        val cancelEvents: SharedFlow<Unit> = _cancelEvents.asSharedFlow()

        fun update(context: Context, title: String, statusText: String, downloaded: Long, total: Long) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_STATUS, statusText)
                putExtra(EXTRA_DOWNLOADED, downloaded)
                putExtra(EXTRA_TOTAL, total)
            }
            try {
                context.startForegroundService(intent)
            } catch (_: Exception) {
                // Ignore if foreground start is blocked
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                // Service wasn't running
            }
        }
    }
}
