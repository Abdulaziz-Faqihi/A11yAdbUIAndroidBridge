package net.tecwindow.a11yadbui.bridge

import net.tecwindow.a11yadbui.bridge.protocol.BridgeFrame
import net.tecwindow.a11yadbui.bridge.protocol.FrameReader
import net.tecwindow.a11yadbui.bridge.protocol.FrameWriter
import net.tecwindow.a11yadbui.bridge.protocol.FramingException
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream

class FrameCodecTest {

    @Test
    fun testEncodeAndDecodeJsonFrame() {
        val jsonPayload = """{"action":"ping","request_id":"1234"}""".toByteArray(Charsets.UTF_8)
        val frame = BridgeFrame(ProtocolConstants.FRAME_JSON, jsonPayload)

        val outputStream = ByteArrayOutputStream()
        val writer = FrameWriter(outputStream)
        writer.writeFrame(frame)

        val wireBytes = outputStream.toByteArray()
        assertEquals(5 + jsonPayload.size, wireBytes.size)

        // Verify Big-Endian length header
        val expectedLength = jsonPayload.size
        assertEquals(((expectedLength ushr 24) and 0xFF).toByte(), wireBytes[0])
        assertEquals(((expectedLength ushr 16) and 0xFF).toByte(), wireBytes[1])
        assertEquals(((expectedLength ushr 8) and 0xFF).toByte(), wireBytes[2])
        assertEquals((expectedLength and 0xFF).toByte(), wireBytes[3])
        assertEquals(ProtocolConstants.FRAME_JSON, wireBytes[4])

        // Decode
        val reader = FrameReader(ByteArrayInputStream(wireBytes))
        val decoded = reader.readFrame()
        assertNotNull(decoded)
        assertEquals(ProtocolConstants.FRAME_JSON, decoded!!.type)
        assertArrayEquals(jsonPayload, decoded.payload)
    }

    @Test
    fun testEncodeAndDecodeBinaryFrame() {
        val binaryPayload = ByteArray(50) { it.toByte() }
        val frame = BridgeFrame(ProtocolConstants.FRAME_BINARY, binaryPayload)

        val outputStream = ByteArrayOutputStream()
        val writer = FrameWriter(outputStream)
        writer.writeFrame(frame)

        val reader = FrameReader(ByteArrayInputStream(outputStream.toByteArray()))
        val decoded = reader.readFrame()
        assertNotNull(decoded)
        assertEquals(ProtocolConstants.FRAME_BINARY, decoded!!.type)
        assertArrayEquals(binaryPayload, decoded.payload)
    }

    @Test
    fun testZeroLengthFrameRejection() {
        val zeroFrame = BridgeFrame(ProtocolConstants.FRAME_JSON, ByteArray(0))
        val outputStream = ByteArrayOutputStream()
        val writer = FrameWriter(outputStream)
        assertThrows(FramingException::class.java) {
            writer.writeFrame(zeroFrame)
        }

        // Reader with zero length in header
        val rawHeader = byteArrayOf(0x00, 0x00, 0x00, 0x00, 0x01)
        val reader = FrameReader(ByteArrayInputStream(rawHeader))
        assertThrows(FramingException::class.java) {
            reader.readFrame()
        }
    }

    @Test
    fun testMaxFrameSizeEnforcement() {
        val oversizedLength = ProtocolConstants.MAX_FRAME_SIZE + 1
        val rawHeader = byteArrayOf(
            ((oversizedLength ushr 24) and 0xFF).toByte(),
            ((oversizedLength ushr 16) and 0xFF).toByte(),
            ((oversizedLength ushr 8) and 0xFF).toByte(),
            (oversizedLength and 0xFF).toByte(),
            ProtocolConstants.FRAME_JSON
        )
        val reader = FrameReader(ByteArrayInputStream(rawHeader))
        val exception = assertThrows(FramingException::class.java) {
            reader.readFrame()
        }
        assert(exception.message!!.contains("exceeds maximum allowed size"))
    }

