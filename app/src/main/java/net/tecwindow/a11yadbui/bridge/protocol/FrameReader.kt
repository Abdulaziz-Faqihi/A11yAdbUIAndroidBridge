package net.tecwindow.a11yadbui.bridge.protocol

import java.io.EOFException
import java.io.InputStream

class FrameReader(
    private val inputStream: InputStream
) {
    /**
     * Reads a single framed message from the input stream.
     *
     * @return [BridgeFrame] if a frame was read successfully, or null if the stream
     *         was cleanly closed before starting a new frame header.
     * @throws FramingException if the stream violates protocol framing rules or terminates unexpectedly mid-frame.
     */
    @Throws(FramingException::class)
    fun readFrame(): BridgeFrame? {
        val header = ByteArray(ProtocolConstants.HEADER_SIZE)
        var bytesRead = 0

        while (bytesRead < ProtocolConstants.HEADER_SIZE) {
            val count = inputStream.read(
                header,
                bytesRead,
                ProtocolConstants.HEADER_SIZE - bytesRead
            )
            if (count == -1) {
                if (bytesRead == 0) {
                    // Clean end of stream before next frame
                    return null
                }
                throw FramingException("Unexpected EOF while reading frame header (read $bytesRead of ${ProtocolConstants.HEADER_SIZE} bytes)")
            }
            bytesRead += count
        }

        // Parse Big-Endian 32-bit unsigned length
        val length = ((header[0].toLong() and 0xFF) shl 24) or
                ((header[1].toLong() and 0xFF) shl 16) or
                ((header[2].toLong() and 0xFF) shl 8) or
                (header[3].toLong() and 0xFF)

        val frameType = header[4]

        if (length <= 0) {
            throw FramingException("Invalid frame length: $length (zero-length frames are prohibited)")
        }

        if (length > ProtocolConstants.MAX_FRAME_SIZE) {
            throw FramingException("Frame length $length exceeds maximum allowed size of ${ProtocolConstants.MAX_FRAME_SIZE} bytes")
        }

        if (frameType != ProtocolConstants.FRAME_JSON && frameType != ProtocolConstants.FRAME_BINARY) {
            throw FramingException("Unsupported frame type: 0x${frameType.toString(16).padStart(2, '0')}")
        }

        if (frameType == ProtocolConstants.FRAME_JSON && length < ProtocolConstants.MIN_JSON_FRAME_SIZE) {
            throw FramingException("JSON frame payload too short: $length bytes (minimum ${ProtocolConstants.MIN_JSON_FRAME_SIZE} bytes)")
        }

        if (frameType == ProtocolConstants.FRAME_BINARY && length < ProtocolConstants.MIN_BINARY_FRAME_SIZE) {
            throw FramingException("Binary frame payload too short: $length bytes (minimum ${ProtocolConstants.MIN_BINARY_FRAME_SIZE} bytes)")
        }

        val payloadLength = length.toInt()
        val payload = ByteArray(payloadLength)
        var payloadRead = 0

        while (payloadRead < payloadLength) {
            val count = inputStream.read(
                payload,
                payloadRead,
                payloadLength - payloadRead
            )
            if (count == -1) {
                throw FramingException("Unexpected EOF while reading frame payload (read $payloadRead of $payloadLength bytes)")
            }
            payloadRead += count
        }

        return BridgeFrame(frameType, payload)
    }
}
