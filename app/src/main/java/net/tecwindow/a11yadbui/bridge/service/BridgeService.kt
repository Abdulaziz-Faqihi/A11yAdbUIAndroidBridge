package net.tecwindow.a11yadbui.bridge.service

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import net.tecwindow.a11yadbui.bridge.MainActivity
import net.tecwindow.a11yadbui.bridge.R
import net.tecwindow.a11yadbui.bridge.apps.repository.AndroidApplicationRepository
import net.tecwindow.a11yadbui.bridge.device.AndroidDeviceInfoProvider
import net.tecwindow.a11yadbui.bridge.handler.ActionDispatcher
import net.tecwindow.a11yadbui.bridge.handler.GetAppActionHandler
import net.tecwindow.a11yadbui.bridge.handler.GetAppsActionHandler
import net.tecwindow.a11yadbui.bridge.handler.GetCapabilitiesActionHandler
import net.tecwindow.a11yadbui.bridge.handler.GetIconActionHandler
import net.tecwindow.a11yadbui.bridge.handler.GetPermissionsActionHandler
import net.tecwindow.a11yadbui.bridge.handler.PingActionHandler
import net.tecwindow.a11yadbui.bridge.icons.cache.MemoryLruIconCache
import net.tecwindow.a11yadbui.bridge.icons.provider.AndroidIconProvider
import net.tecwindow.a11yadbui.bridge.logging.BridgeLogger
import net.tecwindow.a11yadbui.bridge.transport.LocalSocketServer

class BridgeService : Service() {

    private var server: LocalSocketServer? = null

    @Volatile
    private var failed = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        BridgeLogger.i("BridgeService onStartCommand: action=${intent?.action}")
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                createNotification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                }
            )
            startServer()
        } catch (e: Exception) {
            // Includes ForegroundServiceStartNotAllowedException and a socket name already in use.
            BridgeLogger.e("Failed to start bridge: ${e.message}", e)
            fail(e)
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun startServer() {
        if (server?.isRunning == true) return

        val deviceInfoProvider = AndroidDeviceInfoProvider(applicationContext)
        val appRepository = AndroidApplicationRepository(applicationContext)
        val dispatcher = ActionDispatcher(
            PingActionHandler(deviceInfoProvider),
            GetCapabilitiesActionHandler(deviceInfoProvider),
            GetAppsActionHandler(appRepository),
            GetAppActionHandler(appRepository),
            GetIconActionHandler(appRepository, AndroidIconProvider(applicationContext), MemoryLruIconCache()),
            GetPermissionsActionHandler(appRepository)
        )

        val newServer = LocalSocketServer(actionDispatcher = dispatcher, onFatalError = ::fail)
        newServer.start()
        server = newServer
        failed = false
        BridgeStatus.set(BridgeState.Running)
    }

    /**
     * Reports a startup failure on every channel the user or the desktop client can reach.
     *
     * `am start-foreground-service` succeeds from the desktop's point of view even when the
     * service then stops itself, so without this the desktop polls, times out, and shows
     * plain package ids with no explanation. [FAILURE_MARKER] gives it one line to grep for
     * in `adb logcat`; the notification and the activity's status cover the user looking at
     * the device. See docs/desktop-integration-guide.md.
     */
    private fun fail(error: Throwable) {
        failed = true
        val reason = error.message ?: error.javaClass.simpleName
        BridgeLogger.e("$FAILURE_MARKER $reason", error)
        BridgeStatus.set(BridgeState.Failed(reason))
        postFailureNotification(reason)
        stopSelf()
    }

    /**
     * Posts the reason as a dismissible notification.
     *
     * The ongoing notification goes away with stopSelf(), so a user who is not looking at the
     * app would otherwise get no sign at all. Silently skipped when the notification
     * permission was declined — the bridge never requires it.
     */
    private fun postFailureNotification(reason: String) {
        // Checked explicitly, and per API level, because areNotificationsEnabled() alone does
        // not tell the build system that POST_NOTIFICATIONS was verified.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            BridgeLogger.i("Notification permission not granted; the failure is only in the log")
            return
        }
        try {
            val manager = NotificationManagerCompat.from(this)
            if (!manager.areNotificationsEnabled()) return
            manager.createNotificationChannel(
                NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                    .setName(getString(R.string.notification_channel_name))
                    .build()
            )
            val openApp = PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(R.string.notification_failed_title))
                .setContentText(getString(R.string.notification_failed_text, reason))
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText(getString(R.string.notification_failed_text, reason))
                )
                .setContentIntent(openApp)
                .setAutoCancel(true)
                .build()
            manager.notify(FAILURE_NOTIFICATION_ID, notification)
        } catch (e: Throwable) {
            // Never let reporting a failure become a second failure.
            BridgeLogger.w("Could not post the failure notification: ${e.message}", e)
        }
    }

    private fun createNotification(): Notification {
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(getString(R.string.notification_channel_name))
                .build()
        )
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this,
            0,
            Intent(this, BridgeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.status_running))
            .setContentIntent(openApp)
            .setOngoing(true)
            .addAction(0, getString(R.string.action_stop), stop)
            .build()
    }

    override fun onDestroy() {
        BridgeLogger.i("BridgeService onDestroy: stopping bridge server")
        server?.stop()
        server = null
        if (!failed) BridgeStatus.set(BridgeState.Stopped)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val ACTION_STOP = "net.tecwindow.a11yadbui.bridge.action.STOP"
        private const val CHANNEL_ID = "bridge_status"
        private const val NOTIFICATION_ID = 1
        private const val FAILURE_NOTIFICATION_ID = 2

        /**
         * Stable marker for a startup failure, for `adb logcat -s A11yBridge`. Desktop
         * clients match on this exact text, so do not change it without updating
         * docs/desktop-integration-guide.md.
         */
        const val FAILURE_MARKER = "BRIDGE_START_FAILED:"

        fun start(context: Context) {
            val intent = Intent(context, BridgeService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, BridgeService::class.java)
            context.stopService(intent)
        }
    }
}
