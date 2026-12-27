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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import win.droidfreak32.bootdroid.MainActivity
import win.droidfreak32.bootdroid.R
import win.droidfreak32.bootdroid.core.usb.PathNormalizer

class FlashForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var isForeground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START, ACTION_UPDATE -> {
                val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Flashing SD card" }
                val statusText = intent.getStringExtra(EXTRA_STATUS).orEmpty().ifBlank { "Writing…" }
                val processed = intent.getLongExtra(EXTRA_PROCESSED, 0L)
                val total = intent.getLongExtra(EXTRA_TOTAL, -1L)
                ensureChannels()
                acquireWakeLock()
                val notification = buildProgressNotification(title, statusText, processed, total)
                if (!isForeground) {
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
                        isForeground = true
                    } catch (_: Exception) {
                        // Fall back to regular notification if foreground promotion is blocked
                        getSystemService(NotificationManager::class.java)
                            ?.notify(NOTIFICATION_ID, notification)
                    }
                } else {
                    getSystemService(NotificationManager::class.java)
                        ?.notify(NOTIFICATION_ID, notification)
                }
            }

            ACTION_COMPLETE -> {
                val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "SD Card Flash" }
                val message = intent.getStringExtra(EXTRA_STATUS).orEmpty()
                val success = intent.getBooleanExtra(EXTRA_SUCCESS, true)
                ensureChannels()
                stopForegroundAndSelf()
                val doneNotif = buildResultNotification(title, message, success)
                try {
                    getSystemService(NotificationManager::class.java)
                        ?.notify(RESULT_NOTIFICATION_ID, doneNotif)
                } catch (_: Exception) {
                    // Ignore if notification permission is not granted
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

    override fun onDestroy() {
        releaseWakeLock()
        isForeground = false
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        try {
            val pm = getSystemService(PowerManager::class.java) ?: return
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BootDroid:SdCardFlash").apply {
                setReferenceCounted(false)
                acquire(30L * 60L * 1000L) // 30 minute safety ceiling
            }
        } catch (_: Exception) {
            // Continue flashing even if wake lock acquisition fails
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
            // Ignore release errors
        }
        wakeLock = null
    }

    private fun stopForegroundAndSelf() {
        releaseWakeLock()
        isForeground = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "SD Card Flashing",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shows progress while flashing an OS image to an SD card"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
        if (manager.getNotificationChannel(RESULT_CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                RESULT_CHANNEL_ID,
                "SD Card Flash Results",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Notifies when SD card flashing succeeds or fails"
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildProgressNotification(
        title: String,
        statusText: String,
        processed: Long,
        total: Long,
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            20,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val cancelIntent = Intent(this, FlashForegroundService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPending = PendingIntent.getService(
            this,
            21,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val clamped = if (total > 0L) processed.coerceAtMost(total) else processed
        val subtitle = when {
            total > 0L -> {
                val pct = ((clamped.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)
                "$statusText • ${PathNormalizer.formatFileSize(clamped)} / ${PathNormalizer.formatFileSize(total)} ($pct%)"
            }
            processed > 0L -> "$statusText • ${PathNormalizer.formatFileSize(processed)}"
            else -> statusText
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_usb_notification)
            .setContentTitle("Flashing $title")
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPending)

        if (total > 0L) {
            val pct = ((clamped.toDouble() / total.toDouble()) * 1000.0).toInt().coerceIn(0, 1000)
            builder.setProgress(1000, pct, false)
        } else {
            builder.setProgress(0, 0, true)
        }

        return builder.build()
    }

    private fun buildResultNotification(
        title: String,
        message: String,
        success: Boolean,
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            22,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, RESULT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_usb_notification)
            .setContentTitle(if (success) "Flashed $title" else "Flash failed: $title")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "sd_flash_channel"
        private const val RESULT_CHANNEL_ID = "sd_flash_result_channel"
        private const val NOTIFICATION_ID = 4093
        private const val RESULT_NOTIFICATION_ID = 4094
        private const val ACTION_START = "win.droidfreak32.bootdroid.action.START_FLASH"
        private const val ACTION_UPDATE = "win.droidfreak32.bootdroid.action.UPDATE_FLASH"
        private const val ACTION_COMPLETE = "win.droidfreak32.bootdroid.action.COMPLETE_FLASH"
        private const val ACTION_STOP = "win.droidfreak32.bootdroid.action.STOP_FLASH"
        private const val ACTION_CANCEL = "win.droidfreak32.bootdroid.action.CANCEL_FLASH"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_STATUS = "extra_status"
        private const val EXTRA_PROCESSED = "extra_processed"
        private const val EXTRA_TOTAL = "extra_total"
        private const val EXTRA_SUCCESS = "extra_success"

        private val _cancelEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
        val cancelEvents: SharedFlow<Unit> = _cancelEvents.asSharedFlow()

        fun start(context: Context, title: String, statusText: String, processed: Long = 0L, total: Long = -1L) {
            val intent = Intent(context, FlashForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_STATUS, statusText)
                putExtra(EXTRA_PROCESSED, processed)
                putExtra(EXTRA_TOTAL, total)
            }
            try {
                context.startForegroundService(intent)
            } catch (_: Exception) {
                // Ignore if foreground start is blocked
            }
        }

        fun update(context: Context, title: String, statusText: String, processed: Long, total: Long) {
            val intent = Intent(context, FlashForegroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_STATUS, statusText)
                putExtra(EXTRA_PROCESSED, processed)
                putExtra(EXTRA_TOTAL, total)
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                // Ignore if service is not running
            }
        }

        fun complete(context: Context, title: String, message: String, success: Boolean) {
            val intent = Intent(context, FlashForegroundService::class.java).apply {
                action = ACTION_COMPLETE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_STATUS, message)
                putExtra(EXTRA_SUCCESS, success)
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                // Service wasn't running
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, FlashForegroundService::class.java).apply {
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
