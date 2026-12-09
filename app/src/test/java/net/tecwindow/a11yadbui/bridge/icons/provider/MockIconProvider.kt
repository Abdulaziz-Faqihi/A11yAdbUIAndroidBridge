package net.tecwindow.a11yadbui.bridge.icons.provider

import net.tecwindow.a11yadbui.bridge.icons.model.IconData

class MockIconProvider(
    private val iconBytesMap: MutableMap<String, ByteArray> = mutableMapOf()
) : IconProvider {

    fun setIcon(packageName: String, bytes: ByteArray) {
        iconBytesMap[packageName] = bytes
    }

    override fun loadIcon(
        packageName: String,
        requestedSize: Int,
        format: String,
        iconId: String
    ): IconData? {
        val bytes = iconBytesMap[packageName] ?: return null
        val mimeType = if (format.equals("png", ignoreCase = true)) "image/png" else "image/webp"
        return IconData(
            mimeType = mimeType,
            width = requestedSize,
            height = requestedSize,
            iconId = iconId,
            imageBytes = bytes
        )
    }
}
