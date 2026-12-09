package net.tecwindow.a11yadbui.bridge.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class BinaryIconFrame(
    val requestId: String,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val iconId: String,
    val imageBytes: ByteArray
) {
    fun toBridgeFrame(): BridgeFrame {
        val reqBytes = requestId.toByteArray(Charsets.US_ASCII)
        val mimeBytes = mimeType.toByteArray(Charsets.US_ASCII)
        val iconIdBytes = iconId.toByteArray(Charsets.US_ASCII)

        require(reqBytes.size <= 255) { "requestId length exceeds 255 bytes" }
        require(mimeBytes.size <= 255) { "mimeType length exceeds 255 bytes" }
        require(iconIdBytes.size <= 255) { "iconId length exceeds 255 bytes" }

        val totalPayloadSize = 1 + reqBytes.size + 1 + mimeBytes.size + 2 + 2 + 1 + iconIdBytes.size + imageBytes.size
        val buffer = ByteBuffer.allocate(totalPayloadSize).apply {
            order(ByteOrder.BIG_ENDIAN)
            put(reqBytes.size.toByte())
            put(reqBytes)
            put(mimeBytes.size.toByte())
            put(mimeBytes)
            putShort(width.toShort())
            putShort(height.toShort())
            put(iconIdBytes.size.toByte())
            put(iconIdBytes)
            put(imageBytes)
        }

        return BridgeFrame(ProtocolConstants.FRAME_BINARY, buffer.array())
    }

    companion object {
        @Throws(FramingException::class)
        fun fromBridgeFrame(frame: BridgeFrame): BinaryIconFrame {
            if (frame.type != ProtocolConstants.FRAME_BINARY) {
                throw FramingException("Expected FRAME_BINARY (0x02), got 0x${frame.type.toString(16).padStart(2, '0')}")
            }

            if (frame.payload.size < ProtocolConstants.MIN_BINARY_FRAME_SIZE) {
                throw FramingException("Binary frame payload too small: ${frame.payload.size} bytes (minimum ${ProtocolConstants.MIN_BINARY_FRAME_SIZE})")
            }

            val buffer = ByteBuffer.wrap(frame.payload).apply {
                order(ByteOrder.BIG_ENDIAN)
            }

            val reqLen = buffer.get().toInt() and 0xFF
            if (buffer.remaining() < reqLen) {
                throw FramingException("Unexpected EOF reading requestId (need $reqLen bytes, remaining ${buffer.remaining()})")
            }
            val reqBytes = ByteArray(reqLen)
            buffer.get(reqBytes)
            val requestId = String(reqBytes, Charsets.US_ASCII)

            if (!buffer.hasRemaining()) {
                throw FramingException("Unexpected EOF reading mimeType length")
            }
            val mimeLen = buffer.get().toInt() and 0xFF
            if (buffer.remaining() < mimeLen) {
                throw FramingException("Unexpected EOF reading mimeType (need $mimeLen bytes, remaining ${buffer.remaining()})")
            }
            val mimeBytes = ByteArray(mimeLen)
            buffer.get(mimeBytes)
            val mimeType = String(mimeBytes, Charsets.US_ASCII)

            if (buffer.remaining() < 4) {
                throw FramingException("Unexpected EOF reading width/height (remaining ${buffer.remaining()})")
            }
            val width = buffer.short.toInt() and 0xFFFF
            val height = buffer.short.toInt() and 0xFFFF

            if (!buffer.hasRemaining()) {
                throw FramingException("Unexpected EOF reading iconId length")
            }
            val iconIdLen = buffer.get().toInt() and 0xFF
            if (buffer.remaining() < iconIdLen) {
                throw FramingException("Unexpected EOF reading iconId (need $iconIdLen bytes, remaining ${buffer.remaining()})")
            }
            val iconIdBytes = ByteArray(iconIdLen)
            buffer.get(iconIdBytes)
            val iconId = String(iconIdBytes, Charsets.US_ASCII)

            val imageSize = buffer.remaining()
            val imageBytes = ByteArray(imageSize)
            buffer.get(imageBytes)

            return BinaryIconFrame(
                requestId = requestId,
                mimeType = mimeType,
                width = width,
                height = height,
                iconId = iconId,
                imageBytes = imageBytes
            )
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as BinaryIconFrame

        if (requestId != other.requestId) return false
        if (mimeType != other.mimeType) return false
        if (width != other.width) return false
        if (height != other.height) return false
        if (iconId != other.iconId) return false
        if (!imageBytes.contentEquals(other.imageBytes)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = requestId.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + width
        result = 31 * result + height
        result = 31 * result + iconId.hashCode()
        result = 31 * result + imageBytes.contentHashCode()
        return result
    }
}
