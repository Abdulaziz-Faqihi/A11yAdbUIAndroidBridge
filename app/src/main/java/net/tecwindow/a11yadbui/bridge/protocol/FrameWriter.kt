package net.tecwindow.a11yadbui.bridge.protocol

import java.io.OutputStream

class FrameWriter(
    private val outputStream: OutputStream
) {
    /**
     * Writes a framed message to the output stream.
     *
     * @param frame [BridgeFrame] to write.
     * @throws FramingException if frame payload violates framing constraints.
     */
    @Throws(FramingException::class)
    fun writeFrame(frame: BridgeFrame) {
        val payloadLength = frame.payload.size

        if (payloadLength <= 0) {
            throw FramingException("Cannot write zero-length frame")
        }

        if (payloadLength > ProtocolConstants.MAX_FRAME_SIZE) {
            throw FramingException("Frame payload $payloadLength exceeds max size of ${ProtocolConstants.MAX_FRAME_SIZE} bytes")
        }

        if (frame.type != ProtocolConstants.FRAME_JSON && frame.type != ProtocolConstants.FRAME_BINARY) {
            throw FramingException("Unsupported frame type: 0x${frame.type.toString(16).padStart(2, '0')}")
        }

        if (frame.type == ProtocolConstants.FRAME_JSON && payloadLength < ProtocolConstants.MIN_JSON_FRAME_SIZE) {
            throw FramingException("JSON frame payload too short: $payloadLength bytes (minimum ${ProtocolConstants.MIN_JSON_FRAME_SIZE} bytes)")
        }

        if (frame.type == ProtocolConstants.FRAME_BINARY && payloadLength < ProtocolConstants.MIN_BINARY_FRAME_SIZE) {
            throw FramingException("Binary frame payload too short: $payloadLength bytes (minimum ${ProtocolConstants.MIN_BINARY_FRAME_SIZE} bytes)")
        }

        val header = ByteArray(ProtocolConstants.HEADER_SIZE).apply {
            this[0] = ((payloadLength ushr 24) and 0xFF).toByte()
            this[1] = ((payloadLength ushr 16) and 0xFF).toByte()
            this[2] = ((payloadLength ushr 8) and 0xFF).toByte()
            this[3] = (payloadLength and 0xFF).toByte()
            this[4] = frame.type
        }

        outputStream.write(header)
        outputStream.write(frame.payload)
        outputStream.flush()
    }
}
