package net.tecwindow.a11yadbui.bridge

import net.tecwindow.a11yadbui.bridge.protocol.BinaryIconFrame
import net.tecwindow.a11yadbui.bridge.protocol.BridgeFrame
import net.tecwindow.a11yadbui.bridge.protocol.FramingException
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class BinaryIconFrameTest {

    @Test
    fun testBinaryIconFrameRoundTrip() {
        val rawImageBytes = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x00, 0x12, 0x34, 0x56)
        val iconFrame = BinaryIconFrame(
            requestId = "550e8400-e29b-41d4-a716-446655440000",
            mimeType = "image/webp",
            width = 96,
            height = 96,
            iconId = "sha256:d41d8cd98f00b204e9800998ecf8427e",
            imageBytes = rawImageBytes
        )

        val bridgeFrame = iconFrame.toBridgeFrame()
        assertEquals(ProtocolConstants.FRAME_BINARY, bridgeFrame.type)

        val decoded = BinaryIconFrame.fromBridgeFrame(bridgeFrame)
        assertEquals(iconFrame.requestId, decoded.requestId)
        assertEquals(iconFrame.mimeType, decoded.mimeType)
        assertEquals(iconFrame.width, decoded.width)
        assertEquals(iconFrame.height, decoded.height)
        assertEquals(iconFrame.iconId, decoded.iconId)
        assertArrayEquals(rawImageBytes, decoded.imageBytes)
        assertEquals(iconFrame, decoded)
    }

    @Test
    fun testBinaryFrameByteAlignment() {
        val rawImageBytes = byteArrayOf(1, 2, 3, 4)
        val iconFrame = BinaryIconFrame(
            requestId = "req-1",
            mimeType = "image/png",
            width = 128,
            height = 128,
            iconId = "hash-123",
            imageBytes = rawImageBytes
        )

        val bridgeFrame = iconFrame.toBridgeFrame()
        val payload = bridgeFrame.payload
        val buffer = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN)

        // reqId
        val reqLen = buffer.get().toInt() and 0xFF
        assertEquals(5, reqLen)
        val reqBytes = ByteArray(reqLen)
        buffer.get(reqBytes)
        assertEquals("req-1", String(reqBytes, Charsets.US_ASCII))

        // mime
        val mimeLen = buffer.get().toInt() and 0xFF
        assertEquals(9, mimeLen)
        val mimeBytes = ByteArray(mimeLen)
        buffer.get(mimeBytes)
        assertEquals("image/png", String(mimeBytes, Charsets.US_ASCII))

        // width / height
        val width = buffer.short.toInt() and 0xFFFF
        val height = buffer.short.toInt() and 0xFFFF
        assertEquals(128, width)
        assertEquals(128, height)

        // iconId
        val hashLen = buffer.get().toInt() and 0xFF
        assertEquals(8, hashLen)
        val hashBytes = ByteArray(hashLen)
        buffer.get(hashBytes)
        assertEquals("hash-123", String(hashBytes, Charsets.US_ASCII))

        // raw bytes
        val remainingBytes = ByteArray(buffer.remaining())
        buffer.get(remainingBytes)
        assertArrayEquals(rawImageBytes, remainingBytes)
    }

    @Test
    fun testFromBridgeFrameThrowsOnInvalidType() {
        val frame = BridgeFrame(ProtocolConstants.FRAME_JSON, "{}".toByteArray(Charsets.UTF_8))
        assertThrows(FramingException::class.java) {
            BinaryIconFrame.fromBridgeFrame(frame)
        }
    }

    @Test
    fun testFromBridgeFrameThrowsOnPayloadTooSmall() {
        val frame = BridgeFrame(ProtocolConstants.FRAME_BINARY, ByteArray(10))
        assertThrows(FramingException::class.java) {
            BinaryIconFrame.fromBridgeFrame(frame)
        }
    }
}
