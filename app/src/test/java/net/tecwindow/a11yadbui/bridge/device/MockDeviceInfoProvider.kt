package net.tecwindow.a11yadbui.bridge.device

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
