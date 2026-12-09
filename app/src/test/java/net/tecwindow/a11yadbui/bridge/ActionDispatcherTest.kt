package net.tecwindow.a11yadbui.bridge

import kotlinx.coroutines.test.runTest
import net.tecwindow.a11yadbui.bridge.device.MockDeviceInfoProvider
import net.tecwindow.a11yadbui.bridge.handler.ActionDispatcher
import net.tecwindow.a11yadbui.bridge.handler.ActionExecutionResult
import net.tecwindow.a11yadbui.bridge.handler.GetCapabilitiesActionHandler
import net.tecwindow.a11yadbui.bridge.handler.PingActionHandler
import net.tecwindow.a11yadbui.bridge.protocol.ActionName
import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest
import net.tecwindow.a11yadbui.bridge.protocol.ErrorCode
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionDispatcherTest {

    private val mockDeviceInfo = MockDeviceInfoProvider(
        bridgeVersion = "1.0.0",
        bridgePackage = "net.tecwindow.a11yadbui.bridge",
        androidApiLevel = 34,
        deviceLocale = "ar-EG",
        initialUptimeMs = 45000L
    )

    private val dispatcher = ActionDispatcher(
        PingActionHandler(mockDeviceInfo),
        GetCapabilitiesActionHandler(mockDeviceInfo)
    )

    @Test
    fun testPingActionWithTimestamp() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-ping-1",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.PING,
            payload = JSONObject().apply {
                put("timestamp_ms", 1775000000000L)
            }
        )

        val result = dispatcher.dispatch(request) as ActionExecutionResult.Json
        val response = result.response

        assertEquals("req-ping-1", response.requestId)
        assertEquals(ActionName.PING, response.action)
        assertTrue(response.success)
        assertNotNull(response.payload)

        val payload = response.payload!!
        assertTrue(payload.getBoolean("pong"))
        assertEquals(1775000000000L, payload.getLong("timestamp_ms"))
        assertEquals(45000L, payload.getLong("bridge_uptime_ms"))
    }

    @Test
    fun testPingActionWithoutTimestamp() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-ping-2",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.PING,
            payload = JSONObject()
        )

        val result = dispatcher.dispatch(request) as ActionExecutionResult.Json
        val response = result.response

        assertTrue(response.success)
        assertNotNull(response.payload)
        assertTrue(response.payload!!.getBoolean("pong"))
        assertTrue(response.payload!!.getLong("timestamp_ms") > 0)
    }

    @Test
    fun testGetCapabilitiesAction() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-caps",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_CAPABILITIES,
            payload = JSONObject()
        )

        val result = dispatcher.dispatch(request) as ActionExecutionResult.Json
        val response = result.response

        assertEquals("req-caps", response.requestId)
        assertEquals(ActionName.GET_CAPABILITIES, response.action)
        assertTrue(response.success)
        assertNotNull(response.payload)

        val payload = response.payload!!
        assertEquals(1, payload.getInt("protocol_version"))
        assertEquals(1, payload.getJSONArray("supported_protocol_versions").getInt(0))
        assertEquals("1.0.0", payload.getString("bridge_version"))
        assertEquals("net.tecwindow.a11yadbui.bridge", payload.getString("bridge_package"))
        assertEquals(34, payload.getInt("android_api_level"))
        assertEquals("ar-EG", payload.getString("device_locale"))
        assertEquals(ProtocolConstants.MAX_FRAME_SIZE, payload.getInt("max_frame_size"))

        val capabilities = payload.getJSONArray("capabilities")
        assertEquals("apps", capabilities.getString(0))
        assertEquals("app_details", capabilities.getString(1))
        assertEquals("icons", capabilities.getString(2))
        assertEquals("icon_caching", capabilities.getString(3))
        assertEquals("permissions", capabilities.getString(4))

        val formats = payload.getJSONArray("icon_formats")
        assertEquals("webp", formats.getString(0))
        assertEquals("png", formats.getString(1))
    }

    @Test
    fun testUnsupportedActionReturnsError() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-unsupported",
            type = ProtocolConstants.TYPE_REQUEST,
            action = "get_contacts",
            payload = JSONObject()
        )

        val result = dispatcher.dispatch(request) as ActionExecutionResult.Json
        val response = result.response

        assertEquals("req-unsupported", response.requestId)
        assertEquals("get_contacts", response.action)
        assertFalse(response.success)
        assertNotNull(response.error)
        assertEquals(ErrorCode.UNSUPPORTED_ACTION, response.error!!.code)
    }
}
