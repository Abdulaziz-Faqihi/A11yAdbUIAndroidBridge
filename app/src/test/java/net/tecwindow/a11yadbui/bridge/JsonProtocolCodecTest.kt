package net.tecwindow.a11yadbui.bridge

import net.tecwindow.a11yadbui.bridge.protocol.BridgeError
import net.tecwindow.a11yadbui.bridge.protocol.BridgeFrame
import net.tecwindow.a11yadbui.bridge.protocol.BridgeResponse
import net.tecwindow.a11yadbui.bridge.protocol.ErrorCode
import net.tecwindow.a11yadbui.bridge.protocol.InvalidRequestException
import net.tecwindow.a11yadbui.bridge.protocol.JsonProtocolCodec
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import net.tecwindow.a11yadbui.bridge.protocol.UnsupportedVersionException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonProtocolCodecTest {

    @Test
    fun testValidRequestDecoding() {
        val json = """
            {
                "version": 1,
                "request_id": "req-12345",
                "type": "request",
                "action": "ping",
                "payload": {
                    "timestamp_ms": 1775000000000
                }
            }
        """.trimIndent()

        val frame = BridgeFrame(ProtocolConstants.FRAME_JSON, json.toByteArray(Charsets.UTF_8))
        val request = JsonProtocolCodec.decodeRequest(frame)

        assertEquals(1, request.version)
        assertEquals("req-12345", request.requestId)
        assertEquals("request", request.type)
        assertEquals("ping", request.action)
        assertEquals(1775000000000L, request.payload.getLong("timestamp_ms"))
    }

    @Test
    fun testDecodeNonJsonFrameThrows() {
        val frame = BridgeFrame(ProtocolConstants.FRAME_BINARY, ByteArray(40))
        assertThrows(InvalidRequestException::class.java) {
            JsonProtocolCodec.decodeRequest(frame)
        }
    }

    @Test
    fun testDecodeMalformedJsonThrows() {
        val frame = BridgeFrame(ProtocolConstants.FRAME_JSON, "{ invalid json".toByteArray(Charsets.UTF_8))
        assertThrows(InvalidRequestException::class.java) {
            JsonProtocolCodec.decodeRequest(frame)
        }
    }

    @Test
    fun testDecodeMissingVersionThrows() {
        val json = """{"request_id":"1","type":"request","action":"ping"}"""
        val frame = BridgeFrame(ProtocolConstants.FRAME_JSON, json.toByteArray(Charsets.UTF_8))
        assertThrows(InvalidRequestException::class.java) {
            JsonProtocolCodec.decodeRequest(frame)
        }
    }

    @Test
    fun testDecodeUnsupportedVersionThrows() {
        val json = """{"version":99,"request_id":"req-99","type":"request","action":"ping"}"""
        val frame = BridgeFrame(ProtocolConstants.FRAME_JSON, json.toByteArray(Charsets.UTF_8))
        val exception = assertThrows(UnsupportedVersionException::class.java) {
            JsonProtocolCodec.decodeRequest(frame)
        }
        assertEquals(ErrorCode.UNSUPPORTED_VERSION, exception.code)
        assertEquals(99, exception.requestedVersion)
        assertEquals("req-99", exception.requestId)
        assertNotNull(exception.details)
        assertEquals(1, exception.details!!.getJSONArray("supported_versions").getInt(0))
    }

    @Test
    fun testDecodeMissingRequestIdThrows() {
        val json = """{"version":1,"type":"request","action":"ping"}"""
        val frame = BridgeFrame(ProtocolConstants.FRAME_JSON, json.toByteArray(Charsets.UTF_8))
        assertThrows(InvalidRequestException::class.java) {
            JsonProtocolCodec.decodeRequest(frame)
        }
    }

    @Test
    fun testDecodeInvalidTypeThrows() {
        val json = """{"version":1,"request_id":"1","type":"response","action":"ping"}"""
        val frame = BridgeFrame(ProtocolConstants.FRAME_JSON, json.toByteArray(Charsets.UTF_8))
        assertThrows(InvalidRequestException::class.java) {
            JsonProtocolCodec.decodeRequest(frame)
        }
    }

    @Test
    fun testDecodeMissingActionThrows() {
        val json = """{"version":1,"request_id":"1","type":"request"}"""
        val frame = BridgeFrame(ProtocolConstants.FRAME_JSON, json.toByteArray(Charsets.UTF_8))
        assertThrows(InvalidRequestException::class.java) {
            JsonProtocolCodec.decodeRequest(frame)
        }
    }

    @Test
    fun testEncodeSuccessResponse() {
        val payload = JSONObject().apply {
            put("pong", true)
            put("timestamp_ms", 123456789L)
        }
        val response = BridgeResponse.success(
            requestId = "req-1",
            action = "ping",
            payload = payload
        )

        val frame = JsonProtocolCodec.encodeResponse(response)
        assertEquals(ProtocolConstants.FRAME_JSON, frame.type)

        val json = JSONObject(frame.payload.toString(Charsets.UTF_8))
        assertEquals(1, json.getInt("version"))
        assertEquals("req-1", json.getString("request_id"))
        assertEquals("response", json.getString("type"))
        assertEquals("ping", json.getString("action"))
        assertTrue(json.getBoolean("success"))
        assertEquals(true, json.getJSONObject("payload").getBoolean("pong"))
        assertEquals(123456789L, json.getJSONObject("payload").getLong("timestamp_ms"))
        assertFalse(json.has("error"))
    }

    @Test
    fun testEncodeErrorResponse() {
        val details = JSONObject().apply {
            put("supported_versions", listOf(1))
        }
        val response = BridgeResponse.error(
            requestId = "req-err",
            action = "ping",
            code = ErrorCode.UNSUPPORTED_VERSION,
            message = "Bridge requires version 1",
            details = details
        )

        val frame = JsonProtocolCodec.encodeResponse(response)
        val json = JSONObject(frame.payload.toString(Charsets.UTF_8))

        assertEquals(1, json.getInt("version"))
        assertEquals("req-err", json.getString("request_id"))
        assertEquals("response", json.getString("type"))
        assertEquals("ping", json.getString("action"))
        assertFalse(json.getBoolean("success"))
        assertFalse(json.has("payload"))

        val error = json.getJSONObject("error")
        assertEquals(ErrorCode.UNSUPPORTED_VERSION, error.getString("code"))
        assertEquals("Bridge requires version 1", error.getString("message"))
        assertNotNull(error.getJSONObject("details"))
    }
}
