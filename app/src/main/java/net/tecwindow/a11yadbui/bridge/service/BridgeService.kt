package net.tecwindow.a11yadbui.bridge.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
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

    override fun onCreate() {
        super.onCreate()
        BridgeLogger.i("BridgeService onCreate: initializing bridge server")

        val deviceInfoProvider = AndroidDeviceInfoProvider(applicationContext)
        val appRepository = AndroidApplicationRepository(applicationContext)
        val iconProvider = AndroidIconProvider(applicationContext)
        val iconCache = MemoryLruIconCache()

        val dispatcher = ActionDispatcher(
            PingActionHandler(deviceInfoProvider),
            GetCapabilitiesActionHandler(deviceInfoProvider),
            GetAppsActionHandler(appRepository),
            GetAppActionHandler(appRepository),
            GetIconActionHandler(appRepository, iconProvider, iconCache),
            GetPermissionsActionHandler(appRepository)
        )

        server = LocalSocketServer(
            actionDispatcher = dispatcher
        ).apply {
            try {
                start()
            } catch (e: Exception) {
                BridgeLogger.e("Failed to start bridge server in service: ${e.message}", e)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        BridgeLogger.i("BridgeService onStartCommand")
        return START_STICKY
    }

    override fun onDestroy() {
        BridgeLogger.i("BridgeService onDestroy: stopping bridge server")
        server?.stop()
        server = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, BridgeService::class.java)
            context.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, BridgeService::class.java)
            context.stopService(intent)
        }
    }
}
