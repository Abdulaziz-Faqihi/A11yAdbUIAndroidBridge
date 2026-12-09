package net.tecwindow.a11yadbui.bridge.icons.model

data class IconCacheKey(
    val iconId: String,
    val size: Int,
    val format: String
)

data class IconData(
    val mimeType: String,
    val width: Int,
    val height: Int,
    val iconId: String,
    val imageBytes: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as IconData

        if (mimeType != other.mimeType) return false
        if (width != other.width) return false
        if (height != other.height) return false
        if (iconId != other.iconId) return false
        if (!imageBytes.contentEquals(other.imageBytes)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = mimeType.hashCode()
        result = 31 * result + width
        result = 31 * result + height
        result = 31 * result + iconId.hashCode()
        result = 31 * result + imageBytes.contentHashCode()
        return result
    }
}
