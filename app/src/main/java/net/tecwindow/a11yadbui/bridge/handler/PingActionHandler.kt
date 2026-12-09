package net.tecwindow.a11yadbui.bridge.handler

import net.tecwindow.a11yadbui.bridge.device.DeviceInfoProvider
import net.tecwindow.a11yadbui.bridge.protocol.ActionName
import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest
import net.tecwindow.a11yadbui.bridge.protocol.BridgeResponse
import org.json.JSONObject

class PingActionHandler(
    private val deviceInfoProvider: DeviceInfoProvider
) : ActionHandler {

    override val actionName: String = ActionName.PING

    override suspend fun handle(request: BridgeRequest): ActionExecutionResult {
        val reqTimestamp = if (request.payload.has("timestamp_ms")) {
            request.payload.optLong("timestamp_ms", System.currentTimeMillis())
        } else {
            System.currentTimeMillis()
        }

        val payload = JSONObject().apply {
            put("pong", true)
            put("timestamp_ms", reqTimestamp)
            put("bridge_uptime_ms", deviceInfoProvider.uptimeMs)
        }

        return ActionExecutionResult.Json(
            BridgeResponse.success(
                requestId = request.requestId,
                action = actionName,
                payload = payload
            )
        )
    }
}
