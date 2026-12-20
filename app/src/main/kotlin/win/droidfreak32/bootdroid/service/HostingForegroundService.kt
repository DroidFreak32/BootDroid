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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import win.droidfreak32.bootdroid.MainActivity
import win.droidfreak32.bootdroid.R
import win.droidfreak32.bootdroid.core.root.ProcessRootShell
import win.droidfreak32.bootdroid.core.usb.ConfigFsGadgetController

class HostingForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Hosting disk image" }
                val subtitle = intent.getStringExtra(EXTRA_SUBTITLE).orEmpty().ifBlank { "Tap Eject when done" }
                ensureChannel()
                val notification = buildNotification(title, subtitle)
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
                    // USB hosting continues in kernel even if notification is restricted.
                }
            }

            ACTION_EJECT -> {
                serviceScope.launch {
                    val controller = ConfigFsGadgetController(ProcessRootShell())
                    controller.ejectAll(restoreAdb = true)
                    _ejectEvents.tryEmit(Unit)
                    stopForegroundAndSelf()
                }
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

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "USB Image Hosting",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shows currently hosted ISO/IMG images with a quick Eject button"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, subtitle: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val ejectIntent = Intent(this, HostingForegroundService::class.java).apply {
            action = ACTION_EJECT
        }
        val ejectPending = PendingIntent.getService(
            this,
            1,
            ejectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_usb_notification)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Eject", ejectPending)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "usb_hosting_channel"
        private const val NOTIFICATION_ID = 4091
        private const val ACTION_START = "win.droidfreak32.bootdroid.action.START_HOSTING"
        private const val ACTION_STOP = "win.droidfreak32.bootdroid.action.STOP_HOSTING"
        private const val ACTION_EJECT = "win.droidfreak32.bootdroid.action.EJECT_HOSTING"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_SUBTITLE = "extra_subtitle"

        private val _ejectEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
        val ejectEvents: SharedFlow<Unit> = _ejectEvents.asSharedFlow()

        fun start(context: Context, title: String, subtitle: String) {
            val intent = Intent(context, HostingForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_SUBTITLE, subtitle)
            }
            try {
                context.startForegroundService(intent)
            } catch (_: Exception) {
                // Ignore if system restricts foreground service start
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, HostingForegroundService::class.java).apply {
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