    @Test
    fun testMinimumFrameSizeEnforcement() {
        // JSON frame with 1 byte (min is 2)
        val jsonHeader = byteArrayOf(0x00, 0x00, 0x00, 0x01, ProtocolConstants.FRAME_JSON, 0x7B)
        val jsonReader = FrameReader(ByteArrayInputStream(jsonHeader))
        assertThrows(FramingException::class.java) {
            jsonReader.readFrame()
        }

        // Binary frame with 39 bytes (min is 40)
        val binaryPayload = ByteArray(39) { 0 }
        val binaryBytes = byteArrayOf(0x00, 0x00, 0x00, 39, ProtocolConstants.FRAME_BINARY) + binaryPayload
        val binaryReader = FrameReader(ByteArrayInputStream(binaryBytes))
        assertThrows(FramingException::class.java) {
            binaryReader.readFrame()
        }
    }

    @Test
    fun testUnsupportedFrameType() {
        val rawHeader = byteArrayOf(0x00, 0x00, 0x00, 0x0A, 0x05) // type 0x05
        val reader = FrameReader(ByteArrayInputStream(rawHeader + ByteArray(10)))
        assertThrows(FramingException::class.java) {
            reader.readFrame()
        }
    }

    @Test
    fun testCleanEofReturnsNull() {
        val emptyStream = ByteArrayInputStream(ByteArray(0))
        val reader = FrameReader(emptyStream)
        assertNull(reader.readFrame())
    }

    @Test
    fun testUnexpectedEofInHeader() {
        val partialHeader = byteArrayOf(0x00, 0x00) // 2 bytes instead of 5
        val reader = FrameReader(ByteArrayInputStream(partialHeader))
        assertThrows(FramingException::class.java) {
            reader.readFrame()
        }
    }

    @Test
    fun testUnexpectedEofInPayload() {
        // Header declares 10 bytes, but stream ends after 4 bytes
        val header = byteArrayOf(0x00, 0x00, 0x00, 10, ProtocolConstants.FRAME_JSON)
        val partialPayload = byteArrayOf(1, 2, 3, 4)
        val reader = FrameReader(ByteArrayInputStream(header + partialPayload))
        assertThrows(FramingException::class.java) {
            reader.readFrame()
        }
    }

    @Test
    fun testStreamFragmentationAndChunking() {
        val payload = """{"ping":true,"arabic":"مرحبا بك"}""".toByteArray(Charsets.UTF_8)
        val frame = BridgeFrame(ProtocolConstants.FRAME_JSON, payload)

        val out = ByteArrayOutputStream()
        FrameWriter(out).writeFrame(frame)
        val wireBytes = out.toByteArray()

        // Custom stream that serves 1 byte at a time to test fragmentation resilience
        val chunkedStream = object : InputStream() {
            var index = 0
            override fun read(): Int {
                return if (index < wireBytes.size) {
                    wireBytes[index++].toInt() and 0xFF
                } else {
                    -1
                }
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (index >= wireBytes.size) return -1
                // Force 1-byte chunks
                b[off] = wireBytes[index++]
                return 1
            }
        }

        val reader = FrameReader(chunkedStream)
        val decoded = reader.readFrame()
        assertNotNull(decoded)
        assertEquals(ProtocolConstants.FRAME_JSON, decoded!!.type)
        assertArrayEquals(payload, decoded.payload)
    }

    @Test
    fun testCoalescedFramesInSingleStream() {
        val payload1 = """{"id":1}""".toByteArray(Charsets.UTF_8)
        val payload2 = """{"id":2}""".toByteArray(Charsets.UTF_8)

        val out = ByteArrayOutputStream()
        val writer = FrameWriter(out)
        writer.writeFrame(BridgeFrame(ProtocolConstants.FRAME_JSON, payload1))
        writer.writeFrame(BridgeFrame(ProtocolConstants.FRAME_JSON, payload2))

        val reader = FrameReader(ByteArrayInputStream(out.toByteArray()))
        val frame1 = reader.readFrame()
        val frame2 = reader.readFrame()
        val frame3 = reader.readFrame()

        assertNotNull(frame1)
        assertArrayEquals(payload1, frame1!!.payload)

        assertNotNull(frame2)
        assertArrayEquals(payload2, frame2!!.payload)

        assertNull(frame3)
    }
}
