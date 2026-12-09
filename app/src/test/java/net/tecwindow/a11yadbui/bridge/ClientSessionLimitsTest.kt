package net.tecwindow.a11yadbui.bridge

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import net.tecwindow.a11yadbui.bridge.device.MockDeviceInfoProvider
import net.tecwindow.a11yadbui.bridge.handler.ActionDispatcher
import net.tecwindow.a11yadbui.bridge.handler.ActionExecutionResult
import net.tecwindow.a11yadbui.bridge.handler.ActionHandler
import net.tecwindow.a11yadbui.bridge.handler.PingActionHandler
import net.tecwindow.a11yadbui.bridge.protocol.BridgeFrame
import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest
import net.tecwindow.a11yadbui.bridge.protocol.BridgeResponse
import net.tecwindow.a11yadbui.bridge.protocol.ErrorCode
import net.tecwindow.a11yadbui.bridge.protocol.FrameReader
import net.tecwindow.a11yadbui.bridge.protocol.FrameWriter
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import net.tecwindow.a11yadbui.bridge.transport.ClientSession
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ClientSessionLimitsTest {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val pair = MockBridgeSocketPair()
    private val writer = FrameWriter(pair.clientSocket.outputStream)
    private val reader = FrameReader(pair.clientSocket.inputStream)
    private lateinit var session: ClientSession

    private fun handler(name: String, block: () -> JSONObject) = object : ActionHandler {
        override val actionName = name
        override suspend fun handle(request: BridgeRequest) =
            ActionExecutionResult.Json(BridgeResponse.success(request.requestId, name, block()))
    }

    @Before
    fun setUp() {
        val dispatcher = ActionDispatcher(
            PingActionHandler(MockDeviceInfoProvider()),
            handler("huge") { JSONObject().put("data", "x".repeat(ProtocolConstants.MAX_FRAME_SIZE)) },
            handler("stuck") {
                Thread.sleep(3_000)
                JSONObject()
            }
        )
        session = ClientSession(pair.serverSocket, dispatcher, scope, requestTimeoutMs = 500)
        session.start()
    }

    @After
    fun tearDown() {
        session.close()
        scope.cancel()
    }

    private fun request(id: String, action: String): JSONObject {
        val json = """{"version":1,"request_id":"$id","type":"request","action":"$action","payload":{}}"""
        writer.writeFrame(BridgeFrame(ProtocolConstants.FRAME_JSON, json.toByteArray(Charsets.UTF_8)))
        return JSONObject(reader.readFrame()!!.payload.toString(Charsets.UTF_8))
    }

    private fun assertErrorThenStillUsable(action: String, code: String) {
        val response = request("req-$action", action)
        assertEquals("req-$action", response.getString("request_id"))
        assertEquals(code, response.getJSONObject("error").getString("code"))
        assertTrue(request("req-after", "ping").getBoolean("success"))
    }

    @Test
    fun testOversizedResponseReturnsFrameTooLarge() =
        assertErrorThenStillUsable("huge", ErrorCode.FRAME_TOO_LARGE)

    @Test
    fun testBlockedHandlerReturnsTimeout() =
        assertErrorThenStillUsable("stuck", ErrorCode.TIMEOUT)
}
