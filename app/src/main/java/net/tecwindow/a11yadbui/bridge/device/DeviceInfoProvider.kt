package net.tecwindow.a11yadbui.bridge.device

import android.content.Context
import android.os.Build
import android.os.SystemClock
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import java.util.Locale

interface DeviceInfoProvider {
    val protocolVersion: Int get() = ProtocolConstants.PROTOCOL_VERSION
    val supportedProtocolVersions: List<Int> get() = ProtocolConstants.SUPPORTED_PROTOCOL_VERSIONS
    val bridgeVersion: String
    val bridgePackage: String
    val androidApiLevel: Int
    val deviceLocale: String
    val capabilities: List<String>
    val iconFormats: List<String>
    val maxFrameSize: Int get() = ProtocolConstants.MAX_FRAME_SIZE
    val uptimeMs: Long
}

class AndroidDeviceInfoProvider(
    private val context: Context,
    private val startTimeMs: Long = SystemClock.elapsedRealtime()
) : DeviceInfoProvider {

    override val bridgeVersion: String
        get() = try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            packageInfo.versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }

    override val bridgePackage: String
        get() = context.packageName

    override val androidApiLevel: Int
        get() = Build.VERSION.SDK_INT

    override val deviceLocale: String
        get() = Locale.getDefault().toLanguageTag().ifBlank { "en-US" }

    override val capabilities: List<String>
        get() = listOf(
            "apps",
            "app_details",
            "icons",
            "icon_caching",
            "permissions"
        )

    override val iconFormats: List<String>
        get() = listOf("webp", "png")

    override val uptimeMs: Long
        get() = SystemClock.elapsedRealtime() - startTimeMs
}

class MockDeviceInfoProvider(
    override val bridgeVersion: String = "1.0.0",
    override val bridgePackage: String = "net.tecwindow.a11yadbui.bridge",
    override val androidApiLevel: Int = 34,
    override val deviceLocale: String = "en-US",
    override val capabilities: List<String> = listOf("apps", "app_details", "icons", "icon_caching", "permissions"),
    override val iconFormats: List<String> = listOf("webp", "png"),
    private val initialUptimeMs: Long = 1000L
) : DeviceInfoProvider {
    override val uptimeMs: Long
        get() = initialUptimeMs
}
